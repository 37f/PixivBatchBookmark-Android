package com.openai.pixivbatchbookmark.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openai.pixivbatchbookmark.theme.LocalGalleryColors
import com.openai.pixivbatchbookmark.theme.SurfaceStyle
import com.openai.pixivbatchbookmark.ui.common.ScrollEdgeCompactHeader
import com.openai.pixivbatchbookmark.ui.common.StudioButton
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColorScheme

@Composable
internal fun SettingsScreen(
    loginStatus: String,
    checkingLogin: Boolean,
    isDark: Boolean,
    surfaceStyle: SurfaceStyle,
    dynamicTint: Boolean,
    narrowColumns: Int,
    wideColumns: Int,
    rotationSummary: String,
    rotationIntervalLabel: String,
    bottomContentPaddingDp: Int,
    onLogin: () -> Unit,
    onCheckLogin: () -> Unit,
    onCancelCheckLogin: () -> Unit,
    onOpenPixiv: () -> Unit,
    onClearLogin: () -> Unit,
    onToggleDark: (Boolean) -> Unit,
    onSelectStyle: (SurfaceStyle) -> Unit,
    onToggleDynamic: (Boolean) -> Unit,
    onCycleNarrowColumns: () -> Unit,
    onCycleWideColumns: () -> Unit,
    onOpenEffects: () -> Unit,
    onOpenRotation: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProxy: () -> Unit,
    onClearHistory: () -> Unit
) {
    val colors = LocalGalleryColors.current
    val scroll = rememberScrollState()
    val thresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val headerProgress = (scroll.value / thresholdPx).coerceIn(0f, 1f)
    var confirmClearHistory by remember { mutableStateOf(false) }

    val miuixColors = if (colors.isDark) {
        miuixDarkColorScheme(primary = colors.accent, background = colors.canvas, surface = colors.surface)
    } else {
        miuixLightColorScheme(primary = colors.accent, background = colors.canvas, surface = colors.surface)
    }

    MiuixTheme(colors = miuixColors) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .statusBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = (bottomContentPaddingDp + 28).dp)
            ) {
                Text(
                    text = "设置",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.8).sp,
                    color = colors.textPrimary,
                    modifier = Modifier.graphicsLayer { alpha = (1f - headerProgress * 1.15f).coerceIn(0f, 1f) }
                )

                // Group 1: Pixiv 账号
                SmallTitle(text = "Pixiv 账号")
                SettingsCard {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (checkingLogin) {
                                CircularProgressIndicator(
                                    color = colors.accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(text = loginStatus, fontSize = 13.sp, color = colors.textSecondary)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StudioButton("登录 Pixiv", primary = true, enabled = !checkingLogin, onClick = onLogin, modifier = Modifier.weight(1f))
                            if (checkingLogin) {
                                StudioButton("中断检查", danger = true, onClick = onCancelCheckLogin, modifier = Modifier.weight(1f))
                            } else {
                                StudioButton("检查登录", onClick = onCheckLogin, modifier = Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StudioButton("打开 Pixiv", enabled = !checkingLogin, onClick = onOpenPixiv, modifier = Modifier.weight(1f))
                            StudioButton("清除登录", danger = true, enabled = !checkingLogin, onClick = onClearLogin, modifier = Modifier.weight(1f))
                        }
                    }
                }

                // Group 2: 外观与材质
                SmallTitle(text = "外观与材质")
                SettingsCard {
                    Column {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            SurfaceStyle.entries.forEach { style ->
                                StudioButton(
                                    label = style.label,
                                    primary = surfaceStyle == style,
                                    onClick = { onSelectStyle(style) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        SwitchPreference(
                            title = "深色模式",
                            summary = if (surfaceStyle == SurfaceStyle.DEFAULT) "标准画布支持深浅切换" else "${surfaceStyle.label}已锁定配色层次",
                            checked = isDark,
                            enabled = surfaceStyle == SurfaceStyle.DEFAULT,
                            onCheckedChange = onToggleDark
                        )
                        SwitchPreference(
                            title = "壁纸环境取色",
                            summary = "按当前插画色相生成对比度校正强调色",
                            checked = dynamicTint,
                            onCheckedChange = onToggleDynamic
                        )
                        ArrowPreference(
                            title = "壁纸亮度、模糊与遮罩",
                            summary = "打开底部面板实时预览调节",
                            onClick = onOpenEffects
                        )
                        ArrowPreference(
                            title = "竖屏收藏瀑布流列数",
                            summary = "当前 $narrowColumns 列（窄屏独立保存）",
                            onClick = onCycleNarrowColumns
                        )
                        ArrowPreference(
                            title = "横屏 / 平板瀑布流列数",
                            summary = "当前 $wideColumns 列（宽屏独立保存）",
                            onClick = onCycleWideColumns
                        )
                    }
                }

                // Group 3: 壁纸自动轮换
                SmallTitle(text = "壁纸自动轮换")
                SettingsCard {
                    Column {
                        ArrowPreference(
                            title = "定时轮换间隔 · $rotationIntervalLabel",
                            summary = rotationSummary,
                            onClick = onOpenRotation
                        )
                        ArrowPreference(
                            title = "管理本地壁纸历史",
                            summary = "查看最近保存的 Pixiv 壁纸与内置壁纸",
                            onClick = onOpenHistory
                        )
                    }
                }

                // Group 4: 网络与数据
                SmallTitle(text = "网络与数据")
                SettingsCard {
                    Column {
                        ArrowPreference(
                            title = "系统代理与 VPN 设置",
                            summary = "确保本应用未被分应用代理排除",
                            onClick = onOpenProxy
                        )
                        ArrowPreference(
                            title = "清除本地壁纸历史",
                            summary = "移除本机保存的 Pixiv 壁纸并恢复默认壁纸",
                            onClick = { confirmClearHistory = true }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Pixiv 艺术馆 · v2.1.0",
                    fontSize = 12.sp,
                    color = colors.textSubtle,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }

            ScrollEdgeCompactHeader(
                title = "设置",
                progress = headerProgress,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("清除本地壁纸历史") },
            text = { Text("确定移除本机保存的 Pixiv 壁纸并恢复默认壁纸吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearHistory = false
                    onClearHistory()
                }) { Text("确认清除", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val colors = LocalGalleryColors.current
    val shape = RoundedCornerShape(18.dp)
    Card(
        colors = CardDefaults.defaultColors(color = colors.surface, contentColor = colors.textPrimary),
        cornerRadius = 18.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .border(0.75.dp, colors.divider, shape),
        insideMargin = CardDefaults.InsideMargin
    ) {
        content()
    }
}
