package com.xxxxlol.music.ui

import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 两行跑马灯的**节奏调度**。
 *
 * 用户定义的节奏（括号内循环）：
 * ```
 * 1. 等 1 秒
 * 2. 两行同时开始滚
 * 3. 任意一行滚完 → 等另一行也滚完
 * 4. 两行都滚完 → 等 1 秒
 * 5. 回到步骤 2
 * ```
 *
 * 注意两点：
 * - 步骤 2 要求「同时开始」，所以两行会同时左移；
 * - 但**速度各自独立**（都是 42px/s），所以两行的结束时刻不同，
 *   短的先滚完就停住等，长的那行继续滚到完。
 *
 * 实现上不用互斥锁，而是每轮开一个新协程同时驱动两行，
 * 等两边都 `join` 完再进行下一轮 —— 语义与上面的描述一一对应。
 */
class MarqueeSchedule {

    private class Slot(
        var periodPx: Float,
        var offset: MutableFloatState,
    )

    private val slots = HashMap<Int, Slot>()
    private val runner = Mutex()

    @Synchronized
    fun register(index: Int, periodPx: Float, offset: MutableFloatState) {
        slots[index] = Slot(periodPx, offset)
    }

    @Synchronized
    private fun snapshot(): List<Pair<Int, Slot>> = slots.map { it.key to it.value }

    /**
     * 启动循环。多行各自调用会互相等待（runner 锁），
     * 保证只有一套循环在跑。
     */
    suspend fun startLoop() {
        runner.withLock {
            while (true) {
                // 1. 开头停 1 秒
                kotlinx.coroutines.delay(ENTRY_DELAY_MS)

                val holders = snapshot()
                if (holders.isEmpty()) {
                    kotlinx.coroutines.delay(500)
                    continue
                }

                // 2. 归零后两行同时开始
                holders.forEach { (_, slot) -> slot.offset.floatValue = 0f }
                coroutineScope {
                    holders.forEach { (_, slot) ->
                        launch { animateOneCycle(slot) }
                    }
                }
                // 3. coroutineScope 返回 = 两行都滚完了
                // 4. 结尾停 1 秒后进入下一轮
                kotlinx.coroutines.delay(EXIT_DELAY_MS)
            }
        }
    }

    /** 把某一行从 0 推进到一个完整周期，按固定像素速度。 */
    private suspend fun animateOneCycle(slot: Slot) {
        slot.offset.floatValue = 0f
        val period = slot.periodPx
        if (period <= 0f) return

        val totalMs = (period / SCROLL_SPEED) * 1000.0
        var elapsed = 0.0
        var last = withFrameNanos { it }
        while (elapsed < totalMs) {
            val now = withFrameNanos { it }
            elapsed += (now - last) / 1_000_000.0
            last = now
            val p = (elapsed / totalMs).coerceIn(0.0, 1.0)
            slot.offset.floatValue = (p * period).toFloat()
        }
        // 滚完停在终点（等另一行），下一轮开始时才归零
        slot.offset.floatValue = period
    }

    /** 一轮开始时把所有行归零，避免上一轮留下的终点位置 */
    suspend fun resetAll() {
        snapshot().forEach { (_, slot) -> slot.offset.floatValue = 0f }
    }

    companion object {
        /** 与 MarqueeText 一致的速度 */
        const val SCROLL_SPEED = 52f

        /** 每轮开始前的停顿 */
        const val ENTRY_DELAY_MS = 1000L

        /** 两行都滚完后的停顿 */
        const val EXIT_DELAY_MS = 1000L
    }
}
