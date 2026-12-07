package com.maxstream.tv.subtitle

/** All timestamps are milliseconds. Positive offset delays subtitles (media time - offset). */
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

object SrtParser {
    const val MAX_CHARACTERS = 6 * 1024 * 1024
    const val MAX_CUES = 40_000
    private val timing = Regex("^\\s*((?:\\d{1,7}:)?\\d{1,2}:\\d{2}[.,]\\d{1,3})\\s*-->\\s*((?:\\d{1,7}:)?\\d{1,2}:\\d{2}[.,]\\d{1,3})(?:\\s+.*)?$")
    private val tags = Regex("<[^>]{0,512}>")

    fun parse(input: String): List<SubtitleCue> {
        require(input.length <= MAX_CHARACTERS) { "Subtitle file is too large" }
        val normalized = input.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        // A malicious file of only newlines must not allocate millions of list entries.
        val lines = normalized.lineSequence().take(MAX_CUES * 8).toList()
        val cues = ArrayList<SubtitleCue>()
        var i = 0
        while (i < lines.size && cues.size < MAX_CUES) {
            val line = lines[i].trim()
            if (line == "STYLE" || line == "REGION" || line == "NOTE" || line.startsWith("NOTE ")) {
                while (i < lines.size && lines[i].isNotBlank()) i++
                continue
            }
            val match = timing.matchEntire(line)
            if (match == null) { i++; continue }
            val start = timestamp(match.groupValues[1])
            val end = timestamp(match.groupValues[2])
            i++
            val text = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) {
                // Accept poorly formatted SRT with no empty line before the next timing record.
                if (timing.matches(lines[i].trim())) break
                if (i + 1 < lines.size && lines[i].trim().all(Char::isDigit) && timing.matches(lines[i + 1].trim())) break
                if (text.length < 8192) {
                    if (text.isNotEmpty()) text.append('\n')
                    text.append(lines[i].take(2048))
                }
                i++
            }
            val plain = tags.replace(text.toString(), "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
                .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "").trim()
            if (start != null && end != null && end > start && plain.isNotEmpty()) {
                cues.add(SubtitleCue(start, end, plain))
            }
        }
        return cues.sortedWith(compareBy<SubtitleCue> { it.startMs }.thenBy { it.endMs })
    }

    fun timestamp(value: String): Long? {
        val fields = value.replace(',', '.').split(':')
        if (fields.size !in 2..3) return null
        val seconds = fields.last().split('.')
        if (seconds.size != 2 || seconds[1].length !in 1..3) return null
        val h = if (fields.size == 3) fields[0].toLongOrNull() ?: return null else 0L
        val m = fields[fields.size - 2].toLongOrNull() ?: return null
        val s = seconds[0].toLongOrNull() ?: return null
        val ms = seconds[1].padEnd(3, '0').toLongOrNull() ?: return null
        if (h < 0 || h > 9_999_999 || m !in 0..59 || s !in 0..59) return null
        return h * 3_600_000L + m * 60_000L + s * 1000L + ms
    }
}

/** Binary search plus prefix-max end times supports overlaps and arbitrary backward seeks. */
class SubtitleTimeline(private val cues: List<SubtitleCue>) {
    private val maxEnd = LongArray(cues.size)
    init {
        var max = Long.MIN_VALUE
        cues.forEachIndexed { index, cue ->
            max = maxOf(max, cue.endMs)
            maxEnd[index] = max
        }
    }

    fun textAt(mediaPositionMs: Long, offsetMs: Long = 0L): String {
        val time = when {
            offsetMs > 0 && mediaPositionMs < Long.MIN_VALUE + offsetMs -> Long.MIN_VALUE
            offsetMs < 0 && mediaPositionMs > Long.MAX_VALUE + offsetMs -> Long.MAX_VALUE
            else -> mediaPositionMs - offsetMs
        }
        if (time < 0 || cues.isEmpty()) return ""
        var low = 0
        var high = cues.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (cues[middle].startMs <= time) low = middle + 1 else high = middle
        }
        val active = ArrayList<String>(4)
        var index = low - 1
        while (index >= 0 && maxEnd[index] > time) {
            val cue = cues[index]
            if (time < cue.endMs) active.add(cue.text)
            index--
            if (active.size == 6) break
        }
        return active.asReversed().distinct().joinToString("\n")
    }
}
