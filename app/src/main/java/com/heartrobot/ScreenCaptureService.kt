package com.heartrobot

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.heartrobot.ACTION_START"
        const val ACTION_STOP = "com.heartrobot.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_PREVIEW_MODE = "preview_mode"

        private const val CHANNEL_ID = "heart_robot_capture_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private var windowManager: WindowManager? = null
    private var overlayView: ScanOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var automationJob: Job? = null

    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensityDpi = 420
    private var densityScale = 2.625f

    private lateinit var heartDetector: HeartDetector

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager?.defaultDisplay?.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensityDpi = metrics.densityDpi
        densityScale = metrics.density

        heartDetector = HeartDetector(densityScale)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverythingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val previewMode = intent.getBooleanExtra(EXTRA_PREVIEW_MODE, false)

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopEverythingAndSelf()
                    return START_NOT_STICKY
                }

                startAsForeground()
                cleanupCaptureResources()
                removeOverlay()

                RobotController.setRunning(previewMode)
                setupOverlay()
                setupMediaProjection(resultCode, resultData)
                startAutomationLoop()
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Heart Robot Active")
            .setContentText("Scanning inside selected rectangle")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "STOP", stopPending)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Heart Robot Screen Capture",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        imageThread = HandlerThread("HeartRobotCaptureThread").apply { start() }
        imageHandler = Handler(imageThread!!.looper)

        mediaProjection = projectionManager.getMediaProjection(resultCode, data).apply {
            registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopEverythingAndSelf()
                }
            }, imageHandler)
        }

        imageReader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            2
        )

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "HeartRobotDisplay",
            screenWidth,
            screenHeight,
            screenDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            imageHandler
        )
    }

    private fun setupOverlay() {
        val defaultW = (screenWidth * 0.45f).toInt().coerceAtLeast(240)
        val defaultH = (screenHeight * 0.50f).toInt().coerceAtLeast(300)
        val defaultX = (screenWidth - defaultW - 16)
        val defaultY = (screenHeight - defaultH) / 2

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            defaultW,
            defaultH,
            defaultX,
            defaultY,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val view = ScanOverlayView(this)
        overlayParams = params
        overlayView = view

        windowManager?.addView(view, params)
        updateScanBounds()
    }

    private fun setOverlayPassThrough(passThrough: Boolean) {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        val wm = windowManager ?: return

        if (passThrough) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun updateScanBounds() {
        val view = overlayView ?: return
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val locX = location.getOrElse(0) { 0 }
        val locY = location.getOrElse(1) { 0 }
        val topHeaderH = (44f * densityScale).toInt()
        val inset = (6f * densityScale).toInt()
        val rect = Rect(
            (locX + inset).coerceIn(0, screenWidth),
            (locY + topHeaderH).coerceIn(0, screenHeight),
            (locX + view.width - inset).coerceIn(0, screenWidth),
            (locY + view.height - inset).coerceIn(0, screenHeight)
        )
        RobotController.scanRectScreen = rect
    }

    private fun startAutomationLoop() {
        automationJob?.cancel()
