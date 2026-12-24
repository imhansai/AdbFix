package biz.sixone.adbfix.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** 当前是否处于深色主题。 */
val LocalAppDarkTheme = staticCompositionLocalOf { false }

/** 品牌徽标色（与 CarBuddy 一致）。 */
val AdbFixBrand = Color(0xFF5A3DD8)

/** 「正在验证」阶段的强调色：和 primary（配置中/成功）区分开，用青绿色表达校验。 */
private val LocalVerifyAccent = staticCompositionLocalOf { Color(0xFF006A6A) }

@Composable
fun verifyAccent(): Color = LocalVerifyAccent.current

@Composable
fun isAppInDarkTheme(): Boolean = LocalAppDarkTheme.current

/** 使用 Material 3 官方默认基线色板 + Expressive 动效/形状，与 CarBuddy 同一视觉体系。 */
private val LightColors = lightColorScheme(primary = AdbFixBrand)

private val DarkColors = darkColorScheme()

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
        CompositionLocalProvider(
            LocalAppDarkTheme provides darkTheme,
            LocalVerifyAccent provides if (darkTheme) Color(0xFF7FD9D4) else Color(0xFF006A6A),
            content = content,
        )
    }
}
