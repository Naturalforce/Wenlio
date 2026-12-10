package com.xxxxlol.music.data

import android.content.Context

/**
 * 应用级 SQLite 引用。
 * 曲库读写都用它；单元测试里为 null 时自动退化为 JSON 实现。
 */
object SQLiteSessionHolder {
    @Volatile
    var db: LibraryDb? = null

    fun init(context: Context) {
        if (db == null) {
            synchronized(this) {
                if (db == null) db = LibraryDb.get(context)
            }
        }
    }
}
