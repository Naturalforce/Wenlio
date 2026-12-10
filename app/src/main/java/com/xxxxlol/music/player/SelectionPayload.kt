package com.xxxxlol.music.player

import com.xxxxlol.music.data.Track

/**
 * 多选页面传参用的临时仓库。
 * 列表可能很长，不适合塞进 Intent extras，所以用内存单例传递。
 */
object SelectionPayload {
    data class Payload(
        val title: String,
        val tracks: List<Track>,
        val preSelected: Set<String> = emptySet(),
    )

    @Volatile
    private var current: Payload? = null

    fun put(payload: Payload) { current = payload }

    fun take(): Payload? = current.also { current = null }
}
