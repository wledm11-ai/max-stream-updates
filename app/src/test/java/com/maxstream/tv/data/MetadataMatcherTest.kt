package com.maxstream.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataMatcherTest {
    @Test fun cleansQualityAndExtractsReleaseYear() {
        val title = MetadataMatcher.clean("The.Matrix.(1999).1080p.WEB-DL.x265.mkv")
        assertEquals("The Matrix", title.text)
        assertEquals("1999", title.year)
    }

    @Test fun arabicAndAccentedTitlesAreRetained() {
        assertEquals("فيلم رائع", MetadataMatcher.clean("فيلم رائع (2023) HD").text)
        assertEquals("amelie", MetadataMatcher.normalize("Amélie"))
    }

    @Test fun exactTitleAndYearBeatUnrelatedResults() {
        val wanted = MetadataMatcher.Title("The Matrix", "1999")
        assertTrue(MetadataMatcher.score(wanted, "The Matrix", "1999") >= 0.99)
        assertTrue(MetadataMatcher.score(wanted, "The Matrix Reloaded", "2003") < 0.62)
        assertTrue(MetadataMatcher.score(wanted, "Unrelated Film", "1999") < 0.62)
    }

    @Test fun intrinsicNumericTitlesAreNotDeleted() {
        assertEquals("2001 A Space Odyssey", MetadataMatcher.clean("2001 A Space Odyssey").text)
        assertEquals("1917", MetadataMatcher.clean("1917").text)
        assertEquals("", MetadataMatcher.clean("1917").year)
        assertEquals("", MetadataMatcher.clean("2001 A Space Odyssey").year)
    }
}
