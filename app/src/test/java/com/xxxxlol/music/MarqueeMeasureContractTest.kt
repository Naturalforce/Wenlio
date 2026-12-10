package com.xxxxlol.music

import androidx.compose.ui.unit.Constraints
import org.junit.Test

/**
 * 验证跑马灯“被截断”的根因是否正确。
 *
 * 关键问题：TextMeasurer 默认约束 vs 空约束，量出来的宽度是否不同。
 * 这只是把 Constraints 的语义钉下来，不依赖 Android 运行时。
 */
class MarqueeMeasureContractTest {

    @Test
    fun `空约束表示不限宽`() {
        val c = Constraints()
        // 空 Constraints 的 maxWidth 是 Infinity
        assert(c.maxWidth == Constraints.Infinity) {
            "空 Constraints 的 maxWidth 应为 Infinity，实际 ${c.maxWidth}"
        }
        assert(!c.hasFixedWidth) { "空 Constraints 不应是固定宽度" }
    }

    @Test
    fun `父约束会把宽度卡住`() {
        val c = Constraints(maxWidth = 300)
        assert(c.maxWidth == 300)
        // 这正是文字被截断的机制：测量得到 300，超出部分被裁掉
    }

    @Test
    fun `固定宽度约束用于定死文字宽度`() {
        val c = Constraints.fixedWidth(1200)
        assert(c.maxWidth == 1200)
        assert(c.minWidth == 1200)
    }
}
