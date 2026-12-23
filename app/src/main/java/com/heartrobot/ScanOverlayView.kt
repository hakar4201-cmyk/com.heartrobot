package com.heartrobot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

class ScanOverlayView(
    context: Context,
    private val densityScale: Float,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val onStopClicked: () -> Unit,
    private val onBoundsChanged: () -> Unit
) : View(context) {

    var overlayParams: WindowManager.LayoutParams? = null
    var windowManagerRef: WindowManager? = null

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f * densityScale
    }

    private val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 18, 22, 28)
        style = Paint.Style.FILL
    }

    private val stopBtnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D32F2F")
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * densityScale
        typeface = Typeface.DEFAULT_BOLD
    }

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.FILL
    }

    private val detectedCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.STROKE
        strokeWidth = 3f * densityScale
    }
    private var detectedCount = 0
    private var detectedBoxes = emptyList<Rect>()

    private var initialX = 0
    private var initialY = 0
    private var initialW = 0
    private var initialH = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isResizing = false

    private val headerHeight = 42f * densityScale
    private val handleSize = 36f * densityScale
    private val stopButtonRect = Rect()

    fun updateOverlayState(detected: Int, localBoxes: List<Rect>) {
        detectedCount = detected
        detectedBoxes = localBoxes
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = borderPaint.strokeWidth / 2f

        canvas.drawRect(pad, pad, w - pad, h - pad, borderPaint)
        canvas.drawRect(0f, 0f, w, headerHeight, headerBgPaint)

        val modeTag = if (RobotController.isPreviewMode) "TEST" else "AUTO"
        val label = "$modeTag | D:$detectedCount L:${RobotController.likedTotal.value}"
        canvas.drawText(label, 8f * densityScale, headerHeight * 0.65f, textPaint)

        val stopW = 54f * densityScale
        val stopLeft = (w - stopW - 6f * densityScale).coerceAtLeast(w * 0.55f)
        val stopTop = 6f * densityScale
        val stopRight = w - 6f * densityScale
        val stopBottom = headerHeight - 6f * densityScale
        stopButtonRect.set(stopLeft.toInt(), stopTop.toInt(), stopRight.toInt(), stopBottom.toInt())

        canvas.drawRoundRect(stopLeft, stopTop, stopRight, stopBottom, 6f * densityScale, 6f * densityScale, stopBtnPaint)
        val stopTextW = textPaint.measureText("STOP")
        canvas.drawText("STOP", stopLeft + (stopRight - stopLeft - stopTextW) / 2f, headerHeight * 0.65f, textPaint)

        val topOffset = 44f * densityScale
        val inset = 6f * densityScale
        for (box in detectedBoxes) {
            val cx = box.exactCenterX() + inset
            val cy = box.exactCenterY() + topOffset
            val radius = (maxOf(box.width(), box.height()) * 0.75f).coerceAtLeast(16f * densityScale)
            canvas.drawCircle(cx, cy, radius, detectedCirclePaint)
        }

        canvas.drawRect(w - handleSize, h - handleSize, w, h, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val params = overlayParams ?: return false
        val wm = windowManagerRef ?: return false

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (stopButtonRect.contains(event.x.toInt(), event.y.toInt())) {
                    onStopClicked()
                    return true
                }
                initialX = params.x
                initialY = params.y
                initialW = params.width
                initialH = params.height
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                isResizing = (event.x >= width - handleSize * 1.5f && event.y >= height - handleSize * 1.5f)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - initialTouchX).toInt()
                val dy = (event.rawY - initialTouchY).toInt()
                if (isResizing) {
                    val minSize = (140f * densityScale).toInt()
                    params.width = (initialW + dx).coerceIn(minSize, screenWidth - params.x)
                    params.height = (initialH + dy).coerceIn(minSize, screenHeight - params.y)
                } else {
                    params.x = (initialX + dx).coerceIn(0, screenWidth - params.width)
                    params.y = (initialY + dy).coerceIn(0, screenHeight - params.height)
                }
                wm.updateViewLayout(this, params)
                onBoundsChanged()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isResizing = false
                onBoundsChanged()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
