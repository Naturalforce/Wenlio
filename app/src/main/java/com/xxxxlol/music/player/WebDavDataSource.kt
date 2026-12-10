package com.xxxxlol.music.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.xxxxlol.music.data.TrackLocator
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import java.io.IOException

/**
 * 带 WebDAV 认证的数据源。
 *
 * - `wdav://<trackId>` → 解析成真实 WebDAV 地址并加 Basic 认证
 * - 本机曲目 / 已下载副本 → content:// 或 file://，直接交给默认数据源
 * - Range 请求原样透传（拖动进度、断点续播、边下边播）
 */
@UnstableApi
class WebDavDataSourceFactory(
    private val context: Context,
    private val settingsProvider: () -> WebDavSettings,
    private val pathResolver: (String) -> String?,
    private val httpClient: () -> okhttp3.OkHttpClient,
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        val http = OkHttpDataSource.Factory(httpClient())
            .setUserAgent("Wenlio/1.0")

        val base = DefaultDataSource.Factory(context, http)
        return ResolvingDataSource(base.createDataSource(), httpClient)
    }

    private inner class ResolvingDataSource(
        private val delegate: DataSource,
        private val clientProvider: () -> okhttp3.OkHttpClient,
    ) : DataSource {

        override fun addTransferListener(transferListener: TransferListener) {
            delegate.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val remote = resolve(dataSpec.uri)
                ?: throw IOException("无法定位曲目：${dataSpec.uri}")
            val headers = dataSpec.httpRequestHeaders.toMutableMap()
            remote.auth?.let { headers["Authorization"] = it }
            headers["User-Agent"] = "Wenlio/1.0"
            val newSpec = dataSpec.buildUpon()
                .setUri(Uri.parse(remote.url))
                .setHttpRequestHeaders(headers)
                .build()
            return delegate.open(newSpec)
        }

        private fun resolve(uri: Uri): Remote? {
            if (uri.scheme != "wdav") return Remote(uri.toString(), null)

            val trackId = uri.host ?: uri.path?.trimStart('/') ?: return null

            // 本机音乐：直接用 MediaStore 的 content://，不带认证头
            PlayerHolder.library?.track(trackId)?.localUri?.let { return Remote(it, null) }

            // 已缓存且校验过：直接给本地 file://，不走网络。
            // 加存在性检查：删除本地后索引可能短暂残留，
            // 返回已失效的 file:// 会让播放器直接报错。
            PlayerHolder.usableCached(trackId)?.let { file ->
                if (file.exists() && file.length() > 0) {
                    android.util.Log.i("WenlioPlayer", "cache hit id=$trackId -> ${file.name}")
                    return Remote(Uri.fromFile(file).toString(), null)
                }
                android.util.Log.w("WenlioPlayer", "cache index stale id=$trackId, fallback to remote")
                PlayerHolder.putCacheIndex(trackId, null)
            }

            val locator: TrackLocator = PlayerHolder.locator(trackId) ?: run {
                val path = pathResolver(trackId) ?: return null
                val settings = settingsProvider()
                TrackLocator(
                    trackId = trackId,
                    serverUrl = settings.serverUrl,
                    username = settings.username,
                    password = settings.password,
                    rootPath = "",
                    path = path,
                )
            }

            val client = try {
                WebDavClient(locator.toSettings().copy(rootPath = ""), clientProvider())
            } catch (e: Exception) {
                return null
            }
            // locator.path 是相对「该源文件夹」的路径，必须拼上 rootPath 才是完整路径。
            // 例：rootPath=Music/Default + path=陈奕迅 - 碁卡.mp3
            //   -> Music/Default/陈奕迅 - 碁卡.mp3
            val fullPath = listOf(locator.rootPath.trim().trim('/'), locator.path.trim().trim('/'))
                .filter { it.isNotEmpty() }
                .joinToString("/")
            val resolved = client.urlFor(fullPath).toString()
            android.util.Log.i(
                "WenlioPlayer",
                "resolve id=$trackId root=${locator.rootPath} path=${locator.path} -> $resolved",
            )
            return Remote(resolved, client.authHeaders()["Authorization"])
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate.read(buffer, offset, length).also { n ->
                // 累计播放实际读到的字节：用来判断「这首已经完整读过」，
                // 避免再额外开一条连接把整首重下一遍
                if (n > 0) PlaybackCacheManager.addPlaythrough(n)
            }

        override fun getUri(): Uri? = delegate.uri

        override fun close() = delegate.close()

        override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders
    }

    private data class Remote(val url: String, val auth: String?)
}
