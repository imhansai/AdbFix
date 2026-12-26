package biz.sixone.adbfix.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import biz.sixone.adbfix.AppearanceMode

/** 当前是否处于深色主题。 */
val LocalAppDarkTheme = staticCompositionLocalOf { false }

/** 品牌主色。 */
val AdbFixBrand = Color(0xFF5A3DD8)

/** 「正在验证」阶段强调色，与 primary 区分。 */
@Composable
fun verifyAccent(): Color = MaterialTheme.colorScheme.secondary

@Composable
fun isAppInDarkTheme(): Boolean = LocalAppDarkTheme.current

/** 品牌色板：紫主色、青绿验证色、琥珀提醒色，表面沿用 Material 3 基线。 */
private val LightColors = lightColorScheme(
    primary = AdbFixBrand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E0FF),
    onPrimaryContainer = Color(0xFF1B0065),
    secondary = Color(0xFF006A6A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF9CF2EE),
    onSecondaryContainer = Color(0xFF00201F),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDFA0),
    onTertiaryContainer = Color(0xFF2C1A00),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFC9BDFF),
    onPrimary = Color(0xFF2B0F8F),
    primaryContainer = Color(0xFF3D22B0),
    onPrimaryContainer = Color(0xFFE7E0FF),
    secondary = Color(0xFF7FD9D4),
    onSecondary = Color(0xFF003736),
    secondaryContainer = Color(0xFF00504F),
    onSecondaryContainer = Color(0xFF9CF2EE),
    tertiary = Color(0xFFFFD08A),
    onTertiary = Color(0xFF482900),
    tertiaryContainer = Color(0xFF653E00),
    onTertiaryContainer = Color(0xFFFFDFA0),
)

/** 解析外观设置：跟随系统 / 强制浅色 / 强制深色。 */
@Composable
fun resolveDarkTheme(mode: AppearanceMode): Boolean = when (mode) {
    AppearanceMode.FollowSystem -> isSystemInDarkTheme()
    AppearanceMode.Light -> false
    AppearanceMode.Dark -> true
}

@Composable
fun AdbFixTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
    ) {
        CompositionLocalProvider(LocalAppDarkTheme provides darkTheme, content = content)
    }
}
