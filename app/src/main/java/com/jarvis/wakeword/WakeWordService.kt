package com.jarvis.wakeword

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.openwakeword.OpenWakeWord

class WakeWordService : Service() {

    private val TAG = "JARVIS_WAKE"
    private var detector: OpenWakeWord? = null

    companion object {
        private const val CHANNEL_ID = "jarvis_wakeword_channel"
        private const val ALERT_CHANNEL_ID = "jarvis_detection_channel"
        private const val NOTIFICATION_ID = 7001
        private const val ALERT_ID = 7002
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        try {
            android.util.Log.i(TAG, "Wake-word service started")

            val notification = buildNotification(
                "Listening for Hey JARVIS"
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            if (detector == null) {
                detector = OpenWakeWord.Builder(this)
                    .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                    .setThreshold(0.5f)
                    .setDebounceMs(2000L)
                    .build()

                android.util.Log.i(TAG, "HEY_JARVIS model initialized successfully")

                startListening()

android.util.Log.i(TAG, "Wake-word detection engine started")
                }
        } catch (e: Exception) {
            android.util.Log.e(
                "JARVIS",
                "Wake-word service failed",
                e
            )
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private var busy = false

    private fun startListening() {
        detector?.start { score ->
            if (!busy) {
                busy = true
                showDetectedNotification(score)
                detector?.stop()
                talkToJarvis()
            }
        }
    }

    private fun talkToJarvis() {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            try {
                java.net.Socket("127.0.0.1", 8765).use { socket ->
                    socket.getOutputStream().write("WAKE".toByteArray())
                    socket.getInputStream().bufferedReader().readLine()
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Could not reach Termux", e)
            }
            main.post {
                busy = false
                startListening()
            }
        }.start()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "JARVIS Listening",
                    NotificationManager.IMPORTANCE_LOW
                )
            )

            manager.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "JARVIS Detection Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("J.A.R.V.I.S")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun showDetectedNotification(score: Float) {
        val manager =
            getSystemService(NotificationManager::class.java)

        val alert = Notification.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle("Hey JARVIS detected!")
            .setContentText(
                "Wake-word confidence: ${"%.2f".format(score)}"
            )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setAutoCancel(true)
            .build()

        manager.notify(ALERT_ID, alert)
    }

    override fun onDestroy() {
        detector?.stop()
        detector?.release()
        detector = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
