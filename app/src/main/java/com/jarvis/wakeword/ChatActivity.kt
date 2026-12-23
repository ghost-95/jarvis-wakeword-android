package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream

class ChatActivity : Activity() {

    companion object {
        var visible = false
    }

    private lateinit var voiceStatus: TextView

    private val voiceStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WakeWordService.ACTION_STATUS) return

            val state = intent.getStringExtra(WakeWordService.EXTRA_STATE) ?: return
            val detail = intent.getStringExtra(WakeWordService.EXTRA_TEXT).orEmpty()

            voiceStatus.text = when (state) {
                WakeWordService.STATE_STANDBY ->
                    "◉  JARVIS READY  ·  $detail"
                WakeWordService.STATE_LISTENING ->
                    if (detail.isBlank()) "◉  LISTENING…" else "◉  $detail"
                WakeWordService.STATE_THINKING ->
                    "✦  THINKING…"
                WakeWordService.STATE_SPEAKING ->
                    "♫  SPEAKING…  ·  Tap microphone to interrupt"
                WakeWordService.STATE_STOPPED ->
                    "○  VOICE SESSION STOPPED"
                WakeWordService.STATE_ERROR ->
                    "⚠  $detail"
                else -> "JARVIS"
            }
        }
    }


    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var fileLabel: TextView
    private var attachment: Attachment? = null
    private var tts: TextToSpeech? = null
    private var photoUri: Uri? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun shape(color: String) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(18).toFloat()
    }

    private fun button(label: String, color: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = shape(color)
        minWidth = dp(46)
        minHeight = dp(46)
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { action() }
    }

    private fun spaced(width: Int = -2) =
        LinearLayout.LayoutParams(width, -2).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    private fun render() {
        chat.removeAllViews()
        Brain.log.forEach { line ->
            val mine = line.startsWith("YOU: ")
            val bubble = TextView(this).apply {
                text = line.removePrefix("YOU: ").removePrefix("JARVIS: ")
                textSize = 16f
                setTextColor(Color.WHITE)
                setTextIsSelectable(true)
                background = shape(if (mine) "#1565C0" else "#1E2A38")
                setPadding(dp(14), dp(10), dp(14), dp(10))
                maxWidth = resources.displayMetrics.widthPixels * 4 / 5
            }
            chat.addView(bubble, spaced().apply {
                gravity = if (mine) Gravity.END else Gravity.START
            })
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Brain.load(applicationContext)
        photoUri = savedInstanceState?.getString("photo")?.let { Uri.parse(it) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1118"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
                )
                view.setPadding(dp(10), bars.top + dp(8), dp(10), bars.bottom + dp(8))
                insets
            }
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 22f
            setTextColor(Color.parseColor("#4FC3F7"))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("START", "#2E7D32") { startVoice(null) }, spaced())
            addView(button("STOP", "#C62828") {
                tts?.stop()
                startForegroundService(
                    Intent(this@ChatActivity, WakeWordService::class.java)
                        .setAction(WakeWordService.ACTION_STOP)
                )
            }, spaced())
            addView(button("⚙", "#37474F") { showSettings() }, spaced())
        }

        chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(chat) }

        fileLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#4FC3F7"))
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { attach(null) }
        }

        input = EditText(this).apply {
            hint = "Message JARVIS"
            textSize = 16f
            maxLines = 4 // long text scrolls instead of pushing the buttons away
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.BOTTOM
            isBaselineAligned = false // stops the round buttons being cut off
            addView(button("📎", "#37474F") { chooseAttachment() }, spaced())
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("🎤", "#37474F") { startVoice(WakeWordService.ACTION_TALK) }, spaced())
            addView(button("➤", "#1565C0") {
                val typed = input.text.toString().trim()
                val file = attachment
                if (typed.isNotEmpty() || file != null) {
                    input.setText("")
                    attach(null)
                    send(typed.ifEmpty { "Describe this file." }, file)
                }
            }, spaced())
        }

        root.addView(header)

        voiceStatus = TextView(this).apply {
            text = "◉  JARVIS READY"
            textSize = 13f
            setTextColor(Color.rgb(100, 190, 255))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = shape("#142230")
        }
        root.addView(
            voiceStatus,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                setMargins(0, dp(6), 0, dp(6))
            }
        )
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(fileLabel)
        root.addView(bar)
        setContentView(root)

        tts = TextToSpeech(this) { }

        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startVoice(null)
        else requestPermissions(missing.toTypedArray(), 1)
    }

    private fun attach(file: Attachment?) {
        attachment = file
        fileLabel.text = if (file == null) "" else "📎 ${file.name}   ✕"
        fileLabel.visibility = if (file == null) View.GONE else View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photoUri?.let { outState.putString("photo", it.toString()) }
    }

    private fun chooseAttachment() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Take a photo", "Choose a file")) { _, choice ->
                if (choice == 0) takePhoto() else pickFile()
            }
            .show()
    }

    private fun takePhoto() {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "Camera needs Android 10 or later.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "jarvis-${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            photoUri = uri
            startActivityForResult(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),
                4
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open the camera.", Toast.LENGTH_LONG).show()
        }
    }

    /** Shrinks large pictures so they upload quickly, keeping them upright. */
    private fun shrink(uri: Uri): ByteArray {
        val source = ImageDecoder.createSource(contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 1600) {
                decoder.setTargetSize(
                    info.size.width * 1600 / largest, info.size.height * 1600 / largest
                )
            }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    private fun attachInBackground(uri: Uri) {
        // Cloud files and photos can be slow to read
        Thread {
            val result = runCatching { readFile(uri) }
            runOnUiThread {
                result.onSuccess { attach(it) }.onFailure {
                    Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun pickFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        startActivityForResult(pick, 3)
    }

    /** Reads an image, PDF or text file of up to 4 MB. Throws with a readable reason. */
    private fun readFile(uri: Uri): Attachment {
        var name = "file"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.startsWith("image/") && Build.VERSION.SDK_INT >= 28) {
            val picture = Base64.encodeToString(shrink(uri), Base64.NO_WRAP)
            return Attachment(name, "image/jpeg", picture, null)
        }
        val limit = 4 * 1024 * 1024
        val bytes = contentResolver.openInputStream(uri)!!.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(65536)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > limit) throw Exception("That file is larger than 4 MB.")
            }
            out.toByteArray()
        }
        if (mime.startsWith("image/") || mime == "application/pdf") {
            return Attachment(name, mime, Base64.encodeToString(bytes, Base64.NO_WRAP), null)
        }
        if (bytes.contains(0.toByte())) throw Exception("I can only read images, PDFs and text files.")
        return Attachment(name, "text/plain", null, String(bytes).take(100000))
    }

    private fun send(message: String, file: Attachment?) {
        tts?.stop()
        Thread {
            val answer = Brain.reply(applicationContext, message, file)
            runOnUiThread {
                if (!isDestroyed) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, Brain.speechParams(this), "chat")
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

        val filter = IntentFilter(WakeWordService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                voiceStatusReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(voiceStatusReceiver, filter)
        }

        Brain.onChange = { render() }
        Brain.onChange?.invoke()
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null

        try {
            unregisterReceiver(voiceStatusReceiver)
        } catch (_: Exception) {
        }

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
        if (requestCode == 4) {
            val photo = photoUri ?: return
            photoUri = null
            if (resultCode == RESULT_OK) attachInBackground(photo)
            else contentResolver.delete(photo, null, null) // remove the empty entry
            return
        }
        if (requestCode == 3 && resultCode == RESULT_OK && file != null) {
            attachInBackground(file)
            return
        }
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
