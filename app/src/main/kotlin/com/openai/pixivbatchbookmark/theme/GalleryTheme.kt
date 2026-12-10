package com.openai.pixivbatchbookmark.theme

import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.pow

enum class SurfaceStyle(val key: String, val label: String) {
    DEFAULT("default", "标准画布"),
    RETRO_GLASS("retro_glass", "复古玻璃"),
    WHITE_MIST("white_mist", "白雾玻璃");

    companion object {
        fun fromKey(key: String?): SurfaceStyle = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

@Immutable
data class GalleryColors(
    val isDark: Boolean,
    val style: SurfaceStyle,
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val sheetSurface: Color,
    val sheetItemSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textSubtle: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val glassFill: Color,
    val glassRim: Color,
    val mediaPillFill: Color,
    val mediaPillRim: Color,
    val danger: Color,
    val dangerSoft: Color
)

val LocalGalleryColors = staticCompositionLocalOf { computeGalleryColors(isDark = true, style = SurfaceStyle.DEFAULT, artColorArgb = 0xFFC59B78.toInt()) }

fun computeGalleryColors(isDark: Boolean, style: SurfaceStyle, artColorArgb: Int): GalleryColors {
    val art = Color(artColorArgb)
    val hsv = FloatArray(3).apply { AndroidColor.colorToHSV(artColorArgb, this) }
    val hue = hsv[0]

    return when (style) {
        SurfaceStyle.RETRO_GLASS -> {
            val surface = Color(0xCC191B1F)
            val accent = contrastCorrectedAccent(hue, lightSurface = false, bg = Color(0xFF191B1F))
            GalleryColors(
                isDark = true,
                style = style,
                canvas = Color(0xFF14161A),
                surface = surface,
                surfaceElevated = Color(0xE622252B),
                sheetSurface = Color(0xEB15171B),
                sheetItemSurface = Color(0xCC23262C),
                textPrimary = Color(0xFFEDEEF0),
                textSecondary = Color(0xFFA6AAB0),
                textSubtle = Color(0xFF7F858D),
                divider = Color(0x24FFFFFF),
                accent = accent,
                onAccent = if (accent.luminance() > 0.36f) Color(0xFF141210) else Color(0xFFFFFCF7),
                accentSoft = accent.copy(alpha = 0.22f),
                glassFill = Color(0xB81A1C20),
                glassRim = Color(0x2EFFFFFF),
                mediaPillFill = Color(0xBA141518),
                mediaPillRim = Color(0x36FFFFFF),
                danger = Color(0xFFFF9B8A),
                dangerSoft = Color(0x24FF9B8A)
            )
        }
        SurfaceStyle.WHITE_MIST -> {
            // Luminance-conserving white mist layers over blurred artwork:
            // Main cards ~70% white veil, sheet items ~45% white veil so stacked brightness stays uniform.
            val accent = contrastCorrectedAccent(hue, lightSurface = true, bg = Color(0xFFDCDAD8))
            GalleryColors(
                isDark = false,
                style = style,
                canvas = Color(0xFF1C1C1F),
                surface = Color(0xB3FFFFFF),
                surfaceElevated = Color(0xD1FFFFFF),
                sheetSurface = Color(0x88FFFFFF),
                sheetItemSurface = Color(0x73FFFFFF),
                textPrimary = Color(0xFF1D1F24),
                textSecondary = Color(0xFF565B63),
                textSubtle = Color(0xFF767B84),
                divider = Color(0x16000000),
                accent = accent,
                onAccent = Color(0xFFFFFCF8),
                accentSoft = accent.copy(alpha = 0.16f),
                glassFill = Color(0xC8F8F6F3),
                glassRim = Color(0x70FFFFFF),
                mediaPillFill = Color(0xBA141518),
                mediaPillRim = Color(0x36FFFFFF),
                danger = Color(0xFFA4382A),
                dangerSoft = Color(0x1EA4382A)
            )
        }
        SurfaceStyle.DEFAULT -> {
            val canvas = lerp(if (isDark) Color(0xFF101014) else Color(0xFFF4F2EE), art, if (isDark) 0.028f else 0.032f)
            val surface = lerp(if (isDark) Color(0xFF1E1E21) else Color(0xFFFBF9F5), art, if (isDark) 0.036f else 0.022f)
            val raised = lerp(if (isDark) Color(0xFF28282C) else Color(0xFFFFFFFF), art, if (isDark) 0.030f else 0.016f)
            val accent = contrastCorrectedAccent(hue, lightSurface = !isDark, bg = surface)
            GalleryColors(
                isDark = isDark,
                style = style,
                canvas = canvas,
                surface = surface,
                surfaceElevated = raised,
                sheetSurface = surface,
                sheetItemSurface = raised,
                textPrimary = if (isDark) Color(0xFFF3F0EA) else Color(0xFF1B1A1E),
                textSecondary = if (isDark) Color(0xFFA5A1AD) else Color(0xFF635E58),
                textSubtle = if (isDark) Color(0xFF7E7871) else Color(0xFF8C857D),
                divider = if (isDark) Color(0xFF323136) else Color(0xFFE3DDD5),
                accent = accent,
                onAccent = if (accent.luminance() > 0.36f) Color(0xFF171410) else Color(0xFFFFFCF7),
                accentSoft = accent.copy(alpha = if (isDark) 0.20f else 0.14f),
                glassFill = lerp(if (isDark) Color(0xD4222226) else Color(0xDCFBF9F5), art, 0.04f),
                glassRim = if (isDark) Color(0x28FFFFFF) else Color(0x88FFFFFF),
                mediaPillFill = Color(0xBA141518),
                mediaPillRim = Color(0x36FFFFFF),
                danger = if (isDark) Color(0xFFFF9B8A) else Color(0xFFA4382A),
                dangerSoft = (if (isDark) Color(0xFFFF9B8A) else Color(0xFFA4382A)).copy(alpha = 0.16f)
            )
        }
    }
}

private fun contrastCorrectedAccent(hue: Float, lightSurface: Boolean, bg: Color): Color {
    var sat = if (lightSurface) 0.44f else 0.32f
    var value = if (lightSurface) 0.44f else 0.86f
    var argb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    repeat(10) {
        if (contrastRatio(argb, bg.toArgb()) >= 4.5) return Color(argb)
        if (lightSurface) {
            value = (value - 0.045f).coerceAtLeast(0.22f)
            sat = (sat + 0.03f).coerceAtMost(0.62f)
        } else {
            value = (value + 0.03f).coerceAtMost(0.96f)
            sat = (sat - 0.025f).coerceAtLeast(0.18f)
        }
        argb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    }
    return Color(argb)
}

private fun relativeLuminance(argb: Int): Double {
    fun ch(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * ch(AndroidColor.red(argb)) + 0.7152 * ch(AndroidColor.green(argb)) + 0.0722 * ch(AndroidColor.blue(argb))
}

private fun contrastRatio(fg: Int, bg: Int): Double {
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
}

@Composable
fun PixivGalleryTheme(
    isDark: Boolean,
    style: SurfaceStyle,
    artColorArgb: Int,
    content: @Composable () -> Unit
) {
    val target = computeGalleryColors(isDark, style, artColorArgb)
    val animCanvas = animateColorAsState(target.canvas, tween(280), label = "canvas").value
    val animSurface = animateColorAsState(target.surface, tween(280), label = "surface").value
    val animAccent = animateColorAsState(target.accent, tween(280), label = "accent").value
    val resolved = target.copy(canvas = animCanvas, surface = animSurface, accent = animAccent)

    val m3Scheme = if (resolved.isDark) {
        darkColorScheme(
            primary = resolved.accent,
            onPrimary = resolved.onAccent,
            background = resolved.canvas,
            surface = resolved.surface,
            onBackground = resolved.textPrimary,
            onSurface = resolved.textPrimary,
            onSurfaceVariant = resolved.textSecondary,
            outline = resolved.divider
        )
    } else {
        lightColorScheme(
            primary = resolved.accent,
            onPrimary = resolved.onAccent,
            background = resolved.canvas,
            surface = resolved.surface,
            onBackground = resolved.textPrimary,
            onSurface = resolved.textPrimary,
            onSurfaceVariant = resolved.textSecondary,
            outline = resolved.divider
        )
    }

    CompositionLocalProvider(LocalGalleryColors provides resolved) {
        MaterialTheme(colorScheme = m3Scheme, content = content)
    }
}
