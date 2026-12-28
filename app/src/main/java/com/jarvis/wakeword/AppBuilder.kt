package com.jarvis.wakeword

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Makes an Android app: the model writes the screen as one HTML page, which is wrapped in a
 * small Android project, pushed to the user's own build repository and compiled by GitHub
 * Actions. The APK is then saved to Downloads. Nothing is pushed until the user says so.
 */
object AppBuilder {

    private const val NAME = "BUILDER"
    private const val APK = "application/vnd.android.package-archive"

    @Volatile
    private var busy = false

    private fun store(context: Context) = context.getSharedPreferences("builder", Context.MODE_PRIVATE)

    private fun repo(context: Context) = Vault.get(context, "github_repo").trim()
        .removePrefix("https://github.com/").removeSuffix(".git").trim('/')

    private fun ready(context: Context) = repo(context).contains('/') && Vault.get(context, "github_token").isNotBlank()

    fun handle(context: Context, message: String): Pair<String, String>? {
        val app = context.applicationContext
        val text = message.trim().trimEnd('.', '!', '?')
        val plain = text.lowercase().replace(Regex("^(?:(?:hey |ok )?jarvis[, ]+)?(?:please )?"), "")
        val request = Regex(
            "^(?:(?:can|could) you )?(?:make|build|create|develop|code)(?: me)? (?:an? )?(?:new |simple )?(?:(?:android|mobile|phone) )?(?:app|apk|application)\\b\\s*(.*)$"
        ).find(plain)
        return when {
            request != null -> "CODER" to write(app, request.groupValues[1].ifBlank { null }
                ?: return "CODER" to "What should the app do? Say: make an app that tracks my expenses.")
            plain in listOf("build it", "yes build it", "build the app", "confirm build") -> "CODER" to build(app)
            plain in listOf("cancel app", "cancel the app", "discard app") -> {
                store(app).edit().clear().apply()
                AgentBoard.clear(app, NAME)
                "CODER" to "Discarded."
            }
            plain in listOf("app status", "is the app ready", "is my app ready", "where is my app") -> "CODER" to status(app)
            else -> null
        }
    }

    private fun status(context: Context): String {
        val saved = store(context)
        val commit = saved.getString("commit", null)
        // The phone may have closed JARVIS while GitHub was still building
        if (commit != null && !busy) {
            busy = true
            Thread { finish(context, commit) }.start()
        }
        return saved.getString("state", "No app is being made.")!!
    }

    private fun state(context: Context, line: String, working: Boolean) {
        store(context).edit().putString("state", line).apply()
        AgentBoard.set(context, NAME, store(context).getString("idea", "app").orEmpty(), working, line)
    }

    private fun tell(context: Context, title: String, text: String, open: Intent? = null) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("builder", "App builder", NotificationManager.IMPORTANCE_HIGH))
        val target = PendingIntent.getActivity(context, 7300, open ?: Intent(context, HudActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(7300, Notification.Builder(context, "builder").setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).setContentIntent(target).build())
        Brain.show("JARVIS: $title. $text")
    }

    private fun write(context: Context, idea: String): String {
        if (busy) return "I am still working on the last app. Say: app status."
        busy = true
        store(context).edit().clear().putString("idea", idea.take(200)).apply()
        state(context, "Writing the code", true)
        Thread {
            try {
                val reply = Brain.think(context,
                    "Write a complete Android phone app as ONE self-contained HTML file with inline CSS and JavaScript. " +
                        "It runs offline in a WebView: no external scripts, fonts or links. Use localStorage to keep data. " +
                        "Make it mobile friendly and fully working, with no placeholders. " +
                        "Reply with the HTML only, from <!DOCTYPE html> to </html>.\nThe app: $idea", strong = true)
                val start = reply.indexOf("<!DOCTYPE", ignoreCase = true).takeIf { it >= 0 } ?: reply.indexOf("<html", ignoreCase = true)
                val end = reply.lastIndexOf("</html>", ignoreCase = true)
                check(start >= 0 && end > start) { "the model did not return a complete page. Try a simpler request" }
                val html = reply.substring(start, end + 7)
                store(context).edit().putString("html", html).apply()
                state(context, "Code is written (${html.lines().size} lines). Waiting for you to say: build it", false)
                tell(context, "App code ready", "Say \"build it\" to upload it to ${repo(context).ifEmpty { "your build repository" }} and make the APK.")
            } catch (e: Exception) {
                state(context, "Writing failed: ${e.message?.take(120)}", false)
                tell(context, "App not written", e.message.orEmpty().take(150))
            } finally {
                busy = false
            }
        }.start()
        return "My coder is writing it now. I will notify you, then say: build it."
    }

    private fun build(context: Context): String {
        if (busy) return "Still working. Say: app status."
        val html = store(context).getString("html", null) ?: return "There is no app waiting. Say: make an app that does something."
        if (!ready(context)) return "Add your build repository and GitHub token first. Say: api keys."
        if (repo(context).endsWith("/jarvis-wakeword-android", true)) return "Use a separate repository for built apps, not my own."
        busy = true
        state(context, "Uploading the project to GitHub", true)
        Thread {
            val commit = try { push(context, html) } catch (e: Exception) {
                state(context, "Upload failed: ${e.message?.take(150)}", false)
                tell(context, "Upload failed", e.message.orEmpty().take(150))
                busy = false
                return@Thread
            }
            store(context).edit().putString("commit", commit).apply()
            finish(context, commit)
        }.start()
        return "Uploading and building. It takes a few minutes. Ask me: what is the builder doing."
    }

    // ---------- GitHub ----------

    private fun open(context: Context, method: String, address: String, body: JSONObject? = null): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 15000
        connection.readTimeout = 60000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Authorization", "Bearer ${Vault.get(context, "github_token")}")
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        return connection
    }

    private fun api(context: Context, method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = open(context, method, "https://api.github.com/repos/${repo(context)}$path", body)
        val code = connection.responseCode
        if (code !in 200..299) throw Exception("GitHub said $code. " + when (code) {
            401 -> "The token is wrong or expired."
            403 -> "The token lacks a permission (Contents, Workflows, Actions)."
            404 -> "Repository not found, or the token cannot see it."
            409 -> "The repository is empty. Add a README to it."
            else -> ""
        })
        return JSONObject(connection.inputStream.use { String(it.readBytes()) })
    }

    fun check(context: Context): String = runCatching {
        check(ready(context)) { "enter the repository as name/repo and the token" }
        "PASS: found ${api(context, "GET", "").getString("full_name")}"
    }.getOrElse { "FAIL: ${it.message}" }

    private fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "\\'")

    private fun files(html: String, title: String, id: String): Map<String, String> = mapOf(
        ".github/workflows/build.yml" to """name: Build APK
on:
  push:
    branches: ['**']
permissions:
  contents: read
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: 8.14.4
      - run: gradle assembleDebug --no-daemon
      - uses: actions/upload-artifact@v4
        with:
          name: apk
          path: app/build/outputs/apk/debug/app-debug.apk
""",
        "settings.gradle" to """pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = 'jarvisapp'
include ':app'
""",
        "build.gradle" to "plugins { id 'com.android.application' version '8.11.0' apply false }\n",
        "app/build.gradle" to """plugins { id 'com.android.application' }
android {
    namespace 'com.jarvisapps.shell'
    compileSdk 35
    defaultConfig { applicationId '$id'; minSdk 26; targetSdk 35; versionCode 1; versionName '1.0' }
}
""",
        "app/src/main/AndroidManifest.xml" to """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="${xml(title)}" android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name=".MainActivity" android:exported="true" android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""",
        "app/src/main/java/com/jarvisapps/shell/MainActivity.java" to """package com.jarvisapps.shell;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.loadUrl("file:///android_asset/index.html");
        root.addView(web);
        setContentView(root);
    }
}
""",
        "app/src/main/assets/index.html" to html
    )

    /** One commit holding the whole project. Returns its id. */
    private fun push(context: Context, html: String): String {
        val title = Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?.trim()?.take(30)?.ifEmpty { null } ?: "Jarvis App"
        val id = "com.jarvisapps.a" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        store(context).edit().putString("title", title).apply()
        val branch = api(context, "GET", "").getString("default_branch")
        val head = api(context, "GET", "/git/ref/heads/$branch").getJSONObject("object").getString("sha")
        val base = api(context, "GET", "/git/commits/$head").getJSONObject("tree").getString("sha")
        val tree = JSONArray()
        files(html, title, id).forEach { (path, content) ->
            tree.put(JSONObject().put("path", path).put("mode", "100644").put("type", "blob").put("content", content))
        }
        val made = api(context, "POST", "/git/trees", JSONObject().put("base_tree", base).put("tree", tree)).getString("sha")
        val commit = api(context, "POST", "/git/commits", JSONObject().put("message", "Build $title")
            .put("tree", made).put("parents", JSONArray().put(head))).getString("sha")
        api(context, "PATCH", "/git/refs/heads/$branch", JSONObject().put("sha", commit))
        return commit
    }

    /** Waits for the build, then saves the APK. */
    private fun finish(context: Context, commit: String) {
        try {
            state(context, "GitHub is building the APK", true)
            var run: JSONObject? = null
            for (attempt in 1..60) {
                Thread.sleep(15000)
                val found = runCatching { api(context, "GET", "/actions/runs?head_sha=$commit").getJSONArray("workflow_runs") }.getOrNull()
                run = found?.optJSONObject(0)
                if (run?.optString("status") == "completed") break
            }
            check(run?.optString("status") == "completed") { "the build did not finish in 15 minutes. Say: app status" }
            if (run!!.optString("conclusion") != "success") {
                store(context).edit().remove("commit").apply()
                throw Exception("the build failed. See ${run.optString("html_url")}")
            }
            val artifact = api(context, "GET", "/actions/runs/${run.getLong("id")}/artifacts").getJSONArray("artifacts").getJSONObject(0)
            val first = open(context, "GET", artifact.getString("archive_download_url"))
            check(first.responseCode in 300..399) { "download refused (${first.responseCode})" }
            // The download address is signed, so the token is not sent to it
            val zip = URL(first.getHeaderField("Location")).openStream().use { it.readBytes() }
            var apk: ByteArray? = null
            ZipInputStream(ByteArrayInputStream(zip)).use { input ->
                while (apk == null) {
                    val entry = input.nextEntry ?: break
                    if (entry.name.endsWith(".apk")) apk = input.readBytes()
                }
            }
            val file = store(context).getString("title", "app").orEmpty().replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "app" } + ".apk"
            save(context, file, apk ?: throw Exception("no APK in the download"))
            store(context).edit().remove("commit").remove("html").apply()
        } catch (e: Exception) {
            state(context, "App not finished: ${e.message?.take(200)}", false)
            tell(context, "App not finished", e.message.orEmpty().take(200))
        } finally {
            busy = false
        }
    }

    private fun save(context: Context, name: String, apk: ByteArray) {
        if (Build.VERSION.SDK_INT < 29) throw Exception("saving needs Android 10 or later")
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, APK)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }) ?: throw Exception("could not create the file in Downloads")
        resolver.openOutputStream(uri)!!.use { it.write(apk) }
        state(context, "Done. $name is in Downloads", false)
        tell(context, "Your app is ready", "$name is in Downloads. Tap to install.",
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
