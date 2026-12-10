package com.xxxxlol.music.util

/**
 * 路径拼接（纯函数，方便单元测试）。
 *
 * 坑：OkHttp 的 HttpUrl.resolve() 按 RFC 3986 处理相对路径，但服务端返回的 href
 * 是「服务器绝对路径 + 相对音乐根目录的路径」，例如
 *   href=/remote.php/dav/files/naturalforce/Music/Classic/
 * 若 base 是 .../files/naturalforce/，musicRootPath 是 Music，
 * 这时必须从 href 中**去掉 musicRootPath 这一段**，而不能直接 resolve。
 */
object DavPaths {

    /** 把任意路径规整成 "a/b/c"（无首尾斜杠） */
    fun clean(path: String?): String =
        (path ?: "").trim().trimEnd('/').trim('/')

    /** 拆分路径段并丢弃空段 */
    fun segments(path: String?): List<String> =
        clean(path).split('/').filter { it.isNotEmpty() }

    /**
     * 从服务端返回的 href 中，截取「音乐根目录之下」的相对路径。
     *
     * @param href          PROPFIND 返回的 href（可能已 URL 编码）
     * @param accountPath   账号根目录（含服务器路径前缀），如 /remote.php/dav/files/naturalforce
     * @param musicRootPath 音乐根目录（相对账号根），如 Music 或 Music/2024，可为空
     */
    fun relativeToMusicRoot(href: String, accountPath: String, musicRootPath: String): String {
        val hrefSegs = segments(decode(href))
        val accountSegs = segments(accountPath)
        val musicSegs = segments(musicRootPath)

        // 1. 对齐账号前缀，得到「相对账号根」的段
        var offset = 0
        if (accountSegs.isNotEmpty()) {
            val idx = indexOfPrefix(hrefSegs, accountSegs)
            if (idx >= 0) offset = idx + accountSegs.size
        }
        val rest = hrefSegs.drop(offset)

        // 2. 去掉音乐根之前的目录（不含音乐根那一级），
        //    如果音乐根为 Music，而 rest 为 [Music, Classic] -> [Classic]
        if (musicSegs.isNotEmpty()) {
            val isInsideMusic = rest.take(musicSegs.size)
                .map { it.lowercase() } == musicSegs.map { it.lowercase() }
            if (isInsideMusic) return rest.drop(musicSegs.size).joinToString("/")
            // 没包含音乐根（例如浏览账号根），原样返回相对账号根的路径
        }
        return rest.joinToString("/")
    }

    /** 在 haystack 中查找 needle 首次出现的下标，找不到返回 -1 */
    private fun indexOfPrefix(haystack: List<String>, needle: List<String>): Int {
        if (needle.isEmpty()) return 0
        for (i in 0..(haystack.size - needle.size)) {
            var ok = true
            for (j in needle.indices) {
                if (!haystack[i + j].equals(needle[j], ignoreCase = true)) {
                    ok = false
                    break
                }
            }
            if (ok) return i
        }
        return -1
    }

    /** URL 解码（保留 + 号，服务端 href 里的 %2B 才是加号） */
    fun decode(s: String): String =
        runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    /** 逐段编码，保留 / 分隔符 */
    fun encodePath(path: String?): String =
        segments(path).joinToString("/") { seg -> java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20") }

    /**
     * 把「账号根 + 音乐根 + 相对路径」拼成完整的路径部分（以 / 开头，不含域名）。
     * 与上面相反方向，用于生成请求 URL。
     */
    fun absolutePath(accountPath: String, path: String): String {
        val a = segments(accountPath)
        val p = segments(path)
        return "/" + (a + p).joinToString("/")
    }
}
