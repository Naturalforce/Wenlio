package com.xxxxlol.music.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 可保存滚动位置的列表 / 网格状态。
 *
 * 页面之间切换时（AnimatedContent 会销毁重建），普通 rememberLazyListState
 * 的滚动位置会丢。这里按 key 用 rememberSaveable 保存，回到该页面时恢复原位。
 */

/** @param key 页面唯一标识，如 "home" / "album:123" / "genre:摇滚" */
@Composable
fun rememberSavedListState(key: String): LazyListState =
    rememberSaveable(key, saver = LazyListState.Saver) { LazyListState() }

@Composable
fun rememberSavedGridState(key: String): LazyGridState =
    rememberSaveable(key, saver = LazyGridState.Saver) { LazyGridState() }

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "rememberSavedListState", showBackground = true, heightDp = 200)
@Composable
private fun PreviewRememberSavedListState() {
    WenlioTheme {
        val state = rememberSavedListState("preview")
        androidx.compose.foundation.lazy.LazyColumn(state = state) {
            items(20) { i ->
                Text("第 ${i + 1} 行", modifier = Modifier.padding(16.dp))
            }
        }
    }
}
