package com.maxstream.tv.data

import java.io.BufferedReader
import java.io.IOException
import java.io.Reader
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** Pure JVM parser. Never materializes the playlist text; callers choose how many rows to keep. */
internal object M3uParser {
    data class Item(
        val id: String,
        val title: String,
        val group: String,
        val logo: String,
        val url: String,
        val kind: String
    )
    data class Summary(val count: Int, val stoppedEarly: Boolean)
    private data class Info(val title: String, val attributes: Map<String, String>, val duration: Double)
    private val attributes = Regex("([A-Za-z0-9_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))")
    private val movieExtension = Regex("\\.(mp4|mkv|avi|mov|webm|m4v|flv|wmv)(?:$|[?#])", RegexOption.IGNORE_CASE)
    private val movieGroup = Regex("(?:\\b(vod|movies?|films?|series|episodes?)\\b|أفلام|افلام|مسلسلات)", RegexOption.IGNORE_CASE)
    private const val MAX_LINE = 65_536

    /** Return false from [onItem] to validate just the first playable row, then close the response. */
    fun parse(
        reader: Reader,
        baseUrl: String,
        checkCancelled: () -> Unit = {},
        onItem: (Item) -> Boolean
    ): Summary {
        val input = if (reader is BufferedReader) reader else reader.buffered(16 * 1024)
        var header = false
        var info: Info? = null
        var extGroup = ""
        var count = 0
        var lines = 0
        while (true) {
            if (lines++ % 64 == 0) checkCancelled()
            val raw = readBoundedLine(input) ?: break
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            if (!header) {
                if (!line.startsWith("#EXTM3U", ignoreCase = true)) {
                    throw IOException("The response is not an extended M3U playlist.")
                }
                header = true
                continue
            }
            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    info = parseInfo(line.substringAfter(':'))
                    extGroup = ""
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> extGroup = line.substringAfter(':').trim()
                line.startsWith('#') -> Unit // VLC/DRM/header directives are not part of the model contract.
                else -> {
                    val url = resolveHttp(baseUrl, line)
                    if (url != null) {
                        val row = info
                        val group = row?.attributes?.get("group-title").orEmpty().ifBlank { extGroup }.ifBlank { "Other" }
                        val title = row?.title.orEmpty().ifBlank { row?.attributes?.get("tvg-name").orEmpty() }
                            .ifBlank { fallbackTitle(url, count + 1) }
                        val declaredKind = row?.attributes?.get("type").orEmpty().lowercase(Locale.ROOT)
                        // An M3U contains playable items, not Xtream series IDs. Series-looking rows are VOD.
                        val kind = if (declaredKind in listOf("vod", "movie", "series") ||
                            (row?.duration ?: -1.0) > 0.0 || movieExtension.containsMatchIn(url) ||
                            movieGroup.containsMatchIn(group) || Regex("/(movie|vod|series)/", RegexOption.IGNORE_CASE).containsMatchIn(url)
                        ) "VOD" else "LIVE"
                        val tvgId = row?.attributes?.get("tvg-id").orEmpty().trim()
                        val identity = if (tvgId.isNotBlank()) "tvg:$tvgId|$kind|$group" else "url:$url|$kind|$group"
                        val item = Item(
                            id = stableId(identity), title = title, group = group,
                            logo = resolveHttp(baseUrl, row?.attributes?.get("tvg-logo").orEmpty()).orEmpty(),
                            url = url, kind = kind
                        )
                        count++
                        if (!onItem(item)) return Summary(count, true)
                    }
                    info = null
                    extGroup = ""
                }
            }
        }
        checkCancelled()
        if (!header) throw IOException("The playlist is empty.")
        return Summary(count, false)
    }

    private fun parseInfo(text: String): Info {
        var quote: Char? = null
        var comma = -1
        for (i in text.indices) {
            val char = text[i]
            if (quote == null && (char == '\"' || char == '\'')) quote = char
            else if (char == quote) quote = null
            else if (quote == null && char == ',') { comma = i; break }
        }
        val metadata = if (comma >= 0) text.substring(0, comma) else text
        val title = if (comma >= 0) text.substring(comma + 1).trim() else ""
        val values = attributes.findAll(metadata).associate {
            it.groupValues[1].lowercase(Locale.ROOT) to
                (it.groups[2]?.value ?: it.groups[3]?.value ?: it.groups[4]?.value.orEmpty()).trim()
        }
        val duration = metadata.trim().substringBefore(' ').toDoubleOrNull()?.takeIf { it.isFinite() } ?: -1.0
        return Info(title, values, duration)
    }

    private fun readBoundedLine(reader: BufferedReader): String? {
        val line = StringBuilder(256)
        while (true) {
            val char = reader.read()
            if (char == -1) return if (line.isEmpty()) null else line.toString()
            if (char == '\n'.code) return line.toString().removeSuffix("\r")
            if (line.length >= MAX_LINE) throw IOException("A playlist line exceeds the supported size.")
            line.append(char.toChar())
        }
    }

    private fun resolveHttp(baseUrl: String, value: String): String? {
        if (value.isBlank()) return null
        return try {
            val target = URI(baseUrl).resolve(URI(value.trim().replace(" ", "%20")))
            if (target.scheme?.lowercase(Locale.ROOT) !in listOf("http", "https") || target.host.isNullOrBlank()) null
            else target.toASCIIString()
        } catch (_: Exception) { null }
    }

    private fun fallbackTitle(url: String, number: Int): String = try {
        URI(url).path.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Channel $number" }
    } catch (_: Exception) { "Channel $number" }

    fun stableId(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                val number = byte.toInt() and 255
                append(hex[number ushr 4]); append(hex[number and 15])
            }
        }
    }
}
