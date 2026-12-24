package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Phase 6: saves everything JARVIS knows to one file, and brings it back on any phone. */
object Backup {
    private const val SAVE = 7401
    private const val SAVE_NO_KEYS = 7402
    private const val RESTORE = 7403
    private val secrets = setOf("gemini", "tavily")

    /**
     * Extra files to keep in the backup, for data that is not stored in Brain.prefs
     * (for example a memory file). Paths must be inside the app's own files folder.
     */
    var files: (Context) -> List<File> = { emptyList() }

    fun show(activity: Activity) {
        val options = arrayOf("Save a backup", "Save a backup without API keys", "Restore from a backup")
        AlertDialog.Builder(activity)
            .setTitle("Backup and restore")
            .setItems(options) { _, choice ->
                if (choice == 2) {
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    launch(activity, pick, RESTORE)
                } else {
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    val create = Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, "jarvis-backup-$day.json")
                    launch(activity, create, if (choice == 0) SAVE else SAVE_NO_KEYS)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun launch(activity: Activity, intent: Intent, code: Int) {
        runCatching { activity.startActivityForResult(intent, code) }.onFailure {
            Toast.makeText(activity, "No file app found on this phone.", Toast.LENGTH_LONG).show()
        }
    }

    /** Call from the activity's onActivityResult. True when the result belonged to a backup. */
    fun onResult(activity: Activity, code: Int, result: Int, data: Intent?): Boolean {
        if (code != SAVE && code != SAVE_NO_KEYS && code != RESTORE) return false
        val uri = data?.data
        if (result != Activity.RESULT_OK || uri == null) return true
        if (code == RESTORE) {
            AlertDialog.Builder(activity)
                .setTitle("Restore this backup?")
                .setMessage("Settings, memories and reminders on this phone will be replaced by the ones in the file.")
                .setPositiveButton("Restore") { _, _ -> work(activity, "Restored. Close and reopen JARVIS.") { restore(activity, uri) } }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            work(activity, if (code == SAVE) "Backup saved. It contains your API keys, so keep it private."
            else "Backup saved without API keys.") { write(activity, uri, code == SAVE) }
        }
        return true
    }

    private fun work(activity: Activity, done: String, task: () -> Unit) {
        Thread {
            val result = runCatching(task)
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                Toast.makeText(
                    activity,
                    if (result.isSuccess) done else "That did not work: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    /** The backup as text. */
    fun export(context: Context, includeKeys: Boolean): String {
        val values = JSONObject()
        Brain.prefs(context).all.forEach { (key, value) ->
            if (!includeKeys && key in secrets) return@forEach
            val entry = JSONObject()
            when (value) {
                is String -> entry.put("t", "s").put("v", value)
                is Boolean -> entry.put("t", "b").put("v", value)
                is Int -> entry.put("t", "i").put("v", value)
                is Long -> entry.put("t", "l").put("v", value)
                is Float -> entry.put("t", "f").put("v", value.toDouble())
                is Set<*> -> entry.put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                else -> return@forEach
            }
            values.put(key, entry)
        }
        val saved = JSONObject()
        val home = context.filesDir.canonicalPath + File.separator
        files(context).forEach { file ->
            val path = file.canonicalPath
            if (file.isFile && path.startsWith(home)) {
                saved.put(path.removePrefix(home), Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
            }
        }
        return JSONObject()
            .put("app", "jarvis").put("version", 1).put("created", System.currentTimeMillis())
            .put("prefs", values).put("files", saved)
            .toString(1)
    }

    fun write(context: Context, uri: Uri, includeKeys: Boolean) {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IllegalStateException("The file could not be opened")
        stream.use { it.write(export(context, includeKeys).toByteArray()) }
    }

    fun restore(context: Context, uri: Uri) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("The file could not be opened")
        val text = stream.use { input ->
            val bytes = input.readBytes()
            if (bytes.size > 64 * 1024 * 1024) throw IllegalArgumentException("This file is too large")
            String(bytes)
        }
        import(context, text)
    }

    /** Checks the whole file first, so a damaged backup changes nothing. */
    fun import(context: Context, text: String) {
        val root = runCatching { JSONObject(text) }.getOrNull()
        if (root == null || root.optString("app") != "jarvis" || !root.has("prefs")) {
            throw IllegalArgumentException("This is not a JARVIS backup")
        }
        if (root.optInt("version", 1) > 1) {
            throw IllegalArgumentException("This backup is from a newer JARVIS. Update the app first")
        }
        val values = root.getJSONObject("prefs")
        val prefs = Brain.prefs(context)
        val edit = prefs.edit()
        // Keys missing from the file (a backup saved without them) stay as they are
        prefs.all.keys.filter { it !in secrets || values.has(it) }.forEach { edit.remove(it) }
        values.keys().forEach { key ->
            val entry = values.getJSONObject(key)
            when (entry.getString("t")) {
                "s" -> edit.putString(key, entry.getString("v"))
                "b" -> edit.putBoolean(key, entry.getBoolean("v"))
                "i" -> edit.putInt(key, entry.getInt("v"))
                "l" -> edit.putLong(key, entry.getLong("v"))
                "f" -> edit.putFloat(key, entry.getDouble("v").toFloat())
                "set" -> entry.getJSONArray("v").let { all ->
                    edit.putStringSet(key, (0 until all.length()).map { all.getString(it) }.toSet())
                }
            }
        }
        val home = context.filesDir.canonicalFile
        val saved = root.optJSONObject("files") ?: JSONObject()
        val targets = saved.keys().asSequence().map { name ->
            val target = File(home, name).canonicalFile
            if (!target.path.startsWith(home.path + File.separator)) {
                throw IllegalArgumentException("This backup is damaged")
            }
            target to Base64.decode(saved.getString(name), Base64.NO_WRAP)
        }.toList()
        if (!edit.commit()) throw IllegalStateException("The settings could not be saved")
        targets.forEach { (target, bytes) ->
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
        Schedule.arm(context)
    }
}
