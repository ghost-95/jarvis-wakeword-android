package com.jarvis.wakeword

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * JARVIS learns new skills: the model writes a small JavaScript function with tests, the tests
 * run in a sealed WebView, and nothing is installed until the user says so. A skill has no
 * network, files or phone access. At most it is given the text of one https address, which
 * the user sees before installing.
 */
object SkillFactory {

    private const val NAME = "FACTORY"

    @Volatile
    private var busy = false

    private val main = Handler(Looper.getMainLooper())

    private fun folder(context: Context) = File(context.filesDir, "skills").apply { mkdirs() }
    private fun draft(context: Context) = File(context.filesDir, "skill-draft.json")

    fun installed(context: Context): List<JSONObject> = folder(context).listFiles().orEmpty()
        .mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }
        .sortedBy { it.optString("name") }

    fun handle(context: Context, message: String): Pair<String, String>? {
        val app = context.applicationContext
        val text = message.trim().trimEnd('.', '!', '?')
            .replace(Regex("^(?:(?:hey |ok )?jarvis[, ]+)?(?:please )?", RegexOption.IGNORE_CASE), "")
        val plain = text.lowercase()
        Regex("^(?:learn|make|build|create)(?: me)? (?:a )?(?:new )?skill\\b(?: (?:that|to|for|which))?\\s*(.*)$")
            .find(plain)?.let {
                val wanted = it.groupValues[1]
                return "CODER" to if (wanted.isBlank()) "What should the skill do? Say: learn a skill that converts Celsius to Fahrenheit."
                else learn(app, wanted)
            }
        if (plain == "install skill" || plain == "install the skill") return "CODER" to install(app)
        if (plain == "show skill code") return "CODER" to (read(app)?.optString("code") ?: "There is no new skill waiting.")
        if (plain == "discard skill") {
            draft(app).delete()
            return "CODER" to "Discarded."
        }
        if (plain in listOf("factory skills", "learned skills", "my learned skills")) {
            val list = installed(app).joinToString("\n") { "• ${it.optString("trigger")}: ${it.optString("description")}" }
            return "CORE" to list.ifEmpty { "I have not learned any skill yet. Say: learn a skill that..." }
        }
        Regex("^(?:remove|delete|forget) skill (.+)$").find(plain)?.let { found ->
            val skill = installed(app).firstOrNull { it.optString("trigger") == found.groupValues[1] }
                ?: return "CORE" to "I have no skill called ${found.groupValues[1]}."
            File(folder(app), skill.optString("name") + ".json").delete()
            return "CORE" to "Removed."
        }
        // An installed skill is used by saying its trigger, then the input
        for (skill in installed(app)) {
            val trigger = skill.optString("trigger")
            if (plain == trigger || plain.startsWith("$trigger ")) {
                return "CORE" to use(skill, text.drop(trigger.length).trim())
            }
        }
        return null
    }

    private fun read(context: Context) = runCatching { JSONObject(draft(context).readText()) }.getOrNull()

    // ---------- learning ----------

    private fun learn(context: Context, wanted: String): String {
        if (busy) return "I am still learning the last skill. Say: what is the factory doing."
        busy = true
        AgentBoard.set(context, NAME, wanted, true, "Writing the code")
        Thread {
            try {
                var skill = write(context, wanted, "")
                var failures = test(skill)
                if (failures.isNotEmpty()) {
                    AgentBoard.set(context, NAME, wanted, true, "Fixing failed tests")
                    skill = write(context, wanted, "Your last attempt was:\n${skill}\nThese tests failed:\n${failures.joinToString("\n")}\nFix it.")
                    failures = test(skill)
                }
                val total = skill.getJSONArray("tests").length()
                if (failures.isNotEmpty()) {
                    finish(context, wanted, "Skill failed ${failures.size} of $total tests. Not saved. ${failures.first().take(100)}")
                } else {
                    draft(context).writeText(skill.toString())
                    val address = skill.optString("url")
                    val access = if (address.isEmpty()) "no internet, files or phone access"
                        else "reads ${URL(address.replace("{input}", "x")).host}" +
                            (if ("{input}" in address) " and sends your input to it" else "")
                    finish(context, wanted, "\"${skill.getString("trigger")}\": $total of $total tests passed. Access: $access. " +
                        "Not installed. Say: install skill, or show skill code.")
                }
            } catch (e: Exception) {
                finish(context, wanted, "I could not build it: ${e.message?.take(120)}")
            } finally {
                busy = false
            }
        }.start()
        return "Learning it now. I will test it and ask before installing."
    }

    private fun finish(context: Context, task: String, result: String) {
        AgentBoard.set(context, NAME, task, false, result)
        Notify.show(context, 7400, "Skill factory", result)
        Brain.show("JARVIS: $result")
    }

    private fun write(context: Context, wanted: String, feedback: String): JSONObject {
        val reply = Brain.think(context,
            "Write a tiny skill for a phone assistant. Reply with ONE JSON object only, no markdown, with these fields: " +
                "\"name\" (lowercase letters and dashes), \"trigger\" (2 to 3 words the user says before the input), " +
                "\"description\" (one line), \"url\" (empty string, or one free public https GET address that needs no key, " +
                "may contain {input}), \"code\" (plain JavaScript defining function run(input, data) that returns a short string; " +
                "input is what the user said after the trigger, data is the text from the url; no network, DOM or imports), " +
                "\"tests\" (3 objects with \"input\", \"data\" (sample url reply or empty) and \"expect\" (text the result must contain)).\n" +
                "The skill: $wanted\n$feedback", strong = true)
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        check(start >= 0 && end > start) { "the model did not return a skill" }
        val skill = JSONObject(reply.substring(start, end + 1))
        val name = skill.getString("name").lowercase().replace(Regex("[^a-z0-9-]"), "").take(40)
        val trigger = skill.getString("trigger").lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
        check(name.isNotEmpty() && trigger.contains(' ')) { "the skill needs a name and a trigger of two words or more" }
        val address = skill.optString("url")
        // The host must be fixed, so the input can never decide where data is sent
        check(address.isEmpty() || (address.startsWith("https://") &&
            "{input}" !in address.removePrefix("https://").substringBefore('/').substringBefore('?'))) { "unsafe address" }
        check(skill.getJSONArray("tests").length() > 0) { "the skill has no tests" }
        return skill.put("name", name).put("trigger", trigger)
    }

    private fun test(skill: JSONObject): List<String> {
        val tests = skill.getJSONArray("tests")
        return (0 until tests.length()).mapNotNull { index ->
            val case = tests.getJSONObject(index)
            val got = run(skill.getString("code"), case.optString("input"), case.optString("data"))
            val want = case.optString("expect")
            if (!got.startsWith("ERROR:") && want.isNotBlank() && got.contains(want, ignoreCase = true)) null
            else "input \"${case.optString("input")}\" expected \"$want\" but got \"${got.take(80)}\""
        }
    }

    private fun install(context: Context): String {
        val skill = read(context) ?: return "There is no new skill waiting."
        File(folder(context), skill.getString("name") + ".json").writeText(skill.toString())
        draft(context).delete()
        return "Installed. Say: ${skill.getString("trigger")}, then your input."
    }

    // ---------- running ----------

    private fun use(skill: JSONObject, input: String): String {
        val address = skill.optString("url")
        val data = if (address.isEmpty()) "" else runCatching {
            val link = URL(address.replace("{input}", URLEncoder.encode(input, "UTF-8")))
            val connection = link.openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 10000
            connection.instanceFollowRedirects = false
            connection.inputStream.use { stream ->
                val buffer = ByteArray(200_000)
                var size = 0
                while (size < buffer.size) {
                    val read = stream.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                String(buffer, 0, size)
            }
        }.getOrElse { return "The skill could not reach its website." }
        val result = run(skill.getString("code"), input, data)
        return if (result.startsWith("ERROR:")) "The skill failed. $result" else result.take(2000)
    }

    /** Runs the code in a throwaway WebView with every way out closed. Never call on the main thread. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun run(code: String, input: String, data: String): String {
        val context = appContext ?: return "ERROR: not ready"
        val done = CountDownLatch(1)
        var answer = "ERROR: took too long"
        var view: WebView? = null
        val script = "(function(){try{window.RTCPeerConnection=undefined;window.WebSocket=undefined;\n$code\n;" +
            "return String(run(${JSONObject.quote(input)},${JSONObject.quote(data)}));}" +
            "catch(e){return 'ERROR: '+e.message;}})()"
        main.post {
            runCatching {
                val web = WebView(context)
                view = web
                web.settings.javaScriptEnabled = true
                web.settings.blockNetworkLoads = true
                web.settings.allowFileAccess = false
                web.settings.allowContentAccess = false
                web.webViewClient = object : WebViewClient() {
                    private var started = false
                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?) = true
                    override fun onPageFinished(v: WebView?, url: String?) {
                        if (started) return
                        started = true
                        web.evaluateJavascript(script) { raw ->
                            answer = runCatching { JSONTokener(raw).nextValue() as String }.getOrDefault("ERROR: no result")
                            done.countDown()
                        }
                    }
                }
                web.loadDataWithBaseURL(null, "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'\">",
                    "text/html", "utf-8", null)
            }.onFailure { answer = "ERROR: ${it.message}"; done.countDown() }
        }
        val finished = done.await(8, TimeUnit.SECONDS)
        main.post {
            // A skill stuck in a loop is stopped
            if (!finished && Build.VERSION.SDK_INT >= 29) view?.webViewRenderProcess?.terminate()
            view?.destroy()
        }
        return answer
    }

    @Volatile
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }
}
