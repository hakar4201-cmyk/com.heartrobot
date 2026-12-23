package com.heartrobot

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import kotlin.math.max
import kotlin.math.min

class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private lateinit var wm: WindowManager
    private var frame: ScanFrame? = null
    private lateinit var params: WindowManager.LayoutParams

    private val detector = HeartDetector()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var busy = false
    @Volatile private var scanX = 0
    @Volatile private var scanY = 0
    @Volatile private var scanW = 0
    @Volatile private var scanH = 0

    private var lastScan = 0L
    private var lastTapX = -1000f
    private var lastTapY = -1000f
    private var lastTapTime = 0L

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        createChannel()

        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "heart_robot")
        } else {
            Notification.Builder(this)
        }.setContentTitle("Heart Robot")
            .setContentText("Scanning selected area")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        startForeground(1, notification)

        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0

        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra("data", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<Intent>("data")
        } ?: run {
            stopSelf()
            return START_NOT_STICKY
        }

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showFrame()

        val manager =
            getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        projection = manager.getMediaProjection(resultCode, data)

        projection?.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    stopSelf()
                }
            },
            main
        )

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels

        thread = HandlerThread("HeartScanner").apply { start() }
        handler = Handler(thread!!.looper)

        reader = ImageReader.newInstance(
            width,
            height,
            PixelFormat.RGBA_8888,
            2
        )

        reader?.setOnImageAvailableListener({ source ->

            val image = source.acquireLatestImage()
                ?: return@setOnImageAvailableListener

            val now = SystemClock.elapsedRealtime()

            if (busy || now - lastScan < 1200) {
                image.close()
                return@setOnImageAvailableListener
            }

            busy = true
            lastScan = now

            try {
                val plane = image.planes[0]
                val paddedWidth = plane.rowStride / plane.pixelStride

                val padded = Bitmap.createBitmap(
                    paddedWidth,
                    image.height,
                    Bitmap.Config.ARGB_8888
                )

                padded.copyPixelsFromBuffer(plane.buffer)

                val full = Bitmap.createBitmap(
                    padded,
                    0,
                    0,
                    image.width,
                    image.height
                )

                padded.recycle()

                val x = scanX.coerceIn(0, full.width - 1)
                val y = scanY.coerceIn(0, full.height - 1)
                val right = min(full.width, x + scanW)
                val bottom = min(full.height, y + scanH)

                if (right > x && bottom > y) {
                    val crop = Bitmap.createBitmap(
                        full,
                        x,
                        y,
                        right - x,
                        bottom - y
                    )

                    val hearts = detector.detect(crop)
                    crop.recycle()

                    main.post {
                        frame?.count = hearts.size
                        frame?.invalidate()
                    }

                    val point = hearts.firstOrNull()

                    if (point != null) {
                        val tapX = x + point.x
                        val tapY = y + point.y
                        val tapTime = SystemClock.elapsedRealtime()

                        val samePlace =
                            kotlin.math.abs(tapX - lastTapX) < 12 &&
                            kotlin.math.abs(tapY - lastTapY) < 12

                        if (!samePlace || tapTime - lastTapTime > 5000) {
                            lastTapX = tapX
                            lastTapY = tapY
                            lastTapTime = tapTime

                            main.post {
                                HeartAccessibilityService.instance
                                    ?.tapAt(tapX, tapY)
                            }
                        }
                    }
                }

                full.recycle()

            } catch (_: Exception) {
            } finally {
                image.close()
                busy = false
            }

        }, handler)

        display = projection?.createVirtualDisplay(
            "HeartRobot",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface,
            null,
            handler
        )

        return START_NOT_STICKY
    }

    private fun showFrame() {
        val metrics = resources.displayMetrics

        val width = (metrics.widthPixels * 0.55f).toInt()
        val height = (150 * metrics.density).toInt()

        params = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = metrics.widthPixels / 4
            y = metrics.heightPixels / 3
        }

        scanX = params.x
        scanY = params.y
        scanW = params.width
        scanH = params.height

        frame = ScanFrame(this)
        wm.addView(frame, params)
    }

    inner class ScanFrame(context: Context) : View(context) {

        var count = 0

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var startX = 0f
        private var startY = 0f
        private var oldX = 0
        private var oldY = 0
        private var oldW = 0
        private var oldH = 0
        private var resizing = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = Color.CYAN

            canvas.drawRect(
                2f,
                2f,
                width - 2f,
                height - 2f,
                paint
            )

            paint.style = Paint.Style.FILL
            canvas.drawCircle(
                width - 18f,
                height - 18f,
                12f,
                paint
            )

            paint.color = Color.WHITE
            paint.textSize = 18f

            canvas.drawText(
                "Hearts: $count",
                12f,
                25f,
                paint
            )
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {

                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY

                    oldX = params.x
                    oldY = params.y
                    oldW = params.width
                    oldH = params.height

                    resizing =
                        event.x > width - 45 &&
                        event.y > height - 45

                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startX).toInt()
                    val dy = (event.rawY - startY).toInt()

                    if (resizing) {
                        params.width = max(100, oldW + dx)
                        params.height = max(80, oldH + dy)
                    } else {
                        params.x = oldX + dx
                        params.y = oldY + dy
                    }

                    scanX = params.x
                    scanY = params.y
                    scanW = params.width
                    scanH = params.height

                    wm.updateViewLayout(this, params)
                    return true
                }

                MotionEvent.ACTION_UP -> return true
            }

            return true
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                "heart_robot",
                "Heart Robot",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        try {
            frame?.let { wm.removeView(it) }
        } catch (_: Exception) {
        }

        display?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
