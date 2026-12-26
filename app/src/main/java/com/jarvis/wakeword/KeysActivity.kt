package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout

/** Where the optional service keys are entered. Saved keys are never shown again. */
class KeysActivity : Activity() {

    private val boxes = mutableMapOf<String, EditText>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // no screenshots of keys
        window.statusBarColor = HudDesign.color(HudDesign.BACKGROUND)
        render()
    }

    private fun render() {
        boxes.clear()
        val page = HudDesign.page(this)
        page.addView(HudDesign.heading(this, "API KEYS", "ENCRYPTED ON THIS PHONE"))

        fun section(title: String, note: String, test: String, vararg fields: Pair<String, String>) {
            page.addView(HudDesign.section(this, title))
            page.addView(HudDesign.text(this, note, 12f, HudDesign.MUTED))
            fields.forEach { (name, label) ->
                val secret = !name.endsWith("_voice") && !name.endsWith("_model")
                val box = EditText(this).apply {
                    hint = if (Vault.has(context, name)) "$label: saved (type to replace)" else label
                    setSingleLine(true)
                    textSize = 14f
                    inputType = InputType.TYPE_CLASS_TEXT or
                        if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    setTextColor(HudDesign.color(HudDesign.WHITE))
                    setHintTextColor(HudDesign.color(HudDesign.MUTED))
                    background = HudDesign.panel(this@KeysActivity, "#0D1927", "#356080", 14)
                    val pad = HudDesign.dp(this@KeysActivity, 12)
                    setPadding(pad, pad, pad, pad)
                }
                boxes[name] = box
                page.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = HudDesign.dp(this@KeysActivity, 6) })
            }
            page.addView(HudDesign.row(this,
                HudDesign.action(this, "Test", HudDesign.GREEN) { check(test) },
                HudDesign.action(this, "Remove", HudDesign.RED) {
                    fields.forEach { Vault.put(this, it.first, "") }
                    render()
                }
            ))
        }

        section("Voice: ElevenLabs", "elevenlabs.io → API keys. Voice ID is optional.", "voice",
            "eleven" to "API key", "eleven_voice" to "Voice ID")

        section("Voice: Fish Audio",
            "fish.audio → Developers → API keys. Copy a voice Model ID from the voice library. Default model: s3-pro-free.",
            "voice",
            "fish" to "Fish Audio API key",
            "fish_voice" to "Voice Model ID (optional)",
            "fish_model" to "Model (blank = s3-pro-free)")

        HudDesign.action(
            this,
            "VOICE PROVIDER: " + when (Providers.voiceProvider(this)) {
                "fish" -> "FISH AUDIO"
                "android" -> "ANDROID TTS"
                else -> "ELEVENLABS"
            },
            HudDesign.CYAN
        ) {
            val choices = arrayOf("ElevenLabs", "Fish Audio", "Android TTS")
            val current = when (Providers.voiceProvider(this)) {
                "fish" -> 1
                "android" -> 2
                else -> 0
            }
            AlertDialog.Builder(this)
                .setTitle("Choose JARVIS voice provider")
                .setSingleChoiceItems(choices, current) { dialog, which ->
                    val provider = when (which) {
                        1 -> "fish"
                        2 -> "android"
                        else -> "eleven"
                    }
                    Brain.prefs(this).edit()
                        .putString("voice_provider", provider)
                        .apply()
                    dialog.dismiss()
                    render()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        section("Brain and coding: OpenRouter", "openrouter.ai → Keys. Free models may keep your prompts; do not send private data.",
            "brain", "openrouter" to "API key", "openrouter_model" to "Model (blank = openrouter/free)")

        section("Brain: Groq", "console.groq.com → API Keys. Default model: openai/gpt-oss-20b.",
            "groq", "groq" to "Groq API key", "groq_model" to "Model (blank = openai/gpt-oss-20b)")

        HudDesign.action(
            this,
            "AI PROVIDER: " + when (Brain.prefs(this).getString("ai_provider", "auto")) {
                "groq" -> "GROQ"
                "openrouter" -> "OPENROUTER"
                "gemini" -> "GEMINI"
                else -> "AUTOMATIC"
            },
            HudDesign.CYAN
        ) {
            val choices = arrayOf("Automatic", "Gemini", "Groq", "OpenRouter")
            val current = when (Brain.prefs(this).getString("ai_provider", "auto")) {
                "gemini" -> 1
                "groq" -> 2
                "openrouter" -> 3
                else -> 0
            }
            AlertDialog.Builder(this)
                .setTitle("Choose JARVIS AI provider")
                .setSingleChoiceItems(choices, current) { dialog, which ->
                    val provider = arrayOf("auto", "gemini", "groq", "openrouter")[which]
                    Brain.prefs(this).edit().putString("ai_provider", provider).apply()
                    dialog.dismiss()
                    render()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        section("Images: Cloudflare Workers AI", "dash.cloudflare.com → Workers AI → REST API.", "image",
            "cf_account" to "Account ID", "cf_token" to "API token")
        section("Share prices", "finnhub.io for US shares. alphavantage.co for BSE, such as RELIANCE.BSE.", "market",
            "finnhub" to "Finnhub key", "alpha" to "Alpha Vantage key")
        section("Automation", "A webhook address from Make, n8n or Zapier. Test sends one message to it.", "hook",
            "webhook" to "https://…")

        page.addView(HudDesign.action(this, "SAVE KEYS", HudDesign.CYAN) {
            save()
            render()
        })
        setContentView(HudDesign.scrollPage(this, page))
    }

    private fun save() = boxes.forEach { (name, box) ->
        val value = box.text.toString().trim()
        if (value.isNotEmpty()) Vault.put(this, name, value)
    }

    private fun check(which: String) {
        save()
        val dialog = AlertDialog.Builder(this).setTitle("Test").setMessage("Checking…")
            .setPositiveButton("Close", null).show()
        Thread {
            val result = Providers.test(applicationContext, which)
            runOnUiThread { if (!isDestroyed) dialog.setMessage(result) }
        }.start()
    }
}
