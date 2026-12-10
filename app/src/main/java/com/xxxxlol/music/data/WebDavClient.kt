package com.xxxxlol.music.data

import com.xxxxlol.music.util.DavPaths
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/** 一个 WebDAV 条目（文件或目录） */
data class DavEntry(
    val name: String,
    val path: String,
    val href: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: String,
)

class WebDavException(message: String, val status: Int? = null) : IOException(message)

/**
 * 极简 WebDAV 客户端：PROPFIND 列目录 + Range GET。
 * 认证使用 Basic（用户名/密码），OkHttp 复用连接。
 */
class WebDavClient(
    val settings: WebDavSettings,
    private val client: OkHttpClient = defaultClient(),
) {
    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()

        private val xmlMediaType = "application/xml; charset=utf-8".toMediaType()
    }

    val http: OkHttpClient = client

    val baseUrl: HttpUrl = (
        settings.serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: ("https://" + settings.serverUrl.trim().trimEnd('/')).toHttpUrlOrNull()
        ) ?: throw WebDavException("WebDAV 地址格式不正确")

    private val credential: String = Credentials.basic(settings.username, settings.password, Charsets.UTF_8)

    /** 账号根目录（服务器路径），如 /remote.php/dav/files/naturalforce */
    val accountPath: String = baseUrl.encodedPath.trimEnd('/')

    /** 音乐根目录段（相对账号根），如 [Music, 2024] */
    private val musicSegs: List<String> = DavPaths.segments(settings.rootPath)

    /**
     * 生成请求 URL：账号路径 + 音乐根 + path，逐段编码。
     * 注意：不能用 HttpUrl.resolve()，它会把相对路径当作「替换最后一段」，
     * 在 .../files/naturalforce/ 这种以 / 结尾的 base 上虽然对，
     * 但 Nextcloud 返回的 href 是完整绝对路径，统一手拼更稳。
     */
    fun urlFor(path: String): HttpUrl {
        val parts = ArrayList<String>(accountPath.split('/').filter { it.isNotEmpty() })
        parts.addAll(musicSegs)
        parts.addAll(DavPaths.segments(path))
        val encoded = "/" + parts.joinToString("/") { seg -> DavPaths.encodePath(seg) }
        return baseUrl.newBuilder().encodedPath(encoded + if (path.isEmpty() || path.endsWith("/")) "/" else "").build()
    }

    private fun encodePath(path: String): String = DavPaths.encodePath(path)

    fun authRequest(url: HttpUrl): Request.Builder {
        return Request.Builder().url(url).header("Authorization", credential)
    }

    fun authHeaders(): Map<String, String> {
        return mapOf("Authorization" to credential)
    }

    /** HEAD 取修改时间（部分服务器 HEAD 不回 Last-Modified，用 PROPFIND 兑底） */
    fun lastModifiedOf(path: String): String? {
        return runCatching {
            val entries = list(path.substringBeforeLast('/', ""))
            val name = path.substringAfterLast('/')
            entries.firstOrNull { it.name == name }?.lastModified
        }.getOrNull()
    }

    /** 列出目录（不递归） */
    fun list(path: String): List<DavEntry> {
        val dirUrl = urlFor(path)
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
<d:prop>
<d:displayname/>
<d:getcontentlength/>
<d:getlastmodified/>
<d:resourcetype/>
</d:prop>
</d:propfind>"""
        val request = authRequest(dirUrl)
            .method("PROPFIND", body.toRequestBody(xmlMediaType))
            .header("Depth", "1")
            .build()

        client.newCall(request).execute().use { response ->
            when (response.code) {
                401, 403 -> throw WebDavException("认证失败：用户名或密码不正确", response.code)
                404 -> throw WebDavException("目录不存在：$path", 404)
            }
            if (!response.isSuccessful) {
                throw WebDavException("读取目录失败（HTTP ${response.code}）", response.code)
            }
            val xml = response.body?.string().orEmpty()
            val self = normalize(dirUrl.toString())
            return parseMultiStatus(xml)
                .filter { it.href.isNotEmpty() }
                .filter { normalize(it.href) != self }
        }
    }

    fun test(): Int {
        return list("").size
    }

    /**
     * 删除远程文件/目录（WebDAV DELETE）。
     * @return true 表示服务器返回 2xx（含 204 No Content）
     */
    fun delete(path: String): Boolean {
        val req = authRequest(urlFor(path)).delete().build()
        return http.newCall(req).execute().use { resp ->
            // 404 视为已不存在，也算成功
            resp.isSuccessful || resp.code == 404
        }
    }

    /**
     * 上传文件（WebDAV PUT）。
     * @param path 目标路径（相对音乐根，含文件名）
     * @param bytes 文件内容；大文件请自行分块
     */
    fun upload(path: String, bytes: ByteArray, mime: String = "application/octet-stream"): Boolean {
        val body = bytes.toRequestBody(mime.toMediaTypeOrNull())
        val req = authRequest(urlFor(path)).put(body).build()
        return http.newCall(req).execute().use { it.isSuccessful }
    }

    /** 上传大文件：从 InputStream 边读边写，不一次性建整个字节数组 */
    fun uploadStream(
        path: String,
        input: java.io.InputStream,
        length: Long,
        mime: String = "application/octet-stream",
        onProgress: (Long) -> Unit = {},
    ): Boolean {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            // -1 = 长度未知，走 chunked；只影响是否提前声明长度，不影响正确性
            override fun contentLength() = if (length > 0) length else -1L

            override fun writeTo(sink: okio.BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                var sent = 0L
                input.use { inp ->
                    while (true) {
                        val n = inp.read(buffer)
                        if (n <= 0) break
                        sink.write(buffer, 0, n)
                        sent += n
                        onProgress(sent)
                    }
                }
            }
        }
        val req = authRequest(urlFor(path)).put(body).build()
        return http.newCall(req).execute().use { it.isSuccessful }
    }

    fun normalize(href: String): String {
        return runCatching { URI(href).path.trimEnd('/').ifEmpty { "/" } }.getOrDefault(href.trimEnd('/'))
    }
    private class RawItem(@JvmField var href: String) {
        @JvmField var display: String? = null
        @JvmField var isDir: Boolean = false
        @JvmField var size: Long = 0
        @JvmField var modified: String = ""
    }

    private fun parseMultiStatus(xml: String): List<DavEntry> {
        val items = mutableListOf<RawItem>()

        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // 防止 XXE
        runCatching {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }

        val doc = factory.newDocumentBuilder()
            .parse(org.xml.sax.InputSource(java.io.StringReader(xml)))

        val responses = doc.getElementsByTagNameNS("DAV:", "response")
        for (i in 0 until responses.length) {
            val node = responses.item(i)
            if (node !is org.w3c.dom.Element) continue
            val raw = RawItem("")

            childElements(node).forEach { child ->
                val name = child.localName ?: child.nodeName.substringAfter(':')
                if (name == "href") {
                    raw.href = child.textContent?.trim() ?: ""
                } else if (name == "propstat") {
                    // 只合并状态为 2xx 的 propstat（Nextcloud 会对不存在的属性单独回 404）
                    val status = childElements(child)
                        .firstOrNull { (it.localName ?: it.nodeName.substringAfter(':')) == "status" }
                        ?.textContent ?: ""
                    if (status.isNotBlank() && !status.contains(" 2")) return@forEach
                    childElements(child)
                        .firstOrNull { (it.localName ?: it.nodeName.substringAfter(':')) == "prop" }
                        ?.let { prop -> readProp(prop, raw) }
                }
            }
            if (raw.href.isNotEmpty()) items.add(raw)
        }

        val result = mutableListOf<DavEntry>()
        for (raw in items) {
            if (raw.href.isEmpty()) continue
            // 统一用 DavPaths 剥离「账号根 + 音乐根」，得到相对路径
            val rel = DavPaths.relativeToMusicRoot(raw.href, accountPath, settings.rootPath)
            val display = raw.display?.let { DavPaths.decode(it) }?.takeIf { it.isNotBlank() }
                ?: rel.substringAfterLast('/')
            result.add(
                DavEntry(
                    name = display,
                    path = rel,
                    href = raw.href,
                    isDirectory = raw.isDir,
                    size = raw.size,
                    lastModified = raw.modified,
                )
            )
        }
        return result
    }

    private fun childElements(parent: org.w3c.dom.Node): List<org.w3c.dom.Element> {
        val out = mutableListOf<org.w3c.dom.Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is org.w3c.dom.Element) out.add(n)
        }
        return out
    }

    private fun readProp(prop: org.w3c.dom.Element, raw: RawItem) {
        childElements(prop).forEach { el ->
            val name = el.localName ?: el.nodeName.substringAfter(':')
            when (name) {
                "displayname" -> raw.display = el.textContent?.trim() ?: ""
                "getcontentlength" -> raw.size = el.textContent?.trim()?.toLongOrNull() ?: 0L
                "getlastmodified" -> raw.modified = el.textContent?.trim() ?: ""
                "resourcetype" -> if (el.getElementsByTagNameNS("DAV:", "collection").length > 0) {
                    raw.isDir = true
                }
            }
        }
    }

    private fun applyText(item: RawItem, field: String, text: String) {
        val value = text.trim()
        if (field == "href") {
            item.href = value
        } else if (field == "displayname") {
            item.display = value
        } else if (field == "getcontentlength") {
            item.size = value.toLongOrNull() ?: 0L
        } else if (field == "getlastmodified") {
            item.modified = value
        }
    }

    private fun decode(s: String): String = DavPaths.decode(s)
}
