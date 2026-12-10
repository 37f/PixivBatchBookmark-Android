package com.openai.pixivbatchbookmark.ui.collection

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class PixivTagSource { AUTOCOMPLETE, ILLUSTRATION_SEARCH }

data class PixivTagSuggestion(
    val originalTag: String,
    val displayName: String?,
    val source: PixivTagSource
)

/** Pass composing=true while the IME has an uncommitted composition. */
data class PixivTagInput(val text: String, val composing: Boolean = false)

enum class PixivSearchFailureKind {
    INVALID_INPUT, NETWORK, LOGIN_REQUIRED, ACCESS_DENIED, RATE_LIMITED, UPSTREAM, INVALID_RESPONSE
}

data class PixivSearchFailure(val kind: PixivSearchFailureKind, val retryAfterSeconds: Long? = null)

sealed interface PixivTagSuggestionResult {
    val query: String

    data class Idle(override val query: String) : PixivTagSuggestionResult
    data class Loading(override val query: String) : PixivTagSuggestionResult
    data class Suggestions(override val query: String, val items: List<PixivTagSuggestion>) : PixivTagSuggestionResult
    data class NoMatch(override val query: String) : PixivTagSuggestionResult
    data class Failed(override val query: String, val failure: PixivSearchFailure) : PixivTagSuggestionResult
}

data class PixivWallpaperCandidate(
    val artwork: PixivArtwork,
    val pageCount: Int?,
    val bookmarked: Boolean?
) {
    val artworkUrl: String get() = "https://www.pixiv.net/artworks/${artwork.id}"
}

enum class PixivWallpaperSearchEnd { FULL, EXHAUSTED, PAGE_LIMIT, FAILED }

data class PixivWallpaperSearchResult(
    val items: List<PixivWallpaperCandidate>,
    val end: PixivWallpaperSearchEnd,
    val failure: PixivSearchFailure? = null
)

internal class PixivSearchException(
    val failure: PixivSearchFailure,
    val endpointUnavailable: Boolean = false
) : IOException(failure.kind.name)

internal enum class PixivTagMatch(val queryValue: String) {
    EXACT("s_tag_full"), FUZZY("s_tag")
}

internal interface PixivTagSearchApi {
    suspend fun autocomplete(word: String): JSONObject
    suspend fun illustrations(word: String, match: PixivTagMatch, page: Int): JSONObject
}

internal data class PixivTagMatchCandidate(
    val suggestion: PixivTagSuggestion,
    val matchingNames: List<String>
)

internal object PixivTagWire {
    private val artworkId = Regex("[1-9][0-9]{0,11}")
    private val loginMessage = Regex("log\\s*in|sign\\s*in|ログイン|登录|登入", RegexOption.IGNORE_CASE)
    private val translationKeys = listOf("zh", "zh-cn", "zh-CN", "zh-Hans", "zh_tw", "en", "ko")

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun autocompletePath(word: String): String = "/rpc/cps.php?keyword=${encode(word)}&lang=zh"

    fun illustrationsPath(word: String, match: PixivTagMatch, page: Int): String {
        val encoded = encode(word)
        return "/ajax/search/illustrations/$encoded?word=$encoded&order=date_d&mode=safe&p=$page" +
            "&s_mode=${match.queryValue}&type=illust&lang=zh"
    }

    fun httpFailure(status: Int, location: String?, retryAfter: String?, optionalEndpoint: Boolean): PixivSearchException {
        val kind = when (status) {
            401 -> PixivSearchFailureKind.LOGIN_REQUIRED
            403 -> PixivSearchFailureKind.ACCESS_DENIED
            429 -> PixivSearchFailureKind.RATE_LIMITED
            in 300..399 -> if (location?.startsWith("https://accounts.pixiv.net/") == true) {
                PixivSearchFailureKind.LOGIN_REQUIRED
            } else PixivSearchFailureKind.UPSTREAM
            else -> PixivSearchFailureKind.UPSTREAM
        }
        return PixivSearchException(
            PixivSearchFailure(kind, if (status == 429) retryInSeconds(retryAfter) else null),
            endpointUnavailable = optionalEndpoint && status in setOf(404, 405, 410, 501)
        )
    }

    private fun retryInSeconds(value: String?): Long? {
        val header = value?.trim() ?: return null
        header.toLongOrNull()?.takeIf { it >= 0 }?.let { return it }
        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
            isLenient = false
        }
        return try {
            dateFormat.parse(header)?.time?.let { ((it - System.currentTimeMillis()).coerceAtLeast(0) + 999) / 1000 }
        } catch (_: ParseException) {
            null
        }
    }

    fun autocompleteSuggestions(json: JSONObject): List<PixivTagMatchCandidate> {
        fun unavailable() = PixivSearchException(
            PixivSearchFailure(PixivSearchFailureKind.INVALID_RESPONSE), endpointUnavailable = true
        )
        val candidates = json.optJSONArray("candidates") ?: throw unavailable()
        val parsed = buildList {
            for (index in 0 until candidates.length()) {
                val candidate = candidates.optJSONObject(index) ?: continue
                val original = candidate.opt("tag_name") as? String ?: continue
                val translated = candidate.opt("tag_translation") as? String
                if (original.isNotBlank()) {
                    val displayName = translated?.takeIf { it.isNotBlank() && it != original }
                    add(PixivTagMatchCandidate(
                        PixivTagSuggestion(original, displayName, PixivTagSource.AUTOCOMPLETE),
                        listOfNotNull(displayName)
                    ))
                }
            }
        }
        if (candidates.length() > 0 && parsed.isEmpty()) throw unavailable()
        return parsed
    }

    fun illustrationPage(json: JSONObject): IllustrationPage {
        val error = json.opt("error")
        if (error !is Boolean) throw invalidResponse()
        if (error) {
            val kind = if (loginMessage.containsMatchIn(json.optString("message"))) {
                PixivSearchFailureKind.LOGIN_REQUIRED
            } else PixivSearchFailureKind.UPSTREAM
            throw PixivSearchException(PixivSearchFailure(kind))
        }
        val body = json.optJSONObject("body") ?: throw invalidResponse()
        val block = body.optJSONObject("illust") ?: body.optJSONObject("illustManga") ?: throw invalidResponse()
        val rows = block.optJSONArray("data") ?: throw invalidResponse()
        val returnedTranslations = body.optJSONObject("tagTranslation") ?: block.optJSONObject("tagTranslation")
        val total = (block.opt("total") as? Number)?.toLong()?.takeIf { it >= 0 }
        return IllustrationPage(rows, total, returnedTranslations)
    }

    fun previewPages(raw: JSONArray, validUrl: (String) -> Boolean): JSONArray {
        val pages = JSONArray()
        for (index in 0 until raw.length()) {
            val urls = raw.optJSONObject(index)?.optJSONObject("urls") ?: continue
            val original = urls.optString("original")
            if (!validUrl(original)) continue
            val preview = listOf("regular", "small", "original")
                .map(urls::optString).firstOrNull(validUrl) ?: continue
            pages.put(
                JSONObject()
                    .put("index", index)
                    .put("preview", preview)
                    .put("original", original)
            )
        }
        return pages
    }

    fun workTags(work: JSONObject): List<String> {
        val tags = work.optJSONArray("tags") ?: return emptyList()
        return buildList {
            for (i in 0 until tags.length()) {
                val tag = tags.opt(i) as? String ?: continue
                if (tag.isNotBlank()) add(tag)
            }
        }
    }

    fun safeStaticArtwork(work: JSONObject): Boolean =
        work.optInt("illustType", -1) == 0 && !work.optBoolean("isMasked") && work.optInt("xRestrict", 0) == 0

    fun candidate(work: JSONObject, validThumbnail: (String) -> Boolean): PixivWallpaperCandidate? {
        if (!safeStaticArtwork(work)) return null
        val id = work.optString("id")
        val thumbnail = work.optString("url")
        if (!artworkId.matches(id) || !validThumbnail(thumbnail)) return null
        val bookmarkObj = work.optJSONObject("bookmarkData")
        val bookmarkId = bookmarkObj?.optString("id")?.takeIf(String::isNotBlank)
        val bookmark = if (bookmarkObj != null) true else work.opt("isBookmarked") as? Boolean
        return PixivWallpaperCandidate(
            PixivArtwork(
                id = id,
                title = work.optString("title"),
                artist = work.optString("userName"),
                width = work.optInt("width", 0).coerceAtLeast(0),
                height = work.optInt("height", 0).coerceAtLeast(0),
                thumbUrl = thumbnail,
                tags = workTags(work),
                artistId = work.optString("userId"),
                bookmarked = bookmark == true,
                bookmarkId = bookmarkId
            ),
            work.optInt("pageCount", 0).takeIf { it > 0 },
            bookmark
        )
    }

    private fun invalidResponse() = PixivSearchException(PixivSearchFailure(PixivSearchFailureKind.INVALID_RESPONSE))

    data class IllustrationPage(val rows: JSONArray, val total: Long?, val translations: JSONObject?) {
        fun fallbackSuggestions(): List<PixivTagMatchCandidate> = buildList {
            for (index in 0 until rows.length()) {
                val work = rows.optJSONObject(index) ?: continue
                if (!safeStaticArtwork(work)) continue
                for (tag in workTags(work)) {
                    val names = translations?.optJSONObject(tag)
                    val translated = (translationKeys.mapNotNull { names?.opt(it) as? String } +
                        listOfNotNull(translations?.opt(tag) as? String))
                        .filter { it.isNotBlank() && it != tag }.distinct()
                    val romanized = (names?.opt("romaji") as? String)?.takeIf(String::isNotBlank)
                    add(PixivTagMatchCandidate(
                        PixivTagSuggestion(tag, translated.firstOrNull(), PixivTagSource.ILLUSTRATION_SEARCH),
                        translated + listOfNotNull(romanized)
                    ))
                }
            }
        }
    }
}

internal class PixivTagSearchBackend(
    private val api: PixivTagSearchApi,
    private val validThumbnail: (String) -> Boolean,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private data class Cached(val items: List<PixivTagSuggestion>, val expiresAt: Long)
    private val cache = LinkedHashMap<String, Cached>(32, 0.75f, true)
    private var cacheGeneration = 0

    fun clear() = synchronized(cache) {
        cacheGeneration++
        cache.clear()
    }

    suspend fun suggestPixivTags(query: String, limit: Int = 10): PixivTagSuggestionResult {
        val word = query.trim()
        if (word.isEmpty()) return PixivTagSuggestionResult.Idle(word)
        if (word.length > MAX_TEXT || limit !in 1..MAX_SUGGESTIONS) {
            return PixivTagSuggestionResult.Failed(word, PixivSearchFailure(PixivSearchFailureKind.INVALID_INPUT))
        }
        val generation = synchronized(cache) {
            cache[word]?.let { cached ->
                if (nowMillis() < cached.expiresAt) return suggestionResult(word, cached.items.take(limit))
                cache.remove(word)
            }
            cacheGeneration
        }
        return try {
            val direct = try {
                PixivTagWire.autocompleteSuggestions(api.autocomplete(word))
            } catch (err: PixivSearchException) {
                if (!err.endpointUnavailable) throw err
                null
            }
            val suggestions = direct ?: PixivTagWire.illustrationPage(
                api.illustrations(word, PixivTagMatch.FUZZY, 1)
            ).fallbackSuggestions()
            val ranked = rankSuggestions(word, suggestions)
            currentCoroutineContext().ensureActive()
            synchronized(cache) {
                if (generation == cacheGeneration) {
                    cache[word] = Cached(ranked, nowMillis() + CACHE_MS)
                    if (cache.size > MAX_CACHE_ENTRIES) cache.remove(cache.keys.first())
                }
            }
            suggestionResult(word, ranked.take(limit))
        } catch (err: PixivSearchException) {
            PixivTagSuggestionResult.Failed(word, err.failure)
        } catch (_: IOException) {
            PixivTagSuggestionResult.Failed(word, PixivSearchFailure(PixivSearchFailureKind.NETWORK))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePixivTagSuggestions(
        inputs: Flow<PixivTagInput>,
        limit: Int = 10
    ): Flow<PixivTagSuggestionResult> = inputs
        .map { it.copy(text = it.text.trim()) }
        .distinctUntilChanged()
        .transformLatest { input ->
            if (input.composing || input.text.isBlank()) {
                emit(PixivTagSuggestionResult.Idle(input.text))
            } else {
                emit(PixivTagSuggestionResult.Loading(input.text))
                delay(300)
                emit(suggestPixivTags(input.text, limit))
            }
        }.buffer(0)

    /** Exact selections take precedence. With no selection, rawQuery uses Pixiv fuzzy tag matching. */
    suspend fun searchWallpapers(
        selectedTags: List<String> = emptyList(),
        rawQuery: String = ""
    ): PixivWallpaperSearchResult {
        val tags = selectedTags.filter(String::isNotBlank).distinct()
        val raw = rawQuery.trim()
        if (tags.size > MAX_TAGS || tags.any { it.length > MAX_TEXT } ||
            (tags.isEmpty() && (raw.isEmpty() || raw.length > MAX_TEXT))
        ) return PixivWallpaperSearchResult(emptyList(), PixivWallpaperSearchEnd.FAILED,
            PixivSearchFailure(PixivSearchFailureKind.INVALID_INPUT))

        // Operators and whitespace may be split by Pixiv. Use a safe seed and enforce the full tags locally.
        val plan = if (tags.isEmpty()) raw to PixivTagMatch.FUZZY else selectedTagQuery(tags)
        val matches = LinkedHashMap<String, PixivWallpaperCandidate>()
        var received = 0L
        fun completed(end: PixivWallpaperSearchEnd, failure: PixivSearchFailure? = null) =
            PixivWallpaperSearchResult(matches.values.sortedByDescending(::wallpaperScore).take(MAX_WORKS), end, failure)

        try {
            for (page in 1..MAX_PAGES) {
                val result = PixivTagWire.illustrationPage(api.illustrations(plan.first, plan.second, page))
                currentCoroutineContext().ensureActive()
                for (index in 0 until result.rows.length()) {
                    val work = result.rows.optJSONObject(index) ?: continue
                    val item = PixivTagWire.candidate(work, validThumbnail) ?: continue
                    if (tags.all { it in item.artwork.tags }) matches.putIfAbsent(item.artwork.id, item)
                }
                received += result.rows.length()
                if (matches.size >= MAX_WORKS) return completed(PixivWallpaperSearchEnd.FULL)
                if (result.rows.length() == 0 || result.total?.let { received >= it } == true) {
                    return completed(PixivWallpaperSearchEnd.EXHAUSTED)
                }
            }
            return completed(PixivWallpaperSearchEnd.PAGE_LIMIT)
        } catch (err: PixivSearchException) {
            return completed(PixivWallpaperSearchEnd.FAILED, err.failure)
        } catch (_: IOException) {
            return completed(PixivWallpaperSearchEnd.FAILED, PixivSearchFailure(PixivSearchFailureKind.NETWORK))
        }
    }

    private fun suggestionResult(query: String, items: List<PixivTagSuggestion>) =
        if (items.isEmpty()) PixivTagSuggestionResult.NoMatch(query) else PixivTagSuggestionResult.Suggestions(query, items)

    private fun rankSuggestions(query: String, candidates: List<PixivTagMatchCandidate>): List<PixivTagSuggestion> {
        val needle = matchingText(query)
        fun rank(candidate: PixivTagMatchCandidate): Int {
            val original = matchingText(candidate.suggestion.originalTag)
            val names = candidate.matchingNames.map(::matchingText)
            return when {
                original == needle -> 0
                original.startsWith(needle) -> 1
                names.any { it.startsWith(needle) } -> 2
                original.contains(needle) -> 3
                names.any { it.contains(needle) } -> 4
                else -> Int.MAX_VALUE
            }
        }
        return candidates.map { it.suggestion to rank(it) }.filter { it.second != Int.MAX_VALUE }
            .sortedWith(compareBy({ it.second }, { it.first.displayName == null }))
            .distinctBy { it.first.originalTag }.take(MAX_SUGGESTIONS).map { it.first }
    }

    private fun matchingText(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    private fun selectedTagQuery(tags: List<String>): Pair<String, PixivTagMatch> {
        val simple = tags.filter { tag ->
            val word = matchingText(tag)
            word.none(Char::isWhitespace) && !word.startsWith('-') && '"' !in word &&
                word !in setOf("or", "(", ")")
        }
        if (simple.isNotEmpty()) return simple.joinToString(" ") to PixivTagMatch.EXACT
        val seed = tags.asSequence().flatMap { seedWord.findAll(it) }.map { it.value }
            .filter { matchingText(it) != "or" }.maxByOrNull(String::length)
        return (seed ?: tags.first()) to PixivTagMatch.FUZZY
    }

    private fun wallpaperScore(item: PixivWallpaperCandidate): Int {
        val (width, height) = item.artwork.let { it.width to it.height }
        if (width <= 0 || height <= 0) return -1
        val ratio = width.toDouble() / height
        val portrait = if (height > width) 60 else 0
        val portraitRatio = (30 - abs(ratio - 0.50) * 90).toInt().coerceAtLeast(0)
        val resolution = ((width.toLong() * height / 70_000).coerceAtMost(60)).toInt()
        return portrait + portraitRatio + resolution
    }

    companion object {
        private const val MAX_SUGGESTIONS = 20
        private const val MAX_TEXT = 128
        private const val MAX_TAGS = 10
        private const val MAX_WORKS = 20
        private const val MAX_PAGES = 4
        private const val MAX_CACHE_ENTRIES = 64
        private const val CACHE_MS = 90_000L
        private val seedWord = Regex("""[\p{L}\p{N}_]+""")
    }
}
