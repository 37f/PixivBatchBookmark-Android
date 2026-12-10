package com.openai.pixivbatchbookmark.ui.collection

import android.app.Activity
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.MainActivity
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import com.openai.pixivbatchbookmark.ui.home.ArtworkImageLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal enum class SearchCategory(val label: String, val placeholder: String) {
    WALLPAPER("壁纸", "搜索 Pixiv 标签"),
    AUTHOR("作者", "模糊搜索 Pixiv 作者名"),
    NOVEL("小说", "搜索 Pixiv 小说关键词或标签")
}

/**
 * Multi-mode Private-Gallery Search screen:
 * - 壁纸: Pixiv tag suggestions + masonry results + original-image fullscreen preview
 * - 作者: Fuzzy search by author name -> AuthorProfileScreen
 * - 小说: Pixiv novel search + direct bookmark + NovelReaderScreen
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallpaperSearchScreen(
    activity: Activity,
    repository: PixivGalleryRepository,
    effects: WallpaperEffects,
    reloadSignal: Int,
    bookmarkedArtworkIds: Set<String> = emptySet(),
    unbookmarkedArtworkIds: Set<String> = emptySet(),
    bookmarkedNovelIds: Set<String> = emptySet(),
    unbookmarkedNovelIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenBatchQueue: () -> Unit,
    onOpenAuthor: (String, String) -> Unit = { _, _ -> },
    onOpenNovel: (String) -> Unit = {},
    onArtworkBookmarkChanged: (String, Boolean, String?) -> Unit = { _, _, _ -> },
    onNovelBookmarkChanged: (String, Boolean, String?) -> Unit = { _, _, _ -> },
    onWallpaperApplied: () -> Unit,
    onNotify: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val gridState = rememberLazyStaggeredGridState()

    val reducedMotion = remember {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) { false }
    }

    var activeCategory by remember { mutableStateOf(SearchCategory.WALLPAPER) }

    // Search input & backend suggestion Flow (active in WALLPAPER mode)
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    val inputFlow = remember { MutableStateFlow(PixivTagInput("")) }
    var selectedTags by remember { mutableStateOf<List<String>>(emptyList()) }

    val suggestionFlow = remember(repository, reloadSignal) {
        repository.observePixivTagSuggestions(inputFlow, limit = 10)
    }
    val rawSuggestion by suggestionFlow.collectAsState(initial = PixivTagSuggestionResult.Idle(""))

    // Wallpaper search result state
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searching by remember { mutableStateOf(false) }
    var hasSubmittedWallpaper by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<PixivWallpaperSearchResult?>(null) }

    // Author fuzzy search state
    var hasSubmittedAuthor by remember { mutableStateOf(false) }
    var authorError by remember { mutableStateOf<String?>(null) }
    val authorResults = remember { mutableStateListOf<PixivAuthorSummary>() }
    var authorPage by remember { mutableIntStateOf(1) }
    var authorHasMore by remember { mutableStateOf(false) }

    // Novel search state
    var hasSubmittedNovel by remember { mutableStateOf(false) }
    var novelError by remember { mutableStateOf<String?>(null) }
    val novelResults = remember { mutableStateListOf<PixivNovel>() }
    var novelPage by remember { mutableIntStateOf(1) }
    var novelHasMore by remember { mutableStateOf(false) }

    // Fullscreen preview overlay state (preserving gridState scroll position underneath)
    var previewCandidate by remember { mutableStateOf<PixivWallpaperCandidate?>(null) }
    var previewOriginBounds by remember { mutableStateOf<Rect?>(null) }
    val cardBounds = remember { mutableMapOf<String, Rect>() }

    // Reset state cleanly on account switch
    LaunchedEffect(reloadSignal) {
        if (reloadSignal > 0) {
            searchJob?.cancel()
            searchJob = null
            searching = false
            hasSubmittedWallpaper = false
            hasSubmittedAuthor = false
            hasSubmittedNovel = false
            searchResult = null
            authorResults.clear()
            novelResults.clear()
            previewCandidate = null
            textValue = TextFieldValue("")
            inputFlow.value = PixivTagInput("")
        }
    }

    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) { }
    }

    fun updateInput(next: TextFieldValue) {
        textValue = next
        if (activeCategory == SearchCategory.WALLPAPER) {
            inputFlow.value = PixivTagInput(next.text, composing = next.composition != null)
        } else {
            inputFlow.value = PixivTagInput("")
        }
    }

    fun submitWallpaperSearch(overrideTags: List<String> = selectedTags, overrideRaw: String = textValue.text) {
        val submission = WallpaperSearchLogic.buildSubmission(overrideTags, overrideRaw) ?: return
        keyboard?.hide()
        searchJob?.cancel()
        hasSubmittedWallpaper = true
        searching = true
        searchJob = scope.launch {
            val result = repository.searchWallpapers(
                selectedTags = submission.first,
                rawQuery = submission.second
            )
            result.items.forEach { item ->
                if (item.bookmarked == true) {
                    onArtworkBookmarkChanged(item.artwork.id, true, item.artwork.bookmarkId)
                }
            }
            searchResult = result
            searching = false
        }
    }

    fun submitAuthorSearch(reset: Boolean = true) {
        val q = textValue.text.trim()
        if (q.isEmpty()) return
        keyboard?.hide()
        searchJob?.cancel()
        hasSubmittedAuthor = true
        searching = true
        authorError = null
        val targetPage = if (reset) 1 else authorPage + 1
        if (reset) {
            authorResults.clear()
            authorPage = 1
            authorHasMore = false
        }
        searchJob = scope.launch {
            try {
                val res = repository.searchAuthors(q, targetPage)
                val seen = authorResults.map { it.userId }.toHashSet()
                res.items.forEach { if (seen.add(it.userId)) authorResults.add(it) }
                authorPage = targetPage
                authorHasMore = res.hasMore
            } catch (e: Exception) {
                authorError = e.message ?: "作者搜索失败，请检查登录或网络。"
            } finally {
                searching = false
            }
        }
    }

    fun submitNovelSearch(reset: Boolean = true) {
        val q = textValue.text.trim()
        if (q.isEmpty()) return
        keyboard?.hide()
        searchJob?.cancel()
        hasSubmittedNovel = true
        searching = true
        novelError = null
        val targetPage = if (reset) 1 else novelPage + 1
        if (reset) {
            novelResults.clear()
            novelPage = 1
            novelHasMore = false
        }
        searchJob = scope.launch {
            try {
                val res = repository.searchNovels(q, targetPage)
                val seen = novelResults.map { it.id }.toHashSet()
                res.items.forEach { n ->
                    if (seen.add(n.id)) {
                        novelResults.add(n)
                        if (n.bookmarked) onNovelBookmarkChanged(n.id, true, n.bookmarkId)
                    }
                }
                novelPage = targetPage
                novelHasMore = res.hasMore
            } catch (e: Exception) {
                novelError = e.message ?: "小说搜索失败，请检查网络或稍后重试。"
            } finally {
                searching = false
            }
        }
    }

    fun submitCurrentCategory() {
        when (activeCategory) {
            SearchCategory.WALLPAPER -> submitWallpaperSearch()
            SearchCategory.AUTHOR -> submitAuthorSearch(reset = true)
            SearchCategory.NOVEL -> submitNovelSearch(reset = true)
        }
    }

    BackHandler(enabled = true) {
        if (previewCandidate != null) {
            previewCandidate = null
        } else {
            onBack()
        }
    }

    val canvasBg = if (colors.isDark) Color(0xFF101014) else Color(0xFFF4F2EE)
    val textMain = if (colors.isDark) Color(0xFFF3F0EA) else Color(0xFF1B1A1E)
    val textMuted = if (colors.isDark) Color(0xFFA5A1AD) else Color(0xFF66626E)
    val fieldBg = if (colors.isDark) Color(0xFF1A1A20) else Color(0xFFFFFFFF)
    val fieldBorder = if (colors.isDark) Color(0xFF2B2A33) else Color(0xFFE2DFD9)

    val showSuggestions = activeCategory == SearchCategory.WALLPAPER &&
        WallpaperSearchLogic.shouldDisplaySuggestion(
            result = rawSuggestion,
            currentText = textValue.text,
            composing = textValue.composition != null
        )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Top bar: Back + Search Input + Submit
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(fieldBg)
                        .border(0.75.dp, fieldBorder, CircleShape)
                        .clickable {
                            keyboard?.hide()
                            onBack()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = textMain,
                        modifier = Modifier.size(20.dp)
                    )
                }

                val fieldShape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(fieldShape)
                        .background(fieldBg)
                        .border(1.dp, if (textValue.text.isNotEmpty()) colors.accent.copy(alpha = 0.6f) else fieldBorder, fieldShape)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (textValue.text.isEmpty()) {
                            Text(
                                text = activeCategory.placeholder,
                                color = textMuted,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = textValue,
                            onValueChange = ::updateInput,
                            singleLine = true,
                            textStyle = TextStyle(color = textMain, fontSize = 14.sp),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitCurrentCategory() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    if (textValue.text.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空输入",
                            tint = textMuted,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { updateInput(TextFieldValue("")) }
                        )
                    }
                }

                val canSubmit = when (activeCategory) {
                    SearchCategory.WALLPAPER -> selectedTags.isNotEmpty() || textValue.text.isNotBlank()
                    SearchCategory.AUTHOR, SearchCategory.NOVEL -> textValue.text.isNotBlank()
                }
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSubmit) colors.accent else fieldBg)
                        .clickable(enabled = canSubmit) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            submitCurrentCategory()
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "搜索",
                        color = if (canSubmit) colors.onAccent else textMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 3-Mode Category Switcher: 壁纸 | 作者 | 小说
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchCategory.entries.forEach { cat ->
                    val selected = cat == activeCategory
                    val pillShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(pillShape)
                            .background(if (selected) colors.accentSoft else fieldBg)
                            .border(
                                width = if (selected) 1.dp else 0.75.dp,
                                color = if (selected) colors.accent.copy(alpha = 0.65f) else fieldBorder,
                                shape = pillShape
                            )
                            .clickable {
                                if (activeCategory != cat) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeCategory = cat
                                    inputFlow.value = if (cat == SearchCategory.WALLPAPER) {
                                        PixivTagInput(textValue.text, composing = textValue.composition != null)
                                    } else {
                                        PixivTagInput("")
                                    }
                                    if (textValue.text.isNotBlank()) {
                                        when (cat) {
                                            SearchCategory.WALLPAPER -> if (!hasSubmittedWallpaper) submitWallpaperSearch()
                                            SearchCategory.AUTHOR -> if (!hasSubmittedAuthor) submitAuthorSearch(reset = true)
                                            SearchCategory.NOVEL -> if (!hasSubmittedNovel) submitNovelSearch(reset = true)
                                        }
                                    }
                                }
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cat.label,
                            color = if (selected) colors.accent else textMuted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Tag Suggestion dropdown (Wallpaper mode only)
            AnimatedVisibility(
                visible = showSuggestions,
                enter = fadeIn(tween(if (reducedMotion) 1 else 130)),
                exit = fadeOut(tween(if (reducedMotion) 1 else 100))
            ) {
                SuggestionPanel(
                    result = rawSuggestion,
                    query = textValue.text.trim(),
                    surfaceColor = fieldBg,
                    borderColor = fieldBorder,
                    textMain = textMain,
                    textMuted = textMuted,
                    accent = colors.accent,
                    onSelectSuggestion = { suggestion ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedTags = WallpaperSearchLogic.addSelectedTag(selectedTags, suggestion.originalTag)
                        updateInput(TextFieldValue(""))
                    },
                    onSearchCurrentText = { submitWallpaperSearch(selectedTags, textValue.text) },
                    onRetrySuggestion = {
                        val current = textValue.text.trim()
                        if (current.isNotEmpty()) {
                            inputFlow.value = PixivTagInput("")
                            inputFlow.value = PixivTagInput(current, composing = false)
                        }
                    },
                    onOpenLogin = onOpenLogin
                )
            }

            // Selected tags row (Wallpaper mode only)
            AnimatedVisibility(
                visible = activeCategory == SearchCategory.WALLPAPER && selectedTags.isNotEmpty(),
                enter = fadeIn(tween(if (reducedMotion) 1 else 150)),
                exit = fadeOut(tween(if (reducedMotion) 1 else 120))
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = tween(if (reducedMotion) 1 else 180))
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectedTags.forEach { tag ->
                        val chipShape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(colors.accent.copy(alpha = if (colors.isDark) 0.20f else 0.14f))
                                .border(0.75.dp, colors.accent.copy(alpha = 0.45f), chipShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTags = WallpaperSearchLogic.removeSelectedTag(selectedTags, tag)
                                }
                                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tag,
                                color = colors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "删除标签 $tag",
                                tint = colors.accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Main content area per active category
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeCategory) {
                    SearchCategory.WALLPAPER -> {
                        if (!hasSubmittedWallpaper) {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                                contentAlignment = Alignment.TopStart
                            ) {
                                Text(
                                    text = if (selectedTags.isEmpty()) "输入关键词选择 Pixiv 标签，或直接点击搜索；预览默认加载原图。"
                                    else "已选 ${selectedTags.size} 个标签，点击「搜索」浏览静态插画壁纸。",
                                    color = textMuted,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            val result = searchResult
                            val items = result?.items.orEmpty()
                            val failure = result?.failure

                            LazyVerticalStaggeredGrid(
                                columns = StaggeredGridCells.Fixed(2),
                                state = gridState,
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalItemSpacing = 10.dp,
                                modifier = Modifier.fillMaxSize().navigationBarsPadding()
                            ) {
                                if (failure != null) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        InlineFailureBanner(
                                            failure = failure,
                                            partialCount = items.size,
                                            surfaceColor = fieldBg,
                                            borderColor = fieldBorder,
                                            textMuted = textMuted,
                                            onRetry = { submitWallpaperSearch() },
                                            onOpenLogin = onOpenLogin
                                        )
                                    }
                                } else if (!searching && result != null && items.isEmpty()) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        Text(
                                            text = "未找到匹配的静态插画作品，可以换个标签再试。",
                                            color = textMuted,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 2.dp)
                                        )
                                    }
                                } else if (!searching && items.isNotEmpty()) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        val endNote = when (result?.end) {
                                            PixivWallpaperSearchEnd.FULL -> "已精选 ${items.size} 件壁纸候选 · 点击画师名查看主页"
                                            PixivWallpaperSearchEnd.EXHAUSTED -> "共找到 ${items.size} 件静态插画 · 点击画师名查看主页"
                                            PixivWallpaperSearchEnd.PAGE_LIMIT -> "已扫描前 4 页，展示 ${items.size} 件作品"
                                            else -> "共 ${items.size} 件作品"
                                        }
                                        Text(
                                            text = endNote,
                                            color = textMuted,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(bottom = 2.dp, start = 2.dp)
                                        )
                                    }
                                }

                                if (searching && items.isEmpty()) {
                                    items(6) { idx ->
                                        val ratio = when (idx % 4) { 0 -> 0.68f; 1 -> 0.85f; 2 -> 0.74f; else -> 1.05f }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(ratio)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(fieldBg)
                                                .border(0.6.dp, fieldBorder, RoundedCornerShape(14.dp))
                                        )
                                    }
                                }

                                items(items, key = { it.artwork.id }) { candidate ->
                                    SearchArtworkCard(
                                        candidate = candidate,
                                        repository = repository,
                                        surfaceColor = fieldBg,
                                        borderColor = fieldBorder,
                                        textMain = textMain,
                                        textMuted = textMuted,
                                        reducedMotion = reducedMotion,
                                        onBoundsChanged = { rect -> cardBounds[candidate.artwork.id] = rect },
                                        onOpenAuthor = { uid, name -> onOpenAuthor(uid, name) },
                                        onClick = {
                                            previewOriginBounds = cardBounds[candidate.artwork.id]
                                            previewCandidate = candidate
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SearchCategory.AUTHOR -> {
                        if (!hasSubmittedAuthor) {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                                contentAlignment = Alignment.TopStart
                            ) {
                                Text(
                                    text = "输入作者昵称或关键词进行模糊搜索，进入主页查看全部壁纸与小说。",
                                    color = textMuted,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize().navigationBarsPadding()
                            ) {
                                if (authorError != null) {
                                    item {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(fieldBg)
                                                .border(0.75.dp, fieldBorder, RoundedCornerShape(14.dp))
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(authorError ?: "", color = textMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                            Text(
                                                text = "重试",
                                                color = colors.accent,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.clickable { submitAuthorSearch(reset = authorResults.isEmpty()) }.padding(6.dp)
                                            )
                                        }
                                    }
                                }
                                if (searching && authorResults.isEmpty()) {
                                    item {
                                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
                                        }
                                    }
                                } else if (!searching && authorError == null && authorResults.isEmpty()) {
                                    item {
                                        Text(
                                            text = "未找到匹配的作者，请换个关键词重试。",
                                            color = textMuted,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(vertical = 12.dp)
                                        )
                                    }
                                }
                                items(authorResults, key = { it.userId }) { author ->
                                    AuthorSearchCard(
                                        author = author,
                                        repository = repository,
                                        surfaceColor = fieldBg,
                                        borderColor = fieldBorder,
                                        textMain = textMain,
                                        textMuted = textMuted,
                                        onClick = { onOpenAuthor(author.userId, author.name) }
                                    )
                                }
                                if (authorHasMore && !searching) {
                                    item {
                                        StudioButton(
                                            label = "加载更多作者",
                                            onClick = { submitAuthorSearch(reset = false) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SearchCategory.NOVEL -> {
                        if (!hasSubmittedNovel) {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                                contentAlignment = Alignment.TopStart
                            ) {
                                Text(
                                    text = "输入关键词搜索 Pixiv 小说，支持直接阅读与一键收藏。",
                                    color = textMuted,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize().navigationBarsPadding()
                            ) {
                                if (novelError != null) {
                                    item {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(fieldBg)
                                                .border(0.75.dp, fieldBorder, RoundedCornerShape(14.dp))
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(novelError ?: "", color = textMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                            Text(
                                                text = "重试",
                                                color = colors.accent,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.clickable { submitNovelSearch(reset = novelResults.isEmpty()) }.padding(6.dp)
                                            )
                                        }
                                    }
                                }
                                if (searching && novelResults.isEmpty()) {
                                    item {
                                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
                                        }
                                    }
                                } else if (!searching && novelError == null && novelResults.isEmpty()) {
                                    item {
                                        Text(
                                            text = "未找到匹配的小说作品，可以换个关键词再试。",
                                            color = textMuted,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(vertical = 12.dp)
                                        )
                                    }
                                }
                                items(novelResults, key = { it.id }) { novel ->
                                    val isBookmarked = (novel.id !in unbookmarkedNovelIds) &&
                                        ((novel.id in bookmarkedNovelIds) || novel.bookmarked)
                                    NovelSummaryCard(
                                        novel = novel,
                                        isBookmarked = isBookmarked,
                                        repository = repository,
                                        surfaceColor = fieldBg,
                                        borderColor = fieldBorder,
                                        textMain = textMain,
                                        textMuted = textMuted,
                                        onOpenNovel = { onOpenNovel(novel.id) },
                                        onOpenAuthor = { uid, name -> onOpenAuthor(uid, name) },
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
                                if (novelHasMore && !searching) {
                                    item {
                                        StudioButton(
                                            label = "加载更多小说",
                                            onClick = { submitNovelSearch(reset = false) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Original-Image Expansion Preview Overlay
        val activeCandidate = previewCandidate
        if (activeCandidate != null) {
            val isBookmarked = (activeCandidate.artwork.id !in unbookmarkedArtworkIds) &&
                ((activeCandidate.artwork.id in bookmarkedArtworkIds) || (activeCandidate.bookmarked == true))
            WallpaperSearchPreviewOverlay(
                activity = activity,
                candidate = activeCandidate,
                originBounds = previewOriginBounds,
                repository = repository,
                effects = effects,
                reducedMotion = reducedMotion,
                isBookmarked = isBookmarked,
                onDismiss = { previewCandidate = null },
                onOpenAuthor = { uid, name ->
                    previewCandidate = null
                    onOpenAuthor(uid, name)
                },
                onToggleDirectBookmark = {
                    val w = activeCandidate.artwork
                    scope.launch {
                        try {
                            if (isBookmarked) {
                                repository.unbookmarkArtwork(w.id, w.bookmarkId)
                                onArtworkBookmarkChanged(w.id, false, null)
                                onNotify("已取消收藏")
                            } else {
                                val bmId = repository.bookmarkArtwork(w.id)
                                onArtworkBookmarkChanged(w.id, true, bmId)
                                onNotify("已收藏作品")
                            }
                        } catch (e: Exception) {
                            onNotify(e.message ?: "收藏操作失败，请检查登录状态")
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
private fun AuthorSearchCard(
    author: PixivAuthorSummary,
    repository: PixivGalleryRepository,
    surfaceColor: Color,
    borderColor: Color,
    textMain: Color,
    textMuted: Color,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    var avatarBitmap by remember(author.avatarUrl) {
        mutableStateOf(if (author.avatarUrl.isNotBlank()) repository.cachedBitmap(author.avatarUrl) else null)
    }
    LaunchedEffect(author.avatarUrl) {
        if (avatarBitmap == null && author.avatarUrl.isNotBlank()) {
            avatarBitmap = repository.loadImage(author.avatarUrl)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                val bmp = avatarBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = author.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = textMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = author.name.ifBlank { "作者 ${author.userId}" },
                    color = textMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = author.comment.ifBlank { "ID ${author.userId} · 查看全部壁纸与小说" },
                    color = textMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "主页",
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
        if (author.sampleThumbs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                author.sampleThumbs.take(3).forEach { thumbUrl ->
                    var sampleBmp by remember(thumbUrl) { mutableStateOf(repository.cachedBitmap(thumbUrl)) }
                    LaunchedEffect(thumbUrl) {
                        if (sampleBmp == null) sampleBmp = repository.loadImage(thumbUrl)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceElevated)
                    ) {
                        sampleBmp?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionPanel(
    result: PixivTagSuggestionResult,
    query: String,
    surfaceColor: Color,
    borderColor: Color,
    textMain: Color,
    textMuted: Color,
    accent: Color,
    onSelectSuggestion: (PixivTagSuggestion) -> Unit,
    onSearchCurrentText: () -> Unit,
    onRetrySuggestion: () -> Unit,
    onOpenLogin: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(shape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, shape)
    ) {
        when (result) {
            is PixivTagSuggestionResult.Idle -> Unit
            is PixivTagSuggestionResult.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = accent, modifier = Modifier.size(16.dp))
                    Text("正在联想标签…", color = textMuted, fontSize = 13.sp)
                }
            }
            is PixivTagSuggestionResult.NoMatch -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("没有匹配的 Pixiv 标签", color = textMuted, fontSize = 13.sp)
                    Text(
                        text = "用当前文字搜索",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSearchCurrentText)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            is PixivTagSuggestionResult.Failed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = WallpaperSearchLogic.formatFailureMessage(result.failure),
                        color = textMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    if (result.failure.kind == PixivSearchFailureKind.LOGIN_REQUIRED) {
                        Text(
                            text = "去登录",
                            color = accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onOpenLogin).padding(6.dp)
                        )
                    } else {
                        Text(
                            text = "重试",
                            color = accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onRetrySuggestion).padding(6.dp)
                        )
                    }
                }
            }
            is PixivTagSuggestionResult.Suggestions -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
                ) {
                    items(result.items, key = { it.originalTag }) { item ->
                        val (primary, secondary) = WallpaperSearchLogic.suggestionLines(item)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSuggestion(item) }
                                .padding(horizontal = 16.dp, vertical = 11.dp)
                        ) {
                            HighlightedTagText(
                                text = primary,
                                query = query,
                                baseColor = textMain,
                                highlightColor = accent,
                                fontSizeSp = 14
                            )
                            if (secondary != null) {
                                Spacer(Modifier.height(2.dp))
                                HighlightedTagText(
                                    text = secondary,
                                    query = query,
                                    baseColor = textMuted,
                                    highlightColor = accent,
                                    fontSizeSp = 12
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = borderColor.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightedTagText(
    text: String,
    query: String,
    baseColor: Color,
    highlightColor: Color,
    fontSizeSp: Int
) {
    val ranges = remember(text, query) { WallpaperSearchLogic.findHighlightRanges(text, query) }
    val annotated = remember(text, ranges, baseColor, highlightColor) {
        buildAnnotatedString {
            var cursor = 0
            for (range in ranges) {
                if (range.first > cursor) append(text.substring(cursor, range.first))
                withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
                    append(text.substring(range.first, (range.last + 1).coerceAtMost(text.length)))
                }
                cursor = (range.last + 1).coerceAtMost(text.length)
            }
            if (cursor < text.length) append(text.substring(cursor))
        }
    }
    Text(
        text = annotated,
        color = baseColor,
        fontSize = fontSizeSp.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun InlineFailureBanner(
    failure: PixivSearchFailure,
    partialCount: Int,
    surfaceColor: Color,
    borderColor: Color,
    textMuted: Color,
    onRetry: () -> Unit,
    onOpenLogin: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val prefix = if (partialCount > 0) "已保留 $partialCount 件作品 · " else ""
        Text(
            text = prefix + WallpaperSearchLogic.formatFailureMessage(failure),
            color = textMuted,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        if (failure.kind == PixivSearchFailureKind.LOGIN_REQUIRED) {
            Text(
                text = "登录",
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onOpenLogin).padding(6.dp)
            )
        } else {
            Text(
                text = "重试",
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onRetry).padding(6.dp)
            )
        }
    }
}

@Composable
private fun SearchArtworkCard(
    candidate: PixivWallpaperCandidate,
    repository: PixivGalleryRepository,
    surfaceColor: Color,
    borderColor: Color,
    textMain: Color,
    textMuted: Color,
    reducedMotion: Boolean,
    onBoundsChanged: (Rect) -> Unit,
    onOpenAuthor: (String, String) -> Unit,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val work = candidate.artwork
    var bitmap by remember(work.thumbUrl) { mutableStateOf(repository.cachedBitmap(work.thumbUrl, preview = false)) }
    LaunchedEffect(work.thumbUrl) {
        if (bitmap == null) bitmap = repository.loadImage(work.thumbUrl, preview = false)
    }
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 1 else 220),
        label = "imgFade"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.975f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cardPress"
    )

    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(cardShape)
            .background(surfaceColor)
            .border(0.6.dp, borderColor, cardShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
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
                    modifier = Modifier.fillMaxSize().alpha(imageAlpha)
                )
            }
            if ((candidate.pageCount ?: 1) > 1) {
                Text(
                    text = "${candidate.pageCount}P",
                    color = Color(0xFFF3F0EA),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x99101014))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = work.title.ifBlank { "作品 ${work.id}" },
                color = textMain.copy(alpha = 0.88f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val authorName = work.artist.ifBlank { "Pixiv" }
            Text(
                text = authorName,
                color = if (work.artistId.isNotBlank()) colors.accent.copy(alpha = 0.92f) else textMuted.copy(alpha = 0.80f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .then(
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

/**
 * Fullscreen Original-Image Preview Overlay shared by Wallpaper Search and Author Profile.
 * Progressively renders cached thumbnail -> loads the full Pixiv `original` image (`loadOriginalPreview`).
 */
@Composable
internal fun WallpaperSearchPreviewOverlay(
    activity: Activity,
    candidate: PixivWallpaperCandidate,
    originBounds: Rect?,
    repository: PixivGalleryRepository,
    effects: WallpaperEffects,
    reducedMotion: Boolean,
    isBookmarked: Boolean = candidate.bookmarked == true,
    onDismiss: () -> Unit,
    onOpenAuthor: ((String, String) -> Unit)? = null,
    onToggleDirectBookmark: (() -> Unit)? = null,
    onOpenLogin: () -> Unit,
    onOpenBatchQueue: () -> Unit,
    onWallpaperApplied: () -> Unit,
    onNotify: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    val work = candidate.artwork

    var pages by remember(work.id) { mutableStateOf<List<ArtworkPageItem>>(emptyList()) }
    var loadingPages by remember(work.id) { mutableStateOf(true) }
    var pageError by remember(work.id) { mutableStateOf<String?>(null) }
    var chromeVisible by remember { mutableStateOf(true) }
    var confirmApply by remember { mutableStateOf(false) }
    var confirmBookmarkQueue by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var originalReadyPages by remember(work.id) { mutableStateOf<Set<Int>>(emptySet()) }

    val totalPages = maxOf(pages.size, (candidate.pageCount ?: 1).coerceAtLeast(1))
    val pagerState = rememberPagerState(pageCount = { totalPages })
    var activePageZoom by remember(work.id) { mutableFloatStateOf(1f) }
    val originalReady = pagerState.currentPage in originalReadyPages
    val dismissY = remember { Animatable(0f) }

    LaunchedEffect(pagerState.currentPage) {
        activePageZoom = 1f
    }

    val enterProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(work.id) {
        if (!reducedMotion) {
            enterProgress.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        }
        loadingPages = true
        pageError = null
        try {
            pages = repository.fetchPages(work.id)
        } catch (e: Exception) {
            pageError = e.message ?: "无法读取作品原图页，请检查登录或网络。"
        } finally {
            loadingPages = false
        }
    }

    // Preload adjacent pages using original URLs
    LaunchedEffect(pages, pagerState.currentPage) {
        if (pages.size > 1) {
            listOf(pagerState.currentPage + 1, pagerState.currentPage - 1)
                .filter { it in pages.indices }
                .forEach { idx -> launch { repository.loadOriginalPreview(pages[idx].originalUrl) } }
        }
    }

    val currentPageItem = pages.getOrNull(pagerState.currentPage)
    val dismissProgress = (dismissY.value / 420f).coerceIn(0f, 1f)
    val bgAlpha = (enterProgress.value * (1f - dismissProgress * 0.85f)).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090C).copy(alpha = bgAlpha))
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = activePageZoom <= 1.02f,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = enterProgress.value
                    val baseScale = if (originBounds != null) (0.86f + 0.14f * t) else (0.94f + 0.06f * t)
                    val s = baseScale * (1f - dismissProgress * 0.14f)
                    scaleX = s
                    scaleY = s
                    translationY = dismissY.value
                    alpha = t.coerceIn(0.35f, 1f)
                    transformOrigin = TransformOrigin.Center
                }
        ) { pagerIdx ->
            val pageObj = pages.getOrNull(pagerIdx)
            val originalUrl = pageObj?.originalUrl ?: if (pagerIdx == 0) work.thumbUrl else ""
            var originalBitmap by remember(pagerIdx, originalUrl) {
                mutableStateOf(if (originalUrl.isNotBlank()) repository.cachedOriginalBitmap(originalUrl) else null)
            }
            val thumbBitmap = remember(pagerIdx, work.thumbUrl) {
                if (pagerIdx == 0) repository.cachedBitmap(work.thumbUrl, preview = false) else null
            }
            LaunchedEffect(pagerIdx, originalUrl, pageObj) {
                if (pageObj != null) {
                    if (originalBitmap == null) {
                        originalBitmap = repository.loadOriginalPreview(pageObj.originalUrl)
                            ?: repository.loadImage(pageObj.previewUrl, preview = true)
                    }
                    if (originalBitmap != null) {
                        originalReadyPages = originalReadyPages + pagerIdx
                    }
                }
            }

            var zoomScale by remember(pagerIdx) { mutableFloatStateOf(1f) }
            var panX by remember(pagerIdx) { mutableFloatStateOf(0f) }
            var panY by remember(pagerIdx) { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(pagerIdx) {
                        detectTapGestures(
                            onTap = { chromeVisible = !chromeVisible },
                            onDoubleTap = {
                                if (zoomScale > 1.05f) {
                                    zoomScale = 1f; panX = 0f; panY = 0f
                                    if (pagerIdx == pagerState.currentPage) activePageZoom = 1f
                                } else {
                                    zoomScale = 2.2f
                                    if (pagerIdx == pagerState.currentPage) activePageZoom = 2.2f
                                }
                            }
                        )
                    }
                    .pointerInput(pagerIdx) {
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
                                if (pointerCount >= 2 || zoomScale > 1.02f) {
                                    val next = (zoomScale * zoomChange).coerceIn(1f, 3.5f)
                                    zoomScale = next
                                    if (pagerIdx == pagerState.currentPage) activePageZoom = next
                                    if (next > 1.02f) {
                                        val maxX = size.width * (next - 1f) / 2f
                                        val maxY = size.height * (next - 1f) / 2f
                                        panX = (panX + panChange.x).coerceIn(-maxX, maxX)
                                        panY = (panY + panChange.y).coerceIn(-maxY, maxY)
                                        event.changes.forEach { if (it.pressed) it.consume() }
                                    } else {
                                        panX = 0f; panY = 0f
                                    }
                                } else if (pointerCount == 1) {
                                    // Axis-locked downward dismiss: never hijack horizontal page swipes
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
                                if (dismissY.value > 170f) onDismiss()
                                else scope.launch { dismissY.animateTo(0f, spring(dampingRatio = 0.72f)) }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val bmp = originalBitmap ?: thumbBitmap
                if (bmp != null) {
                    ArtworkImageLayer(
                        bitmap = bmp,
                        effects = effects,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = panX
                                translationY = panY
                            }
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                        Text(
                            text = if (totalPages > 1) "加载第 ${pagerIdx + 1} / $totalPages 张…" else "加载原图中…",
                            color = Color(0xFFD0C9C0),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Top translucent toolbar (Back + Original badge + Page indicator)
        AnimatedVisibility(
            visible = chromeVisible && enterProgress.value > 0.5f && dismissProgress < 0.15f,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(130)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pill = RoundedCornerShape(99.dp)
                Row(
                    modifier = Modifier
                        .clip(pill)
                        .background(colors.mediaPillFill)
                        .border(0.75.dp, colors.mediaPillRim, pill)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Color(0xFFF3F0EA),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("返回", color = Color(0xFFF3F0EA), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (originalReady) "原图" else if (loadingPages) "读取原图…" else "加载原图…",
                        color = if (originalReady) colors.accent else Color(0xFFD0C9C0),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(pill)
                            .background(colors.mediaPillFill)
                            .border(0.75.dp, colors.mediaPillRim, pill)
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                    )
                    if (totalPages > 1) {
                        Text(
                            text = "${pagerState.currentPage + 1} / $totalPages",
                            color = Color(0xFFF3F0EA),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(pill)
                                .background(colors.mediaPillFill)
                                .border(0.75.dp, colors.mediaPillRim, pill)
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        // Bottom translucent action dock
        AnimatedVisibility(
            visible = chromeVisible && enterProgress.value > 0.5f && dismissProgress < 0.15f,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(130)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            val dockShape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dockShape)
                    .background(colors.mediaPillFill)
                    .border(0.8.dp, colors.mediaPillRim, dockShape)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = work.title.ifBlank { "作品 ${work.id}" },
                    color = Color(0xFFF3F0EA),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val authorName = work.artist.ifBlank { "Pixiv" }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = authorName,
                        color = if (onOpenAuthor != null && work.artistId.isNotBlank()) colors.accent else Color(0xFFA5A1AD),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .then(
                                if (onOpenAuthor != null && work.artistId.isNotBlank()) {
                                    Modifier.clickable { onOpenAuthor(work.artistId, authorName) }
                                } else Modifier
                            )
                    )
                    if (pageError != null) {
                        Text(
                            text = "· $pageError",
                            color = Color(0xFFA5A1AD),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (totalPages > 1) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(totalPages) { idx ->
                            val selected = idx == pagerState.currentPage
                            val pItem = pages.getOrNull(idx)
                            var miniThumb by remember(idx, pItem?.previewUrl) {
                                mutableStateOf(pItem?.previewUrl?.let { repository.cachedBitmap(it, preview = false) })
                            }
                            LaunchedEffect(idx, pItem?.previewUrl) {
                                val u = pItem?.previewUrl
                                if (miniThumb == null && !u.isNullOrBlank()) {
                                    miniThumb = repository.loadImage(u, preview = false)
                                }
                            }
                            val thumbShape = RoundedCornerShape(9.dp)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(thumbShape)
                                    .background(if (selected) colors.accent.copy(alpha = 0.28f) else Color(0x33FFFFFF))
                                    .border(
                                        width = if (selected) 1.6.dp else 0.7.dp,
                                        color = if (selected) colors.accent else Color(0x44FFFFFF),
                                        shape = thumbShape
                                    )
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                val b = miniThumb
                                if (b != null) {
                                    Image(
                                        bitmap = b.asImageBitmap(),
                                        contentDescription = "第 ${idx + 1} 张",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Text(
                                    text = "${idx + 1}",
                                    color = Color(0xFFF6F3EE),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(2.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xAA0A0A0E))
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onToggleDirectBookmark != null) {
                        StudioButton(
                            label = if (isBookmarked) "取消收藏" else "收藏",
                            onClick = onToggleDirectBookmark,
                            modifier = Modifier.weight(0.85f)
                        )
                    }
                    StudioButton(
                        label = "收藏队列",
                        onClick = { confirmBookmarkQueue = true },
                        modifier = Modifier.weight(0.85f)
                    )
                    StudioButton(
                        label = if (applying) "应用中…" else "设为壁纸",
                        primary = true,
                        enabled = !applying && !loadingPages && currentPageItem != null,
                        onClick = { confirmApply = true },
                        modifier = Modifier.weight(1.1f)
                    )
                }
            }
        }
    }

    if (confirmApply && currentPageItem != null) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("设为应用壁纸") },
            text = {
                val pageNote = if (pages.size > 1) "（第 ${currentPageItem.index + 1} 页）" else ""
                Text("将「${work.title.ifBlank { work.id }}」$pageNote 下载原图并设为当前应用壁纸？")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmApply = false
                    applying = true
                    val selectedPageIndex = currentPageItem.index
                    scope.launch {
                        try {
                            repository.applyAsWallpaper(
                                id = work.id,
                                pageIndex = selectedPageIndex,
                                title = work.title,
                                artist = work.artist,
                                artistId = work.artistId
                            )
                            onNotify("已设为应用壁纸")
                            onWallpaperApplied()
                        } catch (e: Exception) {
                            onNotify(e.message ?: "保存壁纸失败，请重试")
                        } finally {
                            applying = false
                        }
                    }
                }) { Text("确认应用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmApply = false }) { Text("取消") }
            }
        )
    }

    if (confirmBookmarkQueue) {
        AlertDialog(
            onDismissRequest = { confirmBookmarkQueue = false },
            title = { Text("加入待收藏队列") },
            text = { Text("将作品 ${work.id}（${work.title.ifBlank { "Pixiv 作品" }}）加入批量收藏队列，并前往选择公开或私密收藏？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBookmarkQueue = false
                    val main = activity as? MainActivity
                    val staged = main?.stageWallpaperBookmark(work.id) == true
                    if (staged) {
                        onNotify("已加入待收藏队列")
                        onOpenBatchQueue()
                    } else {
                        onNotify("当前无法加入队列（任务正忙、队列已满或 ID 超出范围）")
                    }
                }) { Text("加入并查看") }
            },
            dismissButton = {
                TextButton(onClick = { confirmBookmarkQueue = false }) { Text("取消") }
            }
        )
    }
}
