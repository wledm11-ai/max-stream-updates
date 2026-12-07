package com.maxstream.tv.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtParserTimingTest {
    @Test fun srtArabicCrLfBomAndMillisecondTiming() {
        val cues = SrtParser.parse("\uFEFF1\r\n00:01:02,123 --> 00:01:04,456\r\n<b>مرحباً بالعالم</b>\r\n\r\n2\r\n00:01:05,000 --> 00:01:06,000\r\nSecond line\r\n")
        assertEquals(2, cues.size)
        assertEquals(62_123L, cues[0].startMs)
        assertEquals(64_456L, cues[0].endMs)
        assertEquals("مرحباً بالعالم", cues[0].text)
        val timeline = SubtitleTimeline(cues)
        assertEquals("", timeline.textAt(62_122))
        assertEquals("مرحباً بالعالم", timeline.textAt(62_123))
        assertEquals("", timeline.textAt(64_456))
    }

    @Test fun positiveOffsetDelaysNegativeAdvancesWithoutReprepare() {
        val timeline = SubtitleTimeline(listOf(SubtitleCue(1000, 2000, "caption")))
        assertEquals("", timeline.textAt(1000, 500))
        assertEquals("caption", timeline.textAt(1500, 500))
        assertEquals("", timeline.textAt(2500, 500))
        assertEquals("caption", timeline.textAt(500, -500))
        assertEquals("", timeline.textAt(1500, -500))
        assertEquals("", timeline.textAt(0, 1000))
    }

    @Test fun webVttIdentifiersSettingsNotesAndMultiline() {
        val cues = SrtParser.parse("""
            WEBVTT

            NOTE do not display
            private note

            STYLE
            ::cue { color: red; }

            caption-id
            01:02.5 --> 01:04.250 align:start position:20%
            <v Speaker>One &amp; two</v>
            next line
        """.trimIndent())
        assertEquals(1, cues.size)
        assertEquals(62_500L, cues.single().startMs)
        assertEquals(64_250L, cues.single().endMs)
        assertEquals("One & two\nnext line", cues.single().text)
    }

    @Test fun overlappingCuesAndBackwardSeeking() {
        val timeline = SubtitleTimeline(SrtParser.parse("""
            1
            00:00:01,000 --> 00:00:10,000
            long

            2
            00:00:02,000 --> 00:00:03,000
            short

            3
            00:00:04,000 --> 00:00:05,000
            later
        """.trimIndent()))
        assertEquals("long\nshort", timeline.textAt(2500))
        assertEquals("long\nlater", timeline.textAt(4500))
        assertEquals("long", timeline.textAt(1500))
        assertEquals("", timeline.textAt(10_000))
    }

    @Test fun malformedAndReversedTimesAreIgnored() {
        val cues = SrtParser.parse("""
            1
            00:00:04,000 --> 00:00:03,000
            reversed

            2
            00:99:00,000 --> 00:99:02,000
            invalid minutes

            3
            00:00:05,000 --> 00:00:06,000
            valid
        """.trimIndent())
        assertEquals(listOf(SubtitleCue(5000, 6000, "valid")), cues)
        assertEquals(null, SrtParser.timestamp("9223372036854775807:00:00.000"))
        assertTrue(SrtParser.parse("not a subtitle").isEmpty())
    }

    @Test fun missingSeparatorAndUnsortedCues() {
        val cues = SrtParser.parse("""
            1
            00:00:03,000 --> 00:00:04,000
            third
            2
            00:00:01,000 --> 00:00:02,000
            first
        """.trimIndent())
        assertEquals(listOf("first", "third"), cues.map { it.text })
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedInputIsRejected() { SrtParser.parse("x".repeat(SrtParser.MAX_CHARACTERS + 1)) }
}
