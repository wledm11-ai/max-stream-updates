package com.maxstream.tv.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.room.withTransaction
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.maxstream.tv.core.Category
import com.maxstream.tv.core.CastMember
import com.maxstream.tv.core.Episode
import com.maxstream.tv.core.MediaEntry
import com.maxstream.tv.core.MetadataCache
import com.maxstream.tv.core.Prefs
import com.maxstream.tv.core.SecretStore
import com.maxstream.tv.core.Subscription
import com.maxstream.tv.network.CatalogException
import com.maxstream.tv.network.CatalogTransport
import com.maxstream.tv.network.SafeJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * All catalog keys include the subscription and kind. URLs stay encrypted in Room, Paging, and metadata;
 * only playbackUrl and the explicitly runtime/decrypted Subscription contract expose their secrets.
 * No provider response, request URL, credential, or underlying exception is logged or surfaced.
 */
@Singleton
class CatalogRepository @Inject constructor(
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val secrets: SecretStore,
    client: OkHttpClient
) {
    private val dao = db.catalog()
    private val transport = CatalogTransport(client)
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val metadataLocks = Array(64) { Mutex() }
    private val kinds = listOf("LIVE", "VOD", "SERIES")

    val subscriptions: Flow<List<Subscription>> = dao.subscriptions().map { rows ->
        try { rows.map(::decode) } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { throw CatalogException("Stored subscription secrets could not be opened. Add the affected account again.") }
    }.flowOn(Dispatchers.IO)

    suspend fun subscription(id: String): Subscription? = operation("Unable to open the stored subscription.") {
        dao.subscription(id)?.let(::decode)
    }

    /** Returns the first official YouTube trailer from TMDB, when a TMDB key is configured. */
    suspend fun trailerUrl(entry: MediaEntry): String? = withContext(Dispatchers.IO) {
        val apiKey = prefs.settings.value.tmdbKey.trim()
        if (apiKey.isBlank() || entry.kind == "LIVE") return@withContext null
        runCatching {
            val type = if (entry.kind == "SERIES") "tv" else "movie"
            val resolved = if (entry.tmdbId > 0) entry else tmdb(entry, "en-US", apiKey) ?: return@runCatching null
            val id = resolved.tmdbId.takeIf { it > 0 } ?: return@runCatching null
            val url = tmdbUrl(type, id.toString()).addQueryParameter("api_key", apiKey)
                .addQueryParameter("language", "en-US").addQueryParameter("append_to_response", "videos").build()
            val videos = SafeJson.obj(transport.objectResponse(url), "videos")
            val results = videos?.get("results")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@runCatching null
            val selected = results.firstOrNull { value ->
                if (!value.isJsonObject) return@firstOrNull false
                val row = value.asJsonObject
                SafeJson.text(row, "site").equals("YouTube", true) &&
                    SafeJson.text(row, "type").equals("Trailer", true) &&
                    SafeJson.text(row, "key").isNotBlank()
            } ?: results.firstOrNull { value ->
                value.isJsonObject && SafeJson.text(value.asJsonObject, "site").equals("YouTube", true) &&
                    SafeJson.text(value.asJsonObject, "key").isNotBlank()
            }
            selected?.asJsonObject?.let { row -> "https://www.youtube.com/watch?v=${SafeJson.text(row, "key")}" }
        }.getOrNull()
    }

    /** Validate before saving. M3U validation stops at the first playable row, not a second full import. */
    suspend fun saveSubscription(subscription: Subscription): String = operation("Unable to save the subscription securely.") {
        val value = normalize(subscription)
        lock(value.id).withLock {
            when (value.type) {
                "XTREAM" -> validateXtream(value)
                "M3U" -> validateM3u(value)
            }
            val disk = value.copy(password = seal(value.password), m3uUrl = seal(value.m3uUrl))
            db.withTransaction {
                val previous = dao.subscription(value.id)?.let(::decode)
                // A name/password edit preserves catalog and favorites. A different provider must not reuse IDs.
                if (previous != null && !sameSource(previous, value)) {
                    dao.deleteMedia(value.id)
                    dao.deleteCategories(value.id)
                    dao.deleteMetadata(value.id)
                }
                dao.saveSubscription(disk)
            }
            value.id
        }
    }

    suspend fun removeSubscription(id: String): Unit = operation("Unable to remove the subscription.") {
        lock(id).withLock {
            db.withTransaction {
                dao.deleteMedia(id)
                dao.deleteCategories(id)
                dao.deleteMetadata(id)
                dao.deleteSubscription(id)
            }
            if (prefs.activeId.value == id) prefs.setActive("")
        }
    }

    /** Fetch everything before touching Room. Failed or cancelled downloads leave the old catalog intact. */
    suspend fun refresh(id: String): Unit = operation("The subscription could not be refreshed.") {
        lock(id).withLock {
            val account = dao.subscription(id)?.let(::decode)
                ?: throw CatalogException("This subscription no longer exists.")
            val snapshot = when (account.type.uppercase(Locale.ROOT)) {
                "XTREAM" -> {
                    validateXtream(account)
                    fetchXtream(account)
                }
                "M3U" -> fetchM3u(account)
                else -> throw CatalogException("The subscription type is not supported.")
            }
            currentCoroutineContext().ensureActive()
            db.withTransaction {
                if (dao.subscription(id) == null) throw CatalogException("This subscription no longer exists.")
                val favorites = HashSet<String>()
                val previousTimes = HashMap<String, Long>()
                // Read favorites INSIDE the transaction, so a toggle during the download is not lost.
                for (kind in kinds) dao.entries(id, kind).forEach {
                    if (it.favorite) favorites.add("${it.kind}:${it.id}")
                    previousTimes["${it.kind}:${it.id}"] = it.updatedAt
                }
                dao.deleteMedia(id)
                dao.deleteCategories(id)
                snapshot.categories.chunked(INSERT_BATCH).forEach { dao.replaceCategories(it) }
                snapshot.media.chunked(INSERT_BATCH).forEach { batch ->
                    currentCoroutineContext().ensureActive()
                    dao.upsertMedia(batch.map { item -> item.copy(
                        favorite = "${item.kind}:${item.id}" in favorites,
                        updatedAt = previousTimes["${item.kind}:${item.id}"] ?: item.updatedAt
                    ) })
                }
                // Metadata is independent of the catalog. Keep language-scoped, seven-day cached details.
            }
        }
    }

    fun categories(id: String, kind: String): Flow<List<Category>> = dao.categories(id, canonicalKind(kind))

    fun categoryCounts(id: String, kind: String): Flow<Map<String, Int>> =
        combine(dao.categoryCounts(id, canonicalKind(kind)), dao.favoriteCount(id, canonicalKind(kind))) { rows, favorites ->
            rows.associate { it.id to it.count } + ("__FAVORITES__" to favorites)
        }

    /** Player-only lookup: navigation is resolved from the active subscription cache. */
    suspend fun entry(subscriptionId: String, kind: String, id: String): MediaEntry? =
        operation("Unable to open the selected item.") { dao.media(subscriptionId, canonicalKind(kind), id) }

    /** Player navigation reads the already cached catalog; it does not trigger a network refresh. */
    suspend fun entries(subscriptionId: String, kind: String): List<MediaEntry> =
        operation("Unable to load the player navigation list.") { dao.entries(subscriptionId, canonicalKind(kind)) }

    suspend fun featured(subscriptionId: String): List<MediaEntry> =
        operation("Unable to load featured titles.") { dao.featured(subscriptionId) }

    /** Resolve a TMDB showcase item to the matching playable IPTV item when the provider has it. */
    suspend fun playableMatch(entry: MediaEntry): MediaEntry? = operation("Unable to match the selected title.") {
        if (!entry.id.startsWith("tmdb:") || entry.tmdbId <= 0) return@operation null
        val kind = if (entry.kind == "SERIES") "SERIES" else "VOD"
        dao.byTmdbId(entry.subscriptionId, kind, entry.tmdbId)?.let { return@operation it }
        val wanted = MetadataMatcher.clean(entry.title, entry.year)
        dao.entries(entry.subscriptionId, kind)
            .map { it to MetadataMatcher.score(wanted, it.title, it.year) }
            .maxByOrNull { it.second }
            ?.takeIf { it.second >= 0.78 }
            ?.first
    }

    /** Home-only showcase: the current TMDB movie trends, kept separate from the IPTV catalog. */
    suspend fun tmdbFeatured(subscriptionId: String): List<MediaEntry> = operation("Unable to load TMDB featured movies.") {
        tmdbShowcase(subscriptionId, "movie")
    }

    suspend fun tmdbSeriesFeatured(subscriptionId: String): List<MediaEntry> = operation("Unable to load TMDB featured series.") {
        tmdbShowcase(subscriptionId, "tv")
    }

    suspend fun tmdbTrendingNow(subscriptionId: String): List<MediaEntry> = operation("Unable to load TMDB trending titles.") {
        tmdbShowcase(subscriptionId, "all")
    }

    private suspend fun tmdbShowcase(subscriptionId: String, mediaType: String): List<MediaEntry> {
        val settings = prefs.settings.value
        val apiKey = settings.tmdbKey.trim()
        if (apiKey.isBlank()) return emptyList()
        val language = settings.language.trim().ifBlank { "ar" }
        val url = tmdbUrl("trending", mediaType, "week")
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("language", language)
            .addQueryParameter("include_adult", "false")
            .build()
        val results = transport.objectResponse(url).get("results")?.takeIf { it.isJsonArray }
            ?.asJsonArray ?: return emptyList()
        return results.mapNotNull { value ->
            if (!value.isJsonObject) return@mapNotNull null
            val row = value.asJsonObject
            val id = SafeJson.integer(row, "id")
            val isSeries = mediaType == "tv" || SafeJson.text(row, "media_type") == "tv"
            if (mediaType == "movie" && isSeries) return@mapNotNull null
            val title = if (isSeries) SafeJson.text(row, "name", "original_name")
                else SafeJson.text(row, "title", "original_title")
            if (id <= 0 || title.isBlank()) return@mapNotNull null
            MediaEntry(
                subscriptionId = subscriptionId, kind = if (isSeries) "SERIES" else "VOD",
                id = "tmdb:${if (isSeries) "tv" else "movie"}:$id", title = title,
                poster = tmdbImage(SafeJson.text(row, "poster_path"), "w500"),
                backdrop = tmdbImage(SafeJson.text(row, "backdrop_path"), "w1280"),
                overview = SafeJson.text(row, "overview"),
                rating = SafeJson.number(row, "vote_average").coerceIn(0.0, 10.0), ratingSource = "TMDB",
                year = MetadataMatcher.year(SafeJson.text(row, if (isSeries) "first_air_date" else "release_date")), tmdbId = id
            )
        }.take(10)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun paging(
        id: String,
        kind: String,
        category: String?,
        query: String = "",
        favoritesOnly: Boolean = false
    ): Flow<PagingData<MediaEntry>> {
        val scopeKind = when (kind.uppercase(Locale.ROOT)) {
            "ALL", "SEARCH", "FAVORITES" -> "ALL"
            else -> canonicalKind(kind)
        }
        return prefs.settings.map { settings ->
            Triple(settings.pageSize.coerceIn(20, 200), settings.hiddenCategories.distinct(), settings.sortOrder)
        }.distinctUntilChanged().flatMapLatest { (size, hidden, sortOrder) ->
            // Room expands IN(:list) into SQL placeholders. SQLite versions on
            // some Android TV builds do not accept an empty expansion, so keep
            // the predicate valid even when the user hides no categories.
            val safeHidden = hidden.ifEmpty { listOf("__NO_HIDDEN_CATEGORY__") }
            val livePageSize = if (scopeKind == "LIVE") size.coerceAtMost(40) else size
            Pager(PagingConfig(
                pageSize = livePageSize, initialLoadSize = livePageSize * 2,
                prefetchDistance = (livePageSize / 2).coerceAtLeast(10),
                enablePlaceholders = false, maxSize = livePageSize * 8
            )) {
                when {
                    category.equals("__RECENT__", true) && scopeKind == "LIVE" -> {
                        val ids = prefs.watch.value.filter { it.subscriptionId == id && it.kind == "LIVE" }
                            .sortedByDescending { it.updatedAt }.map { it.itemId }.distinct().take(30)
                        if (ids.isEmpty()) pagingForSort(id, scopeKind, "__NO_MATCH__", query.trim(), false, safeHidden, sortOrder)
                        else dao.continueWatching(id, scopeKind, ids)
                    }
                    category.equals("__RECENT__", true) ->
                        dao.recent(id, scopeKind, null, safeHidden)
                    category.equals("__FAVORITES__", true) ->
                        pagingForSort(id, scopeKind, null, query.trim(), true, safeHidden, sortOrder)
                    category.equals("__CONTINUE__", true) -> {
                        val ids = prefs.watch.value.filter { it.subscriptionId == id && it.kind == scopeKind }
                            .sortedByDescending { it.updatedAt }.map { it.itemId }.distinct()
                        if (ids.isEmpty()) pagingForSort(id, scopeKind, "__NO_MATCH__", query.trim(), false, safeHidden, sortOrder)
                        else dao.continueWatching(id, scopeKind, ids)
                    }
                    else -> pagingForSort(id, scopeKind, category?.takeIf(String::isNotBlank), query.trim(),
                        favoritesOnly || kind.equals("FAVORITES", true), safeHidden, sortOrder)
                }
            }.flow
        }
    }

    private fun pagingForSort(id: String, kind: String, category: String?, query: String,
        favoritesOnly: Boolean, hidden: List<String>, sortOrder: String): PagingSource<Int, MediaEntry> = when (sortOrder) {
        "ADDED" -> dao.pagingAdded(id, kind, category, query, favoritesOnly, hidden)
        "ALPHA" -> dao.pagingAlpha(id, kind, category, query, favoritesOnly, hidden)
        "RATING" -> dao.pagingRating(id, kind, category, query, favoritesOnly, hidden)
        else -> dao.paging(id, kind, category, query, favoritesOnly, hidden)
    }

    suspend fun toggleFavorite(entry: MediaEntry): Unit = operation("Unable to update the favorite.") {
        db.withTransaction {
            val current = dao.media(entry.subscriptionId, entry.kind, entry.id) ?: return@withTransaction
            dao.favorite(current.subscriptionId, current.kind, current.id, !current.favorite)
        }
    }

    /** Called lazily by the parent's focus-debounced UI, never by a catalog refresh or a paging load. */
    suspend fun enrich(entry: MediaEntry): MediaEntry = operation("Unable to load item details.") {
        if (entry.kind == "LIVE") return@operation entry
        val language = prefs.settings.value.language.trim().ifBlank { "ar" }
        val apiKey = prefs.settings.value.tmdbKey.trim()
        // A newly configured/rotated API key must immediately bypass a seven-day provider-only cache.
        // Only a short one-way fingerprint is persisted; the actual request language stays unchanged.
        val cacheLanguage = "$language@${if (apiKey.isEmpty()) "none" else M3uParser.stableId(apiKey).take(12)}"
        val key = "${entry.subscriptionId}\u0000${entry.kind}\u0000${entry.id}\u0000$cacheLanguage"
        metadataLocks[(key.hashCode() and Int.MAX_VALUE) % metadataLocks.size].withLock {
            val current = dao.media(entry.subscriptionId, entry.kind, entry.id) ?: entry
            val cache = dao.metadata(current.subscriptionId, current.kind, current.id, cacheLanguage)
            if (cache != null && cache.expiresAt > System.currentTimeMillis()) {
                val cached = try { transport.gson.fromJson(cache.payload, MediaEntry::class.java) } catch (_: Exception) { null }
                if (cached != null && cached.subscriptionId == current.subscriptionId && cached.kind == current.kind && cached.id == current.id) {
                    return@withLock persistEnrichment(current, cached, cacheLanguage, cache = false)
                }
            }
            val account = dao.subscription(current.subscriptionId)?.let(::decode) ?: return@withLock current
            var details = if (apiKey.isNotBlank()) optional { tmdb(current, language, apiKey) } else null
            if (details == null || details.genre.isBlank() || details.imdbId.isBlank() || details.overview.isBlank()) {
                val provider = if (account.type == "XTREAM") optional { xtreamDetails(account, current) } else null
                if (provider != null) {
                    // Provider details can reveal an ID absent from the large stream list.
                    if (details == null && provider.tmdbId > 0 && apiKey.isNotBlank()) {
                        details = optional { tmdb(provider, language, apiKey) }
                    }
                    details = if (details == null) provider else fillMissing(details!!, provider)
                }
            }
            if (details == null) current else persistEnrichment(current, details!!, cacheLanguage, cache = true)
        }
    }

    suspend fun episodes(entry: MediaEntry): List<Episode> = operation("Unable to load the series episodes.") {
        if (entry.kind != "SERIES") return@operation emptyList()
        val account = dao.subscription(entry.subscriptionId)?.let(::decode)
            ?: throw CatalogException("This subscription no longer exists.")
        if (account.type != "XTREAM") return@operation emptyList()
        val root = transport.objectResponse(apiUrl(account, "get_series_info", "series_id" to entry.id))
        val grouped = root.get("episodes") ?: return@operation emptyList()
        val result = LinkedHashMap<String, Episode>()
        val context = currentCoroutineContext()
        fun parseEpisode(value: JsonElement, defaultSeason: Int) {
            context.ensureActive()
            if (!value.isJsonObject) return
            val item = value.asJsonObject
            val info = SafeJson.obj(item, "info")
            val streamId = SafeJson.id(item, "id", "stream_id", "episode_id")
            if (streamId.isBlank()) return
            val season = SafeJson.integer(item, "season").takeIf { it > 0 } ?: defaultSeason.coerceAtLeast(0)
            val number = SafeJson.integer(item, "episode_num", "episode_number", "num")
            val extension = safeExtension(SafeJson.text(item, "container_extension", "extension"), "mp4")
            val title = SafeJson.text(item, "title", "name").ifBlank { SafeJson.text(info, "name", "title") }
                .ifBlank { "Episode ${if (number > 0) number else result.size + 1}" }
            val direct = SafeJson.text(item, "direct_source", "stream_url", "url")
            result["$season:$streamId"] = Episode(
                id = streamId, title = title, season = season, number = number, extension = extension,
                url = seal(validHttp(direct).orEmpty()), tmdbId = SafeJson.integer(info, "tmdb_id", "tmdb")
            )
        }
        when {
            grouped.isJsonObject -> grouped.asJsonObject.entrySet().forEach { (seasonKey, values) ->
                val season = seasonKey.toIntOrNull() ?: 0
                if (values.isJsonArray) values.asJsonArray.forEach { parseEpisode(it, season) }
                else if (values.isJsonObject) values.asJsonObject.entrySet().forEach { (_, episode) -> parseEpisode(episode, season) }
            }
            grouped.isJsonArray -> grouped.asJsonArray.forEach { value ->
                if (value.isJsonArray) value.asJsonArray.forEach { parseEpisode(it, 0) } else parseEpisode(value, 0)
            }
        }
        result.values.sortedWith(compareBy<Episode> { it.season }.thenBy { it.number }.thenBy { it.id })
    }

    suspend fun cast(entry: MediaEntry): List<CastMember> = operation("Unable to load the cast.") {
        val apiKey = prefs.settings.value.tmdbKey.trim()
        if (apiKey.isBlank() || entry.tmdbId <= 0 || entry.kind == "LIVE") return@operation emptyList()
        val type = if (entry.kind == "SERIES") "tv" else "movie"
        val url = tmdbUrl(type, entry.tmdbId.toString()).addQueryParameter("api_key", apiKey)
            .addQueryParameter("language", prefs.settings.value.language.ifBlank { "ar" })
            .addQueryParameter("append_to_response", "credits").build()
        val credits = SafeJson.obj(transport.objectResponse(url), "credits") ?: return@operation emptyList()
        val rows = credits.get("cast")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@operation emptyList()
        rows.mapNotNull { value ->
            if (!value.isJsonObject) return@mapNotNull null
            val row = value.asJsonObject
            val id = SafeJson.integer(row, "id")
            val name = SafeJson.text(row, "name")
            if (id <= 0 || name.isBlank()) null else CastMember(
                id = id, name = name, character = SafeJson.text(row, "character"),
                photo = tmdbImage(SafeJson.text(row, "profile_path"), "w185")
            )
        }.take(12)
    }

    /** Returns only titles from the active IPTV catalog that are credited to this TMDB person. */
    suspend fun mediaForActor(subscriptionId: String, personId: Int): List<MediaEntry> =
        operation("Unable to load titles for this actor.") {
            val apiKey = prefs.settings.value.tmdbKey.trim()
            if (apiKey.isBlank() || personId <= 0) return@operation emptyList()
            val url = tmdbUrl("person", personId.toString())
                .addQueryParameter("api_key", apiKey)
                .addQueryParameter("language", prefs.settings.value.language.ifBlank { "ar" })
                .addQueryParameter("append_to_response", "combined_credits")
                .build()
            val credits = SafeJson.obj(transport.objectResponse(url), "combined_credits")
            val ids = credits?.get("cast")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { value ->
                    if (!value.isJsonObject) null else SafeJson.integer(value.asJsonObject, "id").takeIf { it > 0 }
                }?.toSet().orEmpty()
            if (ids.isEmpty()) return@operation emptyList()
            (dao.entries(subscriptionId, "VOD") + dao.entries(subscriptionId, "SERIES"))
                .filter { it.tmdbId > 0 && it.tmdbId in ids }
                .sortedWith(compareBy<MediaEntry> { it.providerOrder }.thenBy { it.title.lowercase(Locale.ROOT) })
        }

    suspend fun playbackUrl(entry: MediaEntry, episode: Episode? = null): String = operation("Unable to open the stream securely.") {
        val account = dao.subscription(entry.subscriptionId)?.let(::decode)
            ?: throw CatalogException("This subscription no longer exists.")
        if (episode != null) {
            if (entry.kind != "SERIES" || account.type != "XTREAM") throw CatalogException("The selected episode is not valid for this item.")
            val direct = openStreamUrl(episode.url)
            if (direct.isNotBlank()) return@operation direct
            return@operation streamUrl(account, "series", episode.id, safeExtension(episode.extension, "mp4")).toString()
        }
        val current = dao.media(entry.subscriptionId, entry.kind, entry.id) ?: entry
        if (current.kind == "SERIES") throw CatalogException("Select an episode to play this series.")
        val direct = openStreamUrl(current.url)
        if (direct.isNotBlank()) return@operation direct
        if (account.type == "M3U") throw CatalogException("This playlist item has no supported stream URL.")
        val path = if (current.kind == "LIVE") "live" else "movie"
        val extension = safeExtension(current.extension, if (current.kind == "LIVE") "ts" else "mp4")
        streamUrl(account, path, current.id.substringBefore('|'), extension).toString()
    }

    private suspend fun validateXtream(account: Subscription) {
        val root = transport.objectResponse(apiUrl(account), maxCharacters = 1024L * 1024)
        val user = SafeJson.obj(root, "user_info") ?: throw CatalogException("The server did not return Xtream account information.")
        if (!SafeJson.bool(user.get("auth"))) throw CatalogException("Login was rejected. Check the username and password.")
        val status = SafeJson.text(user, "status")
        if (status.isNotBlank() && !status.equals("Active", true)) throw CatalogException("This subscription is inactive or expired.")
        val expires = SafeJson.text(user, "exp_date").toLongOrNull()
        if (expires != null && expires > 0 && expires < System.currentTimeMillis() / 1000) {
            throw CatalogException("This subscription has expired.")
        }
    }

    private suspend fun validateM3u(account: Subscription) {
        transport.read(playlistUrl(account)) { reader, finalUrl, check ->
            val summary = M3uParser.parse(reader, finalUrl.toString(), check) { false }
            if (summary.count == 0) throw CatalogException("The playlist contains no supported HTTP or HTTPS streams.")
        }
    }

    private data class Snapshot(val categories: List<Category>, val media: List<MediaEntry>)

    private suspend fun fetchM3u(account: Subscription): Snapshot = transport.read(playlistUrl(account)) { reader, finalUrl, check ->
        val categories = LinkedHashMap<String, Category>()
        val entries = LinkedHashMap<String, MediaEntry>()
        val orderByKind = HashMap<String, Int>()
        val updated = System.currentTimeMillis()
        val summary = M3uParser.parse(reader, finalUrl.toString(), check) { row ->
            val category = M3uParser.stableId("${row.kind}:${row.group}")
            categories["${row.kind}:$category"] = Category(account.id, row.kind, category, row.group)
            var id = row.id
            val previous = entries["${row.kind}:$id"]
            // Reused tvg-id values must not collapse different channels into one Room primary key.
            if (previous != null && secrets.decrypt(previous.url) != row.url) id += ":" + M3uParser.stableId(row.url).take(16)
            val extension = extensionFromUrl(row.url, if (row.kind == "LIVE") "ts" else "mp4")
            val providerOrder = orderByKind.getOrDefault(row.kind, 0)
            orderByKind[row.kind] = providerOrder + 1
            entries["${row.kind}:$id"] = MediaEntry(
                subscriptionId = account.id, kind = row.kind, id = id, categoryId = category,
                title = row.title, poster = row.logo, extension = extension, url = seal(row.url),
                updatedAt = updated, providerOrder = providerOrder
            )
            true
        }
        if (summary.count == 0) throw CatalogException("The playlist contains no supported HTTP or HTTPS streams.")
        Snapshot(categories.values.toList(), entries.values.toList())
    }

    private suspend fun fetchXtream(account: Subscription): Snapshot {
        val categories = LinkedHashMap<String, Category>()
        val entries = LinkedHashMap<String, MediaEntry>()
        val updated = System.currentTimeMillis()
        for (kind in kinds) {
            currentCoroutineContext().ensureActive()
            val categoryAction = when (kind) { "LIVE" -> "get_live_categories"; "VOD" -> "get_vod_categories"; else -> "get_series_categories" }
            transport.rows(apiUrl(account, categoryAction)) { row ->
                val id = SafeJson.id(row, "category_id", "id")
                if (id.isNotBlank()) categories["$kind:$id"] = Category(account.id, kind, id,
                    SafeJson.text(row, "category_name", "name").ifBlank { "Other" })
            }
            val streamAction = when (kind) { "LIVE" -> "get_live_streams"; "VOD" -> "get_vod_streams"; else -> "get_series" }
            var valid = 0
            val total = transport.rows(apiUrl(account, streamAction)) { row ->
                val rawId = if (kind == "SERIES") SafeJson.id(row, "series_id", "id") else SafeJson.id(row, "stream_id", "id")
                if (rawId.isNotBlank()) {
                    valid++
                    val category = SafeJson.id(row, "category_id").ifBlank { SafeJson.strings(row.get("category_ids")).firstOrNull().orEmpty() }
                    if (!categories.containsKey("$kind:$category")) categories["$kind:$category"] = Category(account.id, kind, category, "Other")
                    // A few providers reuse stream_id values in multiple folders.
                    // Keep every row in Room and strip this suffix when building the URL.
                    val id = if (kind != "SERIES" && entries.containsKey("$kind:$rawId")) "$rawId|$category|$valid" else rawId
                    val rating = providerRating(row)
                    val direct = if (kind == "SERIES") "" else validHttp(SafeJson.text(row, "direct_source", "stream_url", "url")).orEmpty()
                    entries["$kind:$id"] = MediaEntry(
                        subscriptionId = account.id, kind = kind, id = id, categoryId = category,
                        title = SafeJson.text(row, "name", "title").ifBlank { if (kind == "LIVE") "Channel $id" else "Untitled $id" },
                        poster = image(row, "stream_icon", "cover", "movie_image", "poster"),
                        backdrop = image(row, "backdrop_path", "backdrop"),
                        overview = SafeJson.text(row, "plot", "description", "overview"), rating = rating,
                        year = MetadataMatcher.year(SafeJson.text(row, "year", "releaseDate", "release_date", "releasedate")),
                        genre = SafeJson.text(row, "genre"), tmdbId = tmdbId(row),
                        imdbId = SafeJson.text(row, "imdb_id", "imdb"),
                        extension = safeExtension(SafeJson.text(row, "container_extension", "extension"), if (kind == "LIVE") "ts" else "mp4"),
                        url = seal(direct), updatedAt = updated, providerOrder = valid - 1
                    )
                }
            }
            if (total > 0 && valid == 0) throw CatalogException("The provider catalog contains no valid stream identifiers.")
        }
        return Snapshot(categories.values.toList(), entries.values.toList())
    }

    private suspend fun tmdb(entry: MediaEntry, language: String, apiKey: String): MediaEntry? {
        val type = if (entry.kind == "SERIES") "tv" else "movie"
        val title = MetadataMatcher.clean(entry.title, entry.year)
        var id = entry.tmdbId
        if (id <= 0) {
            if (title.text.isBlank()) return null
            val search = tmdbUrl("search", type).addQueryParameter("api_key", apiKey)
                .addQueryParameter("language", language).addQueryParameter("query", title.text)
                .addQueryParameter("include_adult", "false")
            if (title.year.isNotBlank()) search.addQueryParameter(if (type == "tv") "first_air_date_year" else "primary_release_year", title.year)
            var candidates = searchCandidates(search.build(), title, type)
            // Date filtering can miss bad provider dates; only accept a strong title match on the retry.
            if (candidates == null && title.year.isNotBlank()) {
                search.removeAllQueryParameters(if (type == "tv") "first_air_date_year" else "primary_release_year")
                candidates = searchCandidates(search.build(), title, type)
            }
            id = candidates ?: return null
        }
        val url = tmdbUrl(type, id.toString()).addQueryParameter("api_key", apiKey)
            .addQueryParameter("language", language).addQueryParameter("append_to_response", "external_ids").build()
        val detail = transport.objectResponse(url)
        if (SafeJson.integer(detail, "id") <= 0) return null
        val genres = detail.get("genres")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { value ->
            if (value.isJsonObject) SafeJson.text(value.asJsonObject, "name").takeIf(String::isNotBlank) else null
        }.orEmpty().joinToString(" · ")
        val external = SafeJson.obj(detail, "external_ids")
        return entry.copy(
            poster = tmdbImage(SafeJson.text(detail, "poster_path"), "w500").ifBlank { entry.poster },
            backdrop = tmdbImage(SafeJson.text(detail, "backdrop_path"), "w1280").ifBlank { entry.backdrop },
            overview = SafeJson.text(detail, "overview"), rating = SafeJson.number(detail, "vote_average").coerceIn(0.0, 10.0),
            ratingSource = "TMDB",
            year = MetadataMatcher.year(SafeJson.text(detail, "release_date", "first_air_date")), genre = genres,
            tmdbId = id, imdbId = SafeJson.text(detail, "imdb_id").ifBlank { SafeJson.text(external, "imdb_id") }
        )
    }

    private suspend fun searchCandidates(url: HttpUrl, title: MetadataMatcher.Title, type: String): Int? {
        val root = transport.objectResponse(url)
        val results = root.get("results")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        var best = 0.0
        var bestId = 0
        for (value in results) {
            if (!value.isJsonObject) continue
            val row = value.asJsonObject
            val year = MetadataMatcher.year(SafeJson.text(row, if (type == "tv") "first_air_date" else "release_date"))
            val names = if (type == "tv") listOf("name", "original_name") else listOf("title", "original_title")
            val score = names.maxOf { MetadataMatcher.score(title, SafeJson.text(row, it), year) }
            val id = SafeJson.integer(row, "id")
            if (id > 0 && score > best) { best = score; bestId = id }
        }
        return bestId.takeIf { it > 0 && best >= 0.62 }
    }

    private suspend fun xtreamDetails(account: Subscription, entry: MediaEntry): MediaEntry? {
        val root = if (entry.kind == "SERIES") transport.objectResponse(apiUrl(account, "get_series_info", "series_id" to entry.id))
            else transport.objectResponse(apiUrl(account, "get_vod_info", "vod_id" to entry.id))
        val info = SafeJson.obj(root, "info")
        val movie = SafeJson.obj(root, "movie_data")
        if (info == null && movie == null) return null
        val merged = JsonObject()
        movie?.entrySet()?.forEach { (key, value) -> merged.add(key, value) }
        info?.entrySet()?.forEach { (key, value) -> if (!value.isJsonNull && SafeJson.text(value) != "") merged.add(key, value) else if (value.isJsonArray || value.isJsonObject) merged.add(key, value) }
        return entry.copy(
            poster = image(merged, "movie_image", "cover_big", "cover", "stream_icon").ifBlank { entry.poster },
            backdrop = image(merged, "backdrop_path", "backdrop").ifBlank { entry.backdrop },
            overview = SafeJson.text(merged, "plot", "description", "overview"), rating = providerRating(merged),
            ratingSource = "IPTV",
            year = MetadataMatcher.year(SafeJson.text(merged, "releasedate", "release_date", "releaseDate", "year")),
            genre = SafeJson.text(merged, "genre"), tmdbId = tmdbId(merged).takeIf { it > 0 } ?: entry.tmdbId,
            imdbId = SafeJson.text(merged, "imdb_id", "imdb"),
            extension = safeExtension(SafeJson.text(merged, "container_extension", "extension"), entry.extension)
        )
    }

    private suspend fun persistEnrichment(base: MediaEntry, detail: MediaEntry, language: String, cache: Boolean): MediaEntry = db.withTransaction {
        // Never resurrect a removed item or overwrite a favorite changed while metadata was downloading.
        val current = dao.media(base.subscriptionId, base.kind, base.id) ?: return@withTransaction fillMissing(base, detail)
        // Metadata enrichment is not a catalogue update. In particular, do not change
        // updatedAt and do not REPLACE the row: REPLACE deletes/inserts it, changing
        // rowid and making the focused card jump to position one in provider order.
        val enriched = overlay(current, detail).copy(updatedAt = current.updatedAt)
        if (enriched != current) dao.updateMedia(enriched)
        if (cache) dao.saveMetadata(MetadataCache(
            subscriptionId = current.subscriptionId, kind = current.kind, id = current.id, language = language,
            payload = transport.gson.toJson(enriched.copy(url = "", favorite = false)),
            expiresAt = System.currentTimeMillis() + METADATA_TTL
        ))
        enriched
    }

    private fun overlay(base: MediaEntry, detail: MediaEntry): MediaEntry = base.copy(
        poster = detail.poster.ifBlank { base.poster }, backdrop = detail.backdrop.ifBlank { base.backdrop },
        overview = detail.overview.ifBlank { base.overview }, rating = detail.rating.takeIf { it > 0.0 } ?: base.rating,
        ratingSource = if (detail.rating > 0.0) detail.ratingSource else base.ratingSource,
        year = detail.year.ifBlank { base.year }, genre = detail.genre.ifBlank { base.genre },
        tmdbId = detail.tmdbId.takeIf { it > 0 } ?: base.tmdbId, imdbId = detail.imdbId.ifBlank { base.imdbId },
        extension = safeExtension(detail.extension, base.extension)
    )

    /** Fill holes without letting provider text replace successful localized TMDB fields. */
    private fun fillMissing(base: MediaEntry, fallback: MediaEntry): MediaEntry = base.copy(
        poster = base.poster.ifBlank { fallback.poster }, backdrop = base.backdrop.ifBlank { fallback.backdrop },
        overview = base.overview.ifBlank { fallback.overview }, rating = base.rating.takeIf { it > 0.0 } ?: fallback.rating,
        ratingSource = if (base.rating > 0.0) base.ratingSource else fallback.ratingSource,
        year = base.year.ifBlank { fallback.year }, genre = base.genre.ifBlank { fallback.genre },
        tmdbId = base.tmdbId.takeIf { it > 0 } ?: fallback.tmdbId, imdbId = base.imdbId.ifBlank { fallback.imdbId }
    )

    private fun normalize(input: Subscription): Subscription {
        val type = input.type.trim().uppercase(Locale.ROOT)
        val id = input.id.trim().ifBlank { UUID.randomUUID().toString() }
        val name = input.name.trim()
        if (name.isBlank()) throw CatalogException("Enter a subscription name.")
        if (name.length > 160) throw CatalogException("The subscription name is too long.")
        return when (type) {
            "XTREAM" -> {
                val username = input.username.trim()
                val password = input.password // Public subscription APIs expose runtime/plaintext values.
                if (username.isEmpty() || password.isEmpty()) throw CatalogException("Enter the username and password.")
                if (username in listOf(".", "..") || password in listOf(".", "..")) {
                    throw CatalogException("This provider uses credentials that cannot be represented safely as stream path segments.")
                }
                input.copy(id = id, name = name, type = type, server = serverUrl(input.server).toString().trimEnd('/'),
                    username = username, password = password, m3uUrl = "")
            }
            "M3U" -> {
                val url = httpUrl(input.m3uUrl.trim(), "Enter a complete HTTP or HTTPS playlist URL.")
                input.copy(id = id, name = name, type = type, server = "", username = "", password = "", m3uUrl = url.toString())
            }
            else -> throw CatalogException("Choose an Xtream or M3U subscription.")
        }
    }

    private fun sameSource(first: Subscription, second: Subscription): Boolean = first.type == second.type &&
        if (first.type == "M3U") first.m3uUrl == second.m3uUrl else first.server == second.server && first.username == second.username

    private fun decode(value: Subscription): Subscription = value.copy(password = secrets.decrypt(value.password), m3uUrl = secrets.decrypt(value.m3uUrl))
    private fun seal(value: String): String = if (value.isEmpty()) "" else secrets.encrypt(value)
    private fun lock(id: String): Mutex = locks.getOrPut(id) { Mutex() }
    private fun canonicalKind(kind: String): String = kind.uppercase(Locale.ROOT).also {
        if (it !in kinds) throw CatalogException("The catalog section is not supported.")
    }

    private fun serverUrl(value: String): HttpUrl {
        val url = httpUrl(value.trim(), "Enter a complete HTTP or HTTPS server address.")
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
            throw CatalogException("The server address must not contain credentials, query parameters, or a fragment.")
        }
        val builder = url.newBuilder()
        if (url.pathSegments.lastOrNull() in listOf("player_api.php", "get.php")) builder.removePathSegment(url.pathSegments.lastIndex)
        return builder.build()
    }

    private fun httpUrl(value: String, message: String): HttpUrl {
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) throw CatalogException(message)
        return value.toHttpUrlOrNull()?.takeIf { it.host.isNotBlank() } ?: throw CatalogException(message)
    }
    private fun playlistUrl(account: Subscription): HttpUrl = httpUrl(account.m3uUrl, "The stored playlist address is invalid.")
    private fun apiUrl(account: Subscription, action: String? = null, vararg parameters: Pair<String, String>): HttpUrl {
        val builder = serverUrl(account.server).newBuilder().addPathSegment("player_api.php")
            .addQueryParameter("username", account.username).addQueryParameter("password", account.password)
        if (action != null) builder.addQueryParameter("action", action)
        for ((name, value) in parameters) builder.addQueryParameter(name, value)
        return builder.build()
    }
    private fun streamUrl(account: Subscription, path: String, id: String, extension: String): HttpUrl {
        if (id.isBlank()) throw CatalogException("The stream identifier is missing.")
        // addPathSegment correctly escapes slashes, spaces, ?, #, &, and Unicode in credentials and IDs.
        return serverUrl(account.server).newBuilder().addPathSegment(path).addPathSegment(account.username)
            .addPathSegment(account.password).addPathSegment("$id.$extension").build()
    }
    private fun openStreamUrl(encrypted: String): String {
        if (encrypted.isBlank()) return ""
        return httpUrl(secrets.decrypt(encrypted), "The stream URL is not supported.").toString()
    }
    private fun validHttp(value: String): String? = value.trim().toHttpUrlOrNull()?.toString()
    private fun safeExtension(value: String, fallback: String): String = value.trim().removePrefix(".").lowercase(Locale.ROOT)
        .takeIf { it.matches(Regex("[a-z0-9]{1,12}")) } ?: fallback
    private fun extensionFromUrl(value: String, fallback: String): String = safeExtension(
        value.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.substringAfterLast('.', "").orEmpty(), fallback)
    private fun image(row: JsonObject, vararg keys: String): String = keys.firstNotNullOfOrNull { name ->
        SafeJson.strings(row.get(name)).firstNotNullOfOrNull(::validHttp)
    }.orEmpty()
    private fun providerRating(row: JsonObject): Double {
        val rating = SafeJson.number(row, "rating", "vote_average")
        return (if (rating > 0.0) rating else SafeJson.number(row, "rating_5based") * 2).coerceIn(0.0, 10.0)
    }
    private fun tmdbId(row: JsonObject): Int {
        val direct = SafeJson.integer(row, "tmdb_id", "tmdb", "tmdbId")
        if (direct > 0) return direct
        val link = SafeJson.text(row, "tmdb", "tmdb_url")
        return Regex("(?:movie|tv)/(\\d+)").find(link)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
    private fun tmdbUrl(vararg segments: String): HttpUrl.Builder = "https://api.themoviedb.org/3/".toHttpUrl().newBuilder().apply {
        segments.forEach(::addPathSegment)
    }
    private fun tmdbImage(path: String, size: String): String = when {
        path.isBlank() -> ""
        path.startsWith('/') -> "https://image.tmdb.org/t/p/$size$path"
        else -> validHttp(path).orEmpty()
    }

    private suspend fun <T> optional(block: suspend () -> T?): T? = try { block() } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) { currentCoroutineContext().ensureActive(); null }

    private suspend fun <T> operation(message: String, block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: CatalogException) { currentCoroutineContext().ensureActive(); throw error }
        catch (_: Exception) { currentCoroutineContext().ensureActive(); throw CatalogException(message) }
    }

    private companion object {
        const val INSERT_BATCH = 500
        const val METADATA_TTL = 7L * 24 * 60 * 60 * 1000
    }
}
