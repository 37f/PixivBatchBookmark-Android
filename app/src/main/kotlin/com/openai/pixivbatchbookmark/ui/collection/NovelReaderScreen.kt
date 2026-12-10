package com.openai.pixivbatchbookmark.ui.collection

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import kotlinx.coroutines.launch

/**
 * Reusable Novel summary card used in Search (Novel mode), Author Profile, and Collection (Novel bookmarks).
 */
@Composable
internal fun NovelSummaryCard(
    novel: PixivNovel,
    isBookmarked: Boolean,
    repository: PixivGalleryRepository,
    surfaceColor: Color,
    borderColor: Color,
    textMain: Color,
    textMuted: Color,
    onOpenNovel: () -> Unit,
    onOpenAuthor: ((String, String) -> Unit)? = null,
    onToggleBookmark: () -> Unit
) {
    val colors = LocalGalleryColors.current
    var coverBitmap by remember(novel.coverUrl) {
        mutableStateOf(if (novel.coverUrl.isNotBlank()) repository.cachedBitmap(novel.coverUrl) else null)
    }
    LaunchedEffect(novel.coverUrl) {
        if (coverBitmap == null && novel.coverUrl.isNotBlank()) {
            coverBitmap = repository.loadImage(novel.coverUrl)
        }
    }

    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, shape)
            .clickable(onClick = onOpenNovel)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (novel.coverUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceElevated)
            ) {
                coverBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = novel.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = novel.title.ifBlank { "小说 ${novel.id}" },
                    color = textMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (isBookmarked) colors.accentSoft else colors.surfaceElevated)
                        .border(0.75.dp, if (isBookmarked) colors.accent.copy(alpha = 0.45f) else borderColor, RoundedCornerShape(99.dp))
                        .clickable(onClick = onToggleBookmark)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isBookmarked) "取消收藏" else "收藏小说",
                        tint = if (isBookmarked) colors.accent else textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isBookmarked) "已收藏" else "收藏",
                        color = if (isBookmarked) colors.accent else textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val authorText = novel.artist.ifBlank { "Pixiv 作者" }
                Text(
                    text = authorText,
                    color = if (onOpenAuthor != null && novel.artistId.isNotBlank()) colors.accent else textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .then(
                            if (onOpenAuthor != null && novel.artistId.isNotBlank()) {
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenAuthor(novel.artistId, authorText) }
                                    .padding(vertical = 1.dp)
                            } else Modifier
                        )
                )
                if (novel.textCount > 0) {
                    Text(
                        text = "· ${novel.textCount} 字",
                        color = textMuted,
                        fontSize = 11.sp
                    )
                }
            }
            if (novel.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = novel.description,
                    color = textMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (novel.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = novel.tags.take(4).joinToString("  ") { "#$it" },
                    color = textMuted.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Private-gallery long-form Pixiv Novel Reader screen with author link and direct bookmark toggle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelReaderScreen(
    novelId: String,
    repository: PixivGalleryRepository,
    bookmarkedNovelIds: Set<String>,
    unbookmarkedNovelIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onBookmarkStateChanged: (String, Boolean, String?) -> Unit,
    onNotify: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    var detail by remember(novelId) { mutableStateOf<PixivNovelDetail?>(null) }
    var loading by remember(novelId) { mutableStateOf(true) }
    var errorMessage by remember(novelId) { mutableStateOf<String?>(null) }
    var togglingBookmark by remember(novelId) { mutableStateOf(false) }
    var localBookmarked by remember(novelId) {
        mutableStateOf(novelId in bookmarkedNovelIds && novelId !in unbookmarkedNovelIds)
    }
    var localBookmarkId by remember(novelId) { mutableStateOf<String?>(null) }

    fun loadDetail() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                val fetched = repository.fetchNovelDetail(novelId)
                detail = fetched
                localBookmarked = (novelId !in unbookmarkedNovelIds) &&
                    (fetched.bookmarked || (novelId in bookmarkedNovelIds))
                localBookmarkId = fetched.bookmarkId
                if (fetched.bookmarked && novelId !in unbookmarkedNovelIds) {
                    onBookmarkStateChanged(novelId, true, fetched.bookmarkId)
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "无法读取小说内容，请检查登录或网络。"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(novelId) { loadDetail() }

    BackHandler(enabled = true, onBack = onBack)

    val canvasBg = if (colors.isDark) Color(0xFF101014) else Color(0xFFF4F2EE)
    val textMain = if (colors.isDark) Color(0xFFF3F0EA) else Color(0xFF1B1A1E)
    val textMuted = if (colors.isDark) Color(0xFFA5A1AD) else Color(0xFF66626E)
    val cardBg = if (colors.isDark) Color(0xFF1A1A20) else Color(0xFFFFFFFF)
    val cardBorder = if (colors.isDark) Color(0xFF2B2A33) else Color(0xFFE2DFD9)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top reading bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(cardBg)
                    .border(0.75.dp, cardBorder, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = textMain,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = detail?.title ?: "小说阅读",
                color = textMain,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val isBookmarked = localBookmarked
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (isBookmarked) colors.accentSoft else cardBg)
                    .border(0.75.dp, if (isBookmarked) colors.accent.copy(alpha = 0.5f) else cardBorder, RoundedCornerShape(99.dp))
                    .clickable(enabled = !togglingBookmark) {
                        scope.launch {
                            togglingBookmark = true
                            try {
                                if (isBookmarked) {
                                    repository.unbookmarkNovel(novelId, localBookmarkId)
                                    localBookmarked = false
                                    localBookmarkId = null
                                    onBookmarkStateChanged(novelId, false, null)
                                    onNotify("已取消小说收藏")
                                } else {
                                    val bmId = repository.bookmarkNovel(novelId)
                                    localBookmarked = true
                                    localBookmarkId = bmId
                                    onBookmarkStateChanged(novelId, true, bmId)
                                    onNotify("已收藏小说")
                                }
                            } catch (e: Exception) {
                                onNotify(e.message ?: "收藏操作失败，请检查登录状态")
                            } finally {
                                togglingBookmark = false
                            }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isBookmarked) "取消收藏" else "收藏小说",
                    tint = if (isBookmarked) colors.accent else textMain,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isBookmarked) "取消收藏" else "收藏",
                    color = if (isBookmarked) colors.accent else textMain,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
            }
        } else if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = errorMessage ?: "", color = textMuted, fontSize = 14.sp)
                StudioButton("重新加载", primary = true, onClick = ::loadDetail)
            }
        } else {
            val loaded = detail ?: return@Column
            val formattedContent = remember(loaded.content) { formatPixivNovelText(loaded.content) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = loaded.title.ifBlank { "小说 ${loaded.id}" },
                    color = textMain,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 31.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val authorLabel = loaded.artist.ifBlank { "Pixiv 作者" }
                    Text(
                        text = "作者 · $authorLabel",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.accentSoft)
                            .clickable(enabled = loaded.artistId.isNotBlank()) {
                                onOpenAuthor(loaded.artistId, authorLabel)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    if (loaded.textCount > 0) {
                        Text(text = "${loaded.textCount} 字", color = textMuted, fontSize = 12.sp)
                    }
                }
                if (loaded.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = loaded.description,
                        color = textMuted,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    )
                }
                if (loaded.tags.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        loaded.tags.forEach { tag ->
                            Text(
                                text = "#$tag",
                                color = textMuted,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(cardBg)
                                    .border(0.6.dp, cardBorder, RoundedCornerShape(99.dp))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(thickness = 0.75.dp, color = cardBorder)
                Spacer(Modifier.height(18.dp))
                Text(
                    text = formattedContent.ifBlank { "（该小说暂无正文内容）" },
                    color = textMain.copy(alpha = 0.94f),
                    fontSize = 16.sp,
                    lineHeight = 29.sp
                )
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

internal fun formatPixivNovelText(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace(Regex("\\[\\[rb:([^>\\]]+)>([^\\]]+)\\]\\]"), "$1（$2）")
        .replace(Regex("\\[\\[jumpuri:([^>\\]]+)>([^\\]]+)\\]\\]"), "$1（$2）")
        .replace(Regex("\\[chapter:([^\\]]+)\\]"), "\n\n【$1】\n")
        .replace("[newpage]", "\n\n──────────\n\n")
        .replace(Regex("\\[jump:[0-9]+\\]"), "")
        .replace(Regex("\\[(?:uploadedimage|pixivimage):[^\\]]+\\]"), "\n[插图]\n")
        .trim()
}
