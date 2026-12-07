package com.maxstream.tv.subtitle

import android.content.Context
import com.maxstream.tv.core.Prefs
import com.maxstream.tv.core.SecretStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

/** An API result identifies a file, not a subtitle listing: one listing can have several files. */
data class SubtitleResult(
    val fileId: Int,
    val fileName: String,
    val release: String,
    val language: String,
    val hearingImpaired: Boolean,
    val downloads: Int
)
data class LoadedSubtitle(val name: String, val cues: List<SubtitleCue>, val quotaNotice: String)
data class SubtitleAccount(val username: String = "", val userAgent: String = "MAX-STREAM v1.0", val hasToken: Boolean = false)

class SubtitleException(message: String) : IOException(message)

@Singleton
class SubtitleRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    client: OkHttpClient,
    private val prefs: Prefs,
    private val secrets: SecretStore
) {
    private val http = client.newBuilder().connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS)
        // OpenSubtitles may normalize the HTTPS API host/path with a 301/302.
        // OkHttp follows it, while download links are still validated as HTTPS below.
        .followRedirects(true).followSslRedirects(true).build()
    private val accountPrefs = context.getSharedPreferences("opensubtitles_account", Context.MODE_PRIVATE)
    private val base = "https://api.opensubtitles.com/api/v1/"
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun account(): SubtitleAccount = SubtitleAccount(
        accountPrefs.getString("username", "").orEmpty(),
        accountPrefs.getString("user_agent", "MAX-STREAM v1.0").orEmpty(),
        token().isNotBlank()
    )

    fun saveUserAgent(value: String) {
        val safe = value.trim().take(160)
        require(safe.isNotBlank() && safe.all { it.code in 32..126 }) { "Use a printable application User-Agent" }
        accountPrefs.edit().putString("user_agent", safe).apply()
    }

    /** Paste an existing bearer token; raw credentials are never logged or written unencrypted. */
    fun saveToken(value: String) {
        val safe = value.trim().removePrefix("Bearer ")
        require(safe.length <= 8192 && safe.all { it.code in 33..126 }) { "Invalid token" }
        accountPrefs.edit().putString("token", secrets.encrypt(safe)).apply()
    }

    fun logout() { accountPrefs.edit().remove("token").remove("username").apply() }

    suspend fun login(username: String, password: String) {
        if (username.isBlank() || password.isEmpty()) throw SubtitleException("Enter username and password")
        val body = JSONObject().put("username", username.trim()).put("password", password)
        val data = api("login", body, authenticated = false)
        val bearer = data.optString("token")
        if (bearer.isBlank()) throw SubtitleException("OpenSubtitles did not return an account token")
        withContext(Dispatchers.IO) {
            saveToken(bearer)
            accountPrefs.edit().putString("username", username.trim()).apply()
        }
    }

    suspend fun search(
        title: String,
        tmdbId: Int = 0,
        imdbId: String = "",
        season: Int = 0,
        episode: Int = 0,
        language: String = prefs.settings.value.subtitleLanguage
    ): List<SubtitleResult> {
        val query = base.plus("subtitles").toHttpUrl().newBuilder()
            .addQueryParameter("languages", language.trim().ifBlank { "ar" })
            .addQueryParameter("order_by", "download_count")
            .addQueryParameter("order_direction", "desc")
        if (title.isNotBlank()) query.addQueryParameter("query", title.take(300))
        val series = season > 0 || episode > 0
        val imdb = imdbId.removePrefix("tt").filter(Char::isDigit)
        if (tmdbId > 0) query.addQueryParameter(if (series) "parent_tmdb_id" else "tmdb_id", tmdbId.toString())
        if (imdb.isNotEmpty()) query.addQueryParameter(if (series) "parent_imdb_id" else "imdb_id", imdb)
        if (series) {
            query.addQueryParameter("type", "episode")
            if (season > 0) query.addQueryParameter("season_number", season.toString())
            if (episode > 0) query.addQueryParameter("episode_number", episode.toString())
        }
        if (title.isBlank() && tmdbId <= 0 && imdb.isEmpty()) throw SubtitleException("Enter a title or movie identifier")
        val data = requestJson(headers(Request.Builder().url(query.build())).get().build())
        return withContext(Dispatchers.Default) {
            val found = ArrayList<SubtitleResult>()
            val results = data.optJSONArray("data") ?: return@withContext found
            for (i in 0 until minOf(results.length(), 60)) {
                val attributes = results.optJSONObject(i)?.optJSONObject("attributes") ?: continue
                val files = attributes.optJSONArray("files") ?: continue
                for (j in 0 until minOf(files.length(), 10)) {
                    val file = files.optJSONObject(j) ?: continue
                    val id = file.optInt("file_id")
                    if (id <= 0) continue
                    found.add(SubtitleResult(id, file.optString("file_name", "Subtitle.srt"),
                        attributes.optString("release", attributes.optJSONObject("feature_details")?.optString("title").orEmpty()),
                        attributes.optString("language"), attributes.optBoolean("hearing_impaired"),
                        attributes.optInt("download_count")))
                    if (found.size == 100) return@withContext found
                }
            }
            found
        }
    }

    suspend fun download(result: SubtitleResult): LoadedSubtitle {
        // /download consumes provider quota; search does not itself consume a file download.
        val data = api("download", JSONObject().put("file_id", result.fileId).put("sub_format", "srt"))
        val link = try { data.optString("link").toHttpUrl() } catch (_: IllegalArgumentException) {
            throw SubtitleException("OpenSubtitles returned an invalid download link")
        }
        if (!link.isHttps || link.username.isNotEmpty() || link.password.isNotEmpty()) {
            throw SubtitleException("Refusing an insecure subtitle download")
        }
        val bytes = execute(Request.Builder().url(link).header("User-Agent", account().userAgent).get().build(), 5 * 1024 * 1024)
        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "online_subtitles").apply { mkdirs() }
            val file = File.createTempFile("subtitle_", ".txt", dir)
            try {
                file.writeBytes(bytes)
                if (bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
                    throw SubtitleException("Compressed subtitle archives are not supported; choose an SRT/VTT file")
                }
                val cues = SrtParser.parse(decode(bytes))
                if (cues.isEmpty()) throw SubtitleException("This file contains no readable SRT/WebVTT subtitle cues")
                val remaining = data.optInt("remaining", -1)
                val reset = data.optString("reset_time_utc", data.optString("reset_time"))
                LoadedSubtitle(data.optString("file_name", result.fileName), cues,
                    if (remaining >= 0) "Downloads remaining: $remaining${if (reset.isNotBlank()) " · reset $reset" else ""}" else "Download quota is managed by OpenSubtitles")
            } finally { file.delete() }
        }
    }

    private fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte()) return String(bytes, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()) return String(bytes, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            String(bytes, java.nio.charset.Charset.forName("windows-1256"))
        }
    }

    private fun token(): String = runCatching { secrets.decrypt(accountPrefs.getString("token", "").orEmpty()) }.getOrDefault("")

    private fun headers(builder: Request.Builder, authenticated: Boolean = true): Request.Builder {
        val key = prefs.settings.value.subtitleKey.trim()
        if (key.isBlank()) throw SubtitleException("Add your OpenSubtitles API key in Subtitle settings")
        if (key.any { it.code !in 33..126 }) throw SubtitleException("Invalid OpenSubtitles API key")
        builder.header("Api-Key", key).header("User-Agent", account().userAgent)
            .header("Accept", "application/json")
        if (authenticated) token().takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        return builder
    }

    private suspend fun api(path: String, body: JSONObject, authenticated: Boolean = true): JSONObject =
        requestJson(headers(Request.Builder().url(base + path), authenticated)
            .post(body.toString().toRequestBody(jsonType)).build())

    private suspend fun requestJson(request: Request): JSONObject {
        val bytes = execute(request, 1024 * 1024)
        return withContext(Dispatchers.Default) {
            try { JSONObject(String(bytes, Charsets.UTF_8)) }
            catch (_: Exception) { throw SubtitleException("Invalid response from OpenSubtitles") }
        }
    }

    private fun readBounded(response: Response, maximum: Int): ByteArray {
        val body = response.body ?: throw SubtitleException("Empty subtitle response")
        if (body.contentLength() > maximum) throw SubtitleException("Subtitle response exceeds the safe size limit")
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > maximum) throw SubtitleException("Subtitle response exceeds the safe size limit")
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    /** Cancellation cancels DNS/network/body reads rather than leaving Activity work running. */
    private suspend fun execute(request: Request, maximum: Int): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(SubtitleException("Cannot reach OpenSubtitles. Check your connection and retry.")))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val bytes = response.use {
                        if (!it.isSuccessful) {
                            // Provider bodies may echo credentials or signed URLs; never surface them.
                            val message = when (it.code) {
                                401 -> "OpenSubtitles authentication failed. Check API key or sign in again."
                                403 -> "OpenSubtitles denied this request. Check your API key, registered User-Agent or account."
                                406, 429 -> "OpenSubtitles quota/rate limit reached. Wait for the provider reset or use your account."
                                in 300..399 -> "OpenSubtitles returned a redirect; use the provider's direct HTTPS endpoint."
                                else -> "OpenSubtitles request failed (HTTP ${it.code})"
                            }
                            throw SubtitleException(message)
                        }
                        readBounded(it, maximum)
                    }
                    if (continuation.isActive) continuation.resumeWith(Result.success(bytes))
                } catch (e: Exception) {
                    val safe = if (e is SubtitleException) e else SubtitleException("Cannot read subtitle response. Check your connection and retry.")
                    if (continuation.isActive) continuation.resumeWith(Result.failure(safe))
                }
            }
        })
    }
}
