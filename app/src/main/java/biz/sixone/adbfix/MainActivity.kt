package biz.sixone.adbfix

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import biz.sixone.adbfix.ui.AdbFixTheme
import biz.sixone.adbfix.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AdbFixTheme {
                MainScreen()
            }
        }
    }
}
