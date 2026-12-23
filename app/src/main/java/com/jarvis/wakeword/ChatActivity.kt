package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class ChatActivity : Activity() {

    companion object {
        var visible = false
    }

    private lateinit var chat: TextView
    private lateinit var scroll: ScrollView
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(30, 30, 30, 30)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
                )
                view.setPadding(30, bars.top + 20, 30, bars.bottom + 20)
                insets
            }
        }

        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }

        fun row(vararg buttons: Button) = LinearLayout(this).apply {
            buttons.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }

        chat = TextView(this).apply {
            textSize = 17f
            setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply { addView(chat) }
        val input = EditText(this).apply { hint = "Message JARVIS" }

        root.addView(
            row(
                button("SETTINGS") { showSettings() },
                button("START") { startVoice(null) },
                button("STOP") { stopService(Intent(this, WakeWordService::class.java)) }
            )
        )
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(input)
        root.addView(
            row(
                button("SPEAK") { startVoice(WakeWordService.ACTION_TALK) },
                button("SEND") {
                    val message = input.text.toString().trim()
                    if (message.isNotEmpty()) {
                        input.setText("")
                        send(message)
                    }
                }
            )
        )
        setContentView(root)

        tts = TextToSpeech(this) { }

        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startVoice(null)
        else requestPermissions(missing.toTypedArray(), 1)
    }

    private fun send(message: String) {
        Thread {
            val answer = Brain.reply(applicationContext, message)
            runOnUiThread {
                if (!isDestroyed) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "chat")
            }
        }.start()
    }

    private fun startVoice(action: String?) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        tts?.stop()
        startForegroundService(Intent(this, WakeWordService::class.java).setAction(action))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoice(null)
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        Brain.onChange = {
            chat.text = Brain.log
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
        Brain.onChange?.invoke()
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null
        super.onPause()
    }

    private fun showSettings() {
        val prefs = Brain.prefs(this)
        fun field(label: String, value: String?, secret: Boolean) = EditText(this).apply {
            hint = label
            if (secret) inputType =
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(value)
        }
        val gemini = field("Gemini API key", prefs.getString("gemini", ""), true)
        val tavily = field("Tavily API key", prefs.getString("tavily", ""), true)
        val model = field("Model", prefs.getString("model", "gemini-3.5-flash-lite"), false)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 0)
            addView(gemini)
            addView(tavily)
            addView(model)
            addView(Button(this@ChatActivity).apply {
                text = "Import memories"
                setOnClickListener {
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                    startActivityForResult(pick, 2)
                }
            })
            addView(Button(this@ChatActivity).apply {
                text = "Allow opening apps in background"
                setOnClickListener {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("gemini", gemini.text.toString().trim())
                    .putString("tavily", tavily.text.toString().trim())
                    .putString("model", model.text.toString().trim())
                    .apply()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val file = data?.data
        if (requestCode != 2 || resultCode != RESULT_OK || file == null) return
        val message = try {
            val json = contentResolver.openInputStream(file)!!.bufferedReader().use { it.readText() }
            "Imported ${Memory.get(this).importJson(json)} memories."
        } catch (e: Exception) {
            "Could not import that file."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
