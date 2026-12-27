package com.jarvis.wakeword

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** Call-style screen shown when a reminder is due. */
class CallActivity : Activity() {

    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_ID = "id"

        fun allowed(context: Context) = Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

        fun request(context: Context) {
            if (Build.VERSION.SDK_INT >= 34) {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
        }
    }

    private var tts: TextToSpeech? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val task = intent.getStringExtra(EXTRA_TEXT).orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = HudBackground(resources.displayMetrics.density)
            setPadding(dp(24), dp(56), dp(24), dp(56))
        }
        fun label(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        fun button(value: String, color: Int, action: () -> Unit) = label(value, 16f).apply {
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(30).toFloat()
            }
            setOnClickListener { action() }
        }

        root.addView(label("J.A.R.V.I.S.", 28f))
        root.addView(label("Reminder", 14f))
        val orb = OrbView(this)
        root.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(label(task, 20f))

        val row = LinearLayout(this).apply { setPadding(0, dp(28), 0, 0) }
        val side = LinearLayout.LayoutParams(0, dp(60), 1f).apply { setMargins(dp(8), 0, dp(8), 0) }
        row.addView(button("Dismiss", Color.rgb(150, 40, 50)) { close() }, side)
        row.addView(button("Answer", Color.rgb(20, 130, 80)) {
            orb.setMode(WakeWordService.STATE_SPEAKING)
            val words = "Sir, your reminder: $task"
            val phone = {
                Voices.apply(this, tts)
                tts?.speak(words, TextToSpeech.QUEUE_FLUSH, Brain.speechParams(this), "reminder")
                Unit
            }
            if (Providers.voiceReady(this)) Providers.speak(this, words, {}, phone) else phone()
        }, LinearLayout.LayoutParams(side))
        root.addView(row)
        setContentView(root)
        tts = TextToSpeech(this) { }
    }

    private fun close() {
        getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(EXTRA_ID, 0))
        finish()
    }

    override fun onDestroy() {
        Providers.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
