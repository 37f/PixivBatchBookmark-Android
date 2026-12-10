package com.openai.pixivbatchbookmark.ui.collection

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.WallpaperRequestError
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.ScrollEdgeCompactHeader
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import com.openai.pixivbatchbookmark.ui.home.ArtworkImageLayer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class SortOrder(val label: String) {
    NEWEST("最近收藏"),
    OLDEST("最早收藏"),
    TITLE("按标题"),
    PORTRAIT("竖图优先")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollectionScreen(
    repository: PixivGalleryRepository,
    effects: WallpaperEffects,
    narrowColumns: Int,
    wideColumns: Int,
    bottomContentPaddingDp: Int,
    reloadSignal: Int,
    bookmarkedNovelIds: Set<String> = emptySet(),
    unbookmarkedNovelIds: Set<String> = emptySet(),
    onOpenLogin: () -> Unit,
    onOpenWallpaperSearch: () -> Unit = {},
    onOpenAuthor: (String, String) -> Unit = { _, _ -> },
    onOpenNovel: (String) -> Unit = {},
    onArtworksSynced: (List<String>) -> Unit = {},
    onArtworkUnbookmarked: (String) -> Unit = {},
    onNovelBookmarkChanged: (String, Boolean, String?) -> Unit = { _, _, _ -> },
    onWallpaperApplied: () -> Unit,
    onImmersionChanged: (Boolean) -> Unit,
    onScrollMinimize: (Boolean) -> Unit,
    onNotify: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyStaggeredGridState()

    var collectionTab by remember { mutableIntStateOf(0) } // 0 = 插画收藏, 1 = 小说收藏

    // Illustration bookmark state
    val loadedWorks = remember { mutableStateListOf<PixivArtwork>() }
    var query by remember { mutableStateOf(BookmarkQuery()) }
    var filterInput by remember { mutableStateOf("") }
    var filterExpanded by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(SortOrder.NEWEST) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var needsLogin by remember { mutableStateOf(false) }
    var selectedArtwork by remember { mutableStateOf<PixivArtwork?>(null) }

    // Novel bookmark state
    val loadedNovels = remember { mutableStateListOf<PixivNovel>() }
    var novelNextOffset by remember { mutableIntStateOf(0) }
    var novelHasMore by remember { mutableStateOf(false) }
    var loadingNovels by remember { mutableStateOf(false) }
    var novelError by remember { mutableStateOf<String?>(null) }
    var novelNeedsLogin by remember { mutableStateOf(false) }

    fun loadIllusts(reset: Boolean) {
        if (loading) return
        val activeQuery = if (reset) {
            try {
                BookmarkQuery.parse(filterInput, query.rest).also { query = it }
            } catch (e: IllegalArgumentException) {
                errorMessage = e.message
                return
            }
        } else query

        scope.launch {
            loading = true
            errorMessage = null
            if (reset) {
                needsLogin = false
                loadedWorks.clear()
                nextOffset = 0
                hasMore = false
            }
            try {
                val page = repository.fetchBookmarks(activeQuery, nextOffset)
                val existingIds = loadedWorks.map { it.id }.toHashSet()
                val addedIds = mutableListOf<String>()
                page.items.forEach {
                    if (existingIds.add(it.id)) {
                        loadedWorks.add(it)
                        addedIds.add(it.id)
                    }
                }
                if (addedIds.isNotEmpty()) onArtworksSynced(addedIds)
                nextOffset = page.nextOffset
                hasMore = page.hasMore
            } catch (err: WallpaperRequestError) {
                needsLogin = err.status == 401 || err.status == 403
                errorMessage = err.message ?: "收藏读取失败"
            } catch (err: Exception) {
                errorMessage = err.message ?: "网络请求失败，请检查网络或 VPN。"
            } finally {
                loading = false
            }
        }
    }

    fun loadNovels(reset: Boolean) {
        if (loadingNovels) return
        scope.launch {
            loadingNovels = true
            novelError = null
            if (reset) {
                novelNeedsLogin = false
                loadedNovels.clear()
                novelNextOffset = 0
                novelHasMore = false
            }
            try {
                val page = repository.fetchNovelBookmarks(query, novelNextOffset)
                val existingIds = loadedNovels.map { it.id }.toHashSet()
                page.items.forEach { n ->
                    if (existingIds.add(n.id)) {
                        loadedNovels.add(n)
                        onNovelBookmarkChanged(n.id, true, n.bookmarkId)
                    }
                }
                novelNextOffset = page.nextOffset
                novelHasMore = page.hasMore
            } catch (err: WallpaperRequestError) {
                novelNeedsLogin = err.status == 401 || err.status == 403
                novelError = err.message ?: "小说收藏读取失败"
            } catch (err: Exception) {
                novelError = err.message ?: "网络请求失败，请检查网络或 VPN。"
            } finally {
                loadingNovels = false
            }
        }
    }

    LaunchedEffect(reloadSignal) {
        if (loadedWorks.isEmpty() || reloadSignal > 0) loadIllusts(reset = true)
        if (collectionTab == 1 && (loadedNovels.isEmpty() || reloadSignal > 0)) loadNovels(reset = true)
    }

    LaunchedEffect(collectionTab) {
        if (collectionTab == 1 && loadedNovels.isEmpty() && !loadingNovels) {
            loadNovels(reset = true)
        }
    }

    // Drive native floating Tab Bar minimize on downward scroll & restore on upward/top scroll
    LaunchedEffect(gridState) {
        var prevIndex = 0
        var prevOffset = 0
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (idx, off) ->
                if (idx == 0 && off < 28) {
                    onScrollMinimize(false)
                } else if (idx > prevIndex || (idx == prevIndex && off > prevOffset + 24)) {
                    onScrollMinimize(true)
                } else if (idx < prevIndex || (idx == prevIndex && off < prevOffset - 18)) {
                    onScrollMinimize(false)
                }
                prevIndex = idx
                prevOffset = off
            }
    }

    val filteredWorks by remember(searchText, sortOrder) {
        derivedStateOf {
            val keywords = searchText.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
            val matched = if (keywords.isEmpty()) loadedWorks.toList() else loadedWorks.filter { work ->
                val haystack = (listOf(work.title, work.artist, work.id) + work.tags).joinToString(" ").lowercase()
                keywords.all { haystack.contains(it) }
            }
            when (sortOrder) {
                SortOrder.NEWEST -> matched
                SortOrder.OLDEST -> matched.reversed()
                SortOrder.TITLE -> matched.sortedBy { it.title }
                SortOrder.PORTRAIT -> matched.sortedBy { it.aspectRatio }
            }
        }
    }

    val filteredNovels by remember(searchText) {
        derivedStateOf {
            val keywords = searchText.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (keywords.isEmpty()) loadedNovels.toList() else loadedNovels.filter { novel ->
                val haystack = (listOf(novel.title, novel.artist, novel.id) + novel.tags).joinToString(" ").lowercase()
                keywords.all { haystack.contains(it) }
            }
        }
    }

    val headerProgress by remember {
        derivedStateOf {
            if (collectionTab == 1) 0f
            else if (gridState.firstVisibleItemIndex > 0) 1f
            else (gridState.firstVisibleItemScrollOffset / 110f).coerceIn(0f, 1f)
        }
    }

    val headerBlock: @Composable () -> Unit = {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "我的收藏",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.8).sp,
                        color = colors.textPrimary,
                        modifier = Modifier.graphicsLayer { alpha = (1f - headerProgress * 1.2f).coerceIn(0f, 1f) }
                    )
                    val coverage = if (collectionTab == 0) {
                        when {
                            loadedWorks.isEmpty() && loading -> "正在读取插画收藏…"
                            loadedWorks.isEmpty() -> "当前范围暂无已加载插画"
                            searchText.isNotBlank() -> "搜索范围：已加载 ${loadedWorks.size} 件 · 匹配 ${filteredWorks.size} 件"
                            else -> "已加载 ${loadedWorks.size} 件插画" + if (hasMore) " · 可继续分页" else " · 全部加载完成"
                        }
                    } else {
                        when {
                            loadedNovels.isEmpty() && loadingNovels -> "正在读取小说收藏…"
                            loadedNovels.isEmpty() -> "当前范围暂无已收藏小说"
                            else -> "已加载 ${loadedNovels.size} 篇小说" + if (novelHasMore) " · 可继续分页" else " · 全部加载完成"
                        }
                    }
                    Text(text = coverage, fontSize = 12.sp, color = colors.textSecondary)
                }
                Text(
                    text = query.scopeLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(colors.accentSoft)
                        .clickable { filterExpanded = !filterExpanded }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Top entry to Multi-mode Search (Wallpaper / Author / Novel)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(colors.surfaceElevated)
                    .border(0.75.dp, colors.divider, RoundedCornerShape(15.dp))
                    .clickable(onClick = onOpenWallpaperSearch)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "搜索壁纸标签、作者或小说",
                    fontSize = 14.sp,
                    color = colors.textSecondary
                )
                Text(
                    text = "全站搜索",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent
                )
            }

            Spacer(Modifier.height(10.dp))

            // 插画收藏 | 小说收藏 switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioButton(
                    label = "插画壁纸",
                    primary = collectionTab == 0,
                    onClick = { collectionTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                StudioButton(
                    label = "小说收藏",
                    primary = collectionTab == 1,
                    onClick = { collectionTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Search bar + Sort cycle chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            if (collectionTab == 0) "在已加载插画中搜索标题、画师或标签" else "在已加载小说中搜索标题、作者或标签",
                            fontSize = 13.sp
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceElevated,
                        unfocusedContainerColor = colors.surfaceElevated,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.divider,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (collectionTab == 0) {
                    StudioButton(
                        label = sortOrder.label,
                        onClick = {
                            val all = SortOrder.entries
                            sortOrder = all[(sortOrder.ordinal + 1) % all.size]
                        }
                    )
                }
            }

            // Expandable scope / tag / personal bookmark URL filter card
            AnimatedVisibility(visible = filterExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, RoundedCornerShape(18.dp))
                        .padding(14.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioButton(
                            label = "公开收藏",
                            primary = query.rest == "show",
                            onClick = { query = query.copy(rest = "show") },
                            modifier = Modifier.weight(1f)
                        )
                        StudioButton(
                            label = "私密收藏",
                            primary = query.rest == "hide",
                            onClick = { query = query.copy(rest = "hide") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = filterInput,
                        onValueChange = { filterInput = it },
                        singleLine = true,
                        placeholder = { Text("收藏标签或本人 Pixiv 收藏页 HTTPS 链接", fontSize = 13.sp) },
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    StudioButton(
                        label = "按当前条件加载",
                        primary = true,
                        onClick = {
                            filterExpanded = false
                            if (collectionTab == 0) loadIllusts(reset = true) else loadNovels(reset = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp
        val columns = if (isWide) wideColumns.coerceIn(3, 5) else narrowColumns.coerceIn(2, 3)

        if (collectionTab == 0) {
            PullToRefreshBox(
                isRefreshing = loading && loadedWorks.isEmpty(),
                onRefresh = { loadIllusts(reset = true) },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 14.dp,
                        bottom = (bottomContentPaddingDp + 28).dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalItemSpacing = 10.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    item(span = StaggeredGridItemSpan.FullLine) {
                        Column {
                            headerBlock()
                            if (errorMessage != null) {
                                Spacer(Modifier.height(10.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.divider, RoundedCornerShape(16.dp))
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        text = errorMessage + if (loadedWorks.isNotEmpty()) "（已保留当前 ${loadedWorks.size} 件作品）" else "",
                                        fontSize = 13.sp,
                                        color = colors.textSecondary
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (needsLogin) {
                                            StudioButton("登录 Pixiv", primary = true, onClick = onOpenLogin)
                                        }
                                        StudioButton("重试", onClick = { loadIllusts(reset = loadedWorks.isEmpty()) })
                                    }
                                }
                            } else if (!loading && loadedWorks.isNotEmpty() && filteredWorks.isEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "已加载的 ${loadedWorks.size} 件中没有匹配项",
                                        fontSize = 13.sp,
                                        color = colors.textSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StudioButton("清空搜索", onClick = { searchText = "" })
                                }
                            }
                        }
                    }

                    if (loading && loadedWorks.isEmpty()) {
                        items(6) { idx ->
                            val ratio = if (idx % 2 == 0) 0.72f else 0.95f
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.surface)
                                    .border(0.75.dp, colors.divider, RoundedCornerShape(16.dp))
                            )
                        }
                    }

                    items(filteredWorks, key = { it.id }) { work ->
                        MasonryArtworkCard(
                            work = work,
                            repository = repository,
                            onOpenAuthor = { uid, name -> onOpenAuthor(uid, name) },
                            onClick = {
                                selectedArtwork = work
                                onImmersionChanged(true)
                            }
                        )
                    }

                    if (hasMore && !loading) {
                        item(span = StaggeredGridItemSpan.FullLine) {
                            StudioButton(
                                label = if (searchText.isNotBlank()) "加载更多并扩大搜索范围（已加载 ${loadedWorks.size} 件）" else "加载更多作品",
                                onClick = { loadIllusts(reset = false) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = loadingNovels && loadedNovels.isEmpty(),
                onRefresh = { loadNovels(reset = true) },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 14.dp,
                        bottom = (bottomContentPaddingDp + 28).dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    item {
                        Column {
                            headerBlock()
                            if (novelError != null) {
                                Spacer(Modifier.height(10.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.divider, RoundedCornerShape(16.dp))
                                        .padding(14.dp)
                                ) {
                                    Text(text = novelError ?: "", fontSize = 13.sp, color = colors.textSecondary)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (novelNeedsLogin) {
                                            StudioButton("登录 Pixiv", primary = true, onClick = onOpenLogin)
                                        }
                                        StudioButton("重试", onClick = { loadNovels(reset = loadedNovels.isEmpty()) })
                                    }
                                }
                            } else if (!loadingNovels && loadedNovels.isEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "当前范围内暂无已收藏的小说，可在搜索页或作者主页收藏小说。",
                                    fontSize = 13.sp,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }

                    items(filteredNovels, key = { it.id }) { novel ->
                        val isBookmarked = (novel.id !in unbookmarkedNovelIds) &&
                            ((novel.id in bookmarkedNovelIds) || novel.bookmarked)
                        NovelSummaryCard(
                            novel = novel,
                            isBookmarked = isBookmarked,
                            repository = repository,
                            surfaceColor = colors.surface,
                            borderColor = colors.divider,
                            textMain = colors.textPrimary,
                            textMuted = colors.textSecondary,
                            onOpenNovel = { onOpenNovel(novel.id) },
                            onOpenAuthor = { uid, name -> onOpenAuthor(uid, name) },
                            onToggleBookmark = {
                                scope.launch {
                                    try {
                                        if (isBookmarked) {
                                            repository.unbookmarkNovel(novel.id, novel.bookmarkId)
                                            loadedNovels.removeAll { it.id == novel.id }
                                            onNovelBookmarkChanged(novel.id, false, null)
                                            onNotify("已取消小说收藏")
                                        } else {
                                            val bmId = repository.bookmarkNovel(novel.id)
                                            onNovelBookmarkChanged(novel.id, true, bmId)
                                            onNotify("已收藏小说")
                                        }
                                    } catch (e: Exception) {
                                        onNotify(e.message ?: "取消小说收藏失败")
                                    }
                                }
                            }
                        )
                    }

                    if (novelHasMore && !loadingNovels) {
                        item {
                            StudioButton(
                                label = "加载更多小说收藏",
                                onClick = { loadNovels(reset = false) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        ScrollEdgeCompactHeader(
            title = "我的收藏",
            progress = headerProgress,
            trailing = {
                Text(
                    text = query.scopeLabel,
                    fontSize = 12.sp,
                    color = colors.accent
                )
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Fullscreen / Two-column Artwork Detail Overlay with Unbookmark & Author Profile entry
        val activeWork = selectedArtwork
        if (activeWork != null) {
            ArtworkDetailOverlay(
                work = activeWork,
                repository = repository,
                effects = effects,
                isWide = maxWidth >= 720.dp,
                onClose = {
                    selectedArtwork = null
                    onImmersionChanged(false)
                },
                onOpenAuthor = { uid, name ->
                    selectedArtwork = null
                    onImmersionChanged(false)
                    onOpenAuthor(uid, name)
                },
                onUnbookmark = { workToRemove ->
                    try {
                        repository.unbookmarkArtwork(workToRemove.id, workToRemove.bookmarkId)
                        loadedWorks.removeAll { it.id == workToRemove.id }
                        onArtworkUnbookmarked(workToRemove.id)
                        selectedArtwork = null
                        onImmersionChanged(false)
                        onNotify("已取消收藏")
                    } catch (e: Exception) {
                        onNotify(e.message ?: "取消收藏失败，请重试")
                    }
                },
                onApplied = {
                    selectedArtwork = null
                    onImmersionChanged(false)
                    onNotify("已设为应用壁纸")
                    onWallpaperApplied()
                }
            )
        }
    }
}

@Composable
private fun MasonryArtworkCard(
    work: PixivArtwork,
    repository: PixivGalleryRepository,
    onOpenAuthor: (String, String) -> Unit,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    var bitmap by remember(work.thumbUrl) { mutableStateOf(repository.cachedBitmap(work.thumbUrl)) }
    LaunchedEffect(work.thumbUrl) {
        if (bitmap == null) bitmap = repository.loadImage(work.thumbUrl)
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(0.75.dp, colors.divider, shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(work.aspectRatio)
                .background(colors.surfaceElevated)
        ) {
            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = work.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = work.title.ifBlank { "作品 ${work.id}" },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val authorName = work.artist.ifBlank { "Pixiv" }
            Text(
                text = authorName,
                fontSize = 11.sp,
                color = if (work.artistId.isNotBlank()) colors.accent else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.then(
                    if (work.artistId.isNotBlank()) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenAuthor(work.artistId, authorName) }
                    } else Modifier
                )
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtworkDetailOverlay(
    work: PixivArtwork,
    repository: PixivGalleryRepository,
    effects: WallpaperEffects,
    isWide: Boolean,
    onClose: () -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onUnbookmark: suspend (PixivArtwork) -> Unit,
    onApplied: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    var pages by remember(work.id) { mutableStateOf<List<ArtworkPageItem>>(emptyList()) }
    var detail by remember(work.id) { mutableStateOf<ArtworkDetailInfo?>(null) }
    var statusText by remember(work.id) { mutableStateOf("正在加载原图预览…") }
    var applying by remember { mutableStateOf(false) }
    var unbookmarking by remember { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    var chromeHidden by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (immersive) {
            immersive = false
            chromeHidden = false
        } else {
            onClose()
        }
    }

    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    var activePageScale by remember(work.id) { mutableFloatStateOf(1f) }
    val dismissY = remember { Animatable(0f) }

    LaunchedEffect(pagerState.currentPage) {
        activePageScale = 1f
    }

    LaunchedEffect(work.id) {
        launch {
            try {
                pages = repository.fetchPages(work.id)
                statusText = ""
            } catch (e: Exception) {
                statusText = e.message ?: "预览加载失败"
            }
        }
        launch {
            try {
                detail = repository.fetchDetail(work.id)
            } catch (_: Exception) { }
        }
    }

    LaunchedEffect(pages, pagerState.currentPage) {
        if (pages.size > 1) {
            listOf(pagerState.currentPage + 1, pagerState.currentPage - 1)
                .filter { it in pages.indices }
                .forEach { idx -> launch { repository.loadOriginalPreview(pages[idx].originalUrl) } }
        }
    }

    val dismissProgress = (dismissY.value / 420f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (immersive) Color.Black.copy(alpha = 1f - dismissProgress * 0.85f) else colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val stageContent: @Composable (Modifier) -> Unit = { stageModifier ->
            Box(
                modifier = stageModifier
                    .clip(RoundedCornerShape(if (immersive) 0.dp else 20.dp))
                    .background(Color(0xFF101012))
                    .graphicsLayer {
                        translationY = dismissY.value
                        val s = 1f - dismissProgress * 0.14f
                        scaleX = s
                        scaleY = s
                    }
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    userScrollEnabled = activePageScale <= 1.02f,
                    modifier = Modifier.fillMaxSize()
                ) { pageIdx ->
                    val pageObj = pages.getOrNull(pageIdx)
                    val targetUrl = pageObj?.originalUrl ?: if (pageIdx == 0) work.thumbUrl else ""
                    var hdBitmap by remember(pageIdx, targetUrl) {
                        mutableStateOf(if (targetUrl.isNotBlank()) repository.cachedOriginalBitmap(targetUrl) else null)
                    }
                    val thumbBitmap = remember(pageIdx, work.thumbUrl) {
                        if (pageIdx == 0) repository.cachedBitmap(work.thumbUrl) else null
                    }
                    LaunchedEffect(pageIdx, targetUrl, pageObj) {
                        if (hdBitmap == null && pageObj != null) {
                            hdBitmap = repository.loadOriginalPreview(pageObj.originalUrl)
                                ?: repository.loadImage(pageObj.previewUrl, preview = true)
                        }
                    }

                    var scale by remember(pageIdx) { mutableFloatStateOf(1f) }
                    var offsetX by remember(pageIdx) { mutableFloatStateOf(0f) }
                    var offsetY by remember(pageIdx) { mutableFloatStateOf(0f) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(pageIdx) {
                                detectTapGestures(
                                    onTap = {
                                        if (immersive) chromeHidden = !chromeHidden else immersive = true
                                    },
                                    onDoubleTap = {
                                        if (scale > 1.05f) {
                                            scale = 1f; offsetX = 0f; offsetY = 0f
                                            if (pageIdx == pagerState.currentPage) activePageScale = 1f
                                        } else {
                                            scale = 2.2f
                                            if (pageIdx == pagerState.currentPage) activePageScale = 2.2f
                                        }
                                    }
                                )
                            }
                            .pointerInput(pageIdx) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var dismissDragging = false
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    do {
                                        val event = awaitPointerEvent()
                                        val pointerCount = event.changes.count { it.pressed }
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        if (pointerCount >= 2 || scale > 1.02f) {
                                            val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
                                            scale = nextScale
                                            if (pageIdx == pagerState.currentPage) activePageScale = nextScale
                                            if (nextScale > 1.02f) {
                                                val maxX = size.width * (nextScale - 1f) / 2f
                                                val maxY = size.height * (nextScale - 1f) / 2f
                                                offsetX = (offsetX + panChange.x).coerceIn(-maxX, maxX)
                                                offsetY = (offsetY + panChange.y).coerceIn(-maxY, maxY)
                                                event.changes.forEach { if (it.pressed) it.consume() }
                                            } else {
                                                offsetX = 0f; offsetY = 0f
                                            }
                                        } else if (pointerCount == 1) {
                                            totalDx += panChange.x
                                            totalDy += panChange.y
                                            if (!dismissDragging && totalDy > 24f && kotlin.math.abs(totalDy) > kotlin.math.abs(totalDx) * 1.45f) {
                                                dismissDragging = true
                                            }
                                            if (dismissDragging) {
                                                event.changes.forEach { if (it.pressed) it.consume() }
                                                scope.launch { dismissY.snapTo((dismissY.value + panChange.y).coerceAtLeast(0f)) }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (dismissDragging) {
                                        if (dismissY.value > 170f) onClose()
                                        else scope.launch { dismissY.animateTo(0f, spring(dampingRatio = 0.72f)) }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val display = hdBitmap ?: thumbBitmap
                        if (display != null) {
                            ArtworkImageLayer(
                                bitmap = display,
                                effects = effects,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offsetX
                                        translationY = offsetY
                                    }
                            )
                        } else {
                            CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                        }
                    }
                }

                if (pages.size > 1) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${pages.size}",
                        color = Color(0xFFF5F1EA),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(colors.mediaPillFill)
                            .border(0.75.dp, colors.mediaPillRim, RoundedCornerShape(99.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        val resolvedArtistId = work.artistId.ifBlank { detail?.artistId.orEmpty() }
        val resolvedArtistName = work.artist.ifBlank { detail?.artist.orEmpty().ifBlank { "Pixiv" } }

        val detailColumn: @Composable (Modifier) -> Unit = { mod ->
            Column(
                modifier = mod
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                if (statusText.isNotBlank()) {
                    Text(text = statusText, fontSize = 13.sp, color = colors.textSecondary)
                    Spacer(Modifier.height(8.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioButton(
                        label = if (applying) "正在应用…" else "设为应用壁纸",
                        primary = true,
                        enabled = !applying && pages.isNotEmpty(),
                        onClick = {
                            val pageItem = pages.getOrNull(pagerState.currentPage) ?: return@StudioButton
                            scope.launch {
                                applying = true
                                statusText = "正在下载原图并写入壁纸库…"
                                try {
                                    repository.applyAsWallpaper(
                                        id = work.id,
                                        pageIndex = pageItem.index,
                                        title = work.title,
                                        artist = resolvedArtistName,
                                        artistId = resolvedArtistId
                                    )
                                    onApplied()
                                } catch (e: Exception) {
                                    statusText = e.message ?: "保存壁纸失败，请重试。"
                                } finally {
                                    applying = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1.25f)
                    )
                    StudioButton(
                        label = if (unbookmarking) "取消中…" else "取消收藏",
                        enabled = !unbookmarking,
                        onClick = {
                            scope.launch {
                                unbookmarking = true
                                try {
                                    onUnbookmark(work.copy(bookmarkId = work.bookmarkId ?: detail?.bookmarkId))
                                } finally {
                                    unbookmarking = false
                                }
                            }
                        },
                        modifier = Modifier.weight(0.85f)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = work.title.ifBlank { "作品 ${work.id}" },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "画师 · $resolvedArtistName" + if (resolvedArtistId.isNotBlank()) "  查看主页 ›" else "",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (resolvedArtistId.isNotBlank()) colors.accent else colors.textSecondary,
                    modifier = Modifier.then(
                        if (resolvedArtistId.isNotBlank()) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenAuthor(resolvedArtistId, resolvedArtistName) }
                                .padding(vertical = 2.dp)
                        } else Modifier
                    )
                )
                val caption = detail?.caption.orEmpty()
                if (caption.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = caption, fontSize = 13.sp, lineHeight = 20.sp, color = colors.textSecondary)
                }
                val tags = detail?.tags?.ifEmpty { work.tags } ?: work.tags
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        tags.forEach { tag ->
                            Text(
                                text = "#$tag",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(colors.surface)
                                    .border(0.75.dp, colors.divider, RoundedCornerShape(99.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        if (immersive) {
            stageContent(Modifier.fillMaxSize())
        } else if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 60.dp, start = 18.dp, end = 18.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                stageContent(Modifier.weight(1.35f).fillMaxHeight())
                detailColumn(Modifier.weight(0.85f).fillMaxHeight())
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 56.dp)
            ) {
                stageContent(
                    Modifier
                        .fillMaxWidth()
                        .height(410.dp)
                        .padding(horizontal = 16.dp)
                )
                detailColumn(Modifier.fillMaxWidth().weight(1f))
            }
        }

        AnimatedVisibility(
            visible = !chromeHidden && dismissProgress < 0.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pill = RoundedCornerShape(99.dp)
                Text(
                    text = if (immersive) "返回详情" else "返回收藏",
                    color = if (immersive) Color(0xFFF6F2EC) else colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(pill)
                        .background(if (immersive) colors.mediaPillFill else colors.glassFill)
                        .border(0.8.dp, if (immersive) colors.mediaPillRim else colors.glassRim, pill)
                        .clickable { if (immersive) immersive = false else onClose() }
                        .padding(horizontal = 15.dp, vertical = 9.dp)
                )
                Text(
                    text = if (immersive) "退出沉浸" else "沉浸预览",
                    color = if (immersive) Color(0xFFF6F2EC) else colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(pill)
                        .background(if (immersive) colors.mediaPillFill else colors.glassFill)
                        .border(0.8.dp, if (immersive) colors.mediaPillRim else colors.glassRim, pill)
                        .clickable { immersive = !immersive; chromeHidden = false }
                        .padding(horizontal = 15.dp, vertical = 9.dp)
                )
            }
        }
    }
}
