package com.openai.pixivbatchbookmark.ui.collection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.webkit.WebSettings
import com.openai.pixivbatchbookmark.PixivWallpaperSource
import com.openai.pixivbatchbookmark.WallpaperLibrary
import com.openai.pixivbatchbookmark.WallpaperPalette
import com.openai.pixivbatchbookmark.WallpaperRequestError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

data class PixivArtwork(
    val id: String,
    val title: String,
    val artist: String,
    val width: Int,
    val height: Int,
    val thumbUrl: String,
    val tags: List<String>,
    val artistId: String = "",
    val bookmarked: Boolean = false,
    val bookmarkId: String? = null
) {
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) (width.toFloat() / height.toFloat()).coerceIn(0.58f, 1.75f) else 0.8f
}

data class BookmarkPageResult(
    val items: List<PixivArtwork>,
    val nextOffset: Int,
    val hasMore: Boolean
)

data class ArtworkPageItem(
    val index: Int,
    val previewUrl: String,
    val originalUrl: String = previewUrl
)

data class ArtworkDetailInfo(
    val caption: String,
    val tags: List<String>,
    val width: Int,
    val height: Int,
    val artistId: String = "",
    val artist: String = "",
    val bookmarked: Boolean = false,
    val bookmarkId: String? = null
)

data class PixivAuthorSummary(
    val userId: String,
    val name: String,
    val avatarUrl: String,
    val comment: String,
    val sampleThumbs: List<String> = emptyList()
)

data class PixivAuthorSearchResult(
    val items: List<PixivAuthorSummary>,
    val hasMore: Boolean
)

data class PixivAuthorProfile(
    val userId: String,
    val name: String,
    val avatarUrl: String,
    val backgroundUrl: String,
    val comment: String,
    val following: Int,
    val illustIds: List<String>,
    val novelIds: List<String>
)

data class PixivNovel(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val description: String,
    val coverUrl: String,
    val textCount: Int,
    val tags: List<String>,
    val bookmarked: Boolean = false,
    val bookmarkId: String? = null
)

data class PixivNovelPageResult(
    val items: List<PixivNovel>,
    val nextOffset: Int,
    val hasMore: Boolean
)

data class PixivNovelDetail(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val description: String,
    val content: String,
    val coverUrl: String,
    val textCount: Int,
    val tags: List<String>,
    val bookmarked: Boolean,
    val bookmarkId: String?
)

data class BookmarkQuery(
    val rest: String = "show", // "show" (public) | "hide" (private)
    val tag: String = "",
    val userId: String = ""
) {
    val scopeLabel: String
        get() = (if (rest == "hide") "私密收藏" else "公开收藏") + if (tag.isNotBlank()) " · ${tag.take(16)}" else ""

    companion object {
        private val URL_PATH = Regex(
            "^/(?:[a-z]{2}(?:-[a-z]{2})?/)?users/([1-9]\\d{0,11})/bookmarks/artworks(?:/([^/]+))?/?$",
            RegexOption.IGNORE_CASE
        )

        /** Parses either a tag string or a personal Pixiv bookmark HTTPS URL. */
        fun parse(rawInput: String, defaultRest: String): BookmarkQuery {
            val trimmed = rawInput.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
                return BookmarkQuery(rest = defaultRest, tag = trimmed)
            }
            val uri = Uri.parse(trimmed)
            val pathMatch = URL_PATH.matchEntire(uri.path.orEmpty())
            if (uri.scheme != "https" || uri.host !in setOf("www.pixiv.net", "pixiv.net") ||
                !uri.userInfo.isNullOrEmpty() || uri.port != -1 || pathMatch == null
            ) {
                throw IllegalArgumentException("请粘贴 Pixiv 插画收藏页的 HTTPS 链接。")
            }
            val uid = pathMatch.groupValues[1]
            val rest = if (uri.getQueryParameter("rest") == "hide") "hide" else "show"
            val rawTag = pathMatch.groupValues[2].ifEmpty { uri.getQueryParameter("tag").orEmpty() }
            val decodedTag = Uri.decode(rawTag)
            return BookmarkQuery(rest = rest, tag = decodedTag, userId = uid)
        }
    }
}

/**
 * Coroutine repository wrapping [PixivWallpaperSource] & [WallpaperLibrary].
 * Supports tiered Bitmap LruCache (thumbnail / preview / original), author search & profiles,
 * novel search / reader / bookmarks, and direct bookmark / unbookmark actions.
 */
internal class PixivGalleryRepository(
    private val context: Context,
    private val library: WallpaperLibrary
) {
    private val source by lazy {
        val userAgent = try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: Exception) {
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36"
        }
        PixivWallpaperSource(userAgent)
    }

    private val tagSearch = PixivTagSearchBackend(
        api = object : PixivTagSearchApi {
            override suspend fun autocomplete(word: String) =
                withContext(Dispatchers.IO) { source.autocomplete(word) }

            override suspend fun illustrations(word: String, match: PixivTagMatch, page: Int) =
                withContext(Dispatchers.IO) { source.illustrations(word, match, page) }
        },
        validThumbnail = PixivWallpaperSource.Companion::isImageUrl
    )

    suspend fun suggestPixivTags(query: String, limit: Int = 10): PixivTagSuggestionResult =
        withContext(Dispatchers.Default) { tagSearch.suggestPixivTags(query, limit) }

    fun observePixivTagSuggestions(
        inputs: Flow<PixivTagInput>,
        limit: Int = 10
    ): Flow<PixivTagSuggestionResult> =
        tagSearch.observePixivTagSuggestions(inputs, limit).flowOn(Dispatchers.Default)

    suspend fun searchWallpapers(
        selectedTags: List<String> = emptyList(),
        rawQuery: String = ""
    ): PixivWallpaperSearchResult =
        withContext(Dispatchers.Default) { tagSearch.searchWallpapers(selectedTags, rawQuery) }

    // -------------------------------------------------------------------------
    // Author Fuzzy Search & Author Profile
    // -------------------------------------------------------------------------

    suspend fun searchAuthors(keyword: String, page: Int = 1): PixivAuthorSearchResult = withContext(Dispatchers.IO) {
        val json = source.searchUsers(keyword, page)
        val arr = json.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val samples = buildList {
                    val s = obj.optJSONArray("samples")
                    if (s != null) {
                        for (j in 0 until s.length()) add(s.optString(j))
                    }
                }
                add(
                    PixivAuthorSummary(
                        userId = obj.optString("userId"),
                        name = obj.optString("name"),
                        avatarUrl = obj.optString("avatar"),
                        comment = obj.optString("comment"),
                        sampleThumbs = samples
                    )
                )
            }
        }
        PixivAuthorSearchResult(items = items, hasMore = json.optBoolean("hasMore", false))
    }

    suspend fun fetchAuthorProfile(userId: String): PixivAuthorProfile = withContext(Dispatchers.IO) {
        val profile = source.userProfile(userId)
        val (illustIds, novelIds) = source.userAllWorkIds(userId)
        PixivAuthorProfile(
            userId = userId,
            name = profile.optString("name"),
            avatarUrl = profile.optString("avatar"),
            backgroundUrl = profile.optString("background"),
            comment = profile.optString("comment"),
            following = profile.optInt("following", 0),
            illustIds = illustIds,
            novelIds = novelIds
        )
    }

    suspend fun fetchAuthorIllusts(userId: String, ids: List<String>): List<PixivWallpaperCandidate> =
        withContext(Dispatchers.IO) {
            val arr = source.userIllusts(userId, ids)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tags = parseStringArray(obj.optJSONArray("tags"))
                    val bookmarked = obj.optBoolean("bookmarked", false)
                    val bookmarkId = obj.optString("bookmarkId").takeIf(String::isNotBlank)
                    val artwork = PixivArtwork(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        artist = obj.optString("artist"),
                        width = obj.optInt("width"),
                        height = obj.optInt("height"),
                        thumbUrl = obj.optString("thumb"),
                        tags = tags,
                        artistId = obj.optString("userId").ifBlank { userId },
                        bookmarked = bookmarked,
                        bookmarkId = bookmarkId
                    )
                    add(
                        PixivWallpaperCandidate(
                            artwork = artwork,
                            pageCount = obj.optInt("pageCount", 1).takeIf { it > 0 },
                            bookmarked = bookmarked
                        )
                    )
                }
            }
        }

    suspend fun fetchAuthorNovels(userId: String, ids: List<String>): List<PixivNovel> =
        withContext(Dispatchers.IO) {
            parseNovels(source.userNovels(userId, ids))
        }

    // -------------------------------------------------------------------------
    // Novels Search, Bookmarks & Reader
    // -------------------------------------------------------------------------

    suspend fun searchNovels(keyword: String, page: Int = 1): PixivNovelPageResult = withContext(Dispatchers.IO) {
        val json = source.searchNovels(keyword, page)
        val items = parseNovels(json.optJSONArray("items"))
        PixivNovelPageResult(
            items = items,
            nextOffset = page + 1,
            hasMore = json.optBoolean("hasMore", false)
        )
    }

    suspend fun fetchNovelBookmarks(query: BookmarkQuery, offset: Int): PixivNovelPageResult =
        withContext(Dispatchers.IO) {
            val json = source.novelBookmarks(rest = query.rest, tag = query.tag, offset = offset)
            val items = parseNovels(json.optJSONArray("items"))
            PixivNovelPageResult(
                items = items,
                nextOffset = json.optInt("next", offset + items.size),
                hasMore = json.optBoolean("more", false)
            )
        }

    suspend fun fetchNovelDetail(id: String): PixivNovelDetail = withContext(Dispatchers.IO) {
        val json = source.novelDetail(id)
        PixivNovelDetail(
            id = json.optString("id"),
            title = json.optString("title"),
            artist = json.optString("artist"),
            artistId = json.optString("userId"),
            description = json.optString("description"),
            content = json.optString("content"),
            coverUrl = json.optString("coverUrl"),
            textCount = json.optInt("textCount"),
            tags = parseStringArray(json.optJSONArray("tags")),
            bookmarked = json.optBoolean("bookmarked", false),
            bookmarkId = json.optString("bookmarkId").takeIf(String::isNotBlank)
        )
    }

    // -------------------------------------------------------------------------
    // Direct Bookmark & Unbookmark
    // -------------------------------------------------------------------------

    suspend fun bookmarkArtwork(id: String, privateBookmark: Boolean = false): String? =
        withContext(Dispatchers.IO) { source.bookmarkIllust(id, if (privateBookmark) 1 else 0) }

    suspend fun unbookmarkArtwork(id: String, bookmarkId: String? = null) =
        withContext(Dispatchers.IO) { source.unbookmarkIllust(id, bookmarkId) }

    suspend fun bookmarkNovel(id: String, privateBookmark: Boolean = false): String? =
        withContext(Dispatchers.IO) { source.bookmarkNovel(id, if (privateBookmark) 1 else 0) }

    suspend fun unbookmarkNovel(id: String, bookmarkId: String? = null) =
        withContext(Dispatchers.IO) { source.unbookmarkNovel(id, bookmarkId) }

    // -------------------------------------------------------------------------
    // Image Cache (Thumbnail / Preview / Original)
    // -------------------------------------------------------------------------

    private enum class ImageTier { THUMB, PREVIEW, ORIGINAL }
    private data class ImageKey(val url: String, val tier: ImageTier)

    private val thumbCacheBytes = ((Runtime.getRuntime().maxMemory() / 8L)
        .coerceIn(16L * 1024L * 1024L, 40L * 1024L * 1024L)).toInt()
    private val originalCacheBytes = ((Runtime.getRuntime().maxMemory() / 10L)
        .coerceIn(12L * 1024L * 1024L, 24L * 1024L * 1024L)).toInt()

    private val bitmapCache = object : LruCache<ImageKey, Bitmap>(thumbCacheBytes) {
        override fun sizeOf(key: ImageKey, value: Bitmap): Int = value.allocationByteCount
    }
    private val originalBitmapCache = object : LruCache<ImageKey, Bitmap>(originalCacheBytes) {
        override fun sizeOf(key: ImageKey, value: Bitmap): Int = value.allocationByteCount
    }
    private val imageSlots = Semaphore(3)
    private val imageLocks = List(32) { Mutex() }
    private val cacheLock = Any()
    private var cacheGeneration = 0

    private fun cacheFor(tier: ImageTier): LruCache<ImageKey, Bitmap> =
        if (tier == ImageTier.ORIGINAL) originalBitmapCache else bitmapCache

    fun cachedBitmap(url: String, preview: Boolean = false): Bitmap? =
        bitmapCache.get(ImageKey(url, if (preview) ImageTier.PREVIEW else ImageTier.THUMB))

    fun cachedOriginalBitmap(url: String): Bitmap? =
        originalBitmapCache.get(ImageKey(url, ImageTier.ORIGINAL))

    fun evictAll() = synchronized(cacheLock) {
        cacheGeneration++
        bitmapCache.evictAll()
        originalBitmapCache.evictAll()
        tagSearch.clear()
        source.clearSession()
    }

    suspend fun fetchBookmarks(query: BookmarkQuery, offset: Int): BookmarkPageResult = withContext(Dispatchers.IO) {
        val uri = Uri.Builder()
            .scheme("https")
            .authority("appassets.androidplatform.net")
            .path("/api/bookmarks")
            .appendQueryParameter("rest", query.rest)
            .appendQueryParameter("tag", query.tag)
            .appendQueryParameter("user", query.userId)
            .appendQueryParameter("offset", offset.toString())
            .build()
        val json = source.bookmarks(uri)
        val arr = json.optJSONArray("items")
        val items = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        PixivArtwork(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            artist = obj.optString("artist"),
                            width = obj.optInt("width"),
                            height = obj.optInt("height"),
                            thumbUrl = obj.optString("thumb"),
                            tags = parseStringArray(obj.optJSONArray("tags")),
                            artistId = obj.optString("userId"),
                            bookmarked = obj.optBoolean("bookmarked", true),
                            bookmarkId = obj.optString("bookmarkId").takeIf(String::isNotBlank)
                        )
                    )
                }
            }
        }
        BookmarkPageResult(
            items = items,
            nextOffset = json.optInt("next", offset + items.size),
            hasMore = json.optBoolean("more", false)
        )
    }

    suspend fun fetchPages(id: String): List<ArtworkPageItem> = withContext(Dispatchers.IO) {
        val arr = source.pages(id).optJSONArray("pages") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val preview = obj.optString("preview")
                val original = obj.optString("original").ifBlank { preview }
                add(ArtworkPageItem(obj.optInt("index"), preview, original))
            }
        }
    }

    suspend fun fetchDetail(id: String): ArtworkDetailInfo = withContext(Dispatchers.IO) {
        val json = source.detail(id)
        ArtworkDetailInfo(
            caption = json.optString("caption"),
            tags = parseStringArray(json.optJSONArray("tags")),
            width = json.optInt("width"),
            height = json.optInt("height"),
            artistId = json.optString("userId"),
            artist = json.optString("artist"),
            bookmarked = json.optBoolean("bookmarked", false),
            bookmarkId = json.optString("bookmarkId").takeIf(String::isNotBlank)
        )
    }

    suspend fun loadImage(url: String, preview: Boolean = false): Bitmap? =
        loadBitmapInternal(
            url = url,
            tier = if (preview) ImageTier.PREVIEW else ImageTier.THUMB,
            maxBytes = MAX_PREVIEW_BYTES,
            maxSide = if (preview) 1600 else 768
        )

    /** Loads the original full-resolution Pixiv image for search & gallery preview (bounded safely against OOM). */
    suspend fun loadOriginalPreview(url: String): Bitmap? =
        loadBitmapInternal(
            url = url,
            tier = ImageTier.ORIGINAL,
            maxBytes = MAX_ORIGINAL_BYTES,
            maxSide = 2560
        )

    private suspend fun loadBitmapInternal(
        url: String,
        tier: ImageTier,
        maxBytes: Int,
        maxSide: Int
    ): Bitmap? {
        if (url.isBlank()) return null
        val key = ImageKey(url, tier)
        val targetCache = cacheFor(tier)
        val generation = synchronized(cacheLock) {
            targetCache.get(key)?.let { return it }
            cacheGeneration
        }
        val lock = imageLocks[(key.hashCode() and Int.MAX_VALUE) % imageLocks.size]
        return lock.withLock {
            imageSlots.withPermit {
                val cached = synchronized(cacheLock) {
                    if (generation != cacheGeneration) return@withPermit null
                    targetCache.get(key)
                }
                if (cached != null) return@withPermit cached
                withContext(Dispatchers.IO) {
                    try {
                        val out = ByteArrayOutputStream()
                        source.copyMedia(url, out, maxBytes)
                        val bytes = out.toByteArray()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
                        val bitmap = BitmapFactory.decodeByteArray(
                            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
                        ) ?: return@withContext null
                        bitmap.prepareToDraw()
                        synchronized(cacheLock) {
                            if (generation != cacheGeneration) {
                                bitmap.recycle()
                                null
                            } else {
                                targetCache.put(key, bitmap)
                                bitmap
                            }
                        }
                    } catch (err: CancellationException) {
                        throw err
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }
    }

    suspend fun applyAsWallpaper(
        id: String,
        pageIndex: Int,
        title: String,
        artist: String = "",
        artistId: String = ""
    ) = withContext(Dispatchers.IO) {
        val originalUrl = source.original(id, pageIndex)
        val downloaded = File.createTempFile("pixiv-download-", ".img", context.cacheDir)
        val staged = File.createTempFile("pixiv-wallpaper-", ".img", context.cacheDir)
        try {
            downloaded.outputStream().use { source.copyImage(originalUrl, it, MAX_ORIGINAL_BYTES) }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(downloaded.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw WallpaperRequestError(422, "无法解码这张原图。")
            }
            var sample = 1
            while (bounds.outWidth / sample > 3072 || bounds.outHeight / sample > 3072 ||
                (bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > 5_000_000
            ) {
                sample *= 2
            }
            val bitmap = BitmapFactory.decodeFile(
                downloaded.path,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: throw WallpaperRequestError(422, "无法解码这张原图。")
            try {
                val color = WallpaperPalette.extract(bitmap)
                staged.outputStream().use { output ->
                    val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (!bitmap.compress(format, 94, output)) throw IOException("无法编码壁纸")
                }
                library.save(
                    staged = staged,
                    key = "p-$id-$pageIndex",
                    title = title.ifBlank { "Pixiv $id" },
                    color = color,
                    artworkId = id,
                    artist = artist,
                    artistId = artistId
                )
            } finally {
                bitmap.recycle()
            }
        } finally {
            downloaded.delete()
            staged.delete()
        }
    }

    private fun parseNovels(arr: JSONArray?): List<PixivNovel> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    PixivNovel(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        artist = obj.optString("artist"),
                        artistId = obj.optString("userId"),
                        description = obj.optString("description"),
                        coverUrl = obj.optString("coverUrl"),
                        textCount = obj.optInt("textCount"),
                        tags = parseStringArray(obj.optJSONArray("tags")),
                        bookmarked = obj.optBoolean("bookmarked", false),
                        bookmarkId = obj.optString("bookmarkId").takeIf(String::isNotBlank)
                    )
                )
            }
        }
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val value = arr.optString(i)
                if (value.isNotBlank()) add(value)
            }
        }
    }

    companion object {
        private const val MAX_PREVIEW_BYTES = 5 * 1024 * 1024
        private const val MAX_ORIGINAL_BYTES = 32 * 1024 * 1024
    }
}
