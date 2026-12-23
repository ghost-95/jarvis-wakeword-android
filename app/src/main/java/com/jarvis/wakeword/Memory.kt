package com.jarvis.wakeword

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

class Memory private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "jarvis.db", null, 1) {

    companion object {
        private var instance: Memory? = null

        @Synchronized
        fun get(context: Context): Memory =
            instance ?: Memory(context).also { instance = it }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE memories(id INTEGER PRIMARY KEY, content TEXT NOT NULL UNIQUE)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun remember(content: String): Boolean {
        val values = ContentValues().apply { put("content", content) }
        return writableDatabase.insertWithOnConflict(
            "memories", null, values, SQLiteDatabase.CONFLICT_IGNORE
        ) != -1L
    }

    fun recent(limit: Int): List<String> {
        val result = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT content FROM memories ORDER BY id DESC LIMIT $limit", null
        ).use { while (it.moveToNext()) result.add(it.getString(0)) }
        return result
    }

    // Expects a JSON list of strings, oldest first
    fun importJson(json: String): Int {
        val list = JSONArray(json)
        return (0 until list.length()).count { remember(list.getString(it)) }
    }
}
