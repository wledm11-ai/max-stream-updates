package com.maxstream.tv.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import androidx.work.*
import com.maxstream.tv.core.*
import com.maxstream.tv.data.CatalogRepository
import com.maxstream.tv.workers.RefreshWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private data class Browse(val kind: String = "HOME", val category: String? = null, val query: String = "")
private data class ItemQuery(val id: String, val browse: Browse, val favorites: Set<String>)
data class BrowsePosition(val section: String, val category: String?, val index: Int, val itemId: String)
data class HomeFocus(val source: String, val itemId: String)
data class PlaybackRequest(val url: String, val entry: MediaEntry, val episode: Episode? = null, val external: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    val prefs: Prefs, private val repository: CatalogRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    val settings = prefs.settings
    val subscriptions = repository.subscriptions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeId = prefs.activeId
    private val browse = MutableStateFlow(Browse())
    private val mutableBrowsePosition = MutableStateFlow<BrowsePosition?>(null)
    val browsePosition: StateFlow<BrowsePosition?> = mutableBrowsePosition.asStateFlow()
    private val mutableRestorePending = MutableStateFlow(false)
    val restorePending: StateFlow<Boolean> = mutableRestorePending.asStateFlow()
    private val mutableHomeFocus = MutableStateFlow<HomeFocus?>(null)
    val homeFocus: StateFlow<HomeFocus?> = mutableHomeFocus.asStateFlow()
    val section = browse.map { it.kind }.stateIn(viewModelScope, SharingStarted.Eagerly, "HOME")
    val category = browse.map { it.category }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val query = browse.map { it.query }.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val categories = combine(activeId, browse) { id, b -> id to b.kind }
        .distinctUntilChanged().flatMapLatest { (id, kind) ->
            val categoryKind = if (kind == "VOD" || kind == "SERIES") kind else "LIVE"
            repository.categories(id, categoryKind).map { rows ->
            when {
                kind == "LIVE" -> listOf(
                    Category(id, kind, "__RECENT__", "Recently watched / شوهدت مؤخراً"),
                    Category(id, kind, "__FAVORITES__", "Favorites / المفضلة")
                ) + rows
                kind == "VOD" || kind == "SERIES" -> listOf(
                    Category(id, kind, "__RECENT__", "Recently added / المضافة حديثاً"),
                    Category(id, kind, "__CONTINUE__", "Continue watching / متابعة المشاهدة")
                ) + rows
                else -> rows
            }
        } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categoryCounts: StateFlow<Map<String, Int>> = combine(activeId, browse, prefs.watch) { id, b, watch ->
        Triple(id, b.kind, watch)
    }.flatMapLatest { (id, kind, watch) ->
        if (kind == "LIVE" || kind == "VOD" || kind == "SERIES") repository.categoryCounts(id, kind).map { counts ->
            val total = counts.filterKeys { !it.startsWith("__") }.values.sum()
            counts + mapOf(
                "__ALL__" to total,
                "__RECENT__" to if (kind == "LIVE") watch.count { it.subscriptionId == id && it.kind == "LIVE" }.coerceAtMost(30)
                    else total.coerceAtMost(50),
                "__CONTINUE__" to watch.count { it.subscriptionId == id && it.kind == kind }
            )
        } else flowOf(emptyMap())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val items = combine(activeId, browse, prefs.activeProfileId, prefs.favoriteKeys) { id, b, _, favorites -> ItemQuery(id, b, favorites) }
        .distinctUntilChanged().flatMapLatest { (id, b, favorites) ->
            repository.paging(id, if (b.kind in listOf("HOME", "SEARCH", "FAVORITES")) "ALL" else b.kind,
                b.category, b.query, false).map { page ->
                page.map { entry -> entry.copy(favorite = "${entry.subscriptionId}:${entry.kind}:${entry.id}" in favorites) }
                    .let { mapped -> if (b.kind == "FAVORITES") mapped.filter { entry -> entry.favorite } else mapped }
            }
        }.cachedIn(viewModelScope)
    val featured = combine(activeId, settings.map { it.tmdbKey.trim() }.distinctUntilChanged()) { id, key -> id to key }
        .flatMapLatest { (id, key) -> flow {
            val tmdb = if (key.isNotBlank()) try { repository.tmdbFeatured(id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() } else emptyList()
            emit(tmdb.ifEmpty { repository.featured(id) })
        } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val featuredSeries = tmdbShowcaseFlow { repository.tmdbSeriesFeatured(it) }
    val trendingNow = tmdbShowcaseFlow { repository.tmdbTrendingNow(it) }
    private val focusEvents = MutableStateFlow<MediaEntry?>(null)
    private val mutableFocused = MutableStateFlow<MediaEntry?>(null)
    val focused: StateFlow<MediaEntry?> = mutableFocused
    private val mutableBusy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = mutableBusy
    private val mutableNotice = MutableStateFlow("")
    val notice: StateFlow<String> = mutableNotice
    private val mutableDetail = MutableStateFlow<MediaEntry?>(null)
    val detail: StateFlow<MediaEntry?> = mutableDetail
    private val mutableEpisodes = MutableStateFlow<List<Episode>>(emptyList())
    val episodes: StateFlow<List<Episode>> = mutableEpisodes
    private val mutableCast = MutableStateFlow<List<CastMember>>(emptyList())
    val cast: StateFlow<List<CastMember>> = mutableCast
    private val mutableActorMedia = MutableStateFlow<List<MediaEntry>>(emptyList())
    val actorMedia: StateFlow<List<MediaEntry>> = mutableActorMedia
    private val mutableTrailerUrl = MutableStateFlow<String?>(null)
    val trailerUrl: StateFlow<String?> = mutableTrailerUrl.asStateFlow()
    private val mutableSelectedActor = MutableStateFlow<CastMember?>(null)
    val selectedActor: StateFlow<CastMember?> = mutableSelectedActor
    val playback = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = 1)
    val livePreview = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = 1)
    init {
        viewModelScope.launch {
            focusEvents.debounce(280)
                .distinctUntilChangedBy { entry ->
                    entry?.let { "${it.subscriptionId}:${it.kind}:${it.id}" }
                }
                .collectLatest { entry ->
                mutableFocused.value = entry
                // Details are loaded only after a click. Enriching every focused
                // card while scrolling invalidates Room/Paging and makes cards
                // jump or the TV UI stall. Home still gets its cinematic preview.
                if (browse.value.kind == "HOME" && entry != null && entry.kind != "LIVE") {
                    try { mutableFocused.value = repository.enrich(entry) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Keep Xtream artwork and metadata on lookup failure. */ }
                }
            }
        }
        viewModelScope.launch {
            settings.map { it.autoRefreshHours }.distinctUntilChanged().collect { hours ->
                val wm = WorkManager.getInstance(context)
                if (hours <= 0) wm.cancelUniqueWork("catalog-refresh")
                else wm.enqueueUniquePeriodicWork("catalog-refresh", ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<RefreshWorker>(hours.toLong(), TimeUnit.HOURS)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
            }
        }
        viewModelScope.launch {
            subscriptions.collect { list ->
                if (list.isNotEmpty() && list.none { it.id == activeId.value }) prefs.setActive(list.first().id)
            }
        }
    }
    /** Section browsing must remain local and cheap; enrichment is Home-only. */
    fun focus(entry: MediaEntry) {
        if (browse.value.kind == "HOME") focusEvents.value = entry
    }
    fun rememberHomeFocus(source: String, itemId: String) {
        if (browse.value.kind == "HOME" && itemId.isNotBlank()) mutableHomeFocus.value = HomeFocus(source, itemId)
    }
    fun section(value: String) {
        browse.value = Browse(kind = value)
        mutableBrowsePosition.value = null
        mutableRestorePending.value = false
        focusEvents.value = null
    }
    fun category(value: String?) {
        browse.update { it.copy(category = value) }
        mutableBrowsePosition.value = null
        mutableRestorePending.value = false
        focusEvents.value = null
    }
    fun rememberBrowsePosition(section: String, category: String?, index: Int, itemId: String, restoreOnReturn: Boolean = false) {
        if (section == "VOD" || section == "SERIES") {
            mutableBrowsePosition.value = BrowsePosition(section, category, index, itemId)
            if (restoreOnReturn) mutableRestorePending.value = true
        }
    }
    fun completeBrowseRestore() { mutableRestorePending.value = false }
    fun search(value: String) { browse.update { it.copy(query = value) } }
    /** Search text is intentionally ephemeral and is never written to disk. */
    fun clearSearch() { browse.update { if (it.query.isEmpty()) it else it.copy(query = "") } }
    fun switchSubscription(id: String) { prefs.setActive(id); browse.value = Browse(); focusEvents.value = null }
    fun switchProfile(id: String) { prefs.switchProfile(id); focusEvents.value = null }
    fun clearNotice() { mutableNotice.value = "" }
    private fun task(block: suspend () -> Unit) = viewModelScope.launch {
        if (mutableBusy.value) return@launch
        mutableBusy.value = true; mutableNotice.value = ""
        try { block() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { mutableNotice.value = e.message?.take(160) ?: "تعذر إتمام العملية / Operation failed" }
        finally { mutableBusy.value = false }
    }
    fun save(subscription: Subscription, onSaved: () -> Unit) = task {
        val id = repository.saveSubscription(subscription)
        prefs.setActive(id)
        // A validated account survives a transient catalogue failure and can be refreshed later.
        onSaved()
        repository.refresh(id)
    }
    fun refresh() = task { if (activeId.value.isNotBlank()) repository.refresh(activeId.value) }
    fun remove(id: String) = task {
        repository.removeSubscription(id)
        if (activeId.value == id) prefs.setActive("")
    }
    fun favorite(entry: MediaEntry) = viewModelScope.launch {
        try {
            prefs.toggleFavorite(entry.subscriptionId, entry.kind, entry.id)
            mutableDetail.value = mutableDetail.value?.let { if (it.id == entry.id) it.copy(favorite = prefs.isFavorite(it.subscriptionId, it.kind, it.id)) else it }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { mutableNotice.value = e.message?.take(160) ?: "تعذر تحديث المفضلة / Unable to update favorite" }
    }
    fun removeFromContinue(entry: MediaEntry) {
        prefs.removeWatch(entry.subscriptionId, entry.kind, entry.id)
        mutableBrowsePosition.value = null
        mutableRestorePending.value = false
    }
    fun details(entry: MediaEntry) {
        mutableDetail.value = entry; mutableEpisodes.value = emptyList(); mutableCast.value = emptyList(); mutableActorMedia.value = emptyList(); mutableSelectedActor.value = null; mutableTrailerUrl.value = null
        task {
            val playable = if (entry.id.startsWith("tmdb:")) repository.playableMatch(entry) ?: entry else entry
            val enriched = repository.enrich(playable)
            mutableDetail.value = enriched.copy(favorite = prefs.isFavorite(enriched.subscriptionId, enriched.kind, enriched.id))
            mutableTrailerUrl.value = runCatching { repository.trailerUrl(enriched) }.getOrNull()
            if (enriched.kind == "SERIES" && !enriched.id.startsWith("tmdb:")) {
                mutableEpisodes.value = repository.episodes(enriched)
            }
            mutableCast.value = repository.cast(enriched)
        }
    }
    fun play(entry: MediaEntry, episode: Episode? = null) = task {
        playback.emit(PlaybackRequest(repository.playbackUrl(entry, episode), entry, episode))
    }
    fun playFromStart(entry: MediaEntry, episode: Episode? = null) {
        prefs.removeWatch(entry.subscriptionId, entry.kind, entry.id)
        play(entry, episode)
    }
    fun previewLive(entry: MediaEntry) = viewModelScope.launch {
        runCatching {
            val url = repository.playbackUrl(entry)
            prefs.saveWatch(WatchRecord(entry.subscriptionId, "LIVE", entry.id, 15_000L, 0L))
            livePreview.emit(PlaybackRequest(url, entry))
        }
    }
    fun previewLiveById(id: String) = viewModelScope.launch {
        runCatching { repository.entry(activeId.value, "LIVE", id)?.let { previewLive(it) } }
    }
    fun playExternal(entry: MediaEntry, episode: Episode? = null) = task {
        playback.emit(PlaybackRequest(repository.playbackUrl(entry, episode), entry, episode, external = true))
    }
    fun actorMedia(member: CastMember) = task {
        mutableSelectedActor.value = member
        val subscriptionId = mutableDetail.value?.subscriptionId ?: return@task
        mutableActorMedia.value = repository.mediaForActor(subscriptionId, member.id)
    }

    private fun tmdbShowcaseFlow(loader: suspend (String) -> List<MediaEntry>): StateFlow<List<MediaEntry>> =
        combine(activeId, settings.map { it.tmdbKey.trim() }.distinctUntilChanged()) { id, key -> id to key }
            .flatMapLatest { (id, key) -> flow {
                if (key.isBlank()) emit(emptyList())
                else try { emit(loader(id)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { emit(emptyList()) }
            } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
