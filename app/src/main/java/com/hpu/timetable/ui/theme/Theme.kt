package com.hpu.timetable.ui.theme

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun HpuTimetableTheme(
    /** system / light / dark */
    themeMode: String = "system",
    /** false = Miuix 默认配色；true = 跟随系统壁纸取色（Monet） */
    monet: Boolean = false,
    content: @Composable () -> Unit
) {
    val actualMode = when (themeMode) {
        "light" -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        "dark" -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        else -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
    val controller = remember(actualMode) { ThemeController(actualMode) }
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    // 固定同一条组合结构：主题切换只换 controller 和 config，不换分支。
    // 否则（例如 强制浅色 ↔ 跟随系统）AppRoot 的 remember 状态会被整体销毁，页面跳回首页。
    val nightMode = when (themeMode) {
        "light" -> Configuration.UI_MODE_NIGHT_NO
        "dark" -> Configuration.UI_MODE_NIGHT_YES
        else -> null
    }
    val currentConfig = LocalConfiguration.current
    val overrideConfig = remember(currentConfig, nightMode) {
        if (nightMode == null) {
            currentConfig
        } else {
            Configuration(currentConfig).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
            }
        }
    }
    CompositionLocalProvider(LocalConfiguration provides overrideConfig) {
        MiuixTheme(controller = controller) {
            MaterialBridge(darkTheme) { content() }
        }
    }
}

/** 迁移期：尚未换成 Miuix 的页面仍用 Material3 组件，配色从 Miuix 派生保持一致 */
@Composable
private fun MaterialBridge(darkTheme: Boolean, content: @Composable () -> Unit) {
    val m3 = materialSchemeFromMiuix(MiuixTheme.colorScheme, darkTheme)
    MaterialExpressiveTheme(
        colorScheme = m3,
        typography = Typography,
        content = content,
    )
}

@Composable
private fun materialSchemeFromMiuix(c: Colors, dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.primary,
        onPrimary = c.onPrimary,
        primaryContainer = c.primaryContainer,
        onPrimaryContainer = c.onPrimaryContainer,
        secondary = c.secondary,
        onSecondary = c.onSecondary,
        secondaryContainer = c.secondaryContainer,
        onSecondaryContainer = c.onSecondaryContainer,
        tertiary = c.primaryVariant,
        onTertiary = c.onPrimaryVariant,
        tertiaryContainer = c.tertiaryContainer,
        onTertiaryContainer = c.onTertiaryContainer,
        background = c.background,
        onBackground = c.onBackground,
        surface = c.surface,
        onSurface = c.onSurface,
        surfaceVariant = c.surfaceVariant,
        onSurfaceVariant = c.onSurfaceVariantSummary,
        surfaceContainerLowest = c.background,
        surfaceContainerLow = c.surfaceContainer,
        surfaceContainer = c.surfaceContainer,
        surfaceContainerHigh = c.surfaceContainerHigh,
        surfaceContainerHighest = c.surfaceContainerHighest,
        outline = c.outline,
        outlineVariant = c.dividerLine,
        error = c.error,
        onError = c.onError,
        errorContainer = c.errorContainer,
        onErrorContainer = c.onErrorContainer,
        surfaceTint = c.primary,
        surfaceDim = c.background,
        surfaceBright = c.surface,
        inverseSurface = c.surfaceContainerHighest,
        inverseOnSurface = c.onSurfaceContainerHighest,
    )
}
