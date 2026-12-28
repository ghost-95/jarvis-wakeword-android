from pathlib import Path
import shutil
import sys

p = Path("app/src/main/java/com/jarvis/wakeword/HudActivity.kt")
if not p.exists():
    sys.exit("ERROR: HudActivity.kt was not found.")

s = p.read_text()
original = s

def replace_once(old, new, label):
    global s
    count = s.count(old)
    if count != 1:
        sys.exit(f"ERROR: Expected exactly one match for {label}; found {count}. No changes saved.")
    s = s.replace(old, new, 1)

# Required imports
replace_once(
    "import android.content.pm.PackageManager\n",
    "import android.content.pm.PackageManager\n"
    "import android.net.Uri\n"
    "import android.provider.OpenableColumns\n"
    "import android.util.Base64\n",
    "attachment imports"
)

# Attachment state
replace_once(
    '    private var voiceText = "Say Hey JARVIS, or tap the microphone."\n',
    '    private var voiceText = "Say Hey JARVIS, or tap the microphone."\n'
    '    private var pendingAttachment: Attachment? = null\n'
    '    private lateinit var attachmentLabel: TextView\n'
    '    private val attachmentRequestCode = 31\n',
    "attachment state"
)

# Submit attached file through the existing Brain pipeline
old_submit = '''    private fun submit() {
        val words = input.text.toString().trim()
        if (words.isEmpty()) return
        input.setText("")
        when (tab) {
            "MISSIONS" -> { Missions.create(this, words); render() }
            "MUSIC" -> command(if (words.startsWith("play ", true)) words else "play $words")
            "SEARCH" -> command(if (words.startsWith("search ", true)) words else "search $words")
            "CODE LAB" -> command(words) {
                Brain.think(applicationContext, "Write code for this request, with short notes. You cannot run or test it, so do not say you did.\\n$words")
                    .lines().filterNot { it.trim().startsWith("```") }.joinToString("\\n")
            }
            else -> command(words)
        }
    }
'''
new_submit = '''    private fun submit() {
        val words = input.text.toString().trim()
        val file = pendingAttachment
        if (words.isEmpty() && file == null) return
        input.setText("")
        pendingAttachment = null
        if (::attachmentLabel.isInitialized) {
            attachmentLabel.text = ""
            attachmentLabel.visibility = View.GONE
        }
        if (file != null) {
            val prompt = words.ifEmpty { "Describe and analyse the attached file." }
            command(prompt) {
                Brain.reply(applicationContext, prompt, file)
            }
            return
        }
        when (tab) {
            "MISSIONS" -> { Missions.create(this, words); render() }
            "MUSIC" -> command(if (words.startsWith("play ", true)) words else "play $words")
            "SEARCH" -> command(if (words.startsWith("search ", true)) words else "search $words")
            "CODE LAB" -> command(words) {
                Brain.think(applicationContext, "Write code for this request, with short notes. You cannot run or test it, so do not say you did.\\\\n$words")
                    .lines().filterNot { it.trim().startsWith("```") }.joinToString("\\\\n")
            }
            else -> command(words)
        }
    }
'''
replace_once(old_submit, new_submit, "HUD submit handler")

# Replace the old fake file command with a real document picker
replace_once(
    '''                setOnClickListener { command("open my files") }
''',
    '''                setOnClickListener { chooseHudAttachment() }
''',
    "HUD plus button"
)

# Add attachment preview line above the input bar
replace_once(
    '''        val screenView = LinearLayout(this).apply {
''',
    '''        attachmentLabel = text("", 12f, "#8FE9FF").apply {
            visibility = View.GONE
            setPadding(u(14), u(7), u(14), u(7))
            setOnClickListener {
                pendingAttachment = null
                text = ""
                visibility = View.GONE
            }
        }
        val screenView = LinearLayout(this).apply {
''',
    "attachment preview label"
)

replace_once(
    '''            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(12), u(6), u(12), u(8)) })
''',
    '''            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(attachmentLabel)
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(12), u(6), u(12), u(8)) })
''',
    "attachment label placement"
)

# Add the picker and reuse the existing vault + Attachment model.
marker = '''    private fun active(missions: List<JSONObject>) =
'''
methods = '''    private fun chooseHudAttachment() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try {
            startActivityForResult(pick, attachmentRequestCode)
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                this, "Could not open the file picker.", android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != attachmentRequestCode || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            data.flags.let {
                val permission = it and Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (permission != 0) {
                    runCatching { contentResolver.takePersistableUriPermission(uri, permission) }
                }
            }
        } catch (_: Exception) {}

        attachmentLabel.text = "Preparing attachment…"
        attachmentLabel.visibility = View.VISIBLE
        Thread {
            val result = runCatching { readHudAttachment(uri) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { file ->
                    pendingAttachment = file
                    attachmentLabel.text = "📎 ${file.name}  ·  tap to remove"
                    attachmentLabel.visibility = View.VISIBLE
                }.onFailure { error ->
                    pendingAttachment = null
                    attachmentLabel.text = ""
                    attachmentLabel.visibility = View.GONE
                    android.widget.Toast.makeText(
                        this, "Attachment failed: ${error.message ?: "Unable to read file"}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun readHudAttachment(uri: Uri): Attachment {
        var name = "file"
        contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
        }

        val mime = contentResolver.getType(uri) ?: "application/octet-stream"
        val stored = JarvisFileVault.stage(applicationContext, uri, name)
        val staged = stored.file

        if (JarvisFileVault.isText(mime, name)) {
            val preview = JarvisFileVault.textPreview(staged)
            val note = if (stored.size > preview.toByteArray(Charsets.UTF_8).size) {
                "\\\\n\\\\n[Preview only. The complete original is stored locally. AI context limits may prevent analysing the entire file.]"
            } else ""
            return Attachment(name, mime, null, preview + note, staged.absolutePath, stored.size)
        }

        if ((mime.startsWith("image/") || mime == "application/pdf") &&
            stored.size <= 4L * 1024L * 1024L) {
            val payload = Base64.encodeToString(staged.readBytes(), Base64.NO_WRAP)
            return Attachment(name, mime, payload, null, staged.absolutePath, stored.size)
        }

        if (listOf("video/", "audio/", "image/").any { mime.startsWith(it) } ||
            mime == "application/pdf") {
            return Attachment(name, mime, null, null, staged.absolutePath, stored.size)
        }

        val detail = "The complete file is stored in JARVIS File Vault. " +
            "Name: $name. Type: $mime. Size: ${stored.size} bytes. " +
            "SHA-256: ${stored.sha256}. The current AI upload integration cannot analyse this large type of file."
        return Attachment(name, mime, null, detail, null, stored.size)
    }

'''
replace_once(marker, methods + marker, "HUD attachment methods")

if s == original:
    sys.exit("ERROR: No changes were made.")

backup = p.with_suffix(".phase3-backup")
if not backup.exists():
    shutil.copy2(p, backup)

p.write_text(s)

# Verify required code is present
checks = [
    "chooseHudAttachment()",
    "readHudAttachment(uri: Uri)",
    "Brain.reply(applicationContext, prompt, file)",
    "attachmentRequestCode",
    "JarvisFileVault.stage(applicationContext, uri, name)"
]
missing = [item for item in checks if item not in s]
if missing:
    shutil.copy2(backup, p)
    sys.exit("ERROR: Verification failed; original restored. Missing: " + ", ".join(missing))

print("SUCCESS: Phase 3 HUD attachment integration applied.")
print("File picker and attachment preview now live in HudActivity.")
print("Existing JarvisFileVault and Brain attachment pipeline are reused.")
print("Backup: " + str(backup))
print("Next: review this script's result, then commit and push.")
