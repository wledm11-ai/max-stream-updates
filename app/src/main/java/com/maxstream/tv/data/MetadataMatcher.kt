package com.maxstream.tv.data

import java.text.Normalizer
import java.util.Locale

/** Small pure functions: cleaning should not turn an unrelated first search result into a match. */
internal object MetadataMatcher {
    data class Title(val text: String, val year: String)
    private val yearPattern = Regex("(?<!\\d)((?:19|20)\\d{2})(?!\\d)")
    private val quality = Regex("(?i)\\b(?:2160p|1080p|720p|480p|4k|uhd|fhd|hd|sd|bluray|blu-ray|brrip|webrip|web-dl|hdtv|dvdrip|x264|x265|h264|h265|hevc|aac|ac3|dubbed|subbed|multi)\\b")

    fun clean(title: String, suppliedYear: String = ""): Title {
        val year = yearPattern.find(suppliedYear)?.value ?: yearPattern.find(title)
            ?.takeUnless { it.range.first == 0 }?.value.orEmpty()
        var cleaned = title.replace(Regex("(?i)\\.(mp4|mkv|avi|ts|m3u8)$"), "")
        cleaned = cleaned.replace(Regex("\\[[^]]*]"), " ")
            .replace(Regex("(?i)\\bS\\d{1,2}(?:E\\d{1,3})?\\b"), " ")
            .replace(quality, " ")
        if (year.isNotEmpty()) {
            cleaned = cleaned.replace(Regex("[\\[(]\\s*${Regex.escape(year)}\\s*[\\])]"), " ")
            // A trailing date is usually release metadata; retain years in the middle of a real title.
            cleaned = cleaned.replace(Regex("(?:\\s|[._-])${Regex.escape(year)}\\s*$"), " ")
        }
        cleaned = cleaned.replace(Regex("[._]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '-', '|', ':')
        return Title(cleaned.ifBlank { title.trim() }, year)
    }

    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun score(query: Title, candidateTitle: String, candidateYear: String): Double {
        val wanted = normalize(query.text)
        val actual = normalize(candidateTitle)
        if (wanted.isBlank() || actual.isBlank()) return 0.0
        val words = wanted.split(' ').filter(String::isNotBlank).toSet()
        val other = actual.split(' ').filter(String::isNotBlank).toSet()
        var score = if (wanted == actual) 0.9 else {
            val overlap = words.intersect(other).size.toDouble()
            overlap / words.union(other).size.coerceAtLeast(1) * 0.85
        }
        if (query.year.isNotBlank() && candidateYear.isNotBlank()) {
            score += if (query.year == candidateYear) 0.1 else -0.3
        }
        return score
    }

    fun year(value: String): String = yearPattern.find(value)?.value.orEmpty()
}
