package com.heartrobot

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Heart Robot",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverythingAndSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START) {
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
            val stopPending = PendingIntent.getService(
                this, 1, Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Heart Robot Active")
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .addAction(android.R.drawable.ic_media_pause, "STOP", stopPending)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            cleanupCaptureResources()
            removeOverlay()
            RobotController.setRunning(previewMode)
            setupOverlay()
            setupMediaProjection(resultCode, resultData)
            startAutomationLoop()
        }
        return START_NOT_STICKY
    }
    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val pm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        imageThread = HandlerThread("CaptureThread").apply { start() }
        imageHandler = Handler(imageThread!!.looper)
        mediaProjection = pm.getMediaProjection(resultCode, data).apply {
            registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopEverythingAndSelf() }
            }, imageHandler)
        }
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "HeartRobotDisplay", screenWidth, screenHeight, screenDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader?.surface, null, imageHandler
        )
    }

    private fun setupOverlay() {
        val defaultW = (screenWidth * 0.45f).toInt().coerceAtLeast(240)
        val defaultH = (screenHeight * 0.50f).toInt().coerceAtLeast(300)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            defaultW, defaultH, screenWidth - defaultW - 16, (screenHeight - defaultH) / 2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val view = ScanOverlayView(
            context = this,
            densityScale = densityScale,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            onStopClicked = { stopEverythingAndSelf() },
            onBoundsChanged = { updateScanBounds() }
        )
        view.overlayParams = params
        view.windowManagerRef = windowManager
        overlayParams = params
        overlayView = view
        windowManager?.addView(view, params)
        updateScanBounds()
    }

    private fun setOverlayPassThrough(passThrough: Boolean) {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        if (passThrough) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    private fun updateScanBounds() {
        val view = overlayView ?: return
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val topH = (44f * densityScale).toInt()
        val inset = (6f * densityScale).toInt()
        RobotController.scanRectScreen = Rect(
            (loc[0] + inset).coerceIn(0, screenWidth),
            (loc[1] + topH).coerceIn(0, screenHeight),
            (loc[0] + view.width - inset).coerceIn(0, screenWidth),
            (loc[1] + view.height - inset).coerceIn(0, screenHeight)
        )
    }
        private fun startAutomationLoop() {
        automationJob?.cancel()
        automationJob = serviceScope.launch {
            delay(500L)
            val tappedY = ArrayList<Float>()
            var emptyScrolls = 0
            while (isActive && RobotController.isActive()) {
                updateScanBounds()
                val rect = Rect(RobotController.scanRectScreen)
                val bmp = captureLatestBitmap()
                if (bmp == null) { delay(250L); continue }
                val res = heartDetector.detectUnlikedHearts(bmp, rect)
                bmp.recycle()
                RobotController.updateDetectedCount(res.screenCenters.size)
                overlayView?.updateOverlayState(res.screenCenters.size, res.localBoxes)
                if (RobotController.isPreviewMode) {
                    RobotController.updateStatus("Preview: ${res.screenCenters.size} hearts")
                    delay(400L)
                    continue
                }
                val acc = HeartAccessibilityService.instance
                if (acc == null) {
                    RobotController.updateStatus("Accessibility disconnected!")
                    delay(800L)
                    continue
                }
                val fresh = res.screenCenters.filter { c -> tappedY.none { abs(it - c.y) < (22f * densityScale) } }
                if (fresh.isNotEmpty()) {
                    emptyScrolls = 0
                    val target = fresh.first()
                    if (rect.contains(target.x.toInt(), target.y.toInt())) {
                        RobotController.updateStatus("Tapping heart...")
                        setOverlayPassThrough(true)
                        delay(40L)
                        val ok = acc.tapAt(target.x, target.y, rect)
                        delay(40L)
                        setOverlayPassThrough(false)
                        if (ok) { tappedY.add(target.y); RobotController.incrementLiked(1) }
                    }
                    delay(450L)
                } else {
                    tappedY.clear()
                    emptyScrolls++
                    if (emptyScrolls > 15) {
                        RobotController.updateStatus("No more unliked hearts")
                        delay(1000L)
                        continue
                    }
                    RobotController.updateStatus("Scrolling...")
                    setOverlayPassThrough(true)
                    delay(40L)
                    acc.scrollDownInside(rect)
                    delay(40L)
                    setOverlayPassThrough(false)
                    delay(1200L)
                }
            }
        }
    }

    private fun captureLatestBitmap(): Bitmap? {
        val image = imageReader?.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes.first()
            val rowPadding = plane.rowStride - plane.pixelStride * screenWidth
            val padded = Bitmap.createBitmap(screenWidth + rowPadding / plane.pixelStride, screenHeight, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            val cropped = Bitmap.createBitmap(padded, 0, 0, screenWidth, screenHeight)
            if (padded !== cropped) padded.recycle()
            cropped
        } catch (_: Exception) { null } finally { image.close() }
    }

    private fun cleanupCaptureResources() {
                automationJob?.cancel(null)
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        try { imageThread?.quitSafely() } catch (_: Exception) {}
        virtualDisplay = null; imageReader = null; mediaProjection = null; imageThread = null
    }

        private fun removeOverlay() {
        val view = overlayView
        if (view != null) {
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        overlayParams = null
    }


    private fun stopEverythingAndSelf() {
        cleanupCaptureResources()
        removeOverlay()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        cleanupCaptureResources(); removeOverlay(); serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
