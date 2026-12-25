package biz.sixone.adbfix

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import biz.sixone.adbfix.ui.AdbFixTheme
import biz.sixone.adbfix.ui.MainScreen
import biz.sixone.adbfix.ui.MainViewModel
import biz.sixone.adbfix.ui.isAppInDarkTheme
import biz.sixone.adbfix.ui.resolveDarkTheme

/** 单 Activity + Compose 入口：横屏沉浸、常亮。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setContent {
            val viewModel: MainViewModel = viewModel(factory = MainViewModel.factory(applicationContext))
            val appearance by viewModel.appearance.collectAsStateWithLifecycle()
            AdbFixTheme(darkTheme = resolveDarkTheme(appearance)) {
                SystemBarsAppearance()
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** 临时划出系统栏时，栏内图标跟随明暗主题。 */
@Composable
private fun SystemBarsAppearance() {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val dark = isAppInDarkTheme()
    DisposableEffect(activity, dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = if (dark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (dark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
        )
        onDispose { }
    }
}
