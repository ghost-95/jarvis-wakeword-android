package com.jarvis.wakeword

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray

class Memory private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "jarvis.db", null, 2) {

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
        onUpgrade(db, 1, 2)
    }

    /** Version 2 adds columns only, so every saved memory is kept. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion >= 2) return
        listOf("created INTEGER NOT NULL DEFAULT 0", "source TEXT NOT NULL DEFAULT 'you'",
            "importance INTEGER NOT NULL DEFAULT 1", "active INTEGER NOT NULL DEFAULT 1", "vector TEXT")
            .forEach { db.execSQL("ALTER TABLE memories ADD COLUMN $it") }
        db.execSQL("CREATE INDEX memories_active ON memories(active, id)")
    }

    class Record(
        val id: Long, val content: String, val created: Long, val source: String,
        val importance: Int, val active: Boolean, val vector: FloatArray?
    )

    /** Saves a memory. A newer "my ... is ..." replaces the older one, which is kept as history. */
    @Synchronized
    fun remember(content: String, source: String = "you"): Boolean {
        val existing = records().firstOrNull { it.content == content }
        if (existing?.active == true) return false
        Knowledge.subject(content)?.let { subject ->
            records().filter { it.active && Knowledge.subject(it.content) == subject }.forEach {
                writableDatabase.update("memories", ContentValues().apply { put("active", 0) },
                    "id = ?", arrayOf(it.id.toString()))
            }
        }
        val values = ContentValues().apply {
            put("content", content)
            put("created", System.currentTimeMillis())
            put("source", source)
            put("importance", Knowledge.importance(content))
            put("active", 1)
        }
        return if (existing != null)
            writableDatabase.update("memories", values, "id = ?", arrayOf(existing.id.toString())) > 0
        else writableDatabase.insertWithOnConflict("memories", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** Everything, newest first, including replaced memories. */
    fun records(): List<Record> {
        val result = mutableListOf<Record>()
        readableDatabase.rawQuery(
            "SELECT id, content, created, source, importance, active, vector FROM memories ORDER BY id DESC", null
        ).use {
            while (it.moveToNext()) result.add(Record(it.getLong(0), it.getString(1), it.getLong(2),
                it.getString(3), it.getInt(4), it.getInt(5) == 1,
                it.getString(6)?.split(",")?.mapNotNull { n -> n.toFloatOrNull() }?.toFloatArray()))
        }
        return result
    }

    /** Current memories, newest first. */
    fun all(): List<Pair<Long, String>> = records().filter { it.active }.map { it.id to it.content }

    private fun words(text: String): Set<String> = Recall.words(text, IGNORED)

    /**
     * Only the memories that bear on this message: notes of any project it names, then
     * word matches (important ones first), then, if switched on, matches by meaning.
     */
    fun fit(context: Context, message: String, limit: Int = 12): List<String> {
        val current = records().filter { it.active }
        val texts = current.map { it.content }
        val project = Notes.projects(texts).filter { message.contains(it, ignoreCase = true) }
            .flatMap { name -> texts.filter { it.startsWith("Project $name", ignoreCase = true) }.take(8) }
        val byWord = Recall.matches(message, current.sortedByDescending { it.importance }.map { it.content },
            IGNORED, limit)
        val byMeaning = if (Embeddings.on(context)) meaning(context, message, current) else emptyList()
        return (project + byWord + byMeaning).distinct().take(limit)
    }

    private fun meaning(context: Context, message: String, current: List<Record>): List<String> {
        val wanted = Embeddings.of(context, message) ?: return emptyList()
        // A few older memories get their numbers with each question
        var fresh = 0
        return current.mapNotNull { record ->
            val vector = record.vector ?: if (fresh < 4) {
                fresh++
                Embeddings.of(context, record.content)?.also {
                    writableDatabase.update("memories", ContentValues().apply { put("vector", it.joinToString(",")) },
                        "id = ?", arrayOf(record.id.toString()))
                }
            } else null
            vector?.let { record.content to Knowledge.similarity(wanted, it) }
        }.filter { it.second > 0.6 }.sortedByDescending { it.second }.take(5).map { it.first }
    }

    /** Memories containing every important word of the query. */
    fun find(query: String): List<Pair<Long, String>> {
        val wanted = words(query)
        if (wanted.isEmpty()) return emptyList()
        return records().map { it.id to it.content }.filter { words(it.second).containsAll(wanted) }
    }

    fun delete(ids: List<Long>): Int =
        ids.sumOf { writableDatabase.delete("memories", "id = ?", arrayOf(it.toString())) }

    // Expects a JSON list of strings, oldest first
    fun importJson(json: String): Int {
        val list = JSONArray(json)
        return (0 until list.length()).count { remember(list.getString(it)) }
    }
}
