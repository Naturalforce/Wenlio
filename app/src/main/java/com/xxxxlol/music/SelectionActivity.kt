package com.xxxxlol.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.xxxxlol.music.ui.SelectionActivityScreen
import com.xxxxlol.music.ui.theme.WenlioTheme

/** 多选下载页：独立 Activity，从首页 / 详情页以全屏方式打开 */
class SelectionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // 跟随系统深浅色自动适配
            val dark = isSystemInDarkTheme()
            val view = LocalView.current
            LaunchedEffect(dark) {
                // 状态栏 / 导航栏图标颜色跟着深浅色切换
                val window = this@SelectionActivity.window
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            WenlioTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SelectionActivityScreen(onFinish = { finish() })
                }
            }
        }
    }
}
