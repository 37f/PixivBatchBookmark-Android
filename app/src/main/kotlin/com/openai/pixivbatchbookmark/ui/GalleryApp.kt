package com.openai.pixivbatchbookmark.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PlaylistAddCheck
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.openai.pixivbatchbookmark.StudioDesign
import com.openai.pixivbatchbookmark.StudioSettings
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.WallpaperEntry
import com.openai.pixivbatchbookmark.WallpaperLibrary
import com.openai.pixivbatchbookmark.WallpaperRotation
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.theme.PixivGalleryTheme
import com.openai.pixivbatchbookmark.theme.SurfaceStyle
import com.openai.pixivbatchbookmark.ui.collection.AuthorProfileScreen
import com.openai.pixivbatchbookmark.ui.collection.CollectionScreen
import com.openai.pixivbatchbookmark.ui.collection.NovelReaderScreen
import com.openai.pixivbatchbookmark.ui.collection.PixivGalleryRepository
import com.openai.pixivbatchbookmark.ui.collection.WallpaperSearchScreen
import com.openai.pixivbatchbookmark.ui.common.NoticeController
import com.openai.pixivbatchbookmark.ui.common.NoticeHost
import com.openai.pixivbatchbookmark.ui.glass.AdaptiveSideRail
import com.openai.pixivbatchbookmark.ui.glass.GalleryNavTab
import com.openai.pixivbatchbookmark.ui.glass.LiquidGlassBottomBar
import com.openai.pixivbatchbookmark.ui.home.HomeScreen
import com.openai.pixivbatchbookmark.ui.home.ImmersiveWallpaperViewer
import com.openai.pixivbatchbookmark.ui.settings.SettingsScreen
import com.openai.pixivbatchbookmark.ui.sheets.RotationScheduleSheet
import com.openai.pixivbatchbookmark.ui.sheets.WallpaperEffectsSheet
import com.openai.pixivbatchbookmark.ui.sheets.WallpaperHistorySheet
import com.openai.pixivbatchbookmark.ui.sheets.WallpaperSwitchSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class GalleryAppState {
    var selectedTab by mutableIntStateOf(0)
    var loginStatus by mutableStateOf("会话待检查")
    var checkingLogin by mutableStateOf(false)
    var keyboardVisible by mutableStateOf(false)
    var homeImmersive by mutableStateOf(false)
    var collectionReloadSignal by mutableIntStateOf(0)
}

@Composable
internal fun GalleryApp(
    activity: Activity,
    state: GalleryAppState,
    batchView: View,
    onLogin: () -> Unit,
    onCheckLogin: () -> Unit,
    onCancelCheckLogin: () -> Unit,
    onClearLogin: () -> Unit,
    onOpenPixiv: () -> Unit,
    onProxy: () -> Unit,
    onImmersionChanged: (Boolean) -> Unit,
    onThemeChanged: (Boolean, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { StudioSettings(context) }
    val uiPrefs = remember { context.getSharedPreferences("gallery-compose-ui", Context.MODE_PRIVATE) }
    val library = remember { WallpaperLibrary(context) }
    val repository = remember { PixivGalleryRepository(context, library) }
    val notice = remember { NoticeController() }

    var isDark by remember { mutableStateOf(!prefs.light) }
    var surfaceStyle by remember { mutableStateOf(SurfaceStyle.fromKey(uiPrefs.getString("surface_style", "default"))) }
    var dynamicTint by remember { mutableStateOf(prefs.dynamic) }
    var effects by remember { mutableStateOf(prefs.effects) }
    var rotationMinutes by remember { mutableIntStateOf(prefs.interval) }
    var narrowColumns by remember { mutableIntStateOf(uiPrefs.getInt("narrow_cols", 2)) }
    var wideColumns by remember { mutableIntStateOf(uiPrefs.getInt("wide_cols", 4)) }

    var currentEntry by remember { mutableStateOf<WallpaperEntry?>(null) }
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var history by remember { mutableStateOf<List<WallpaperEntry>>(emptyList()) }

    var showSwitchSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showEffectsSheet by remember { mutableStateOf(false) }
    var showRotationSheet by remember { mutableStateOf(false) }
    var galleryImmersive by remember { mutableStateOf(false) }
    var wallpaperSearchOpen by remember { mutableStateOf(false) }
    var activeAuthor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var activeNovelId by remember { mutableStateOf<String?>(null) }
    var navMinimized by remember { mutableStateOf(false) }

    // Global synced sets so history swipe-left and overlays accurately reflect bookmark & unbookmark changes
    var bookmarkedArtworkIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var unbookmarkedArtworkIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bookmarkedNovelIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var unbookmarkedNovelIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val reducedMotion = remember {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) { false }
    }

    fun refreshWallpaper() {
        scope.launch {
            val (entry, hist) = withContext(Dispatchers.IO) { library.current() to library.history() }
            history = hist
            if (currentEntry?.key != entry.key || currentBitmap == null) {
                val bmp = withContext(Dispatchers.IO) { library.decode(entry) }
                currentEntry = entry
                if (bmp != null) currentBitmap = bmp
            }
        }
    }

    fun updateArtworkBookmarkState(artworkId: String, bookmarked: Boolean) {
        if (artworkId.isBlank()) return
        if (bookmarked) {
            bookmarkedArtworkIds = bookmarkedArtworkIds + artworkId
            unbookmarkedArtworkIds = unbookmarkedArtworkIds - artworkId
        } else {
            bookmarkedArtworkIds = bookmarkedArtworkIds - artworkId
            unbookmarkedArtworkIds = unbookmarkedArtworkIds + artworkId
        }
    }

    fun updateNovelBookmarkState(novelId: String, bookmarked: Boolean) {
        if (novelId.isBlank()) return
        if (bookmarked) {
            bookmarkedNovelIds = bookmarkedNovelIds + novelId
            unbookmarkedNovelIds = unbookmarkedNovelIds - novelId
        } else {
            bookmarkedNovelIds = bookmarkedNovelIds - novelId
            unbookmarkedNovelIds = unbookmarkedNovelIds + novelId
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val legacy = activity.getPreferences(Activity.MODE_PRIVATE).getInt("wallpaper_index", 1)
            try { library.migrate(legacy) } catch (_: Exception) { }
        }
        refreshWallpaper()
    }

    DisposableEffect(Unit) {
        val listener = Runnable { refreshWallpaper() }
        WallpaperLibrary.observe(listener)
        onDispose { WallpaperLibrary.unobserve(listener) }
    }

    val navTabs = remember {
        listOf(
            GalleryNavTab(0, "首页", Icons.Outlined.Home, Icons.Rounded.Home),
            GalleryNavTab(1, "收藏", Icons.Outlined.Collections, Icons.Rounded.Collections),
            GalleryNavTab(2, "批量", Icons.Outlined.PlaylistAddCheck, Icons.Rounded.PlaylistAddCheck),
            GalleryNavTab(3, "设置", Icons.Outlined.Tune, Icons.Rounded.Tune)
        )
    }

    val artSeed = if (dynamicTint) currentEntry?.color ?: StudioDesign.DEFAULT_ACCENT else StudioDesign.DEFAULT_ACCENT
    PixivGalleryTheme(isDark = isDark, style = surfaceStyle, artColorArgb = artSeed) {
        val colors = LocalGalleryColors.current
        LaunchedEffect(colors.isDark, artSeed) {
            onThemeChanged(colors.isDark, artSeed)
        }
        BackHandler(enabled = state.homeImmersive) {
            state.homeImmersive = false
            onImmersionChanged(false)
        }
        // Shared backdrop strictly attached to the CONTENT sibling box (never wrapping LiquidGlassBottomBar)
        val contentBackdrop = rememberLayerBackdrop()

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 600.dp
            val bottomPaddingDp = if (isWide) 16 else 84
            val hideNav = state.keyboardVisible ||
                state.homeImmersive ||
                wallpaperSearchOpen ||
                activeAuthor != null ||
                activeNovelId != null ||
                (state.selectedTab == 1 && galleryImmersive)

            Row(modifier = Modifier.fillMaxSize()) {
                if (isWide && !hideNav) {
                    AdaptiveSideRail(
                        tabs = navTabs,
                        selectedIndex = state.selectedTab,
                        onSelect = { idx ->
                            state.selectedTab = idx
                            navMinimized = false
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    // SIBLING 1: Background + Active Tab Content recorded into `contentBackdrop`
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(contentBackdrop)
                            .background(colors.canvas)
                    ) {
                        AmbientBackdropLayer(
                            style = surfaceStyle,
                            bitmap = currentBitmap,
                            accent = colors.accent
                        )

                        Box(modifier = Modifier.fillMaxSize().zIndex(if (state.selectedTab == 0) 1f else 0f)) {
                            if (state.selectedTab == 0) {
                                HomeScreen(
                                    currentEntry = currentEntry,
                                    currentBitmap = currentBitmap,
                                    effects = effects,
                                    history = history,
                                    loadThumb = { entry -> withContext(Dispatchers.IO) { library.small(entry) } },
                                    bottomContentPaddingDp = bottomPaddingDp,
                                    onOpenImmersive = {
                                        state.homeImmersive = true
                                        onImmersionChanged(true)
                                    },
                                    onOpenSwitchSheet = { showSwitchSheet = true },
                                    onOpenEffectsSheet = { showEffectsSheet = true },
                                    onOpenHistorySheet = { showHistorySheet = true },
                                    onRandomShuffle = {
                                        scope.launch {
                                            val picked = withContext(Dispatchers.IO) { library.shuffle(false) }
                                            notice.show(if (picked != null) "已随机切换：${picked.title}" else "没有其他可切换的壁纸")
                                        }
                                    },
                                    onOpenCollection = { state.selectedTab = 1 },
                                    onSelectHistory = { entry ->
                                        scope.launch {
                                            withContext(Dispatchers.IO) { library.select(entry.key) }
                                            notice.show("已切换壁纸：${entry.title}")
                                        }
                                    },
                                    onClearHistory = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { library.clear() }
                                            notice.show("已清空全部壁纸历史")
                                        }
                                    },
                                    onOpenAuthor = { uid, name -> activeAuthor = uid to name }
                                )
                            }
                        }

                        if (state.selectedTab == 1) {
                            CollectionScreen(
                                repository = repository,
                                effects = effects,
                                narrowColumns = narrowColumns,
                                wideColumns = wideColumns,
                                bottomContentPaddingDp = bottomPaddingDp,
                                reloadSignal = state.collectionReloadSignal,
                                bookmarkedNovelIds = bookmarkedNovelIds,
                                unbookmarkedNovelIds = unbookmarkedNovelIds,
                                onOpenLogin = onLogin,
                                onOpenWallpaperSearch = { wallpaperSearchOpen = true },
                                onOpenAuthor = { uid, name -> activeAuthor = uid to name },
                                onOpenNovel = { novelId -> activeNovelId = novelId },
                                onArtworksSynced = { ids ->
                                    bookmarkedArtworkIds = bookmarkedArtworkIds + ids
                                    unbookmarkedArtworkIds = unbookmarkedArtworkIds - ids.toSet()
                                },
                                onArtworkUnbookmarked = { id -> updateArtworkBookmarkState(id, false) },
                                onNovelBookmarkChanged = { id, bm, _ -> updateNovelBookmarkState(id, bm) },
                                onWallpaperApplied = {
                                    state.selectedTab = 0
                                    refreshWallpaper()
                                },
                                onImmersionChanged = { galleryImmersive = it },
                                onScrollMinimize = { navMinimized = it },
                                onNotify = { notice.show(it) }
                            )
                        }

                        if (state.selectedTab == 2) {
                            AndroidView(
                                factory = { batchView },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        if (state.selectedTab == 3) {
                            SettingsScreen(
                                loginStatus = state.loginStatus,
                                checkingLogin = state.checkingLogin,
                                isDark = isDark,
                                surfaceStyle = surfaceStyle,
                                dynamicTint = dynamicTint,
                                narrowColumns = narrowColumns,
                                wideColumns = wideColumns,
                                rotationSummary = prefs.rotationSummary(history.size),
                                rotationIntervalLabel = prefs.intervalLabel(),
                                bottomContentPaddingDp = bottomPaddingDp,
                                onLogin = onLogin,
                                onCheckLogin = onCheckLogin,
                                onCancelCheckLogin = onCancelCheckLogin,
                                onOpenPixiv = onOpenPixiv,
                                onClearLogin = {
                                    repository.evictAll()
                                    bookmarkedArtworkIds = emptySet()
                                    unbookmarkedArtworkIds = emptySet()
                                    bookmarkedNovelIds = emptySet()
                                    unbookmarkedNovelIds = emptySet()
                                    state.collectionReloadSignal++
                                    onClearLogin()
                                },
                                onToggleDark = { dark ->
                                    isDark = dark
                                    prefs.light = !dark
                                },
                                onSelectStyle = { next ->
                                    surfaceStyle = next
                                    uiPrefs.edit().putString("surface_style", next.key).apply()
                                },
                                onToggleDynamic = { enabled ->
                                    dynamicTint = enabled
                                    prefs.dynamic = enabled
                                },
                                onCycleNarrowColumns = {
                                    narrowColumns = if (narrowColumns == 2) 3 else 2
                                    uiPrefs.edit().putInt("narrow_cols", narrowColumns).apply()
                                },
                                onCycleWideColumns = {
                                    wideColumns = when (wideColumns) { 3 -> 4; 4 -> 5; else -> 3 }
                                    uiPrefs.edit().putInt("wide_cols", wideColumns).apply()
                                },
                                onOpenEffects = { showEffectsSheet = true },
                                onOpenRotation = { showRotationSheet = true },
                                onOpenHistory = { showHistorySheet = true },
                                onOpenProxy = onProxy,
                                onClearHistory = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { library.clear() }
                                        notice.show("已清除本地壁纸历史")
                                    }
                                }
                            )
                        }
                    }

                    // SIBLING 2: Floating Liquid Glass Capsule Bottom Bar sampling `contentBackdrop`
                    if (!isWide && !hideNav) {
                        LiquidGlassBottomBar(
                            tabs = navTabs,
                            selectedIndex = state.selectedTab,
                            backdrop = contentBackdrop,
                            minimized = navMinimized && state.selectedTab == 1,
                            reducedMotion = reducedMotion,
                            onSelect = { idx ->
                                state.selectedTab = idx
                                navMinimized = false
                            },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    // Full-screen Home Immersive Viewer
                    if (state.homeImmersive) {
                        ImmersiveWallpaperViewer(
                            bitmap = currentBitmap,
                            effects = effects,
                            onDismiss = {
                                state.homeImmersive = false
                                onImmersionChanged(false)
                            },
                            onOpenEffects = { showEffectsSheet = true },
                            onOpenSwitch = { showSwitchSheet = true },
                            onShuffle = {
                                scope.launch {
                                    val picked = withContext(Dispatchers.IO) { library.shuffle(false) }
                                    if (picked != null) notice.show("已切换：${picked.title}")
                                }
                            }
                        )
                    }

                    // Fullscreen Multi-Mode Search (Wallpapers / Authors / Novels)
                    if (wallpaperSearchOpen) {
                        WallpaperSearchScreen(
                            activity = activity,
                            repository = repository,
                            effects = effects,
                            reloadSignal = state.collectionReloadSignal,
                            bookmarkedArtworkIds = bookmarkedArtworkIds,
                            unbookmarkedArtworkIds = unbookmarkedArtworkIds,
                            bookmarkedNovelIds = bookmarkedNovelIds,
                            unbookmarkedNovelIds = unbookmarkedNovelIds,
                            onBack = { wallpaperSearchOpen = false },
                            onOpenLogin = onLogin,
                            onOpenBatchQueue = {
                                wallpaperSearchOpen = false
                                state.selectedTab = 2
                            },
                            onOpenAuthor = { uid, name -> activeAuthor = uid to name },
                            onOpenNovel = { novelId -> activeNovelId = novelId },
                            onArtworkBookmarkChanged = { id, bm, _ -> updateArtworkBookmarkState(id, bm) },
                            onNovelBookmarkChanged = { id, bm, _ -> updateNovelBookmarkState(id, bm) },
                            onWallpaperApplied = {
                                wallpaperSearchOpen = false
                                state.selectedTab = 0
                                refreshWallpaper()
                            },
                            onNotify = { notice.show(it) }
                        )
                    }

                    // Author Profile Overlay (all artworks + all novels)
                    val authorTarget = activeAuthor
                    if (authorTarget != null) {
                        AuthorProfileScreen(
                            activity = activity,
                            authorId = authorTarget.first,
                            initialAuthorName = authorTarget.second,
                            repository = repository,
                            effects = effects,
                            bookmarkedArtworkIds = bookmarkedArtworkIds,
                            unbookmarkedArtworkIds = unbookmarkedArtworkIds,
                            bookmarkedNovelIds = bookmarkedNovelIds,
                            unbookmarkedNovelIds = unbookmarkedNovelIds,
                            onBack = { activeAuthor = null },
                            onOpenLogin = onLogin,
                            onOpenBatchQueue = {
                                activeAuthor = null
                                wallpaperSearchOpen = false
                                state.selectedTab = 2
                            },
                            onOpenNovel = { novelId -> activeNovelId = novelId },
                            onArtworkBookmarkChanged = { id, bm, _ -> updateArtworkBookmarkState(id, bm) },
                            onNovelBookmarkChanged = { id, bm, _ -> updateNovelBookmarkState(id, bm) },
                            onWallpaperApplied = {
                                activeAuthor = null
                                wallpaperSearchOpen = false
                                state.selectedTab = 0
                                refreshWallpaper()
                            },
                            onNotify = { notice.show(it) }
                        )
                    }

                    // Novel Reader Overlay
                    val novelTarget = activeNovelId
                    if (novelTarget != null) {
                        NovelReaderScreen(
                            novelId = novelTarget,
                            repository = repository,
                            bookmarkedNovelIds = bookmarkedNovelIds,
                            unbookmarkedNovelIds = unbookmarkedNovelIds,
                            onBack = { activeNovelId = null },
                            onOpenAuthor = { uid, name ->
                                activeNovelId = null
                                activeAuthor = uid to name
                            },
                            onBookmarkStateChanged = { id, bm, _ -> updateNovelBookmarkState(id, bm) },
                            onNotify = { notice.show(it) }
                        )
                    }

                    // Top floating Notice Capsule
                    NoticeHost(controller = notice, modifier = Modifier.align(Alignment.TopCenter))
                }
            }

            // Draggable Bottom Sheets
            if (showSwitchSheet) {
                WallpaperSwitchSheet(
                    onDismiss = { showSwitchSheet = false },
                    onOpenCollection = {
                        if (state.homeImmersive) {
                            state.homeImmersive = false
                            onImmersionChanged(false)
                        }
                        state.selectedTab = 1
                    },
                    onRandomShuffle = {
                        scope.launch {
                            val picked = withContext(Dispatchers.IO) { library.shuffle(false) }
                            notice.show(if (picked != null) "已切换：${picked.title}" else "没有其他壁纸")
                        }
                    },
                    onOpenHistory = { showHistorySheet = true },
                    onSelectBuiltIn = { key ->
                        scope.launch { withContext(Dispatchers.IO) { library.select(key) } }
                    }
                )
            }

            if (showHistorySheet) {
                WallpaperHistorySheet(
                    history = history,
                    bookmarkedArtworkIds = bookmarkedArtworkIds,
                    loadThumb = { entry -> withContext(Dispatchers.IO) { library.small(entry) } },
                    onDismiss = { showHistorySheet = false },
                    onSelect = { entry ->
                        scope.launch {
                            withContext(Dispatchers.IO) { library.select(entry.key) }
                            notice.show("已应用：${entry.title}")
                        }
                    },
                    onDeleteEntry = { entry ->
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) { library.remove(entry.key) }
                            if (deleted) notice.show("已删除历史壁纸：${entry.title}")
                        }
                    },
                    onClearAll = {
                        scope.launch {
                            withContext(Dispatchers.IO) { library.clear() }
                            notice.show("已清空全部历史壁纸")
                        }
                    },
                    onBookmarkEntry = { entry ->
                        val artworkId = entry.resolvedArtworkId
                        when {
                            entry.isBuiltIn || artworkId.isBlank() -> {
                                notice.show("内置壁纸无需收藏到 Pixiv")
                            }
                            artworkId in bookmarkedArtworkIds -> {
                                notice.show("已收藏：${entry.title}")
                            }
                            else -> {
                                scope.launch {
                                    try {
                                        repository.bookmarkArtwork(artworkId)
                                        updateArtworkBookmarkState(artworkId, true)
                                        notice.show("已收藏：${entry.title}")
                                    } catch (e: Exception) {
                                        notice.show(e.message ?: "收藏失败，请先登录 Pixiv")
                                    }
                                }
                            }
                        }
                    },
                    onOpenAuthor = { uid, name -> activeAuthor = uid to name }
                )
            }

            if (showEffectsSheet) {
                WallpaperEffectsSheet(
                    initial = effects,
                    onLivePreview = { effects = it },
                    onCancelRestore = { orig ->
                        effects = orig
                        showEffectsSheet = false
                    },
                    onCommit = { committed ->
                        effects = committed
                        prefs.effects = committed
                        showEffectsSheet = false
                        notice.show("壁纸效果已保存")
                    }
                )
            }

            if (showRotationSheet) {
                RotationScheduleSheet(
                    currentMinutes = rotationMinutes,
                    historyCount = history.size,
                    onDismiss = { showRotationSheet = false },
                    onSelectMinutes = { min ->
                        val prev = rotationMinutes
                        rotationMinutes = min
                        prefs.interval = min
                        if (WallpaperRotation.schedule(context, min)) {
                            notice.show(if (min == 0) "已关闭自动轮换" else "已开启自动轮换 · ${prefs.intervalLabel()}")
                        } else {
                            rotationMinutes = prev
                            prefs.interval = prev
                            notice.show("系统暂时无法保存此轮换间隔")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AmbientBackdropLayer(
    style: SurfaceStyle,
    bitmap: Bitmap?,
    accent: Color
) {
    when (style) {
        SurfaceStyle.RETRO_GLASS -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF24262B), Color(0xFF17191D), Color(0xFF0A0B0D)))
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(listOf(accent.copy(alpha = 0.14f), Color.Transparent))
                    )
            )
        }
        SurfaceStyle.WHITE_MIST -> {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(64.dp) else Modifier)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.16f))
                    .background(Color.Black.copy(alpha = 0.38f))
            )
        }
        SurfaceStyle.DEFAULT -> Unit
    }
}
