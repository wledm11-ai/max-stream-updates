package com.maxstream.tv.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Downloads the APK attached to the latest GitHub release without opening a browser page. */
object AppUpdater {
    private const val latestReleaseApi =
        "https://api.github.com/repos/wledm11-ai/max-stream-updates/releases/latest"
    private const val stableAssetName = "MAX_STREAM_latest.apk"

    suspend fun downloadLatest(context: Context): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient()
            val releaseRequest = Request.Builder().url(latestReleaseApi)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MAX-STREAM-TV")
                .build()
            val releaseJson = client.newCall(releaseRequest).execute().use { response ->
                if (!response.isSuccessful) error("GitHub: HTTP ${response.code}")
                JSONObject(response.body?.string().orEmpty())
            }
            val assets = releaseJson.optJSONArray("assets") ?: error("No APK asset found")
            var downloadUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                if (asset.optString("name") == stableAssetName) {
                    downloadUrl = asset.optString("browser_download_url")
                    break
                }
            }
            if (downloadUrl.isBlank()) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        downloadUrl = asset.optString("browser_download_url")
                        break
                    }
                }
            }
            if (downloadUrl.isBlank()) error("No APK asset found")

            val apk = File(context.cacheDir, "maxstream-update.apk")
            client.newCall(Request.Builder().url(downloadUrl)
                .header("User-Agent", "MAX-STREAM-TV").build()).execute().use { response ->
                if (!response.isSuccessful) error("APK: HTTP ${response.code}")
                val body = response.body ?: error("Empty APK")
                body.byteStream().use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
            }
            if (!apk.exists() || apk.length() < 100_000L) error("Downloaded APK is invalid")
            apk
        }
    }

    fun install(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
