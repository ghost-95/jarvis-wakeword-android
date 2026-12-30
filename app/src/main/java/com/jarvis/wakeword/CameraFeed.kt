package com.jarvis.wakeword

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView

/** The live camera picture on the Vision screen. It runs only while that screen is open. */
class CameraFeed(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    var front = false
        private set
    var running = false
        private set
    private var wanted = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private val main = Handler(Looper.getMainLooper())

    init { surfaceTextureListener = this }

    fun start() {
        wanted = true
        if (isAvailable) open()
    }

    fun stop() {
        wanted = false
        close()
    }

    /** Lets go of the camera. It opens again if the panel comes back while still wanted. */
    private fun close() {
        running = false
        runCatching { session?.close() }
        runCatching { device?.close() }
        session = null
        device = null
    }

    fun flip() {
        stop()
        front = !front
        start()
    }

    /** The caller has already asked for the camera permission. */
    @SuppressLint("MissingPermission")
    private fun open() {
        if (device != null) return
        runCatching {
            val manager = context.getSystemService(CameraManager::class.java)
            val side = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            val id = manager.cameraIdList.first {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == side
            }
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!wanted) return camera.close()
                    device = camera
                    preview(camera)
                }
                override fun onDisconnected(camera: CameraDevice) = stop()
                override fun onError(camera: CameraDevice, error: Int) = stop()
            }, main)
        }
    }

    private fun preview(camera: CameraDevice) {
        runCatching {
            val texture = surfaceTexture ?: return close()
            texture.setDefaultBufferSize(1280, 720)
            val surface = Surface(texture)
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
            @Suppress("DEPRECATION")
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(ready: CameraCaptureSession) {
                    if (!wanted) return
                    session = ready
                    runCatching { ready.setRepeatingRequest(request.build(), null, main) }
                    running = true
                    crop()
                }
                override fun onConfigureFailed(failed: CameraCaptureSession) = stop()
            }, main)
        }
    }

    /** Fills the panel without stretching the upright 9:16 picture. */
    private fun crop() {
        if (width == 0 || height == 0) return
        val tall = width * 16f / 9f
        setTransform(Matrix().apply { setScale(1f, tall / height, width / 2f, height / 2f) })
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) { if (wanted) open() }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = crop()
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
}
