package com.maxstream.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.Reader
import java.io.StringReader

class M3uParserTest {
    private fun rows(text: String): List<M3uParser.Item> = buildList {
        M3uParser.parse(StringReader(text), "https://example.test/list/playlist.m3u") { add(it); true }
    }

    @Test fun quotedCommaAndArabicTitle() {
        val row = rows("\uFEFF#EXTM3U\r\n#EXTINF:-1 tvg-id=\"n1\" tvg-logo=\"../logo.png\" group-title=\"News, World\",قناة الأخبار, مباشر\r\n../live/a.m3u8?token=x\r\n").single()
        assertEquals("قناة الأخبار, مباشر", row.title)
        assertEquals("News, World", row.group)
        assertEquals("https://example.test/logo.png", row.logo)
        assertEquals("https://example.test/live/a.m3u8?token=x", row.url)
        assertEquals("LIVE", row.kind)
    }

    @Test fun extGroupAndUnquotedAttributes() {
        val row = rows("#EXTM3U\n#EXTINF:-1 tvg-id=one tvg-name='Fallback',\n#EXTGRP:Sports\nhttps://example.test/live/1.ts\n").single()
        assertEquals("Fallback", row.title)
        assertEquals("Sports", row.group)
    }

    @Test fun moviesAndSeriesRowsArePlayableVod() {
        val data = rows("#EXTM3U\n#EXTINF:-1 group-title=\"أفلام\",فيلم\nhttps://example.test/a.m3u8\n#EXTINF:-1,Episode\nhttps://example.test/series/a/1.mp4\n")
        assertEquals(listOf("VOD", "VOD"), data.map { it.kind })
    }

    @Test fun rejectsUnsupportedUrlsAndKeepsSimplePlaylistRows() {
        val data = rows("#EXTM3U\n#EXTINF:-1,Bad\nfile:///etc/passwd\n#EXTINF:-1,Other\nplugin://video/1\nhttps://example.test/live/2.ts\n")
        assertEquals(1, data.size)
        assertEquals("2", data.single().title)
    }

    @Test fun stableTvgIdSurvivesTokenRotation() {
        val prefix = "#EXTM3U\n#EXTINF:-1 tvg-id=\"one\" group-title=\"News\",News\n"
        val old = rows(prefix + "https://example.test/live/1.ts?token=old\n").single()
        val new = rows(prefix + "https://example.test/live/1.ts?token=new\n").single()
        assertEquals(old.id, new.id)
    }

    @Test fun sameUrlInDifferentGroupsHasDistinctIdentity() {
        val data = rows("#EXTM3U\n#EXTINF:-1 group-title=\"One\",Name\nhttps://example.test/1.ts\n#EXTINF:-1 group-title=\"Two\",Name\nhttps://example.test/1.ts\n")
        assertNotEquals(data[0].id, data[1].id)
    }

    @Test fun validationDoesNotReadTheWholePlaylist() {
        val prefix = "#EXTM3U\n#EXTINF:-1,First\nhttps://example.test/live/1.ts\n"
        val reader = object : Reader() {
            var position = 0
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                if (position >= prefix.length) throw AssertionError("Validation tried to read the remainder")
                val amount = minOf(length, prefix.length - position)
                prefix.toCharArray(buffer, offset, position, position + amount)
                position += amount
                return amount
            }
            override fun close() = Unit
        }
        val summary = M3uParser.parse(reader, "https://example.test/list.m3u") { false }
        assertEquals(1, summary.count)
        assertTrue(summary.stoppedEarly)
    }

    @Test(expected = IOException::class) fun htmlIsNotAPlaylist() {
        rows("<html>Login failed</html>")
    }

    @Test(expected = IOException::class) fun oversizedLineIsRejected() {
        rows("#EXTM3U\n" + "x".repeat(65_537))
    }

    @Test fun largeListStreamsRows() {
        val total = 20_000
        val text = buildString {
            append("#EXTM3U\n")
            repeat(total) { append("#EXTINF:-1,Channel $it\nhttps://example.test/live/$it.ts\n") }
        }
        var received = 0
        val summary = M3uParser.parse(StringReader(text), "https://example.test/list.m3u") { received++; true }
        assertEquals(total, received)
        assertEquals(total, summary.count)
        assertFalse(summary.stoppedEarly)
    }

    @Test fun cancellationCallbackPropagates() {
        var checks = 0
        try {
            M3uParser.parse(
                reader = StringReader("#EXTM3U\nhttps://example.test/1.ts\n"), baseUrl = "https://example.test/",
                checkCancelled = { checks++; throw java.util.concurrent.CancellationException("cancel") },
                onItem = { true }
            )
            throw AssertionError("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) {
            assertEquals(1, checks)
        }
    }
}
