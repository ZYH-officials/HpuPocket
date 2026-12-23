package com.hpu.timetable.ui.theme

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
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
            content()
        }
    }
}
