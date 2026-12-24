package com.jarvis.wakeword

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Plays YouTube results inside JARVIS with YouTube's own embedded player. */
class PlayerActivity : Activity() {

    companion object {
        @Volatile
        var current: PlayerActivity? = null

        private const val IDS = "ids"
        private const val TITLES = "titles"

        fun intent(context: Context, videos: List<Pair<String, String>>): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(IDS, videos.map { it.first }.toTypedArray())
                .putExtra(TITLES, videos.map { it.second }.toTypedArray())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    private lateinit var web: WebView
    private lateinit var list: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 11, 20))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply {
            text = "J.A.R.V.I.S.  ·  PLAYER"
            textSize = 15f
            letterSpacing = 0.15f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(60, 220, 230))
            setPadding(0, dp(8), 0, dp(12))
        })
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
        }
        val height = (resources.displayMetrics.widthPixels - dp(24)) * 9 / 16
        root.addView(web, LinearLayout.LayoutParams(-1, maxOf(height, dp(200))))
        val controls = LinearLayout(this)
        fun control(label: String, action: () -> Unit) = controls.addView(TextView(this).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(17, 29, 43))
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(3), dp(8), dp(3), 0) })
        control("▶  Play") { play() }
        control("❚❚  Pause") { pause() }
        root.addView(controls)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "Close player"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(17, 29, 43))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(52)))
        setContentView(root)
        show(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(intent)
    }

    private fun show(source: Intent) {
        val ids = source.getStringArrayExtra(IDS) ?: return
        val titles = source.getStringArrayExtra(TITLES) ?: return
        list.removeAllViews()
        ids.forEachIndexed { index, id ->
            list.addView(TextView(this).apply {
                text = "▶  ${titles[index]}"
                textSize = 14f
                setTextColor(Color.rgb(220, 235, 248))
                setPadding(dp(8), dp(14), dp(8), dp(14))
                setOnClickListener { load(id) }
            })
        }
        ids.firstOrNull()?.let { load(it) }
    }

    private fun load(id: String) {
        // YouTube requires the app to identify itself through the page origin
        val origin = "https://$packageName"
        val page = "<html><body style='margin:0;background:#000'><div id='p'></div>" +
            "<script src='https://www.youtube.com/iframe_api'></script><script>" +
            "var player;function onYouTubeIframeAPIReady(){player=new YT.Player('p'," +
            "{width:'100%',height:'100%',videoId:'$id'," +
            "playerVars:{autoplay:1,playsinline:1,origin:'$origin'}," +
            "events:{onReady:function(e){e.target.playVideo()}}})}</script></body></html>"
        web.loadDataWithBaseURL(origin, page, "text/html", "utf-8", null)
    }

    private fun command(name: String) = runOnUiThread {
        web.evaluateJavascript("if(window.player&&player.$name)player.$name()", null)
    }

    fun pause() = command("pauseVideo")

    fun play() = command("playVideo")

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onPause() {
        // No background playback: the video stops when the player is hidden
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (current === this) current = null
        web.destroy()
        super.onDestroy()
    }
}
