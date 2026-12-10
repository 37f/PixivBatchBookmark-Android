package com.openai.pixivbatchbookmark.ui.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.WallpaperEntry
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.ScrollEdgeCompactHeader
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun HomeScreen(
    currentEntry: WallpaperEntry?,
    currentBitmap: Bitmap?,
    effects: WallpaperEffects,
    history: List<WallpaperEntry>,
    loadThumb: suspend (WallpaperEntry) -> Bitmap?,
    bottomContentPaddingDp: Int,
    onOpenImmersive: () -> Unit,
    onOpenSwitchSheet: () -> Unit,
    onOpenEffectsSheet: () -> Unit,
    onOpenHistorySheet: () -> Unit,
    onRandomShuffle: () -> Unit,
    onOpenCollection: () -> Unit,
    onSelectHistory: (WallpaperEntry) -> Unit,
    onClearHistory: () -> Unit = {},
    onOpenAuthor: (String, String) -> Unit = { _, _ -> }
) {
    val colors = LocalGalleryColors.current
    val scroll = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val headerProgress = (scroll.value / thresholdPx).coerceIn(0f, 1f)
    var confirmClear by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = (bottomContentPaddingDp + 24).dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pixiv 艺术馆",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.8).sp,
                        color = colors.textPrimary,
                        modifier = Modifier.graphicsLayer { alpha = (1f - headerProgress * 1.15f).coerceIn(0f, 1f) }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "私人插画收藏与壁纸空间",
                        fontSize = 14.sp,
                        color = colors.textSecondary
                    )
                }
                if (currentEntry != null) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(currentEntry.color))
                            .border(1.dp, colors.glassRim, CircleShape)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // First-screen Hero Artwork Card
            val heroShape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .clip(heroShape)
                    .background(Color(0xFF141416))
                    .border(0.85.dp, colors.glassRim, heroShape)
                    .clickable(onClick = onOpenImmersive)
            ) {
                if (currentBitmap != null) {
                    ArtworkImageLayer(
                        bitmap = currentBitmap,
                        effects = effects,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(142.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC0E0E10)))
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                ) {
                    Text(
                        text = "当前壁纸",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = currentEntry?.title ?: "未设置壁纸",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF6F2EC),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!currentEntry?.artist.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        val artistName = currentEntry?.artist.orEmpty()
                        val artistId = currentEntry?.artistId.orEmpty()
                        Text(
                            text = "画师 · $artistName",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (artistId.isNotBlank()) colors.accent else Color(0xFFE5DFD5),
                            modifier = Modifier.then(
                                if (artistId.isNotBlank()) {
                                    Modifier.clickable { onOpenAuthor(artistId, artistName) }
                                } else Modifier
                            )
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    val timeLabel = currentEntry?.takeIf { it.appliedAt > 0 }?.let {
                        "应用时间 · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(it.appliedAt))
                    } ?: "轻点画面进入沉浸预览"
                    Text(
                        text = timeLabel,
                        fontSize = 12.sp,
                        color = Color(0xFFD0C9C0)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioButton("切换壁纸", onClick = onOpenSwitchSheet, primary = true, modifier = Modifier.weight(1f))
                StudioButton("调整效果", onClick = onOpenEffectsSheet, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioButton("随机换一张", onClick = onRandomShuffle, modifier = Modifier.weight(1f))
                StudioButton("浏览 Pixiv 收藏", onClick = onOpenCollection, modifier = Modifier.weight(1f))
            }

            // Secondary horizontal Wallpaper History strip
            Spacer(Modifier.height(26.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "最近壁纸历史",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (history.isNotEmpty()) {
                    Text(
                        text = "清空",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFE06C75),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { confirmClear = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = "管理全部",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenHistorySheet)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(10.dp))
            if (history.isEmpty()) {
                Text(
                    text = "切换或设为壁纸后，最近 16 条记录会保留在这里。",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(history.take(12), key = { it.key }) { entry ->
                        val active = entry.key == currentEntry?.key
                        var thumb by remember(entry.key) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(entry.key) { thumb = loadThumb(entry) }
                        val cardShape = RoundedCornerShape(16.dp)
                        Column(
                            modifier = Modifier
                                .width(116.dp)
                                .clip(cardShape)
                                .background(colors.surface)
                                .border(
                                    width = if (active) 1.5.dp else 0.75.dp,
                                    color = if (active) colors.accent else colors.divider,
                                    shape = cardShape
                                )
                                .clickable {
                                    if (active) onOpenImmersive() else onSelectHistory(entry)
                                }
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(130.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Color(entry.color))
                            ) {
                                thumb?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = entry.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = entry.title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (active) colors.accent else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            if (entry.artist.isNotBlank()) {
                                Text(
                                    text = entry.artist,
                                    fontSize = 10.sp,
                                    color = if (entry.artistId.isNotBlank()) colors.accent.copy(alpha = 0.85f) else colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                        .then(
                                            if (entry.artistId.isNotBlank()) {
                                                Modifier.clickable { onOpenAuthor(entry.artistId, entry.artist) }
                                            } else Modifier
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }

        ScrollEdgeCompactHeader(
            title = "Pixiv 艺术馆",
            progress = headerProgress,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空最近壁纸历史") },
            text = { Text("确定清除全部 ${history.size} 条本地壁纸历史记录吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearHistory()
                }) { Text("确认清空", color = Color(0xFFE06C75)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }
}

@Composable
internal fun ArtworkImageLayer(
    bitmap: Bitmap,
    effects: WallpaperEffects,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    val gain = effects.brightness.coerceIn(35, 140) / 100f
    val colorMatrix = remember(gain) {
        ColorMatrix().apply { setToScale(gain, gain, gain, 1f) }
    }
    val blurDp = (effects.blur * 0.24f).dp
    Box(modifier = modifier) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            colorFilter = ColorFilter.colorMatrix(colorMatrix),
            modifier = Modifier
                .fillMaxSize()
                .then(if (effects.blur > 0) Modifier.blur(blurDp) else Modifier)
        )
        if (effects.shade > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = effects.shade.coerceIn(0, 85) / 100f))
            )
        }
    }
}

/** Full-screen immersive wallpaper viewer with single-tap chrome toggle and finger-tracking swipe-to-dismiss. */
@Composable
internal fun ImmersiveWallpaperViewer(
    bitmap: Bitmap?,
    effects: WallpaperEffects,
    onDismiss: () -> Unit,
    onOpenEffects: () -> Unit,
    onOpenSwitch: () -> Unit,
    onShuffle: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    var chromeVisible by remember { mutableStateOf(true) }
    val dragY = remember { Animatable(0f) }

    val progress = (dragY.value / 420f).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 1f - progress * 0.85f))
            .pointerInput(Unit) {
                detectTapGestures { chromeVisible = !chromeVisible }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, amount ->
                        scope.launch { dragY.snapTo((dragY.value + amount).coerceAtLeast(0f)) }
                    },
                    onDragEnd = {
                        if (dragY.value > 180f) {
                            onDismiss()
                        } else {
                            scope.launch { dragY.animateTo(0f, spring(dampingRatio = 0.72f)) }
                        }
                    },
                    onDragCancel = {
                        scope.launch { dragY.animateTo(0f, spring(dampingRatio = 0.72f)) }
                    }
                )
            }
    ) {
        if (bitmap != null) {
            ArtworkImageLayer(
                bitmap = bitmap,
                effects = effects,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = dragY.value
                        val scale = 1f - progress * 0.14f
                        scaleX = scale
                        scaleY = scale
                    }
            )
        }

        AnimatedVisibility(
            visible = chromeVisible && progress < 0.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(18.dp)
        ) {
            val pill = RoundedCornerShape(99.dp)
            Text(
                text = "返回",
                color = Color(0xFFF6F2EC),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(pill)
                    .background(colors.mediaPillFill)
                    .border(0.85.dp, colors.mediaPillRim, pill)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }

        AnimatedVisibility(
            visible = chromeVisible && progress < 0.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            val dockShape = RoundedCornerShape(28.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dockShape)
                    .background(colors.mediaPillFill)
                    .border(0.85.dp, colors.mediaPillRim, dockShape)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioButton("调整效果", onClick = onOpenEffects, modifier = Modifier.weight(1f))
                StudioButton("切换壁纸", onClick = onOpenSwitch, primary = true, modifier = Modifier.weight(1f))
                StudioButton("随机", onClick = onShuffle, modifier = Modifier.weight(0.75f))
            }
        }
    }
}
