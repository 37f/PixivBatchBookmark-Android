package com.openai.pixivbatchbookmark.ui.collection

import com.openai.pixivbatchbookmark.PixivWallpaperSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URI
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

@OptIn(ExperimentalCoroutinesApi::class)
class PixivTagSearchTest {
    @Test
    fun ranksChineseAndJapaneseMatchesAndKeepsCanonicalTags() = runTest {
        val api = FakeApi(suggest = {
            candidates(
                "夏の夜" to null, "夜景" to null, "夜" to null, "星空" to "夜空",
                "夜景" to "夜间风景", "海辺" to null, "夜景" to "夜间风景"
            )
        })
        val backend = backend(api)
        val chinese = backend.suggestPixivTags("夜").suggestions()
        assertEquals(listOf("夜", "夜景", "星空", "夏の夜"), chinese.map { it.originalTag })
        assertEquals("夜间风景", chinese.find { it.originalTag == "夜景" }?.displayName)
        assertEquals("夜空", chinese.find { it.originalTag == "星空" }?.displayName)
        assertNull(chinese.first().displayName)
        assertTrue(chinese.all { it.source == PixivTagSource.AUTOCOMPLETE })
        val japanese = backend.suggestPixivTags("の夜").suggestions()
        assertEquals(listOf("夏の夜"), japanese.map { it.originalTag })
        assertTrue(api.searchRequests.isEmpty())
    }

    @Test
    fun ranksNormalizedJapaneseWithoutChangingCanonicalTag() = runTest {
        val api = FakeApi(suggest = { candidates("ネオン街" to null, "青いネオン" to null) })
        val items = backend(api).suggestPixivTags(" ﾈｵﾝ ").suggestions()
        assertEquals(listOf("ネオン街", "青いネオン"), items.map { it.originalTag })
    }

    @Test
    fun extractsFallbackTagsAndMatchesOnlyPixivProvidedNames() = runTest {
        val api = FakeApi(
            suggest = { throw PixivTagWire.httpFailure(404, null, null, optionalEndpoint = true) },
            search = { _, _, _ ->
                page(
                    listOf(work(1, listOf("夜空", "冬の風景")), work(2, listOf("夜空"))), 2,
                    JSONObject().put("冬の風景", JSONObject()
                        .put("zh", "冬季风景").put("en", "Winter scenery").put("romaji", "fuyu no fuukei"))
                )
            }
        )
        val backend = backend(api)
        for (query in listOf("冬季", "winter", "fuyu")) {
            val item = backend.suggestPixivTags(query).suggestions().single()
            assertEquals(PixivTagSuggestion("冬の風景", "冬季风景", PixivTagSource.ILLUSTRATION_SEARCH), item)
        }
        assertEquals(PixivTagSuggestionResult.NoMatch("winter night"), backend.suggestPixivTags("winter night"))
        assertEquals(
            listOf("冬季", "winter", "fuyu", "winter night").map { Request(it, PixivTagMatch.FUZZY, 1) },
            api.searchRequests
        )
    }

    @Test
    fun returnsDistinctNoMatchAndErrorStates() = runTest {
        val api = FakeApi(suggest = { query ->
            when (query) {
                "网络" -> throw IOException("unavailable")
                "限流" -> throw PixivTagWire.httpFailure(429, null, "17", optionalEndpoint = true)
                "授权" -> throw PixivTagWire.httpFailure(401, null, null, optionalEndpoint = true)
                "拒绝" -> throw PixivTagWire.httpFailure(403, null, null, optionalEndpoint = true)
                else -> candidates()
            }
        })
        val backend = backend(api)
        assertEquals(PixivTagSuggestionResult.Idle(""), backend.suggestPixivTags(" "))
        assertEquals(PixivTagSuggestionResult.NoMatch("空"), backend.suggestPixivTags("空"))
        assertEquals(PixivTagSuggestionResult.Failed("网络", PixivSearchFailure(PixivSearchFailureKind.NETWORK)),
            backend.suggestPixivTags("网络"))
        assertEquals(PixivTagSuggestionResult.Failed("限流", PixivSearchFailure(PixivSearchFailureKind.RATE_LIMITED, 17)),
            backend.suggestPixivTags("限流"))
        assertEquals(PixivTagSuggestionResult.Failed("授权", PixivSearchFailure(PixivSearchFailureKind.LOGIN_REQUIRED)),
            backend.suggestPixivTags("授权"))
        assertEquals(PixivTagSuggestionResult.Failed("拒绝", PixivSearchFailure(PixivSearchFailureKind.ACCESS_DENIED)),
            backend.suggestPixivTags("拒绝"))
        assertTrue(api.searchRequests.isEmpty())
    }

    @Test
    fun cachesSuccessfulSuggestionsAcrossLimitsAndClearsOnSessionChange() = runTest {
        var clock = 0L
        val api = FakeApi(suggest = { candidates(*(1..15).map { "夜$it" to null }.toTypedArray()) })
        val backend = backend(api, now = { clock })
        assertEquals(10, backend.suggestPixivTags("夜").suggestions().size)
        assertEquals(2, backend.suggestPixivTags("夜", 2).suggestions().size)
        assertEquals(15, backend.suggestPixivTags("夜", 20).suggestions().size)
        assertEquals(listOf("夜"), api.suggestionRequests)
        clock = 90_001L
        backend.suggestPixivTags("夜")
        backend.clear()
        backend.suggestPixivTags("夜")
        assertEquals(List(3) { "夜" }, api.suggestionRequests)
    }

    @Test
    fun waitsForImeCommitAndPreventsLateOldResponseFromReachingCollector() = runTest {
        val input = MutableStateFlow(PixivTagInput("夜", composing = true))
        val events = mutableListOf<PixivTagSuggestionResult>()
        var oldRequestCancelled = false
        lateinit var oldResponse: Continuation<JSONObject>
        val api = FakeApi(suggest = { query ->
            if (query == "夜") {
                suspendCancellableCoroutine { pending ->
                    oldResponse = pending
                    pending.invokeOnCancellation { oldRequestCancelled = true }
                }
            } else {
                delay(10)
                candidates("夜景" to null)
            }
        })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            backend(api).observePixivTagSuggestions(input).collect { events += it }
        }
        advanceTimeBy(400)
        assertTrue(api.suggestionRequests.isEmpty())
        input.value = PixivTagInput("夜")
        runCurrent()
        advanceTimeBy(299)
        assertTrue(api.suggestionRequests.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("夜"), api.suggestionRequests)
        input.value = PixivTagInput("夜景", composing = true)
        runCurrent()
        assertTrue(oldRequestCancelled)
        assertEquals(PixivTagSuggestionResult.Idle("夜景"), events.last())
        oldResponse.resume(candidates("夜空" to null))
        input.value = PixivTagInput("夜景")
        runCurrent()
        advanceTimeBy(311)
        runCurrent()
        assertEquals(listOf("夜", "夜景"), api.suggestionRequests)
        assertEquals(listOf("夜景"), events.filterIsInstance<PixivTagSuggestionResult.Suggestions>().map { it.query })
    }

    @Test
    fun serializesUnicodeAndSpecialCharactersInBothPathAndQuery() {
        val word = "夜 雨 / 風景 & A+B#"
        val uri = URI("https://www.pixiv.net" + PixivTagWire.illustrationsPath(word, PixivTagMatch.EXACT, 2))
        assertTrue(uri.rawPath.endsWith("%E5%A4%9C%20%E9%9B%A8%20%2F%20%E9%A2%A8%E6%99%AF%20%26%20A%2BB%23"))
        assertTrue(uri.query.startsWith("word=$word&order="))
        assertTrue(uri.rawQuery.contains("&p=2&s_mode=s_tag_full&"))
        val autocomplete = URI("https://www.pixiv.net" + PixivTagWire.autocompletePath(word))
        assertEquals("keyword=$word&lang=zh", autocomplete.query)
    }

    @Test
    fun requiresAllCanonicalTagsAndPreservesSpacesInsideATag() = runTest {
        val api = FakeApi(search = { _, _, _ ->
            page(listOf(
                work(1, listOf("風景", "月 夜 & 星")), work(2, listOf("風景", "月", "夜", "星")),
                work(3, listOf("風景")), work(4, listOf("月 夜 & 星")),
                work(5, listOf("風景", "夜景")), work(6, listOf("风景", "夜景"))
            ))
        })
        val backend = backend(api)
        val complex = backend.searchWallpapers(listOf("風景", "月 夜 & 星"), rawQuery = "ignored")
        assertEquals(listOf("1"), complex.items.map { it.artwork.id })
        assertEquals(Request("風景", PixivTagMatch.EXACT, 1), api.searchRequests.last())
        val simple = backend.searchWallpapers(listOf("夜景", "風景", "夜景"))
        assertEquals(listOf("5"), simple.items.map { it.artwork.id })
        assertEquals(Request("夜景 風景", PixivTagMatch.EXACT, 1), api.searchRequests.last())
        val onlyComplex = backend.searchWallpapers(listOf("月 夜 & 星"))
        assertEquals(listOf("1", "4"), onlyComplex.items.map { it.artwork.id })
        assertEquals(PixivTagMatch.FUZZY, api.searchRequests.last().match)
    }

    @Test
    fun freeTextGetsAtMostTwentyUniqueWorksAndPrioritizesPortraitHd() = runTest {
        val api = FakeApi(search = { _, _, p ->
            when (p) {
                1 -> page((1..16).map { work(it, listOf("夜景")) } + work(30, listOf("夜景"), type = 2), 100)
                else -> page((14..23).map {
                    work(it, listOf("夜景"), width = if (it == 23) 1440 else 2000, height = if (it == 23) 3200 else 1000)
                } + work(31, listOf("夜景"), restricted = 1), 100)
            }
        })
        val result = backend(api).searchWallpapers(rawQuery = "夜")
        assertEquals(PixivWallpaperSearchEnd.FULL, result.end)
        assertEquals(20, result.items.size)
        val ids = result.items.map { it.artwork.id }
        assertEquals(20, ids.toSet().size)
        assertEquals("23", ids.first())
        assertFalse("30" in ids)
        assertFalse("31" in ids)
        assertEquals(listOf(Request("夜", PixivTagMatch.FUZZY, 1), Request("夜", PixivTagMatch.FUZZY, 2)),
            api.searchRequests)
    }

    @Test
    fun keepsPartialItemsWhenAnotherSearchPageIsRateLimited() = runTest {
        val api = FakeApi(search = { _, _, p ->
            if (p == 1) page(listOf(work(1, listOf("夜景"))), total = 2)
            else throw PixivTagWire.httpFailure(429, null, null, optionalEndpoint = false)
        })
        val result = backend(api).searchWallpapers(rawQuery = "夜景")
        assertEquals(PixivWallpaperSearchEnd.FAILED, result.end)
        assertEquals(PixivSearchFailure(PixivSearchFailureKind.RATE_LIMITED), result.failure)
        assertEquals(listOf("1"), result.items.map { it.artwork.id })
        assertEquals(2, api.searchRequests.size)
    }

    @Test
    fun searchResultCanOpenLaterArtworkPageByOriginalPageIndex() = runTest {
        val api = FakeApi(search = { _, _, _ -> page(listOf(work(71, listOf("夜景"), pages = 3))) })
        val item = backend(api).searchWallpapers(listOf("夜景")).items.single()
        assertEquals("71", item.artwork.id)
        assertEquals("https://www.pixiv.net/artworks/71", item.artworkUrl)
        assertEquals(3, item.pageCount)
        assertNull(item.bookmarked)
        val rawPages = JSONArray().put(JSONObject())
        for (pageIndex in 1..2) {
            rawPages.put(JSONObject().put("urls", JSONObject()
                .put("regular", image(item.artwork.id.toInt(), pageIndex))
                .put("original", image(item.artwork.id.toInt(), pageIndex, original = true))))
        }
        val pages = PixivTagWire.previewPages(rawPages, PixivWallpaperSource.Companion::isImageUrl)
        assertEquals(2, pages.length())
        assertEquals(1, pages.getJSONObject(0).getInt("index"))
        assertEquals(2, pages.getJSONObject(1).getInt("index"))
        assertEquals(image(71, 2), pages.getJSONObject(1).getString("preview"))
    }

    private fun PixivTagSuggestionResult.suggestions() = (this as PixivTagSuggestionResult.Suggestions).items

    private fun backend(api: FakeApi, now: () -> Long = { 0L }) =
        PixivTagSearchBackend(api, PixivWallpaperSource.Companion::isImageUrl, now)

    private fun candidates(vararg tags: Pair<String, String?>): JSONObject =
        JSONObject().put("candidates", JSONArray().apply {
            for ((name, translation) in tags) {
                put(JSONObject().put("tag_name", name).put("tag_translation", translation))
            }
        })

    private fun page(works: List<JSONObject>, total: Int = works.size, translations: JSONObject = JSONObject()): JSONObject =
        JSONObject().put("error", false).put("body", JSONObject()
            .put("illust", JSONObject().put("data", JSONArray(works)).put("total", total))
            .put("tagTranslation", translations))

    private fun work(
        id: Int, tags: List<String>, width: Int = 1440, height: Int = 2600,
        type: Int = 0, restricted: Int = 0, pages: Int = 1
    ): JSONObject = JSONObject()
        .put("id", id.toString()).put("title", "fixture").put("userName", "fixture")
        .put("tags", JSONArray(tags)).put("width", width).put("height", height)
        .put("pageCount", pages).put("illustType", type).put("xRestrict", restricted)
        .put("url", image(id, 0))

    private fun image(id: Int, page: Int, original: Boolean = false): String {
        val directory = if (original) "img-original" else "img-master"
        return "https://i.pximg.net/$directory/img/2025/01/01/00/00/00/${id}_p$page.jpg"
    }

    private data class Request(val word: String, val match: PixivTagMatch, val page: Int)

    private class FakeApi(
        val suggest: suspend (String) -> JSONObject = { error("Unexpected suggestion request") },
        val search: suspend (String, PixivTagMatch, Int) -> JSONObject = { _, _, _ -> error("Unexpected search request") }
    ) : PixivTagSearchApi {
        val suggestionRequests = mutableListOf<String>()
        val searchRequests = mutableListOf<Request>()

        override suspend fun autocomplete(word: String): JSONObject {
            suggestionRequests += word
            return suggest(word)
        }

        override suspend fun illustrations(word: String, match: PixivTagMatch, page: Int): JSONObject {
            searchRequests += Request(word, match, page)
            return search(word, match, page)
        }
    }
}
