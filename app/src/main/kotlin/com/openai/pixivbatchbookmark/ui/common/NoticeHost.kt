package com.openai.pixivbatchbookmark.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import kotlinx.coroutines.delay

/** Lightweight top floating Notice Capsule replacing system Toasts. */
class NoticeController {
    var currentMessage by mutableStateOf<String?>(null)
        private set
    private var serial = 0

    fun show(message: String) {
        serial++
        currentMessage = message
    }

    fun currentSerial(): Int = serial
    fun clear() { currentMessage = null }
}

@Composable
fun NoticeHost(controller: NoticeController, modifier: Modifier = Modifier) {
    val colors = LocalGalleryColors.current
    val msg = controller.currentMessage
    val serial = controller.currentSerial()

    LaunchedEffect(serial, msg) {
        if (msg != null) {
            delay(2200L)
            if (controller.currentSerial() == serial) controller.clear()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 10.dp, start = 24.dp, end = 24.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = msg != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 }
        ) {
            val shape = RoundedCornerShape(99.dp)
            Text(
                text = msg.orEmpty(),
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .shadow(8.dp, shape)
                    .clip(shape)
                    .background(colors.glassFill)
                    .border(0.8.dp, colors.glassRim, shape)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
}

/** Compact pinned scroll-edge top bar that fades in smoothly as content scrolls under it. */
@Composable
fun ScrollEdgeCompactHeader(
    title: String,
    progress: Float,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    val clamped = progress.coerceIn(0f, 1f)
    if (clamped <= 0.01f) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = clamped }
            .background(colors.glassFill)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
        HorizontalDivider(thickness = 0.75.dp, color = colors.divider)
    }
}

/** Tactile spring-press button with primary / secondary / danger roles. */
@Composable
fun StudioButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true
) {
    val colors = LocalGalleryColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.968f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "btnScale"
    )
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        !enabled -> colors.surfaceElevated.copy(alpha = 0.55f)
        primary -> colors.accent
        danger -> colors.dangerSoft
        else -> colors.surfaceElevated
    }
    val fg = when {
        !enabled -> colors.textSubtle
        primary -> colors.onAccent
        danger -> colors.danger
        else -> colors.textPrimary
    }
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(bg)
            .then(if (!primary && !danger) Modifier.border(0.75.dp, colors.divider, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
