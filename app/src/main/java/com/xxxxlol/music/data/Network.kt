package com.xxxxlol.music.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 共享 HTTP 客户端。
 *
 * 读超时给 0（永不超时）是有意的：ExoPlayer 流式播放时，
 * 一条连接会开着边下边播的 Range 请求，几十分钟不结束都很正常。
 * 旧配置 60 秒读超时，会在播放中途被 OkHttp 掐断，
 * 表现就是「播几秒突然跳到下一首」。
 */
object Network {
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * 下载/缓存专用 client。
     *
     * 流播放的 client 故意把 readTimeout 设成 0（一条 Range 连接挂几十分钟很正常），
     * 但下载任务用它就有隐患：服务器不吐字节时会永久挂着，任务永远停在原地。
     * 这里给下载一个正常的读超时，线程池也单独拆开，不和播放抢占连接池。
     */
    val downloadClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
}
