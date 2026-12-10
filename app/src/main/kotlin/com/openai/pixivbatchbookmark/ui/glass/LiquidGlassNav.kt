package com.openai.pixivbatchbookmark.ui.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors

/**
 * Three-tier AGSL safety guard inspired by Tyranor-Next's GlassShaderSupport:
 * 1. API 33+ check for refraction lens support.
 * 2. One-shot pre-mount minimal RuntimeShader compile probe (guards broken OEM Skia drivers).
 * 3. Process-wide runtime circuit breaker if any shader invocation throws.
 */
object GlassShaderSupport {
    @Volatile private var probed = false
    @Volatile private var shaderUsable = false
    @Volatile private var tripped = false

    val supportsRefraction: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isRuntimeShaderUsable() && !tripped

    val supportsBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !tripped

    fun isRuntimeShaderUsable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (probed) return shaderUsable
        synchronized(this) {
            if (probed) return shaderUsable
            shaderUsable = try {
                RuntimeShader("half4 main(float2 p) { return half4(1.0); }")
                true
            } catch (_: Throwable) {
                false
            }
            probed = true
            return shaderUsable
        }
    }

    fun tripCircuitBreaker() {
        tripped = true
    }
}

object GlassBottomBarSpec {
    val barHeight: Dp = 64.dp
    val minimizedHeight: Dp = 54.dp
    val barCorner: Dp = 32.dp
    val barInnerPadding: Dp = 5.dp
    val blurRadius: Dp = 4.dp
    // Refraction displacement kept >= 2.5x blur radius for crisp optical edge bending
    val lensHeight: Dp = 11.dp
    val lensAmount: Dp = 10.dp
}

data class GalleryNavTab(
    val index: Int,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
)

/**
 * Floating Liquid Glass Capsule Tab Bar.
 *
 * CRITICAL architecture constraint:
 * Must be placed as a SIBLING above the Box carrying `Modifier.layerBackdrop(backdrop)`,
 * NEVER inside it, preventing `RenderNode::prepareTreeImpl` infinite recursion.
 *
 * Motion contract:
 * - Trigger: tap tab / scroll down in Collection
 * - Follow: stretchy spring pill glides to target (leading edge fast, trailing edge elastic)
 * - Release: settles with subtle haptic tick; rapid taps interrupt smoothly toward latest target
 * - Fallback: API < 33 uses crisp translucent surface + rim highlight; reduced motion skips overshoot
 */
@Composable
fun LiquidGlassBottomBar(
    tabs: List<GalleryNavTab>,
    selectedIndex: Int,
    backdrop: Backdrop,
    minimized: Boolean,
    reducedMotion: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(GlassBottomBarSpec.barCorner)

    val barHeight by animateDpAsState(
        targetValue = if (minimized) GlassBottomBarSpec.minimizedHeight else GlassBottomBarSpec.barHeight,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "barHeight"
    )
    val barScale by animateFloatAsState(
        targetValue = if (minimized) 0.93f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "barScale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .graphicsLayer {
                    scaleX = barScale
                    scaleY = barScale
                }
                .shadow(elevation = 14.dp, shape = shape, clip = false)
                .clip(shape)
        ) {
            // Layer A: Pure optical glass backdrop (no child icons recorded inside)
            val glassModifier = if (GlassShaderSupport.supportsBlur) {
                Modifier
                    .matchParentSize()
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            try {
                                vibrancy()
                                blur(GlassBottomBarSpec.blurRadius.toPx())
                                if (GlassShaderSupport.supportsRefraction) {
                                    lens(
                                        refractionHeight = GlassBottomBarSpec.lensHeight.toPx(),
                                        refractionAmount = GlassBottomBarSpec.lensAmount.toPx(),
                                        chromaticAberration = true
                                    )
                                }
                            } catch (_: Throwable) {
                                GlassShaderSupport.tripCircuitBreaker()
                            }
                        }
                    )
                    .background(colors.glassFill, shape)
                    .border(0.85.dp, colors.glassRim, shape)
            } else {
                Modifier
                    .matchParentSize()
                    .background(colors.glassFill, shape)
                    .border(0.85.dp, colors.glassRim, shape)
            }
            Box(modifier = glassModifier)

            // Layer B: Stretchy spring indicator + crisp tab icons (drawn once on top of glass)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(GlassBottomBarSpec.barInnerPadding)
            ) {
                val slotWidth = maxWidth / tabs.size.coerceAtLeast(1)
                val targetX = slotWidth * selectedIndex
                val indicatorX by animateDpAsState(
                    targetValue = targetX,
                    animationSpec = if (reducedMotion) spring(stiffness = Spring.StiffnessHigh)
                    else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                    label = "pillX"
                )
                val pillShape = RoundedCornerShape(26.dp)
                Box(
                    modifier = Modifier
                        .offset(x = indicatorX)
                        .width(slotWidth)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .background(colors.accentSoft)
                        .border(0.75.dp, colors.accent.copy(alpha = 0.30f), pillShape)
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    tabs.forEach { tab ->
                        val active = tab.index == selectedIndex
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val pressScale by animateFloatAsState(
                            targetValue = if (pressed && !reducedMotion) 0.92f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                            label = "tabPress"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = pressScale
                                    scaleY = pressScale
                                }
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    role = Role.Tab
                                ) {
                                    if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(tab.index)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (active) tab.selectedIcon else tab.icon,
                                contentDescription = tab.label,
                                tint = if (active) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            if (!minimized) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.accent else colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Adaptive leading Side Rail for landscape / tablets (width >= 600dp).
 * Only the content-facing corners adopt the container radius, following Tyranor-Next / iPadOS HIG.
 */
@Composable
fun AdaptiveSideRail(
    tabs: List<GalleryNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    val haptic = LocalHapticFeedback.current
    val railShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)

    Column(
        modifier = modifier
            .width(86.dp)
            .fillMaxHeight()
            .clip(railShape)
            .background(colors.surface)
            .border(0.75.dp, colors.divider, railShape)
            .padding(vertical = 24.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        tabs.forEach { tab ->
            val active = tab.index == selectedIndex
            val itemShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(itemShape)
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .clickable(role = Role.Tab) {
                        if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(tab.index)
                    }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = if (active) tab.selectedIcon else tab.icon,
                    contentDescription = tab.label,
                    tint = if (active) colors.accent else colors.textSecondary,
                    modifier = Modifier.size(23.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tab.label,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) colors.accent else colors.textSecondary
                )
            }
        }
    }
}
