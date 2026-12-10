package com.openai.pixivbatchbookmark.ui.collection

import android.app.Activity
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import kotlinx.coroutines.launch

/**
 * Author Profile screen showing the author's avatar, bio, all static illustrations (wallpapers),
 * and all novels with direct bookmark/unbookmark and original-image preview.
 */
@Composable
internal fun AuthorProfileScreen(
    activity: Activity,
    authorId: String,
    initialAuthorName: String,
    repository: PixivGalleryRepository,
    effects: WallpaperEffects,
    bookmarkedArtworkIds: Set<String>,
    unbookmarkedArtworkIds: Set<String> = emptySet(),
    bookmarkedNovelIds: Set<String>,
    unbookmarkedNovelIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenBatchQueue: () -> Unit,
    onOpenNovel: (String) -> Unit,
    onArtworkBookmarkChanged: (String, Boolean, String?) -> Unit,
    onNovelBookmarkChanged: (String, Boolean, String?) -> Unit,
    onWallpaperApplied: () -> Unit,
    onNotify: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyStaggeredGridState()

    val reducedMotion = remember {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) { false }
    }

    var profile by remember(authorId) { mutableStateOf<PixivAuthorProfile?>(null) }
    var avatarBitmap by remember(authorId) { mutableStateOf<Bitmap?>(null) }
    var loadingProfile by remember(authorId) { mutableStateOf(true) }
    var errorMessage by remember(authorId) { mutableStateOf<String?>(null) }

    var activeTab by remember(authorId) { mutableIntStateOf(0) } // 0 = 插画壁纸, 1 = 小说
    val illustItems = remember(authorId) { mutableStateListOf<PixivWallpaperCandidate>() }
    var illustOffset by remember(authorId) { mutableIntStateOf(0) }
    var loadingIllusts by remember(authorId) { mutableStateOf(false) }

    val novelItems = remember(authorId) { mutableStateListOf<PixivNovel>() }
    var novelOffset by remember(authorId) { mutableIntStateOf(0) }
    var loadingNovels by remember(authorId) { mutableStateOf(false) }

    var previewCandidate by remember(authorId) { mutableStateOf<PixivWallpaperCandidate?>(null) }
    var previewBounds by remember(authorId) { mutableStateOf<Rect?>(null) }
    val cardBounds = remember(authorId) { mutableMapOf<String, Rect>() }

    fun loadMoreIllusts(p: PixivAuthorProfile) {
        if (loadingIllusts || illustOffset >= p.illustIds.size) return
        scope.launch {
            loadingIllusts = true
            try {
                val slice = p.illustIds.drop(illustOffset).take(24)
                val fetched = repository.fetchAuthorIllusts(authorId, slice)
                val existing = illustItems.map { it.artwork.id }.toHashSet()
                fetched.forEach { item ->
                    if (existing.add(item.artwork.id)) {
                        illustItems.add(item)
                        if (item.bookmarked == true) {
                            onArtworkBookmarkChanged(item.artwork.id, true, item.artwork.bookmarkId)
                        }
                    }
                }
                illustOffset += slice.size
            } catch (e: Exception) {
                onNotify(e.message ?: "读取作者作品失败")
            } finally {
                loadingIllusts = false
            }
        }
    }

    fun loadMoreNovels(p: PixivAuthorProfile) {
        if (loadingNovels || novelOffset >= p.novelIds.size) return
        scope.launch {
            loadingNovels = true
            try {
                val slice = p.novelIds.drop(novelOffset).take(24)
                val fetched = repository.fetchAuthorNovels(authorId, slice)
                val existing = novelItems.map { it.id }.toHashSet()
                fetched.forEach { n ->
                    if (existing.add(n.id)) {
                        novelItems.add(n)
                        if (n.bookmarked) onNovelBookmarkChanged(n.id, true, n.bookmarkId)
                    }
                }
                novelOffset += slice.size
            } catch (e: Exception) {
                onNotify(e.message ?: "读取作者小说失败")
            } finally {
                loadingNovels = false
            }
        }
    }

    fun loadProfile() {
        scope.launch {
            loadingProfile = true
            errorMessage = null
            try {
                val loaded = repository.fetchAuthorProfile(authorId)
                profile = loaded
                if (loaded.avatarUrl.isNotBlank()) {
                    launch { avatarBitmap = repository.loadImage(loaded.avatarUrl) }
                }
                if (loaded.illustIds.isNotEmpty()) {
                    loadMoreIllusts(loaded)
                } else if (loaded.novelIds.isNotEmpty()) {
                    activeTab = 1
                    loadMoreNovels(loaded)
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "无法加载作者主页，请检查登录或网络。"
            } finally {
                loadingProfile = false
            }
        }
    }

    LaunchedEffect(authorId) { loadProfile() }

    LaunchedEffect(activeTab, profile) {
        val p = profile ?: return@LaunchedEffect
        if (activeTab == 1 && novelItems.isEmpty() && p.novelIds.isNotEmpty()) {
            loadMoreNovels(p)
        }
    }

    BackHandler(enabled = true) {
        if (previewCandidate != null) previewCandidate = null else onBack()
    }

    val canvasBg = if (colors.isDark) Color(0xFF101014) else Color(0xFFF4F2EE)
    val textMain = if (colors.isDark) Color(0xFFF3F0EA) else Color(0xFF1B1A1E)
    val textMuted = if (colors.isDark) Color(0xFFA5A1AD) else Color(0xFF66626E)
    val cardBg = if (colors.isDark) Color(0xFF1A1A20) else Color(0xFFFFFFFF)
    val cardBorder = if (colors.isDark) Color(0xFF2B2A33) else Color(0xFFE2DFD9)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile?.name?.ifBlank { initialAuthorName } ?: initialAuthorName.ifBlank { "作者主页" },
                        color = textMain,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "ID $authorId",
                        color = textMuted,
                        fontSize = 11.sp
                    )
                }
            }

            if (loadingProfile) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
                }
            } else if (errorMessage != null) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(text = errorMessage ?: "", color = textMuted, fontSize = 14.sp)
                    StudioButton("重试", primary = true, onClick = ::loadProfile)
                }
            } else {
                val p = profile
                // Author Bio Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardBg)
                        .border(0.75.dp, cardBorder, RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = avatarBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = p?.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = textMuted,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = p?.name?.ifBlank { initialAuthorName } ?: initialAuthorName,
                            color = textMain,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "插画 ${p?.illustIds?.size ?: 0} · 小说 ${p?.novelIds?.size ?: 0}",
                            color = colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (!p?.comment.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = p?.comment.orEmpty(),
                                color = textMuted,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Tab selector: 插画壁纸 | 小说
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioButton(
                        label = "插画壁纸（${p?.illustIds?.size ?: 0}）",
                        primary = activeTab == 0,
                        onClick = { activeTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    StudioButton(
                        label = "小说（${p?.novelIds?.size ?: 0}）",
                        primary = activeTab == 1,
                        onClick = { activeTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (activeTab == 0) {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        state = gridState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp,
                        modifier = Modifier.weight(1f).navigationBarsPadding()
                    ) {
                        if (!loadingIllusts && illustItems.isEmpty()) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                Text(
                                    text = "该作者暂无可展示的公开静态插画作品。",
                                    color = textMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 16.dp)
                                )
                            }
                        }
                        items(illustItems, key = { it.artwork.id }) { candidate ->
                            val work = candidate.artwork
                            val isBookmarked = (work.id !in unbookmarkedArtworkIds) &&
                                ((work.id in bookmarkedArtworkIds) || (candidate.bookmarked == true))
                            AuthorArtworkCard(
                                candidate = candidate,
                                isBookmarked = isBookmarked,
                                repository = repository,
                                surfaceColor = cardBg,
                                borderColor = cardBorder,
                                textMain = textMain,
                                textMuted = textMuted,
                                onBoundsChanged = { cardBounds[work.id] = it },
                                onClick = {
                                    previewBounds = cardBounds[work.id]
                                    previewCandidate = candidate
                                },
                                onToggleBookmark = {
                                    scope.launch {
                                        try {
                                            if (isBookmarked) {
                                                repository.unbookmarkArtwork(work.id, work.bookmarkId)
                                                onArtworkBookmarkChanged(work.id, false, null)
                                                onNotify("已取消收藏")
                                            } else {
                                                val bmId = repository.bookmarkArtwork(work.id)
                                                onArtworkBookmarkChanged(work.id, true, bmId)
                                                onNotify("已收藏作品")
                                            }
                                        } catch (e: Exception) {
                                            onNotify(e.message ?: "收藏操作失败，请先登录 Pixiv")
                                        }
                                    }
                                }
                            )
                        }
                        if (p != null && illustOffset < p.illustIds.size) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                StudioButton(
                                    label = if (loadingIllusts) "正在加载更多…" else "加载更多壁纸（已加载 ${illustItems.size}）",
                                    enabled = !loadingIllusts,
                                    onClick = { loadMoreIllusts(p) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).navigationBarsPadding()
                    ) {
                        if (!loadingNovels && novelItems.isEmpty()) {
                            item {
                                Text(
                                    text = "该作者暂无公开小说作品。",
                                    color = textMuted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 16.dp)
                                )
                            }
                        }
                        items(novelItems, key = { it.id }) { novel ->
                            val isBookmarked = (novel.id !in unbookmarkedNovelIds) &&
                                ((novel.id in bookmarkedNovelIds) || novel.bookmarked)
                            NovelSummaryCard(
                                novel = novel,
                                isBookmarked = isBookmarked,
                                repository = repository,
                                surfaceColor = cardBg,
                                borderColor = cardBorder,
                                textMain = textMain,
                                textMuted = textMuted,
                                onOpenNovel = { onOpenNovel(novel.id) },
                                onToggleBookmark = {
                                    scope.launch {
                                        try {
                                            if (isBookmarked) {
                                                repository.unbookmarkNovel(novel.id, novel.bookmarkId)
                                                onNovelBookmarkChanged(novel.id, false, null)
                                                onNotify("已取消小说收藏")
                                            } else {
                                                val bmId = repository.bookmarkNovel(novel.id)
                                                onNovelBookmarkChanged(novel.id, true, bmId)
                                                onNotify("已收藏小说")
                                            }
                                        } catch (e: Exception) {
                                            onNotify(e.message ?: "收藏操作失败，请先登录 Pixiv")
                                        }
                                    }
                                }
                            )
                        }
                        if (p != null && novelOffset < p.novelIds.size) {
                            item {
                                StudioButton(
                                    label = if (loadingNovels) "正在加载更多…" else "加载更多小说（已加载 ${novelItems.size}）",
                                    enabled = !loadingNovels,
                                    onClick = { loadMoreNovels(p) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        val activePreview = previewCandidate
        if (activePreview != null) {
            val previewBookmarked = (activePreview.artwork.id !in unbookmarkedArtworkIds) &&
                ((activePreview.artwork.id in bookmarkedArtworkIds) || (activePreview.bookmarked == true))
            WallpaperSearchPreviewOverlay(
                activity = activity,
                candidate = activePreview,
                originBounds = previewBounds,
                repository = repository,
                effects = effects,
                reducedMotion = reducedMotion,
                isBookmarked = previewBookmarked,
                onDismiss = { previewCandidate = null },
                onOpenAuthor = null,
                onToggleDirectBookmark = {
                    val w = activePreview.artwork
                    val currentlyBookmarked = previewBookmarked
                    scope.launch {
                        try {
                            if (currentlyBookmarked) {
                                repository.unbookmarkArtwork(w.id, w.bookmarkId)
                                onArtworkBookmarkChanged(w.id, false, null)
                                onNotify("已取消收藏")
                            } else {
                                val bmId = repository.bookmarkArtwork(w.id)
                                onArtworkBookmarkChanged(w.id, true, bmId)
                                onNotify("已收藏作品")
                            }
                        } catch (e: Exception) {
                            onNotify(e.message ?: "收藏操作失败，请检查登录")
                        }
                    }
                },
                onOpenLogin = onOpenLogin,
                onOpenBatchQueue = {
                    previewCandidate = null
                    onOpenBatchQueue()
                },
                onWallpaperApplied = {
                    previewCandidate = null
                    onWallpaperApplied()
                },
                onNotify = onNotify
            )
        }
    }
}

@Composable
private fun AuthorArtworkCard(
    candidate: PixivWallpaperCandidate,
    isBookmarked: Boolean,
    repository: PixivGalleryRepository,
    surfaceColor: Color,
    borderColor: Color,
    textMain: Color,
    textMuted: Color,
    onBoundsChanged: (Rect) -> Unit,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val work = candidate.artwork
    var bitmap by remember(work.thumbUrl) { mutableStateOf(repository.cachedBitmap(work.thumbUrl)) }
    LaunchedEffect(work.thumbUrl) {
        if (bitmap == null) bitmap = repository.loadImage(work.thumbUrl)
    }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .clip(shape)
            .background(surfaceColor)
            .border(0.65.dp, borderColor, shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(work.aspectRatio)
                .background(surfaceColor)
        ) {
            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = work.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            val pageCount = candidate.pageCount ?: 1
            if (pageCount > 1) {
                Text(
                    text = "${pageCount}P",
                    color = Color(0xFFF6F3EE),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color(0xBB101014))
                        .border(0.6.dp, Color(0x44FFFFFF), RoundedCornerShape(99.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(0xAA101014))
                    .clickable(onClick = onToggleBookmark),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isBookmarked) "取消收藏" else "收藏",
                    tint = if (isBookmarked) colors.accent else Color(0xFFF3F0EA),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = work.title.ifBlank { "作品 ${work.id}" },
                color = textMain,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = work.artist.ifBlank { "Pixiv" },
                color = textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
