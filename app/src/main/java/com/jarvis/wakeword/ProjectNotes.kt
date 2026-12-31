package com.jarvis.wakeword

import android.content.Context

/** Notes kept per project, saved in the same memory as everything else. */
object ProjectNotes {

    fun handle(context: Context, message: String): String? {
        val memory = Memory.get(context)
        Notes.add(message)?.let { (project, note) ->
            return if (memory.remember(Notes.line(project, note))) "Noted for project $project."
            else "That note is already saved for project $project."
        }
        if (Notes.wantsList(message)) {
            val names = Notes.projects(memory.all().map { it.second })
            return if (names.isEmpty()) "No project notes yet. Say: note for project Jarvis: test the voice."
            else "Your projects:\n" + names.joinToString("\n") { "• $it" }
        }
        val project = Notes.show(message) ?: return null
        val notes = Notes.of(project, memory.all().map { it.second })
        return if (notes.isEmpty()) "I have no notes for project $project."
        else "Project $project, newest first:\n" + notes.joinToString("\n") { "• $it" }
    }
}
