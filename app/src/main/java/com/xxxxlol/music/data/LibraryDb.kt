package com.xxxxlol.music.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 曲库存储：SQLite（系统自带，无注解处理器，构建零新增依赖）。
 *
 * 表结构：
 * - tracks   曲目（主键 id，含排序/筛选常用字段的索引）
 * - albums   专辑
 * - artists  歌手
 * - genres   流派
 * - locators 曲目的连接信息（服务器/账号/文件夹/路径）
 * - sources  音源配置（与 SharedPreferences 同步，便于整库导出）
 *
 * 封面不存库：图片文件放在 cacheDir/artwork，库里只留 has_art 标记。
 */
class LibraryDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        private const val NAME = "wenlio.db"
        private const val VERSION = 4
        private const val META_GENERATED_AT = "generated_at"

        @Volatile
        private var instance: LibraryDb? = null

        fun get(context: Context): LibraryDb =
            instance ?: synchronized(this) {
                instance ?: LibraryDb(context.applicationContext).also { instance = it }
            }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE tracks (
                id TEXT PRIMARY KEY,
                path TEXT NOT NULL,
                file_name TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                album_artist TEXT NOT NULL DEFAULT '',
                genre TEXT NOT NULL,
                raw_genre TEXT NOT NULL DEFAULT '',
                year INTEGER,
                track_no INTEGER,
                disc_no INTEGER,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                bitrate_kbps INTEGER,
                sample_rate INTEGER,
                lossless INTEGER NOT NULL DEFAULT 0,
                codec TEXT NOT NULL DEFAULT '',
                has_artwork INTEGER NOT NULL DEFAULT 0,
                has_embedded_lyrics INTEGER NOT NULL DEFAULT 0,
                lyrics_path TEXT,
                source_id TEXT NOT NULL DEFAULT '',
                source_name TEXT NOT NULL DEFAULT '',
                source_key TEXT NOT NULL DEFAULT '',
                folder TEXT NOT NULL DEFAULT '',
                local_uri TEXT,
                remote_size INTEGER NOT NULL DEFAULT 0,
                remote_modified TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_tracks_album ON tracks(album, album_artist)")
        db.execSQL("CREATE INDEX idx_tracks_artist ON tracks(artist)")
        db.execSQL("CREATE INDEX idx_tracks_genre ON tracks(genre)")
        db.execSQL("CREATE INDEX idx_tracks_title ON tracks(title)")

        db.execSQL(
            """
            CREATE TABLE albums (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                artist TEXT NOT NULL,
                year INTEGER,
                genre TEXT NOT NULL DEFAULT '',
                track_ids TEXT NOT NULL,
                has_artwork INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_albums_artist ON albums(artist)")

        db.execSQL(
            """
            CREATE TABLE artists (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                album_count INTEGER NOT NULL DEFAULT 0,
                track_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE genres (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                track_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE locators (
                track_id TEXT PRIMARY KEY,
                server_url TEXT NOT NULL,
                username TEXT NOT NULL DEFAULT '',
                password TEXT NOT NULL DEFAULT '',
                root_path TEXT NOT NULL DEFAULT '',
                path TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE artwork (
                track_id TEXT PRIMARY KEY,
                mime TEXT NOT NULL DEFAULT 'image/jpeg',
                bytes BLOB NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE meta (
                key TEXT PRIMARY KEY,
                value TEXT
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 曲库是可重建的派生数据，升级时直接重建即可
        listOf("tracks", "albums", "artists", "genres", "locators", "artwork", "meta").forEach {
            db.execSQL("DROP TABLE IF EXISTS $it")
        }
        onCreate(db)
    }

    // ───────────── 写入（整体替换，事务） ─────────────

    suspend fun replaceLibrary(library: MusicLibrary) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("tracks", "albums", "artists", "genres", "locators").forEach {
                db.delete(it, null, null)
            }

            db.compileStatement(
                """INSERT OR REPLACE INTO tracks (id,path,file_name,title,artist,album,album_artist,genre,raw_genre,
                   year,track_no,disc_no,duration_ms,bitrate_kbps,sample_rate,lossless,codec,has_artwork,
                   has_embedded_lyrics,lyrics_path,source_id,source_name,source_key,folder,local_uri,
                   remote_size,remote_modified)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""".trimIndent()
            ).use { st ->
                for (t in library.tracks) {
                    st.clearBindings()
                    st.bindString(1, t.id)
                    st.bindString(2, t.path)
                    st.bindString(3, t.fileName)
                    st.bindString(4, t.title)
                    st.bindString(5, t.artist)
                    st.bindString(6, t.album)
                    st.bindString(7, t.albumArtist)
                    st.bindString(8, t.genre)
                    st.bindString(9, t.rawGenre)
                    bindNullableLong(st, 10, t.year?.toLong())
                    bindNullableLong(st, 11, t.trackNo?.toLong())
                    bindNullableLong(st, 12, t.discNo?.toLong())
                    st.bindLong(13, t.durationMs)
                    bindNullableLong(st, 14, t.bitrateKbps?.toLong())
                    bindNullableLong(st, 15, t.sampleRate?.toLong())
                    st.bindLong(16, if (t.lossless) 1 else 0)
                    st.bindString(17, t.codec)
                    st.bindLong(18, if (t.hasArtwork) 1 else 0)
                    st.bindLong(19, if (t.hasEmbeddedLyrics) 1 else 0)
                    if (t.lyricsPath != null) st.bindString(20, t.lyricsPath) else st.bindNull(20)
                    st.bindString(21, t.sourceId)
                    st.bindString(22, t.sourceName)
                    st.bindString(23, t.sourceKey)
                    st.bindString(24, t.folder)
                    if (t.localUri != null) st.bindString(25, t.localUri) else st.bindNull(25)
                    st.bindLong(26, t.remoteSize)
                    st.bindString(27, t.remoteModified)
                    st.executeInsert()
                }
            }

            db.compileStatement(
                "INSERT OR REPLACE INTO albums (id,name,artist,year,genre,track_ids,has_artwork,duration_ms) VALUES (?,?,?,?,?,?,?,?)"
            ).use { st ->
                for (a in library.albums) {
                    st.clearBindings()
                    st.bindString(1, a.id)
                    st.bindString(2, a.name)
                    st.bindString(3, a.artist)
                    bindNullableLong(st, 4, a.year?.toLong())
                    st.bindString(5, a.genre)
                    st.bindString(6, a.trackIds.joinToString(","))
                    st.bindLong(7, if (a.hasArtwork) 1 else 0)
                    st.bindLong(8, a.durationMs)
                    st.executeInsert()
                }
            }

            db.compileStatement(
                "INSERT OR REPLACE INTO artists (id,name,album_count,track_count) VALUES (?,?,?,?)"
            ).use { st ->
                for (a in library.artists) {
                    st.clearBindings()
                    st.bindString(1, a.id)
                    st.bindString(2, a.name)
                    st.bindLong(3, a.albumCount.toLong())
                    st.bindLong(4, a.trackCount.toLong())
                    st.executeInsert()
                }
            }

            db.compileStatement(
                "INSERT OR REPLACE INTO genres (id,name,track_count) VALUES (?,?,?)"
            ).use { st ->
                for (g in library.genres) {
                    st.clearBindings()
                    st.bindString(1, g.id)
                    st.bindString(2, g.name)
                    st.bindLong(3, g.trackCount.toLong())
                    st.executeInsert()
                }
            }

            db.compileStatement(
                "INSERT OR REPLACE INTO locators (track_id,server_url,username,password,root_path,path) VALUES (?,?,?,?,?,?)"
            ).use { st ->
                for (l in library.locators.values) {
                    st.clearBindings()
                    st.bindString(1, l.trackId)
                    st.bindString(2, l.serverUrl)
                    st.bindString(3, l.username)
                    st.bindString(4, l.password)
                    st.bindString(5, l.rootPath)
                    st.bindString(6, l.path)
                    st.executeInsert()
                }
            }

            ContentValues().apply {
                put("key", META_GENERATED_AT)
                put("value", library.generatedAt.toString())
            }.let { db.insertWithOnConflict("meta", null, it, SQLiteDatabase.CONFLICT_REPLACE) }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun bindNullableLong(st: android.database.sqlite.SQLiteStatement, index: Int, value: Long?) {
        if (value == null) st.bindNull(index) else st.bindLong(index, value)
    }

    // ───────────── 封面（二进制存库，不会被系统清缓存清掉） ─────────────

    suspend fun saveArtwork(trackId: String, bytes: ByteArray, mime: String = "image/jpeg") =
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("track_id", trackId)
                put("mime", mime)
                put("bytes", bytes)
            }
            writableDatabase.insertWithOnConflict("artwork", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            Unit
        }

    suspend fun loadArtwork(trackId: String): ByteArray? = withContext(Dispatchers.IO) {
        readableDatabase.query(
            "artwork", arrayOf("bytes"), "track_id = ?", arrayOf(trackId), null, null, null
        ).use { c -> if (c.moveToFirst()) c.getBlob(0) else null }
    }

    suspend fun hasArtwork(trackId: String): Boolean = withContext(Dispatchers.IO) {
        readableDatabase.query(
            "artwork", arrayOf("track_id"), "track_id = ?", arrayOf(trackId), null, null, null
        ).use { it.moveToFirst() }
    }

    fun artworkCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM artwork", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    // ───────────── 读取（整库加载，供 UI 使用） ─────────────

    suspend fun loadLibrary(sources: List<WebDavSource>) = withContext(Dispatchers.IO) {
        val db = readableDatabase

        val tracks = mutableListOf<Track>()
        db.rawQuery("SELECT * FROM tracks", null).use { c ->
            while (c.moveToNext()) {
                tracks.add(
                    Track(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        path = c.getString(c.getColumnIndexOrThrow("path")),
                        fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        artist = c.getString(c.getColumnIndexOrThrow("artist")),
                        album = c.getString(c.getColumnIndexOrThrow("album")),
                        albumArtist = c.getString(c.getColumnIndexOrThrow("album_artist")),
                        genre = c.getString(c.getColumnIndexOrThrow("genre")),
                        rawGenre = c.getString(c.getColumnIndexOrThrow("raw_genre")),
                        year = c.getNullableInt("year"),
                        trackNo = c.getNullableInt("track_no"),
                        discNo = c.getNullableInt("disc_no"),
                        durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                        bitrateKbps = c.getNullableInt("bitrate_kbps"),
                        sampleRate = c.getNullableInt("sample_rate"),
                        lossless = c.getInt(c.getColumnIndexOrThrow("lossless")) == 1,
                        codec = c.getString(c.getColumnIndexOrThrow("codec")),
                        hasArtwork = c.getInt(c.getColumnIndexOrThrow("has_artwork")) == 1,
                        hasEmbeddedLyrics = c.getInt(c.getColumnIndexOrThrow("has_embedded_lyrics")) == 1,
                        lyricsPath = c.getNullableString("lyrics_path"),
                        sourceId = c.getString(c.getColumnIndexOrThrow("source_id")),
                        sourceName = c.getString(c.getColumnIndexOrThrow("source_name")),
                        sourceKey = c.getString(c.getColumnIndexOrThrow("source_key")),
                        folder = c.getString(c.getColumnIndexOrThrow("folder")),
                        localUri = c.getNullableString("local_uri"),
                        remoteSize = c.getLong(c.getColumnIndexOrThrow("remote_size")),
                        remoteModified = c.getString(c.getColumnIndexOrThrow("remote_modified")) ?: "",
                    )
                )
            }
        }

        val albums = mutableListOf<Album>()
        db.rawQuery("SELECT * FROM albums", null).use { c ->
            while (c.moveToNext()) {
                albums.add(
                    Album(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        artist = c.getString(c.getColumnIndexOrThrow("artist")),
                        year = c.getNullableInt("year"),
                        genre = c.getString(c.getColumnIndexOrThrow("genre")),
                        trackIds = c.getString(c.getColumnIndexOrThrow("track_ids"))
                            .split(",").filter { it.isNotBlank() },
                        hasArtwork = c.getInt(c.getColumnIndexOrThrow("has_artwork")) == 1,
                        durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                    )
                )
            }
        }

        val artists = mutableListOf<Artist>()
        db.rawQuery("SELECT * FROM artists", null).use { c ->
            while (c.moveToNext()) {
                artists.add(
                    Artist(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        albumCount = c.getInt(c.getColumnIndexOrThrow("album_count")),
                        trackCount = c.getInt(c.getColumnIndexOrThrow("track_count")),
                    )
                )
            }
        }

        val genres = mutableListOf<GenreGroup>()
        db.rawQuery("SELECT * FROM genres", null).use { c ->
            while (c.moveToNext()) {
                genres.add(
                    GenreGroup(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        trackCount = c.getInt(c.getColumnIndexOrThrow("track_count")),
                    )
                )
            }
        }

        val locators = mutableMapOf<String, TrackLocator>()
        db.rawQuery("SELECT * FROM locators", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("track_id"))
                locators[id] = TrackLocator(
                    trackId = id,
                    serverUrl = c.getString(c.getColumnIndexOrThrow("server_url")),
                    username = c.getString(c.getColumnIndexOrThrow("username")),
                    password = c.getString(c.getColumnIndexOrThrow("password")),
                    rootPath = c.getString(c.getColumnIndexOrThrow("root_path")),
                    path = c.getString(c.getColumnIndexOrThrow("path")),
                )
            }
        }

        var generatedAt = 0L
        db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(META_GENERATED_AT)).use { c ->
            if (c.moveToFirst()) generatedAt = c.getString(0)?.toLongOrNull() ?: 0L
        }

        if (tracks.isEmpty()) null else MusicLibrary(
            sources = sources,
            generatedAt = generatedAt,
            tracks = tracks.sortedWith(
                // 中文按拼音排序，非罗马字符排中文之后
                com.xxxxlol.music.util.ChineseTextOrder.by<Track>({ it.album })
                    .thenBy { it.discNo ?: 0 }
                    .thenBy { it.trackNo ?: 0 }
                    .thenBy(com.xxxxlol.music.util.ChineseTextOrder.comparator()) { it.title },
            ),
            albums = albums.sortedWith(compareBy(com.xxxxlol.music.util.ChineseTextOrder.comparator()) { it.name }),
            artists = artists.sortedWith(compareBy(com.xxxxlol.music.util.ChineseTextOrder.comparator()) { it.name }),
            genres = genres.sortedWith(
                compareByDescending<GenreGroup> { it.trackCount }
                    .thenBy(com.xxxxlol.music.util.ChineseTextOrder.comparator()) { it.name },
            ),
            locators = locators,
        )
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("tracks", "albums", "artists", "genres", "locators").forEach { db.delete(it, null, null) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun isEmpty(): Boolean = readableDatabase.rawQuery("SELECT COUNT(*) FROM tracks", null).use {
        it.moveToFirst() && it.getInt(0) == 0
    }

    private fun android.database.Cursor.getNullableInt(column: String): Int? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getInt(i)
    }

    private fun android.database.Cursor.getNullableString(column: String): String? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getString(i)
    }
}
