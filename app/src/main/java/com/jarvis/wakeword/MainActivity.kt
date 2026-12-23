package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var status: TextView

    companion object {
        private const val PERMISSION_REQUEST = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 80, 40, 40)
        }

        val heading = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 32f
        }

        status = TextView(this).apply {
            text = "Wake-word system is stopped."
            textSize = 18f
            setPadding(0, 40, 0, 40)
        }

        val startButton = Button(this).apply {
            text = "START LISTENING"
            setOnClickListener {
                requestPermissionsForWakeWord()
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP LISTENING"
            setOnClickListener {
                stopService(Intent(this@MainActivity, WakeWordService::class.java))
                status.text = "Wake-word system is stopped."
            }
        }

        layout.addView(heading)
        layout.addView(status)
        layout.addView(startButton)
        layout.addView(stopButton)

        setContentView(layout)
        requestPermissionsForWakeWord()
    }

    private fun requestPermissionsForWakeWord() {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO
        )

        if (Build.VERSION.SDK_INT >= 33) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        permissions.add("com.termux.permission.RUN_COMMAND")

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) !=
                PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            startWakeWordService()
        } else {
            ActivityCompat.requestPermissions(
                this,
                missing.toTypedArray(),
                PERMISSION_REQUEST
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == PERMISSION_REQUEST) {
            val microphoneGranted =
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

            if (microphoneGranted) {
                startWakeWordService()
            } else {
                status.text = "Microphone permission is required."
                Toast.makeText(
                    this,
                    "Please allow microphone access.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun startTermuxListener() {
        val home = "/data/data/com.termux/files/home"
        val command = "termux-wake-lock; exec .venv/bin/python -u wake_listener.py >> $home/jarvis_listener.log 2>&1"
        try {
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", command))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "$home/jarvis_7_0")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            }
            startService(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start Termux: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun startWakeWordService() {
        try {
            val intent = Intent(this, WakeWordService::class.java)
            ContextCompat.startForegroundService(this, intent)
            startTermuxListener()
            status.text = "Starting Hey JARVIS detection..."
        } catch (e: Exception) {
            status.text = "Could not start: ${e.message}"
        }
    }
}
