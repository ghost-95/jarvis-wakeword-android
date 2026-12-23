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

        // Common words that should not count as a match
        private val IGNORED = setOf(
            "the", "and", "for", "you", "your", "are", "was", "what", "that", "this",
            "with", "about", "have", "has", "can", "how", "when", "where", "who",
            "please", "tell", "remember", "mera", "meri", "mere", "hai", "kya"
        )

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

    /** All memories, newest first. */
    fun all(): List<Pair<Long, String>> {
        val result = mutableListOf<Pair<Long, String>>()
        readableDatabase.rawQuery(
            "SELECT id, content FROM memories ORDER BY id DESC", null
        ).use { while (it.moveToNext()) result.add(it.getLong(0) to it.getString(1)) }
        return result
    }

    private fun words(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.length >= 3 && it !in IGNORED }
            .toSet()

    /** Memories that share words with the message, then the newest ones. */
    fun relevant(message: String, limit: Int = 20): List<String> {
        val wanted = words(message)
        val everything = all()
        val matches = everything
            .map { it to words(it.second).count { word -> word in wanted } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit / 2)
            .map { it.first }
        return (matches + everything).distinct().take(limit).map { it.second }
    }

    /** Memories containing every important word of the query. */
    fun find(query: String): List<Pair<Long, String>> {
        val wanted = words(query)
        if (wanted.isEmpty()) return emptyList()
        return all().filter { words(it.second).containsAll(wanted) }
    }

    fun delete(ids: List<Long>): Int =
        ids.sumOf { writableDatabase.delete("memories", "id = ?", arrayOf(it.toString())) }

    // Expects a JSON list of strings, oldest first
    fun importJson(json: String): Int {
        val list = JSONArray(json)
        return (0 until list.length()).count { remember(list.getString(it)) }
    }
}
