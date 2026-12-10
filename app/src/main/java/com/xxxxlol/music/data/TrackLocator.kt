package com.xxxxlol.music.data

/** 单条曲目的连接定位信息（多音源场景下播放时用它构造数据源） */
data class TrackLocator(
    val trackId: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val rootPath: String,
    val path: String,
) {
    fun toSettings(): WebDavSettings = WebDavSettings(
        serverUrl = serverUrl,
        username = username,
        password = password,
        rootPath = rootPath,
    )
}
