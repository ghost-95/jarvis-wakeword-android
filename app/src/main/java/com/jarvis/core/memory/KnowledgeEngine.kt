package com.jarvis.core.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.sqrt

data class MemoryRecord(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val source: String,
    val projectId: String? = null,
    val importance: Float = 0.5f,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val validUntilMs: Long? = null,
    val embedding: FloatArray = FloatArray(0)
)

class KnowledgeDbHelper(context: Context) : SQLiteOpenHelper(context, "jarvis_knowledge.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE memories (id TEXT PRIMARY KEY, content TEXT NOT NULL, source TEXT NOT NULL, project_id TEXT, importance REAL NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, valid_until INTEGER, embedding BLOB)")
        db.execSQL("CREATE VIRTUAL TABLE memories_fts USING fts5(id UNINDEXED, content, source, project_id)")
        db.execSQL("CREATE TABLE relationships (subject TEXT NOT NULL, predicate TEXT NOT NULL, object TEXT NOT NULL, memory_id TEXT NOT NULL, confidence REAL NOT NULL, PRIMARY KEY (subject, predicate, object))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}

class KnowledgeEngine(context: Context) {
    private val helper = KnowledgeDbHelper(context)

    fun upsert(record: MemoryRecord) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("id", record.id); put("content", record.content); put("source", record.source)
                put("project_id", record.projectId); put("importance", record.importance)
                put("created_at", record.createdAtMs); put("updated_at", record.updatedAtMs)
                put("valid_until", record.validUntilMs); put("embedding", floatsToBytes(record.embedding))
            }
            db.insertWithOnConflict("memories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("memories_fts", "id = ?", arrayOf(record.id))
            db.execSQL("INSERT INTO memories_fts(id, content, source, project_id) VALUES (?, ?, ?, ?)", arrayOf(record.id, record.content, record.source, record.projectId ?: ""))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun delete(memoryId: String) {
        val db = helper.writableDatabase
        db.delete("memories", "id = ?", arrayOf(memoryId))
        db.delete("memories_fts", "id = ?", arrayOf(memoryId))
        db.delete("relationships", "memory_id = ?", arrayOf(memoryId))
    }

    fun retrieveForTask(query: String, queryEmbedding: FloatArray, projectId: String? = null, limit: Int = 6): List<MemoryRecord> {
        val now = System.currentTimeMillis()
        val ftsIds = mutableSetOf<String>()
        val db = helper.readableDatabase
        val safeQuery = query.replace(Regex("[^a-zA-Z0-9 ]"), " ").trim()
        if (safeQuery.isNotEmpty()) {
            db.rawQuery("SELECT id FROM memories_fts WHERE memories_fts MATCH ? LIMIT 20", arrayOf(safeQuery)).use { c ->
                while (c.moveToNext()) ftsIds.add(c.getString(0))
            }
        }
        val scored = mutableListOf<Pair<Float, MemoryRecord>>()
        db.rawQuery("SELECT * FROM memories WHERE valid_until IS NULL OR valid_until > ?", arrayOf(now.toString())).use { c ->
            while (c.moveToNext()) {
                val rec = MemoryRecord(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    content = c.getString(c.getColumnIndexOrThrow("content")),
                    source = c.getString(c.getColumnIndexOrThrow("source")),
                    projectId = c.getString(c.getColumnIndexOrThrow("project_id")),
                    importance = c.getFloat(c.getColumnIndexOrThrow("importance")),
                    createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at")),
                    updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                    validUntilMs = if (c.isNull(c.getColumnIndexOrThrow("valid_until"))) null else c.getLong(c.getColumnIndexOrThrow("valid_until")),
                    embedding = bytesToFloats(c.getBlob(c.getColumnIndexOrThrow("embedding")))
                )
                val score = cosine(queryEmbedding, rec.embedding) * 0.45f + (if (rec.id in ftsIds) 0.35f else 0f) + rec.importance * 0.2f + (if (projectId != null && rec.projectId == projectId) 0.25f else 0f)
                scored.add(score to rec)
            }
        }
        return scored.sortedByDescending { it.first }.take(limit).map { it.second }
    }

    private fun floatsToBytes(arr: FloatArray): ByteArray = ByteBuffer.allocate(arr.size * 4).apply { arr.forEach { putFloat(it) } }.array()
    private fun bytesToFloats(bytes: ByteArray?): FloatArray = if (bytes == null || bytes.isEmpty()) FloatArray(0) else ByteBuffer.wrap(bytes).let { b -> FloatArray(bytes.size / 4) { b.getFloat() } }
    private fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0f || nb == 0f) 0f else dot / (sqrt(na) * sqrt(nb))
    }
}
