package com.hpu.timetable.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

internal fun paletteStyleOf(name: String): PaletteStyle = when (name) {
    "vibrant" -> PaletteStyle.Vibrant
    "expressive" -> PaletteStyle.Expressive
    else -> PaletteStyle.TonalSpot
}

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40

    /* Other default colors to override
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
    */
)

@Composable
fun HpuTimetableTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    /** 用户自定义的主题色种子（ARGB），为空则跟随系统动态取色 */
    seed: Int? = null,
    /** 色彩浓度档位：tonalSpot 柔和、vibrant 鲜明、expressive 活泼 */
    style: String = "tonalSpot",
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        seed != null -> remember(seed, darkTheme, style) {
            dynamicColorScheme(
                seedColor = Color(seed),
                isDark = darkTheme,
                style = paletteStyleOf(style),
            )
        }

        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val system = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            // 柔和档直接用壁纸的 Monet 配色；选了更浓的档位才拿系统主色当种子重算
            if (style == "tonalSpot") system
            else remember(system, darkTheme, style) {
                dynamicColorScheme(
                    seedColor = system.primary,
                    isDark = darkTheme,
                    style = paletteStyleOf(style),
                )
            }
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    // MD3 Expressive：组件自动获得弹簧动效与 expressive 形状；动态取色保留
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}