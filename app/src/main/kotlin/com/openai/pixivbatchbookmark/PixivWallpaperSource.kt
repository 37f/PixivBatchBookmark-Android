package com.openai.pixivbatchbookmark

import android.net.Uri
import android.webkit.CookieManager
import com.openai.pixivbatchbookmark.ui.collection.PixivSearchException
import com.openai.pixivbatchbookmark.ui.collection.PixivSearchFailure
import com.openai.pixivbatchbookmark.ui.collection.PixivSearchFailureKind
import com.openai.pixivbatchbookmark.ui.collection.PixivTagMatch
import com.openai.pixivbatchbookmark.ui.collection.PixivTagSearchApi
import com.openai.pixivbatchbookmark.ui.collection.PixivTagWire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class PixivWallpaperSource(private val userAgent: String) : PixivTagSearchApi {
    private data class Session(val cookie: String, val userId: String)

    private var verifiedSession: Session? = null
    private var cachedCsrfSession: Session? = null
    private var cachedCsrfToken: String? = null

    @Synchronized
    fun clearSession() {
        verifiedSession = null
        cachedCsrfSession = null
        cachedCsrfToken = null
    }

    fun bookmarks(request: Uri): JSONObject {
        val session = session()
        val requestedUser = request.getQueryParameter("user")
        if (!requestedUser.isNullOrEmpty() && requestedUser != session.userId) {
            throw WallpaperRequestError(400, "请粘贴当前登录账号自己的 Pixiv 收藏页链接。")
        }
        val rest = request.getQueryParameter("rest") ?: "show"
        val tag = request.getQueryParameter("tag").orEmpty()
        val offset = request.getQueryParameter("offset")?.toIntOrNull() ?: -1
        if (rest != "show" && rest != "hide" || tag.length > 255 || offset < 0 || offset > Int.MAX_VALUE - PAGE_SIZE) {
            throw WallpaperRequestError(400, "收藏筛选条件无效。")
        }

        val path = "/ajax/user/${session.userId}/illusts/bookmarks"
        val url = Uri.parse(PIXIV + path).buildUpon()
            .appendQueryParameter("rest", rest)
            .appendQueryParameter("tag", tag)
            .appendQueryParameter("offset", offset.toString())
            .appendQueryParameter("limit", PAGE_SIZE.toString())
            .appendQueryParameter("lang", "zh")
            .build().toString()
        val body = jsonBody(url, session) as? JSONObject ?: throw invalidResponse()
        val works = body.optJSONArray("works") ?: throw invalidResponse()
        val items = JSONArray()
        for (index in 0 until works.length()) {
            val work = works.optJSONObject(index) ?: continue
            val id = work.optString("id")
            // Animated illustrations and deleted or masked entries have no usable static source.
            if (!ID.matches(id) || work.optInt("illustType", -1) !in 0..1 || work.optBoolean("isMasked")) continue
            val image = work.optString("url").takeIf(::isImageUrl) ?: continue
            val bookmarkId = work.optJSONObject("bookmarkData")?.optString("id").orEmpty()
            items.put(
                JSONObject().put("id", id)
                    .put("title", work.optString("title").take(250))
                    .put("artist", work.optString("userName").take(250))
                    .put("userId", work.optString("userId").take(32))
                    .put("width", work.optInt("width", 0))
                    .put("height", work.optInt("height", 0))
                    .put("pageCount", work.optInt("pageCount", 1))
                    .put("tags", work.optJSONArray("tags") ?: JSONArray())
                    .put("thumb", image)
                    .put("bookmarked", true)
                    .put("bookmarkId", bookmarkId)
            )
        }

        val next = offset + works.length()
        val total = body.optInt("total", -1)
        val more = works.length() > 0 && if (total >= 0) next < total else works.length() >= PAGE_SIZE
        return JSONObject().put("items", items).put("next", next).put("more", more)
    }

    fun pages(id: String): JSONObject {
        val pages = PixivTagWire.previewPages(artworkPages(id), ::isImageUrl)
        if (pages.length() == 0) throw WallpaperRequestError(404, "这幅作品没有可用的静态图片。")
        return JSONObject().put("pages", pages)
    }

    fun detail(id: String): JSONObject {
        if (!ID.matches(id)) throw WallpaperRequestError(400, "作品 ID 无效。")
        val data = jsonBody("$PIXIV/ajax/illust/$id?lang=zh", session()) as? JSONObject
            ?: throw invalidResponse()
        val rawTags = data.optJSONObject("tags")?.optJSONArray("tags") ?: JSONArray()
        val tags = JSONArray()
        for (index in 0 until minOf(30, rawTags.length())) {
            rawTags.optJSONObject(index)?.optString("tag")?.take(90)?.let(tags::put)
        }
        val caption = android.text.Html.fromHtml(
            data.optString("description").take(4096),
            android.text.Html.FROM_HTML_MODE_COMPACT
        ).toString().trim().take(1000)
        val bookmarkObj = data.optJSONObject("bookmarkData")
        return JSONObject()
            .put("tags", tags)
            .put("caption", caption)
            .put("width", data.optInt("width"))
            .put("height", data.optInt("height"))
            .put("userId", data.optString("userId").take(32))
            .put("artist", data.optString("userName").take(250))
            .put("bookmarked", bookmarkObj != null)
            .put("bookmarkId", bookmarkObj?.optString("id").orEmpty())
    }

    fun original(id: String, page: Int): String {
        return artworkPages(id).optJSONObject(page)?.optJSONObject("urls")
            ?.optString("original")?.takeIf(::isImageUrl)
            ?: throw WallpaperRequestError(404, "这张原图不可用，请换一张。")
    }

    fun copyImage(url: String, output: OutputStream, limit: Int): String {
        if (!isImageUrl(url)) throw WallpaperRequestError(400, "图片地址无效。")
        return copyVerifiedMedia(url, output, limit)
    }

    /** Downloads verified Pixiv media including artwork images, author avatars, and novel covers. */
    fun copyMedia(url: String, output: OutputStream, limit: Int): String {
        if (!isMediaUrl(url)) throw WallpaperRequestError(400, "媒体地址无效。")
        return copyVerifiedMedia(url, output, limit)
    }

    private fun copyVerifiedMedia(url: String, output: OutputStream, limit: Int): String {
        return download(url, null) { connection ->
            val mime = connection.contentType?.substringBefore(';')
            if (mime !in IMAGE_TYPES) throw WallpaperRequestError(502, "Pixiv 返回的图片格式不可用。")
            if (connection.contentLength > limit) throw imageTooLarge()
            connection.inputStream.use { copyBounded(it, output, limit) }
            mime!!
        }
    }

    // -------------------------------------------------------------------------
    // Author Fuzzy Search & Author Profile (Illusts + Novels)
    // -------------------------------------------------------------------------

    fun searchUsers(keyword: String, page: Int = 1): JSONObject {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty() || trimmed.length > 128) throw WallpaperRequestError(400, "请输入有效的作者名称。")
        val session = currentSession()
        val encoded = PixivTagWire.encode(trimmed)
        val url = "$PIXIV/ajax/search/users/$encoded?nick=$encoded&s_mode=s_usr&p=${page.coerceAtLeast(1)}&lang=zh"
        val items = JSONArray()
        var hasMore = false

        val primaryBody = try {
            if (session != null) jsonBody(url, session) as? JSONObject else jsonBodyOptional(url) as? JSONObject
        } catch (err: WallpaperRequestError) {
            if (err.status == 401 || err.status == 403 || err.status == 429) throw err
            null
        }

        if (primaryBody != null) {
            val usersArr = primaryBody.optJSONArray("users")
                ?: primaryBody.optJSONObject("users")?.optJSONArray("data")
                ?: primaryBody.optJSONArray("user")
            if (usersArr != null) {
                for (i in 0 until usersArr.length()) {
                    val u = usersArr.optJSONObject(i) ?: continue
                    val uid = u.optString("userId").ifBlank { u.optString("id") }
                    if (!ID.matches(uid)) continue
                    val avatar = listOf(
                        u.optString("imageBig"),
                        u.optString("image"),
                        u.optString("profileImg")
                    ).firstOrNull(::isMediaUrl).orEmpty()
                    val sampleThumbs = JSONArray()
                    val illusts = u.optJSONArray("illusts")
                    if (illusts != null) {
                        for (j in 0 until minOf(3, illusts.length())) {
                            val t = illusts.optJSONObject(j)?.optString("url").orEmpty()
                            if (isMediaUrl(t)) sampleThumbs.put(t)
                        }
                    }
                    items.put(
                        JSONObject()
                            .put("userId", uid)
                            .put("name", u.optString("userName").ifBlank { u.optString("name") }.take(120))
                            .put("avatar", avatar)
                            .put("comment", stripHtml(u.optString("comment")).take(220))
                            .put("samples", sampleThumbs)
                    )
                }
                val total = primaryBody.optInt("total", -1)
                hasMore = usersArr.length() >= 10 && (total < 0 || page * usersArr.length() < total)
            }
        }

        // Fallback: if /ajax/search/users returned empty on this page=1, extract fuzzy-matching authors from illust search
        if (items.length() == 0 && page == 1) {
            val fallbackPath = PixivTagWire.illustrationsPath(trimmed, PixivTagMatch.FUZZY, 1)
            val fallbackBody = try {
                val raw = if (session != null) jsonBody(PIXIV + fallbackPath, session) else jsonBodyOptional(PIXIV + fallbackPath)
                raw as? JSONObject
            } catch (_: Exception) { null }
            val rows = fallbackBody?.optJSONObject("illust")?.optJSONArray("data")
                ?: fallbackBody?.optJSONObject("illustManga")?.optJSONArray("data")
            val seen = HashSet<String>()
            val needle = trimmed.lowercase()
            if (rows != null) {
                for (i in 0 until rows.length()) {
                    val w = rows.optJSONObject(i) ?: continue
                    val uid = w.optString("userId")
                    val name = w.optString("userName")
                    if (!ID.matches(uid) || !seen.add(uid)) continue
                    val avatar = w.optString("profileImageUrl").takeIf(::isMediaUrl).orEmpty()
                    val sample = JSONArray().apply {
                        val thumb = w.optString("url")
                        if (isMediaUrl(thumb)) put(thumb)
                    }
                    // Prefer name matches first, then related authors
                    if (name.lowercase().contains(needle) || items.length() < 12) {
                        items.put(
                            JSONObject()
                                .put("userId", uid)
                                .put("name", name.take(120))
                                .put("avatar", avatar)
                                .put("comment", "")
                                .put("samples", sample)
                        )
                    }
                }
            }
        }

        return JSONObject().put("items", items).put("hasMore", hasMore)
    }

    fun userProfile(userId: String): JSONObject {
        if (!ID.matches(userId)) throw WallpaperRequestError(400, "作者 ID 无效。")
        val session = currentSession()
        val url = "$PIXIV/ajax/user/$userId?full=1&lang=zh"
        val body = (if (session != null) jsonBody(url, session) else jsonBodyOptional(url)) as? JSONObject
            ?: throw invalidResponse()
        val avatar = listOf(body.optString("imageBig"), body.optString("image")).firstOrNull(::isMediaUrl).orEmpty()
        val background = body.optJSONObject("background")?.optString("url").orEmpty().takeIf(::isMediaUrl).orEmpty()
        return JSONObject()
            .put("userId", userId)
            .put("name", body.optString("name").take(120))
            .put("avatar", avatar)
            .put("background", background)
            .put("comment", stripHtml(body.optString("comment")).take(600))
            .put("following", body.optInt("following", 0))
    }

    fun userAllWorkIds(userId: String): Pair<List<String>, List<String>> {
        if (!ID.matches(userId)) throw WallpaperRequestError(400, "作者 ID 无效。")
        val session = currentSession()
        val url = "$PIXIV/ajax/user/$userId/profile/all?lang=zh"
        val body = (if (session != null) jsonBody(url, session) else jsonBodyOptional(url)) as? JSONObject
            ?: throw invalidResponse()
        val illustIds = extractSortedIds(body.optJSONObject("illusts"))
        val novelIds = extractSortedIds(body.optJSONObject("novels"))
        return illustIds to novelIds
    }

    fun userIllusts(userId: String, ids: List<String>): JSONArray {
        if (!ID.matches(userId) || ids.isEmpty()) return JSONArray()
        val session = currentSession()
        val builder = Uri.parse("$PIXIV/ajax/user/$userId/profile/illusts").buildUpon()
        ids.take(24).forEach { if (ID.matches(it)) builder.appendQueryParameter("ids[]", it) }
        builder.appendQueryParameter("work_category", "illust")
        builder.appendQueryParameter("is_first_page", "1")
        builder.appendQueryParameter("lang", "zh")
        val body = (if (session != null) jsonBody(builder.build().toString(), session) else jsonBodyOptional(builder.build().toString())) as? JSONObject
            ?: throw invalidResponse()
        val worksObj = body.optJSONObject("works") ?: return JSONArray()
        val items = JSONArray()
        for (id in ids) {
            val work = worksObj.optJSONObject(id) ?: continue
            if (work.optInt("illustType", -1) !in 0..1 || work.optBoolean("isMasked") || work.optInt("xRestrict", 0) != 0) continue
            val image = work.optString("url").takeIf(::isImageUrl) ?: continue
            val bookmarkObj = work.optJSONObject("bookmarkData")
            items.put(
                JSONObject()
                    .put("id", id)
                    .put("title", work.optString("title").take(250))
                    .put("artist", work.optString("userName").take(250))
                    .put("userId", work.optString("userId").ifBlank { userId })
                    .put("width", work.optInt("width", 0))
                    .put("height", work.optInt("height", 0))
                    .put("pageCount", work.optInt("pageCount", 1))
                    .put("tags", work.optJSONArray("tags") ?: JSONArray())
                    .put("thumb", image)
                    .put("bookmarked", bookmarkObj != null)
                    .put("bookmarkId", bookmarkObj?.optString("id").orEmpty())
            )
        }
        return items
    }

    fun userNovels(userId: String, ids: List<String>): JSONArray {
        if (!ID.matches(userId) || ids.isEmpty()) return JSONArray()
        val session = currentSession()
        val builder = Uri.parse("$PIXIV/ajax/user/$userId/profile/novels").buildUpon()
        ids.take(24).forEach { if (ID.matches(it)) builder.appendQueryParameter("ids[]", it) }
        builder.appendQueryParameter("lang", "zh")
        val body = (if (session != null) jsonBody(builder.build().toString(), session) else jsonBodyOptional(builder.build().toString())) as? JSONObject
            ?: throw invalidResponse()
        val worksObj = body.optJSONObject("works") ?: return JSONArray()
        val items = JSONArray()
        for (id in ids) {
            val work = worksObj.optJSONObject(id) ?: continue
            parseNovelSummary(work, fallbackUserId = userId)?.let(items::put)
        }
        return items
    }

    // -------------------------------------------------------------------------
    // Novels Search, Bookmarks & Reader Detail
    // -------------------------------------------------------------------------

    fun searchNovels(keyword: String, page: Int = 1): JSONObject {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty() || trimmed.length > 128) throw WallpaperRequestError(400, "请输入有效的小说搜索关键词。")
        val session = currentSession()
        val encoded = PixivTagWire.encode(trimmed)
        val url = "$PIXIV/ajax/search/novels/$encoded?word=$encoded&order=date_d&mode=safe&p=${page.coerceAtLeast(1)}&s_mode=s_tag&lang=zh"
        val body = (if (session != null) jsonBody(url, session) else jsonBodyOptional(url)) as? JSONObject
            ?: throw invalidResponse()
        val block = body.optJSONObject("novel") ?: throw invalidResponse()
        val data = block.optJSONArray("data") ?: JSONArray()
        val items = JSONArray()
        for (i in 0 until data.length()) {
            val work = data.optJSONObject(i) ?: continue
            parseNovelSummary(work)?.let(items::put)
        }
        val total = block.optInt("total", -1)
        val hasMore = data.length() > 0 && if (total >= 0) page * data.length() < total else data.length() >= 20
        return JSONObject().put("items", items).put("hasMore", hasMore).put("total", total)
    }

    fun novelBookmarks(rest: String = "show", tag: String = "", offset: Int = 0): JSONObject {
        val session = session()
        val safeRest = if (rest == "hide") "hide" else "show"
        val url = Uri.parse("$PIXIV/ajax/user/${session.userId}/novels/bookmarks").buildUpon()
            .appendQueryParameter("rest", safeRest)
            .appendQueryParameter("tag", tag)
            .appendQueryParameter("offset", offset.coerceAtLeast(0).toString())
            .appendQueryParameter("limit", PAGE_SIZE.toString())
            .appendQueryParameter("lang", "zh")
            .build().toString()
        val body = jsonBody(url, session) as? JSONObject ?: throw invalidResponse()
        val works = body.optJSONArray("works") ?: throw invalidResponse()
        val items = JSONArray()
        for (i in 0 until works.length()) {
            val work = works.optJSONObject(i) ?: continue
            parseNovelSummary(work, forceBookmarked = true)?.let(items::put)
        }
        val next = offset + works.length()
        val total = body.optInt("total", -1)
        val more = works.length() > 0 && if (total >= 0) next < total else works.length() >= PAGE_SIZE
        return JSONObject().put("items", items).put("next", next).put("more", more)
    }

    fun novelDetail(id: String): JSONObject {
        if (!ID.matches(id)) throw WallpaperRequestError(400, "小说 ID 无效。")
        val session = currentSession()
        val url = "$PIXIV/ajax/novel/$id?lang=zh"
        val body = (if (session != null) jsonBody(url, session) else jsonBodyOptional(url)) as? JSONObject
            ?: throw invalidResponse()
        val rawTags = body.optJSONObject("tags")?.optJSONArray("tags") ?: JSONArray()
        val tags = JSONArray()
        for (i in 0 until minOf(30, rawTags.length())) {
            rawTags.optJSONObject(i)?.optString("tag")?.take(80)?.let(tags::put)
        }
        val bookmarkObj = body.optJSONObject("bookmarkData")
        val cover = body.optString("coverUrl").takeIf(::isMediaUrl).orEmpty()
        return JSONObject()
            .put("id", id)
            .put("title", body.optString("title").take(250))
            .put("artist", body.optString("userName").take(120))
            .put("userId", body.optString("userId").take(32))
            .put("description", stripHtml(body.optString("description")).take(1200))
            .put("content", body.optString("content"))
            .put("coverUrl", cover)
            .put("textCount", body.optInt("characterCount", body.optString("content").length))
            .put("tags", tags)
            .put("bookmarked", bookmarkObj != null)
            .put("bookmarkId", bookmarkObj?.optString("id").orEmpty())
    }

    // -------------------------------------------------------------------------
    // Bookmark & Unbookmark (Illustrations & Novels) via CSRF Token
    // -------------------------------------------------------------------------

    fun bookmarkIllust(illustId: String, restrict: Int = 0): String? {
        if (!ID.matches(illustId)) throw WallpaperRequestError(400, "作品 ID 无效。")
        val session = session()
        val payload = JSONObject()
            .put("illust_id", illustId)
            .put("restrict", if (restrict == 1) 1 else 0)
            .put("comment", "")
            .put("tags", JSONArray())
        val body = postJson("$PIXIV/ajax/illusts/bookmarks/add", session, payload)
        return (body as? JSONObject)?.optString("last_bookmark_id")?.takeIf(String::isNotBlank)
    }

    fun unbookmarkIllust(illustId: String, bookmarkId: String? = null) {
        if (!ID.matches(illustId)) throw WallpaperRequestError(400, "作品 ID 无效。")
        val session = session()
        val resolvedBookmarkId = bookmarkId?.takeIf(String::isNotBlank) ?: run {
            val info = detail(illustId)
            info.optString("bookmarkId").takeIf(String::isNotBlank)
        } ?: return
        val form = "bookmark_id=${URLEncoder.encode(resolvedBookmarkId, "UTF-8")}"
        postForm("$PIXIV/ajax/illusts/bookmarks/delete", session, form)
    }

    fun bookmarkNovel(novelId: String, restrict: Int = 0): String? {
        if (!ID.matches(novelId)) throw WallpaperRequestError(400, "小说 ID 无效。")
        val session = session()
        val payload = JSONObject()
            .put("novel_id", novelId)
            .put("restrict", if (restrict == 1) 1 else 0)
            .put("comment", "")
            .put("tags", JSONArray())
        val body = postJson("$PIXIV/ajax/novels/bookmarks/add", session, payload)
        return (body as? JSONObject)?.optString("last_bookmark_id")?.takeIf(String::isNotBlank)
            ?: (body as? String)?.takeIf(String::isNotBlank)
    }

    fun unbookmarkNovel(novelId: String, bookmarkId: String? = null) {
        if (!ID.matches(novelId)) throw WallpaperRequestError(400, "小说 ID 无效。")
        val session = session()
        val resolvedBookmarkId = bookmarkId?.takeIf(String::isNotBlank) ?: run {
            val info = novelDetail(novelId)
            info.optString("bookmarkId").takeIf(String::isNotBlank)
        } ?: return
        val encoded = URLEncoder.encode(resolvedBookmarkId, "UTF-8")
        postForm("$PIXIV/ajax/novels/bookmarks/delete", session, "del=1&book_id=$encoded")
    }

    @Synchronized
    private fun csrfToken(session: Session): String {
        if (cachedCsrfSession == session && !cachedCsrfToken.isNullOrBlank()) {
            return cachedCsrfToken!!
        }
        val html = download("$PIXIV/", session) { connection ->
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { copyBounded(it, bytes, 2 * 1024 * 1024) }
            bytes.toString("UTF-8")
        }
        val token = CSRF_TOKEN_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: CSRF_ESCAPED_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: throw WallpaperRequestError(401, "无法获取 Pixiv 安全令牌，请重新登录。")
        cachedCsrfSession = session
        cachedCsrfToken = token
        return token
    }

    private fun postJson(url: String, session: Session, payload: JSONObject): Any? {
        val token = csrfToken(session)
        return sendPost(url, session, token, "application/json; charset=utf-8", payload.toString())
    }

    private fun postForm(url: String, session: Session, formBody: String): Any? {
        val token = csrfToken(session)
        return sendPost(url, session, token, "application/x-www-form-urlencoded; charset=utf-8", formBody)
    }

    private fun sendPost(url: String, session: Session, token: String, contentType: String, bodyStr: String): Any? {
        val connection = openConnection(url, session, json = true).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("X-csrf-token", token)
        }
        try {
            val bytes = bodyStr.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status == 401 || status == 403) {
                cachedCsrfToken = null
                throw loginRequired()
            }
            if (status == 429) throw WallpaperRequestError(429, "Pixiv 请求过于频繁，请稍后重试。")
            if (status !in 200..299) throw WallpaperRequestError(502, "Pixiv 操作失败（HTTP $status）。")
            val result = try {
                readJson(connection)
            } catch (_: JSONException) {
                return null
            }
            if (result.optBoolean("error", false)) {
                val msg = result.optString("message")
                if (LOGIN_MESSAGE.containsMatchIn(msg)) throw loginRequired()
                throw WallpaperRequestError(502, msg.ifBlank { "Pixiv 收藏操作未成功，请稍后重试。" })
            }
            return result.opt("body")
        } finally {
            connection.disconnect()
        }
    }

    private fun parseNovelSummary(
        work: JSONObject,
        fallbackUserId: String = "",
        forceBookmarked: Boolean = false
    ): JSONObject? {
        val id = work.optString("id")
        if (!ID.matches(id) || work.optBoolean("isMasked") || work.optInt("xRestrict", 0) != 0) return null
        val bookmarkObj = work.optJSONObject("bookmarkData")
        val cover = work.optString("url").takeIf(::isMediaUrl).orEmpty()
        return JSONObject()
            .put("id", id)
            .put("title", work.optString("title").take(250))
            .put("artist", work.optString("userName").take(120))
            .put("userId", work.optString("userId").ifBlank { fallbackUserId }.take(32))
            .put("description", stripHtml(work.optString("description")).take(260))
            .put("coverUrl", cover)
            .put("textCount", work.optInt("textCount", work.optInt("characterCount", 0)))
            .put("tags", work.optJSONArray("tags") ?: JSONArray())
            .put("bookmarked", forceBookmarked || bookmarkObj != null || work.optBoolean("isBookmarked", false))
            .put("bookmarkId", bookmarkObj?.optString("id").orEmpty())
    }

    private fun extractSortedIds(obj: JSONObject?): List<String> {
        if (obj == null) return emptyList()
        val ids = mutableListOf<String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            if (ID.matches(k)) ids.add(k)
        }
        return ids.sortedByDescending { it.toLongOrNull() ?: 0L }
    }

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            android.text.Html.fromHtml(raw.take(4096), android.text.Html.FROM_HTML_MODE_COMPACT).toString().trim()
        } catch (_: Exception) {
            raw.replace(Regex("<[^>]+>"), " ").trim()
        }
    }

    private fun artworkPages(id: String): JSONArray {
        if (!ID.matches(id)) throw WallpaperRequestError(400, "作品 ID 无效。")
        val session = currentSession()
        val url = "$PIXIV/ajax/illust/$id/pages?lang=zh"
        return (if (session != null) jsonBody(url, session) else jsonBodyOptional(url)) as? JSONArray
            ?: throw invalidResponse()
    }

    private fun currentSession(): Session? {
        val cookies = CookieManager.getInstance().getCookie("$PIXIV/").orEmpty()
        val cookie = cookies.split(';').map(String::trim).firstOrNull { it.startsWith("PHPSESSID=") }
            ?: return null
        val id = SESSION.matchEntire(cookie)?.groupValues?.get(1) ?: return null
        return Session(cookie, id)
    }

    @Synchronized
    private fun session(): Session {
        val candidate = currentSession() ?: throw loginRequired()
        if (verifiedSession == candidate) return candidate
        val body = jsonBody("$PIXIV/ajax/user/extra?lang=zh", candidate) as? JSONObject
            ?: throw loginRequired()
        if (body.opt("following") !is Number || body.opt("followers") !is Number) throw loginRequired()
        verifiedSession = candidate
        return candidate
    }

    override suspend fun autocomplete(word: String): JSONObject =
        readSearchJson(PixivTagWire.autocompletePath(word), optionalEndpoint = true)

    override suspend fun illustrations(word: String, match: PixivTagMatch, page: Int): JSONObject =
        readSearchJson(PixivTagWire.illustrationsPath(word, match, page), optionalEndpoint = false)

    private suspend fun readSearchJson(path: String, optionalEndpoint: Boolean): JSONObject =
        suspendCancellableCoroutine { continuation ->
            searchDispatcher.dispatch(continuation.context, Runnable {
                if (!continuation.isActive) return@Runnable
                try {
                    val connection = openConnection(PIXIV + path, currentSession(), json = true)
                    continuation.invokeOnCancellation {
                        // Disconnect off the caller's thread, including while a read is blocked.
                        Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { disconnectSearch(connection) })
                    }
                    try {
                        if (!continuation.isActive) return@Runnable
                        val status = connection.responseCode
                        if (status != 200) throw PixivTagWire.httpFailure(
                            status, connection.getHeaderField("Location"),
                            connection.getHeaderField("Retry-After"), optionalEndpoint
                        )
                        val result = try {
                            readJson(connection)
                        } catch (_: JSONException) {
                            throw PixivSearchException(
                                PixivSearchFailure(PixivSearchFailureKind.INVALID_RESPONSE), optionalEndpoint
                            )
                        } catch (_: WallpaperRequestError) {
                            throw PixivSearchException(PixivSearchFailure(PixivSearchFailureKind.INVALID_RESPONSE))
                        }
                        continuation.resume(result)
                    } finally {
                        disconnectSearch(connection)
                    }
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            })
        }

    private fun disconnectSearch(connection: HttpURLConnection) {
        try {
            connection.disconnect()
        } catch (_: RuntimeException) {
            // A concurrent cancellation can already have closed the connection.
        }
    }

    private fun readJson(connection: HttpURLConnection): JSONObject {
        val bytes = ByteArrayOutputStream()
        connection.inputStream.use { copyBounded(it, bytes, 2 * 1024 * 1024) }
        return JSONObject(bytes.toString("UTF-8"))
    }

    private fun jsonBodyOptional(url: String): Any {
        val connection = openConnection(url, null, json = true)
        try {
            when (val status = connection.responseCode) {
                200 -> {
                    val result = try { readJson(connection) } catch (_: JSONException) { throw invalidResponse() }
                    if (result.opt("error") !is Boolean) throw invalidResponse()
                    if (result.getBoolean("error")) {
                        val message = result.optString("message")
                        if (LOGIN_MESSAGE.containsMatchIn(message)) throw loginRequired()
                        throw WallpaperRequestError(502, "Pixiv 无法读取该内容，请稍后重试。")
                    }
                    return result.opt("body") ?: throw invalidResponse()
                }
                in 300..399, 401 -> throw loginRequired()
                403 -> throw WallpaperRequestError(403, "Pixiv 拒绝访问，请登录或检查网络。")
                404 -> throw WallpaperRequestError(404, "未找到该作者或作品。")
                429 -> throw WallpaperRequestError(429, "Pixiv 请求过于频繁，请稍后重试。")
                else -> throw WallpaperRequestError(502, "Pixiv 暂时无法提供内容（HTTP $status）。")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun jsonBody(url: String, session: Session): Any {
        val result = download(url, session) { connection ->
            try {
                readJson(connection)
            } catch (_: JSONException) {
                throw invalidResponse()
            }
        }
        if (result.opt("error") !is Boolean) throw invalidResponse()
        if (result.getBoolean("error")) {
            val message = result.optString("message")
            if (LOGIN_MESSAGE.containsMatchIn(message)) throw loginRequired()
            throw WallpaperRequestError(502, "Pixiv 无法读取这项收藏或作品，请稍后重试。")
        }
        return result.opt("body") ?: throw invalidResponse()
    }

    private fun openConnection(url: String, session: Session?, json: Boolean): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Referer", "$PIXIV/")
            if (json) {
                session?.let { setRequestProperty("Cookie", it.cookie) }
                setRequestProperty("Origin", PIXIV)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            } else {
                setRequestProperty("Accept", "image/jpeg,image/png,image/webp,image/gif")
            }
        }

    private fun <T> download(url: String, session: Session?, read: (HttpURLConnection) -> T): T {
        val connection = openConnection(url, session, json = session != null)
        try {
            when (val status = connection.responseCode) {
                200 -> return read(connection)
                in 300..399 -> {
                    if (session != null) throw loginRequired()
                    throw WallpaperRequestError(502, "Pixiv 图片地址发生跳转，请刷新收藏。")
                }
                401 -> throw loginRequired()
                403 -> throw WallpaperRequestError(403, "Pixiv 拒绝访问。请检查网络或在应用内重新登录。")
                404 -> throw WallpaperRequestError(404, "找不到这项收藏或图片。")
                429 -> throw WallpaperRequestError(429, "Pixiv 请求过于频繁，请稍后重试。")
                else -> throw WallpaperRequestError(502, "Pixiv 暂时无法提供内容（HTTP $status）。")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, limit: Int) {
        val buffer = ByteArray(16 * 1024)
        var remaining = limit
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return
            if (count > remaining) throw imageTooLarge()
            output.write(buffer, 0, count)
            remaining -= count
        }
    }

    private fun loginRequired() = WallpaperRequestError(401, "请在本应用内登录 Pixiv 后重新打开收藏。")
    private fun invalidResponse() = WallpaperRequestError(502, "Pixiv 返回的内容无法识别，请检查登录和网络。")
    private fun imageTooLarge() = WallpaperRequestError(413, "内容太大，请换一张图或缩小筛选范围。")

    companion object {
        private val searchDispatcher = Dispatchers.IO.limitedParallelism(4)
        private const val PIXIV = "https://www.pixiv.net"
        private const val PAGE_SIZE = 24
        private val ID = Regex("[1-9][0-9]{0,11}")
        private val SESSION = Regex("PHPSESSID=([1-9][0-9]{0,11})_[A-Za-z0-9_-]+")
        private val LOGIN_MESSAGE = Regex("log\\s*in|sign\\s*in|ログイン|登录|登入", RegexOption.IGNORE_CASE)
        private val CSRF_TOKEN_REGEX = Regex("\"token\"\\s*:\\s*\"([a-fA-F0-9]{16,128})\"")
        private val CSRF_ESCAPED_REGEX = Regex("&quot;token&quot;\\s*:\\s*&quot;([a-fA-F0-9]{16,128})&quot;")
        private val IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
        private val IMAGE_PATH = Regex("/(?:c/[A-Za-z0-9_-]+/)?(?:img-master|img-original|custom-thumb)/img/(?:[0-9]+/){6}[0-9]+_p[0-9]+[A-Za-z0-9_-]*\\.(?:jpe?g|png|webp|gif)", RegexOption.IGNORE_CASE)
        private val EXTRA_MEDIA_PATH = Regex("/(?:c/[A-Za-z0-9_-]+/)?(?:user-profile|novel-cover-master|novel-cover-original|background)/img/[A-Za-z0-9/_-]+\\.(?:jpe?g|png|webp|gif)", RegexOption.IGNORE_CASE)

        fun isImageUrl(value: String): Boolean {
            val uri = try { URI(value) } catch (_: Exception) { return false }
            return uri.scheme == "https" && uri.rawAuthority == "i.pximg.net" &&
                uri.rawQuery == null && uri.rawFragment == null && IMAGE_PATH.matches(uri.rawPath.orEmpty())
        }

        fun isMediaUrl(value: String): Boolean {
            if (isImageUrl(value)) return true
            val uri = try { URI(value) } catch (_: Exception) { return false }
            return uri.scheme == "https" && uri.rawAuthority == "i.pximg.net" &&
                uri.rawQuery == null && uri.rawFragment == null && EXTRA_MEDIA_PATH.matches(uri.rawPath.orEmpty())
        }
    }
}

internal class WallpaperRequestError(val status: Int, message: String) : IOException(message)
