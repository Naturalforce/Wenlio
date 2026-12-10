package com.xxxxlol.music.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一个 WebDAV 源（服务器 + 账号）。
 * folders 为该源下选中的若干音乐文件夹（空字符串表示服务器根目录）。
 */
data class WebDavSource(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String = "",
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val folders: List<String> = listOf(""),
) {
    val displayName: String
        get() = name.ifBlank {
            runCatching { android.net.Uri.parse(serverUrl).host ?: serverUrl }.getOrDefault(serverUrl)
        }

    fun folderLabel(path: String): String =
        if (path.isBlank()) "/ 根目录" else "/" + path.trim('/')

    /**
     * 兼容旧接口：把源转换成单文件夹使用的 WebDavSettings。
     * rootPath 使用第一个文件夹。
     */
    fun toSettings(): WebDavSettings = WebDavSettings(
        serverUrl = serverUrl,
        username = username,
        password = password,
        rootPath = folders.firstOrNull().orEmpty(),
    )

    companion object {
        private const val PREFS = "wenlio_sources_v2"
        private const val KEY_SOURCES = "sources"
        private const val KEY_ACTIVE = "active_id"

        fun loadAll(context: Context): List<WebDavSource> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SOURCES, null) ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val folders = o.optJSONArray("folders")?.let { f ->
                        (0 until f.length()).map { f.getString(it) }
                    } ?: listOf(o.optString("rootPath"))
                    WebDavSource(
                        id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        name = o.optString("name"),
                        serverUrl = o.optString("serverUrl"),
                        username = o.optString("username"),
                        password = o.optString("password"),
                        folders = folders.ifEmpty { listOf("") },
                    )
                }
            }.getOrDefault(emptyList())
        }

        fun saveAll(context: Context, sources: List<WebDavSource>) {
            val arr = JSONArray()
            sources.forEach { s ->
                arr.put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("serverUrl", s.serverUrl)
                    put("username", s.username)
                    put("password", s.password)
                    put("folders", JSONArray(s.folders))
                })
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SOURCES, arr.toString())
                .apply()
        }

        /** 迁移旧版单源配置 */
        fun migrateLegacy(context: Context): List<WebDavSource> {
            val existing = loadAll(context)
            if (existing.isNotEmpty()) return existing
            val legacy = WebDavSettings.load(context)
            if (!legacy.isConfigured) return emptyList()
            val migrated = listOf(
                WebDavSource(
                    name = legacy.displayHost(),
                    serverUrl = legacy.serverUrl,
                    username = legacy.username,
                    password = legacy.password,
                    folders = listOf(legacy.rootPath),
                )
            )
            saveAll(context, migrated)
            return migrated
        }
    }
}
