package com.xxxxlol.music.player

import android.content.Context
import android.util.Log
import com.xxxxlol.music.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 播放状态持久化：当前队列、播到哪一首、播到第几毫秒、随机/循环开关。
 *
 * 存成 JSON 文件（filesDir/playback_state.json）而不是 SharedPreferences：
 * 队列可能有几千首，每次保存都序列化一大坨字符串，SP 的 xml 写入太贵。
 *
 * 保存时机：
 * 1. 定时保存（播放中每 [AUTO_SAVE_MS] 一次，只在位置变化够多时才写盘）
 * 2. 暂停 / 切歌 / 应用进后台 / 服务销毁时立即保存
 * 3. 进程被系统杀掉前来不及回调 —— 所以必须靠 1 的定时保底，
 *    最多丢失 [AUTO_SAVE_MS] 的进度，而不是整首歌。
 */
object PlaybackStateStore {

    private const val FILE_NAME = "playback_state.json"
    private const val VERSION = 1

    /** 定时保存间隔 */
    const val AUTO_SAVE_MS = 10_000L

    /** 位置变化小于这个值时跳过写盘（暂停状态下没必要反复写同一位置） */
    private const val MIN_POSITION_DELTA_MS = 3_000L

    data class Snapshot(
        val trackIds: List<String>,
        val index: Int,
        val positionMs: Long,
        val queueName: String,
        val shuffle: Boolean,
        val repeat: Int,
        val wasPlaying: Boolean,
        /** 随机模式：队列是自己洗好的顺序，且播过一首就删一首 */
        val drainMode: Boolean = false,
        /** 当前播放来源（全部歌曲/专辑/艺人/流派）的完整曲目 id，随机与列表循环只在这个范围内 */
        val sourceIds: List<String> = emptyList(),
    )

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()
    private var lastSavedPosition = -1L
    private var lastSavedAt = 0L

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun save(context: Context, snapshot: Snapshot, force: Boolean = false) {
        if (!force) {
            val now = System.currentTimeMillis()
            val moved = kotlin.math.abs(snapshot.positionMs - lastSavedPosition) >= MIN_POSITION_DELTA_MS
            if (!moved && now - lastSavedAt < AUTO_SAVE_MS) return
        }
        lastSavedPosition = snapshot.positionMs
        lastSavedAt = System.currentTimeMillis()
        io.launch {
            runCatching { writeNow(context.applicationContext, snapshot) }
                .onFailure { Log.w("WenlioPlayer", "save state failed: ${it.message}") }
        }
    }

    /** 同步写：服务销毁 / onTaskRemoved 这种马上要死的时机用 */
    fun saveBlocking(context: Context, snapshot: Snapshot) {
        lastSavedPosition = snapshot.positionMs
        lastSavedAt = System.currentTimeMillis()
        runCatching { writeNow(context.applicationContext, snapshot) }
            .onFailure { Log.w("WenlioPlayer", "save state failed: ${it.message}") }
    }

    private fun writeNow(context: Context, s: Snapshot) {
        val json = JSONObject().apply {
            put("version", VERSION)
            put("index", s.index)
            put("positionMs", s.positionMs)
            put("queueName", s.queueName)
            put("shuffle", s.shuffle)
            put("repeat", s.repeat)
            put("wasPlaying", s.wasPlaying)
            put("drainMode", s.drainMode)
            put("sourceIds", JSONArray().apply { s.sourceIds.forEach { id -> put(id) } })
            put("savedAt", System.currentTimeMillis())
            put("trackIds", JSONArray().apply { s.trackIds.forEach { id -> put(id) } })
        }
        synchronized(writeLock) {
            val target = file(context)
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            // 先写临时文件再重命名：进程在写入中途被杀不会留下半截 JSON
            tmp.writeText(json.toString())
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun load(context: Context): Snapshot? = runCatching {
        val f = file(context)
        if (!f.exists() || f.length() == 0L) return@runCatching null
        val json = JSONObject(f.readText())
        val arr = json.optJSONArray("trackIds") ?: return@runCatching null
        val ids = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) ids.add(arr.getString(i))
        if (ids.isEmpty()) return@runCatching null
        val sourceIds = json.optJSONArray("sourceIds")?.let { arr ->
            ArrayList<String>(arr.length()).also { list ->
                for (i in 0 until arr.length()) list.add(arr.getString(i))
            }
        } ?: emptyList()
        Snapshot(
            trackIds = ids,
            index = json.optInt("index", 0).coerceIn(0, ids.lastIndex),
            positionMs = json.optLong("positionMs", 0L).coerceAtLeast(0L),
            queueName = json.optString("queueName", ""),
            shuffle = json.optBoolean("shuffle", false),
            repeat = json.optInt("repeat", 0),
            wasPlaying = json.optBoolean("wasPlaying", false),
            drainMode = json.optBoolean("drainMode", false),
            sourceIds = sourceIds,
        )
    }.onFailure {
        Log.w("WenlioPlayer", "load state failed: ${it.message}")
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { file(context).delete() }
        lastSavedPosition = -1L
        lastSavedAt = 0L
    }

    /** 把存下来的 id 还原成曲目（曲库可能变了，找不到的直接跳过） */
    fun restoreTracks(snapshot: Snapshot, resolve: (String) -> Track?): List<Track> =
        snapshot.trackIds.mapNotNull(resolve)
}
