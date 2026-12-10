package com.xxxxlol.music.data

/**
 * 流派归一：中英文同义流派统一显示为中文。
 * 未收录的英文流派保留原文（首字母大写），中文流派原样显示。
 */
object GenreMapper {

    private val map: Map<String, String> = HashMap<String, String>().apply {
        fun put(key: String, cn: String) { this[key] = cn }
        // 流行
        put("pop", "流行"); put("pop music", "流行"); put("chinese pop", "华语流行")
        put("mandopop", "华语流行"); put("mandarin pop", "华语流行"); put("cpop", "华语流行")
        put("cantopop", "粤语流行"); put("cantonese pop", "粤语流行")
        put("jpop", "日系流行"); put("j pop", "日系流行"); put("japanese pop", "日系流行")
        put("kpop", "韩系流行"); put("k pop", "韩系流行"); put("korean pop", "韩系流行")
        put("synthpop", "合成器流行"); put("synth pop", "合成器流行")
        put("dream pop", "梦幻流行"); put("electropop", "电子流行"); put("electro pop", "电子流行")
        put("indie pop", "独立流行"); put("teen pop", "青春流行"); put("city pop", "城市流行")
        put("dance pop", "舞曲流行"); put("europop", "欧洲流行"); put("power pop", "力量流行")
        put("art pop", "艺术流行"); put("chamber pop", "室内流行"); put("baroque pop", "巴洛克流行")
        put("noise pop", "噪音流行"); put("trip hop", "神游舞曲"); put("triphop", "神游舞曲")
        put("bedroom pop", "卧室流行"); put("hyperpop", "超流行")
        // 摇滚
        put("rock", "摇滚"); put("classic rock", "经典摇滚"); put("hard rock", "硬摇滚")
        put("soft rock", "软摇滚"); put("pop rock", "流行摇滚"); put("punk", "朋克")
        put("punk rock", "朋克摇滚"); put("pop punk", "流行朋克"); put("post punk", "后朋克")
        put("post rock", "后摇"); put("alternative rock", "另类摇滚"); put("alt rock", "另类摇滚")
        put("alternative", "另类"); put("grunge", "垃圾摇滚"); put("garage rock", "车库摇滚")
        put("psychedelic rock", "迷幻摇滚"); put("progressive rock", "前卫摇滚"); put("prog rock", "前卫摇滚")
        put("math rock", "数学摇滚"); put("shoegaze", "自赏"); put("shoegazing", "自赏")
        put("emo", "情绪摇滚"); put("emo rock", "情绪摇滚"); put("emo pop", "情绪流行")
        put("americana", "美式摇滚"); put("southern rock", "南方摇滚"); put("blues rock", "蓝调摇滚")
        put("folk rock", "民谣摇滚"); put("indie rock", "独立摇滚"); put("britpop", "英伦摇滚")
        put("surf rock", "冲浪摇滚"); put("krautrock", "德式摇滚")
        // 金属
        put("metal", "金属"); put("heavy metal", "重金属"); put("death metal", "死亡金属")
        put("black metal", "黑金属"); put("thrash metal", "鞭击金属"); put("nu metal", "新金属")
        put("power metal", "力量金属"); put("symphonic metal", "交响金属"); put("metalcore", "金属核")
        put("doom metal", "厄运金属"); put("folk metal", "民谣金属"); put("industrial metal", "工业金属")
        put("gothic metal", "哥特金属"); put("progressive metal", "前卫金属"); put("prog metal", "前卫金属")
        put("deathcore", "死核"); put("post hardcore", "后硬核")
        // 爵士
        put("jazz", "爵士"); put("smooth jazz", "柔顺爵士"); put("bebop", "波普")
        put("be bop", "波普"); put("bop", "波普"); put("swing", "摇摆乐"); put("big band", "大乐队")
        put("fusion", "融合爵士"); put("jazz fusion", "融合爵士"); put("free jazz", "自由爵士")
        put("cool jazz", "冷爵士"); put("acid jazz", "酸爵士"); put("vocal jazz", "人声爵士")
        put("contemporary jazz", "当代爵士"); put("bossa nova", "巴萨诺瓦"); put("bossa", "巴萨诺瓦")
        put("latin jazz", "拉丁爵士"); put("nu jazz", "新爵士")
        // 古典
        put("classical", "古典"); put("classical music", "古典"); put("western classical", "古典")
        put("baroque", "巴洛克"); put("romantic", "浪漫主义"); put("romanticism", "浪漫主义")
        put("opera", "歌剧"); put("symphony", "交响乐"); put("chamber music", "室内乐")
        put("piano", "钢琴"); put("orchestral", "管弦乐"); put("neo classical", "新古典")
        put("neoclassical", "新古典"); put("post classical", "后古典"); put("minimalism", "极简主义")
        put("choral", "合唱"); put("sacred", "宗教音乐")
        // 电子
        put("electronic", "电子"); put("electronic music", "电子"); put("electronica", "电子")
        put("edm", "电子舞曲"); put("dance", "舞曲"); put("house", "浩室"); put("deep house", "深浩室")
        put("progressive house", "前卫浩室"); put("tech house", "科技浩室"); put("techno", "科技舞曲")
        put("trance", "迷幻舞曲"); put("psytrance", "迷幻出神"); put("dubstep", "回响贝斯")
        put("drum and bass", "鼓打贝斯"); put("drum & bass", "鼓打贝斯"); put("dnb", "鼓打贝斯")
        put("drum n bass", "鼓打贝斯"); put("jungle", "丛林"); put("breakbeat", "碎拍")
        put("breaks", "碎拍"); put("downtempo", "缓拍"); put("chillout", "弛放"); put("chill", "弛放")
        put("chill hop", "弛放嘻哈"); put("lofi", "低保真"); put("lo fi", "低保真")
        put("lo fi hip hop", "低保真嘻哈"); put("ambient", "氛围"); put("ambient music", "氛围")
        put("idm", "智能舞曲"); put("glitch", "故障"); put("synthwave", "合成器浪潮")
        put("vaporwave", "蒸汽波"); put("future bass", "未来贝斯"); put("hardstyle", "硬派")
        put("dub", "回响"); put("garage", "车库"); put("uk garage", "英式车库"); put("bass", "低音")
        put("bass music", "低音音乐"); put("hardcore", "硬核"); put("big beat", "大节拍")
        put("trap edm", "陷阱电子"); put("electro", "电子放克"); put("industrial", "工业")
        // 嘻哈 / R&B / 灵魂
        put("hip hop", "嘻哈"); put("hiphop", "嘻哈"); put("rap", "说唱"); put("trap", "陷阱说唱")
        put("drill", "钻头说唱"); put("grime", "格莱姆"); put("boom bap", "老派嘻哈")
        put("r&b", "节奏布鲁斯"); put("rnb", "节奏布鲁斯"); put("rhythm and blues", "节奏布鲁斯")
        put("contemporary r&b", "当代节奏布鲁斯"); put("soul", "灵魂乐"); put("neo soul", "新灵魂乐")
        put("funk", "放克"); put("disco", "迪斯科"); put("motown", "摩城"); put("gospel", "福音")
        // 民谣 / 乡村 / 蓝调 / 世界
        put("blues", "蓝调"); put("delta blues", "三角洲蓝调"); put("country", "乡村")
        put("country rock", "乡村摇滚"); put("folk", "民谣"); put("indie folk", "独立民谣")
        put("acoustic", "原声"); put("acoustic folk", "原声民谣"); put("singer songwriter", "唱作人")
        put("singer-songwriter", "唱作人"); put("world", "世界音乐"); put("world music", "世界音乐")
        put("latin", "拉丁"); put("latin pop", "拉丁流行"); put("salsa", "萨尔萨"); put("samba", "桑巴")
        put("tango", "探戈"); put("flamenco", "弗拉门戈"); put("celtic", "凯尔特")
        put("afrobeat", "非洲节奏"); put("afrobeats", "非洲流行"); put("reggaeton", "雷鬼顿")
        put("reggae", "雷鬼"); put("dancehall", "舞厅雷鬼"); put("ska", "斯卡"); put("calypso", "卡里普索")
        put("new age", "新世纪"); put("world fusion", "世界融合"); put("enka", "演歌")
        // 原声 / 配乐 / 场景
        put("soundtrack", "原声带"); put("ost", "原声带"); put("original soundtrack", "原声带")
        put("film score", "电影配乐"); put("score", "配乐"); put("game music", "游戏音乐")
        put("anime", "动漫"); put("acg", "二次元"); put("vocaloid", "术力口"); put("j-rock", "日系摇滚")
        put("j rock", "日系摇滚"); put("japanese rock", "日系摇滚"); put("citypop", "城市流行")
        put("guofeng", "国风"); put("chinese style", "国风"); put("chinese traditional", "国乐")
        put("traditional", "传统"); put("guzheng", "古筝"); put("erhu", "二胡"); put("chinese", "华语")
        put("mandarin", "华语"); put("huayue", "华语"); put("taiwanese pop", "华语流行")
        put("children", "儿童"); put("kids", "儿童"); put("christian", "基督教")
        put("holiday", "节日"); put("christmas", "圣诞"); put("meditation", "冥想")
        put("instrumental", "纯音乐"); put("instrumentals", "纯音乐"); put("easy listening", "轻音乐")
        put("musical", "音乐剧"); put("musical theatre", "音乐剧"); put("spoken word", "朗读")
        put("podcast", "播客"); put("gothic", "哥特"); put("experimental", "实验")
        put("avant garde", "先锋"); put("noise", "噪音"); put("eurodance", "欧陆舞曲")
        put("euro disco", "欧陆迪斯科"); put("ballad", "抒情"); put("ballads", "抒情")
        put("bluegrass", "蓝草"); put("bossa & samba", "巴萨诺瓦"); put("party", "派对")
        put("karaoke", "卡拉OK"); put("live", "现场"); put("compilation", "合辑")
        put("audiobook", "有声书"); put("nightcore", "夜核"); put("remix", "混音")
        // 常见中文写法归并
        put("节奏布鲁斯", "节奏布鲁斯"); put("节奏蓝调", "节奏布鲁斯"); put("蓝调", "蓝调")
        put("爵士乐", "爵士"); put("古典乐", "古典"); put("电子乐", "电子"); put("民谣", "民谣")
        put("摇滚乐", "摇滚"); put("说唱", "说唱"); put("嘻哈", "嘻哈"); put("国风", "国风")
        put("古风", "国风")
    }

    fun normalize(raw: String?): String {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return "未分类"

        // 去掉 ID3 编号前缀，如 "(17)Rock" -> "Rock"
        text = text.replace(Regex("^\\(\\d+\\)\\s*"), "").trim()
        // 去掉常见字段名前缀，如 "Genre: Pop"
        text = text.replace(Regex("^(?i)(genre|style)\\s*[:：]\\s*"), "").trim()
        if (text.isEmpty()) return "未分类"

        // 组合流派：A/B、A;B、A & B、A and B、A、B、A, B
        val separators = listOf("/", ";", "、", " & ", " and ", ",")
        for (sep in separators) {
            if (text.contains(sep, ignoreCase = true)) {
                val parts = text.split(sep, ignoreCase = true)
                    .map { normalize(it.trim()) }
                    .filter { it != "未分类" }
                    .distinct()
                if (parts.isNotEmpty()) return parts.joinToString(" · ")
            }
        }
        val key = text.lowercase().replace('_', ' ').replace('-', ' ')
            .replace(Regex("\\s+"), " ").trim()
        map[key]?.let { return it }
        return if (text.any { it.isLetter() && it.code < 128 }) {
            // 未收录英文流派：首字母大写保留
            text.split(' ').joinToString(" ") { w ->
                w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        } else {
            text
        }
    }
}
