package com.xxxxlol.music.data

import android.content.Context

/**
 * 轻量偏好存储（SharedPreferences）。
 *
 * 只存「排序方式」这类单值设置；曲库本身走 SQLite。
 * 之所以不用 DataStore：这里只需同步读一个枚举，引入新依赖不划算。
 */
object Prefs {
    private const val FILE = "wenlio_prefs"
    private const val KEY_SORT = "all_songs_sort"
    private const val KEY_SHUFFLE = "shuffle_enabled"
    private const val KEY_REPEAT = "repeat_mode"
    private const val KEY_SCAN_REPAIR = "scan_repair_v5_done"

    private fun sp(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 读取「全部歌曲」排序方式的名字；没有则返回 default */
    fun readSort(context: Context, default: String): String =
        sp(context).getString(KEY_SORT, default) ?: default

    fun writeSort(context: Context, value: String) {
        sp(context).edit().putString(KEY_SORT, value).apply()
    }

    // 随机播放
    fun readShuffle(context: Context): Boolean = sp(context).getBoolean(KEY_SHUFFLE, false)

    fun writeShuffle(context: Context, on: Boolean) {
        sp(context).edit().putBoolean(KEY_SHUFFLE, on).apply()
    }

    // 循环模式（对应 ExoPlayer 的 REPEAT_MODE_*）
    fun readRepeat(context: Context): Int = sp(context).getInt(KEY_REPEAT, 0)

    fun writeRepeat(context: Context, mode: Int) {
        sp(context).edit().putInt(KEY_REPEAT, mode).apply()
    }

    /** 旧版本扫描元数据异常的一次性修复是否已执行 */
    fun isScanRepairDone(context: Context): Boolean =
        sp(context).getBoolean(KEY_SCAN_REPAIR, false)

    fun setScanRepairDone(context: Context, done: Boolean) {
        sp(context).edit().putBoolean(KEY_SCAN_REPAIR, done).apply()
    }
}
