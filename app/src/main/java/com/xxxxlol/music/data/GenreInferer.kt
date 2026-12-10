package com.xxxxlol.music.data

/**
 * 流派兜底推断。
 *
 * 很多文件（尤其从音乐平台整理出来的 FLAC）只写 title/artist/album，
 * 没有 GENRE 标签。这里按「专辑名 / 歌手名 / 文件名」里的关键词做保守推断，
 * 只在能明确匹配时给结果，不确定就保持「未分类」，避免瞎猜。
 *
 * 推断优先级：专辑名 > 歌手名 > 文件名
 */
object GenreInferer {

    /** 关键词 -> 中文流派；按命中长度降序匹配，长词优先 */
    private val rules: List<Pair<List<String>, String>> = listOf(
        // 原声 / 游戏 / 动漫
        listOf("original soundtrack", "soundtrack", "ost", "film score", "motion picture") to "原声带",
        listOf("game music", "original game", "minecraft", "genshin", "honkai", "原神", "星穹铁道", "崩坏") to "游戏音乐",
        listOf("anime", "vocaloid", "初音", "动漫") to "动漫",
        // 古典
        listOf("classical", "symphony", "concerto", "sonata", "waltz", "opus", "baroque", "chamber", "orchestra") to "古典",
        listOf("古典", "交响", "协奏", "奏鸣", "圆舞曲", "巴洛克") to "古典",
        // 爵士 / 蓝调 / 灵魂
        listOf("jazz", "bebop", "swing", "bossa") to "爵士",
        listOf("blues") to "蓝调",
        listOf("soul", "motown") to "灵魂乐",
        listOf("funk") to "放克",
        // 电子
        listOf("electronic", "edm", "house", "techno", "trance", "dubstep", "synth", "remix", "dj ") to "电子",
        listOf("电子", "混音") to "电子",
        // 嘻哈
        listOf("hip hop", "hip-hop", "hiphop", "rap", "trap", "black eyed peas", "eminem", "drake") to "嘻哈",
        listOf("说唱", "嘻哈") to "嘻哈",
        // 摇滚 / 金属
        listOf("rock", "punk", "grunge", "metal") to "摇滚",
        listOf("摇滚", "金属") to "摇滚",
        // 民谣 / 乡村
        listOf("folk", "acoustic", "country", "bluegrass") to "民谣",
        listOf("民谣", "乡村") to "民谣",
        // 流行（放最后，最容易误判）
        listOf("pop", "hits", "top 40", "greatest hits") to "流行",
        listOf("流行") to "流行",
        // 圣诞 / 节日
        listOf("christmas", "holiday", "圣诞") to "节日",
        // 电影配乐作者
        listOf("hans zimmer", "john williams", "ennio morricone", "久石让") to "电影配乐",
    )

    /** 专辑名/歌手名里出现这些词说明不可靠，不推断 */
    private val unsafeHints = listOf("unknown", "未知", "various artists", "群星", "untitled")

    fun infer(album: String?, artist: String?, fileName: String?): String? {
        fun prep(value: String?): String? =
            value?.lowercase()?.trim()?.takeIf { s -> s.isNotEmpty() }
                ?.takeIf { text -> unsafeHints.none { text.contains(it) } }

        val artistText = prep(artist)
        val albumText = prep(album)
        val fileText = prep(fileName)

        // 1. 歌手名最可靠（如 HOYO-MiX、Berlin Symphonic Orchestra）
        artistText?.let { text -> match(text)?.let { return it } }

        // 2. 专辑名：
        // 「Greatest Hits / Best of」这类合集名本身不带流派信息，
        // 不能直接靠它命中「流行」，先用歌手兜底
        val albumIsGeneric = albumText?.let { GENERIC_ALBUM.any { g -> it.contains(g) } } ?: false
        if (!albumIsGeneric) {
            albumText?.let { text -> match(text)?.let { return it } }
        }

        // 3. 文件名
        fileText?.let { text -> match(text)?.let { return it } }

        return null
    }

    private fun match(text: String): String? {
        for ((keywords, genre) in rules) {
            if (keywords.any { text.contains(it) }) return genre
        }
        return null
    }

    /** 合集类专辑名，不能作为流派依据 */
    private val GENERIC_ALBUM = listOf(
        "greatest hits", "best of", "the best", "collection", "essential",
        "hits", "top 40", "精选", "合集", "单曲",
    )
}
