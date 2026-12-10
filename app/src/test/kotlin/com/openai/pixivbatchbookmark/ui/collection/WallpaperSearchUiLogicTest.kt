package com.openai.pixivbatchbookmark.ui.collection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperSearchUiLogicTest {

    @Test
    fun staleSuggestionForPreviousQueryIsRejected() {
        val stale = PixivTagSuggestionResult.Suggestions(
            query = "夜",
            items = listOf(PixivTagSuggestion("夜", "夜晚", PixivTagSource.AUTOCOMPLETE))
        )
        assertFalse(WallpaperSearchLogic.shouldDisplaySuggestion(stale, currentText = "夜景", composing = false))
        assertTrue(WallpaperSearchLogic.shouldDisplaySuggestion(stale, currentText = " 夜 ", composing = false))
    }

    @Test
    fun composingImeHidesSuggestions() {
        val current = PixivTagSuggestionResult.Suggestions(
            query = "夜景",
            items = listOf(PixivTagSuggestion("夜景", null, PixivTagSource.AUTOCOMPLETE))
        )
        assertFalse(WallpaperSearchLogic.shouldDisplaySuggestion(current, currentText = "夜景", composing = true))
    }

    @Test
    fun suggestionLinesCollapseIdenticalDisplayAndOriginal() {
        val translated = PixivTagSuggestion("オリジナル", "原创", PixivTagSource.AUTOCOMPLETE)
        assertEquals("原创" to "オリジナル", WallpaperSearchLogic.suggestionLines(translated))

        val same = PixivTagSuggestion("夜景", "夜景", PixivTagSource.AUTOCOMPLETE)
        val (primary, secondary) = WallpaperSearchLogic.suggestionLines(same)
        assertEquals("夜景", primary)
        assertNull(secondary)
    }

    @Test
    fun highlightRangesMatchNfkcAndCaseInsensitive() {
        val ranges = WallpaperSearchLogic.findHighlightRanges("Nightscape_夜景", "night")
        assertEquals(listOf(0..4), ranges)
        val cjk = WallpaperSearchLogic.findHighlightRanges("冬の夜景", "夜景")
        assertEquals(listOf(2..3), cjk)
    }

    @Test
    fun submissionPreservesSpacesInsideSelectedTagsAndFallsBackToFuzzyRaw() {
        val withSpaces = WallpaperSearchLogic.addSelectedTag(emptyList(), "blue sky")
        val sub = WallpaperSearchLogic.buildSubmission(withSpaces, "ignored raw")
        assertEquals(listOf("blue sky") to "", sub)

        val fuzzy = WallpaperSearchLogic.buildSubmission(emptyList(), "  星空  ")
        assertEquals(emptyList<String>() to "星空", fuzzy)
    }

    @Test
    fun novelTextFormatterHandlesRubyChaptersAndPageBreaks() {
        val raw = "[chapter:第一章]\n[[rb:星空>ほしぞら]]の下で[newpage]続き"
        val formatted = formatPixivNovelText(raw)
        assertTrue(formatted.contains("【第一章】"))
        assertTrue(formatted.contains("星空（ほしぞら）"))
        assertTrue(formatted.contains("──────────"))
        assertTrue(formatted.contains("続き"))
    }
}
