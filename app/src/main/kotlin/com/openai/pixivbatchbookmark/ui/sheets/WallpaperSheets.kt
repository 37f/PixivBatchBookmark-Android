package com.openai.pixivbatchbookmark.ui.sheets

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.WallpaperEffects
import com.openai.pixivbatchbookmark.WallpaperEntry
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallpaperSwitchSheet(
    onDismiss: () -> Unit,
    onOpenCollection: () -> Unit,
    onRandomShuffle: () -> Unit,
    onOpenHistory: () -> Unit,
    onSelectBuiltIn: (String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("切换壁纸", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.height(14.dp))
            StudioButton("从 Pixiv 收藏挑选", primary = true, onClick = { onDismiss(); onOpenCollection() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            StudioButton("随机换一张", onClick = { onDismiss(); onRandomShuffle() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            StudioButton("本地壁纸历史", onClick = { onDismiss(); onOpenHistory() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text("内置壁纸", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textSecondary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StudioButton("秋叶", onClick = { onDismiss(); onSelectBuiltIn("autumn") }, modifier = Modifier.weight(1f))
                StudioButton("粉色兔耳", onClick = { onDismiss(); onSelectBuiltIn("pink") }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/**
 * Local Wallpaper History Sheet supporting:
 * - Single delete (右滑单删 / trash button)
 * - Clear all (全删)
 * - Swipe left to bookmark (左滑收藏; shows 「已收藏」 when already bookmarked)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallpaperHistorySheet(
    history: List<WallpaperEntry>,
    bookmarkedArtworkIds: Set<String> = emptySet(),
    loadThumb: suspend (WallpaperEntry) -> Bitmap?,
    onDismiss: () -> Unit,
    onSelect: (WallpaperEntry) -> Unit,
    onDeleteEntry: (WallpaperEntry) -> Unit = {},
    onClearAll: () -> Unit = {},
    onBookmarkEntry: (WallpaperEntry) -> Unit = {},
    onOpenAuthor: (String, String) -> Unit = { _, _ -> }
) {
    val colors = LocalGalleryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var confirmClearAll by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("本地壁纸历史", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text(
                        text = "右滑单删 · 左滑收藏（已收藏左滑显示已收藏）",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                if (history.isNotEmpty()) {
                    Text(
                        text = "清空全部",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFE06C75),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x22E06C75))
                            .clickable { confirmClearAll = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (history.isEmpty()) {
                Text("设置一张壁纸后，会在这里保留最近 16 条记录。", fontSize = 14.sp, color = colors.textSecondary)
                Spacer(Modifier.height(24.dp))
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(history, key = { it.key }) { entry ->
                        val artworkId = entry.resolvedArtworkId
                        val isBookmarked = artworkId.isNotBlank() && artworkId in bookmarkedArtworkIds
                        SwipeableHistoryRow(
                            entry = entry,
                            isBookmarked = isBookmarked,
                            loadThumb = loadThumb,
                            onSelect = { onDismiss(); onSelect(entry) },
                            onDelete = { onDeleteEntry(entry) },
                            onBookmark = { onBookmarkEntry(entry) },
                            onOpenAuthor = { uid, name ->
                                onDismiss()
                                onOpenAuthor(uid, name)
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("清空全部壁纸历史") },
            text = { Text("确定删除全部 ${history.size} 条本地历史壁纸记录吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAll = false
                    onClearAll()
                }) { Text("确认清空", color = Color(0xFFE06C75)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SwipeableHistoryRow(
    entry: WallpaperEntry,
    isBookmarked: Boolean,
    loadThumb: suspend (WallpaperEntry) -> Bitmap?,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onBookmark: () -> Unit,
    onOpenAuthor: (String, String) -> Unit
) {
    val colors = LocalGalleryColors.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val triggerPx = with(density) { 86.dp.toPx() }
    val maxDragPx = with(density) { 126.dp.toPx() }
    val offsetX = remember(entry.key) { Animatable(0f) }

    var thumb by remember(entry.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.key) { thumb = loadThumb(entry) }

    val rowShape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
    ) {
        // Background action rails revealed by horizontal drag
        val isSwipingRight = offsetX.value > 0f
        val isSwipingLeft = offsetX.value < 0f
        val bgColor = when {
            isSwipingRight -> Color(0xFF9E2F3B)
            isSwipingLeft && isBookmarked -> colors.accent.copy(alpha = 0.28f)
            isSwipingLeft -> colors.accent.copy(alpha = 0.85f)
            else -> colors.sheetItemSurface
        }

        Row(
            modifier = Modifier
                .matchParentSize()
                .background(bgColor)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left rail (revealed when swiping right -> delete)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSwipingRight) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "删除",
                        tint = Color(0xFFF6F2EC),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (offsetX.value >= triggerPx) "松手删除" else "右滑删除",
                        color = Color(0xFFF6F2EC),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Right rail (revealed when swiping left -> bookmark / 已收藏)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSwipingLeft) {
                    val label = when {
                        entry.isBuiltIn -> "内置壁纸"
                        isBookmarked -> "已收藏"
                        offsetX.value <= -triggerPx -> "松手收藏"
                        else -> "左滑收藏"
                    }
                    val tint = if (isBookmarked) colors.accent else Color(0xFFF6F2EC)
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = label,
                        color = tint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Foreground draggable history card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .clip(rowShape)
                .background(colors.sheetItemSurface)
                .border(0.75.dp, colors.divider, rowShape)
                .pointerInput(entry.key, isBookmarked) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, dragAmount ->
                            scope.launch {
                                val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                                offsetX.snapTo(next)
                            }
                        },
                        onDragEnd = {
                            scope.launch {
                                when {
                                    offsetX.value >= triggerPx -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onDelete()
                                    }
                                    offsetX.value <= -triggerPx -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onBookmark()
                                        offsetX.animateTo(0f, spring(dampingRatio = 0.78f))
                                    }
                                    else -> {
                                        offsetX.animateTo(0f, spring(dampingRatio = 0.78f))
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f, spring(dampingRatio = 0.78f)) }
                        }
                    )
                }
                .clickable(onClick = onSelect)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(entry.color))
            ) {
                thumb?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.artist.isNotBlank()) {
                        Text(
                            text = entry.artist,
                            fontSize = 12.sp,
                            color = if (entry.artistId.isNotBlank()) colors.accent else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.then(
                                if (entry.artistId.isNotBlank()) {
                                    Modifier.clickable { onOpenAuthor(entry.artistId, entry.artist) }
                                } else Modifier
                            )
                        )
                        Text("·", fontSize = 11.sp, color = colors.textSecondary)
                    }
                    Text(
                        text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                            .format(Date(entry.appliedAt)),
                        fontSize = 11.sp,
                        color = colors.textSecondary
                    )
                }
            }
            if (isBookmarked) {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = "已收藏",
                    tint = colors.accent,
                    modifier = Modifier.padding(end = 6.dp).size(16.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除此条历史",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Live draggable Wallpaper Effects Sheet.
 * Uses a light scrim (20% black) so the artwork above remains clearly visible during real-time tuning.
 * Dismissing/canceling restores [initial]; tapping "完成" commits and persists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallpaperEffectsSheet(
    initial: WallpaperEffects,
    onLivePreview: (WallpaperEffects) -> Unit,
    onCancelRestore: (WallpaperEffects) -> Unit,
    onCommit: (WallpaperEffects) -> Unit
) {
    val colors = LocalGalleryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var draft by remember { mutableStateOf(initial) }

    ModalBottomSheet(
        onDismissRequest = { onCancelRestore(initial) },
        sheetState = sheetState,
        scrimColor = Color.Black.copy(alpha = 0.20f),
        containerColor = colors.sheetSurface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("壁纸效果", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text("拖动滑块实时预览上方原图；取消恢复原值，完成持久化保存。", fontSize = 13.sp, color = colors.textSecondary)
            Spacer(Modifier.height(14.dp))

            EffectSliderRow(
                label = "亮度",
                valueText = "${draft.brightness}%",
                value = draft.brightness.toFloat(),
                range = 35f..140f,
                onChange = { v -> draft = draft.copy(brightness = v.toInt()); onLivePreview(draft) }
            )
            EffectSliderRow(
                label = "模糊",
                valueText = "${draft.blur}",
                value = draft.blur.toFloat(),
                range = 0f..100f,
                onChange = { v -> draft = draft.copy(blur = v.toInt()); onLivePreview(draft) }
            )
            EffectSliderRow(
                label = "遮罩透明度",
                valueText = "${draft.shade}%",
                value = draft.shade.toFloat(),
                range = 0f..85f,
                onChange = { v -> draft = draft.copy(shade = v.toInt()); onLivePreview(draft) }
            )

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StudioButton(
                    label = "恢复默认",
                    onClick = { draft = WallpaperEffects(); onLivePreview(draft) },
                    modifier = Modifier.weight(1f)
                )
                StudioButton(
                    label = "完成",
                    primary = true,
                    onClick = { onCommit(draft) },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun EffectSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val colors = LocalGalleryColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Text(valueText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = colors.accent,
            activeTrackColor = colors.accent,
            inactiveTrackColor = colors.divider
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RotationScheduleSheet(
    currentMinutes: Int,
    historyCount: Int,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit
) {
    val colors = LocalGalleryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.sheetSurface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("壁纸自动轮换", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "来源：本地壁纸历史（当前 $historyCount 张，至少需要 2 张）。实际切换时机由 Android JobScheduler 调度。",
                fontSize = 13.sp,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            listOf(0 to "关闭", 15 to "每 15 分钟", 60 to "每小时", 360 to "每 6 小时", 1440 to "每天").forEach { (min, title) ->
                StudioButton(
                    label = title,
                    primary = currentMinutes == min,
                    onClick = { onSelectMinutes(min); onDismiss() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
