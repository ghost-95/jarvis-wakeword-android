package com.jarvis.wakeword

import android.content.Context

/**
 * One door for everything JARVIS does on the phone itself. Returns the reply to speak,
 * or null when the message is an ordinary question for the AI.
 * May read contacts and the calendar, so call it off the main thread.
 */
object Commands {
    fun handle(context: Context, message: String): String? {
        val text = message.trim()
        if (text.isEmpty()) return null
        return PhoneControl.answer(context, text)
            ?: Schedule.handle(context, text)
            ?: PhoneControl.start(context, text)
    }
}
