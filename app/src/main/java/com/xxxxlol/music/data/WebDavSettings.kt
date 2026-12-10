package com.xxxxlol.music.data

import android.net.Uri

/**
 * WebDAV 连接参数（单次连接使用）：服务器地址 + 账号 + 某个根目录。
 * 多音源场景下，每个音源的每个文件夹都会生成一个实例。
 */
data class WebDavSettings(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val rootPath: String = "",
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank()

    fun displayHost(): String = runCatching { Uri.parse(serverUrl).host ?: serverUrl }.getOrDefault(serverUrl)

    companion object {
        private const val PREFS = "wenlio_settings"
        private const val KEY_URL = "server_url"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_ROOT = "root_path"

        /** 旧版单源配置（仅用于迁移） */
        fun load(context: android.content.Context): WebDavSettings {
            val p = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            return WebDavSettings(
                serverUrl = p.getString(KEY_URL, "") ?: "",
                username = p.getString(KEY_USER, "") ?: "",
                password = p.getString(KEY_PASS, "") ?: "",
                rootPath = p.getString(KEY_ROOT, "") ?: "",
            )
        }

        fun save(context: android.content.Context, s: WebDavSettings) {
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
                .putString(KEY_URL, s.serverUrl.trim())
                .putString(KEY_USER, s.username)
                .putString(KEY_PASS, s.password)
                .putString(KEY_ROOT, s.rootPath.trim().trim('/'))
                .apply()
        }
    }
}
