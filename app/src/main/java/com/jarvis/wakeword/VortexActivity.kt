package com.jarvis.wakeword

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class VortexActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, JarvisHudRedesignActivity::class.java))
        finish()
    }
}
