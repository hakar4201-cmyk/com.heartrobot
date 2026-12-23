package com.heartrobot

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class HeartDetector(private val density: Float) {

    data class DetectionResult(
        val screenCenters: List<PointF>,
        val localBoxes: List<Rect>
    )

    // Wide enough to cover all Android screen densities & TikTok UI scales
    private val minHeartPx = (12f * density).toInt().coerceAtLeast(10)
    private val maxHeartPx = (32f * density).toInt().coerceAtLeast(28)

    fun detectUnlikedHearts(fullScreenBitmap: Bitmap, scanRect: Rect): DetectionResult {
        val safeLeft = scanRect.left.coerceIn(0, fullScreenBitmap.width - 1)
        val safeTop = scanRect.top.coerceIn(0, fullScreenBitmap.height - 1)
        val safeRight = scanRect.right.coerceIn(safeLeft + 1, fullScreenBitmap.width)
        val safeBottom = scanRect.bottom.coerceIn(safeTop + 1, fullScreenBitmap.height)

        val cropW = safeRight - safeLeft
        val cropH = safeBottom - safeTop

        if (cropW < minHeartPx || cropH < minHeartPx) {
            return DetectionResult(emptyList(), emptyList())
        }

        val pixels = IntArray(cropW * cropH)
        fullScreenBitmap.getPixels(pixels, 0, cropW, safeLeft, safeTop, cropW, cropH)

        val bgLuma = estimateBackgroundLuminance(pixels, cropW, cropH)
        val isDarkBg = bgLuma < 128

        val borderMask = BooleanArray(cropW * cropH)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)

            // Reject red/pink liked hearts (#FE2C55)
            if (isRedLikeColor(r, g, b)) continue

            // Must be neutral gray/white (low color saturation)
            val maxCh = max(r, max(g, b))
            val minCh = min(r, min(g, b))
            if (maxCh - minCh > 35) continue

            val luma = (r * 299 + g * 587 + b * 114) / 1000
            val diffFromBg = abs(luma - bgLuma)

            // Unliked heart outline contrast against background
            if (diffFromBg in 30..195) {
                borderMask[i] = true
            }
        }

        val visited = BooleanArray(cropW * cropH)
        val queue = IntArray(cropW * cropH)
        val validCenters = mutableListOf<PointF>()
        val validBoxes = mutableListOf<Rect>()

        for (y in 1 until cropH - 1) {
            for (x in 1 until cropW - 1) {
                val startIdx = y * cropW + x
                if (!borderMask[startIdx] || visited[startIdx]) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var pixelCount = 0

                while (head < tail) {
                    val curr = queue[head++]
                    val cx = curr % cropW
                    val cy = curr / cropW
                    pixelCount++

                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny < 0 || ny >= cropH) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            if (nx < 0 || nx >= cropW) continue
                            val nIdx = ny * cropW + nx
                            if (borderMask[nIdx] && !visited[nIdx]) {
                                visited[nIdx] = true
                                queue[tail++] = nIdx
                            }
                        }
                    }
                }

                val boxW = maxX - minX + 1
                val boxH = maxY - minY + 1

                if (isHeartGeometryValid(
                        pixels = pixels,
                        borderMask = borderMask,
                        cropW = cropW,
                        minX = minX,
                        minY = minY,
                        maxX = maxX,
                        maxY = maxY,
                        boxW = boxW,
                        boxH = boxH,
                        borderPixels = pixelCount,
                        bgLuma = bgLuma
                    )
                ) {
                    validBoxes.add(Rect(minX, minY, maxX, maxY))
                    val screenX = safeLeft + (minX + maxX) / 2f
                    val screenY = safeTop + (minY + maxY) / 2f
                    validCenters.add(PointF(screenX, screenY))
                }
            }
        }

        val paired = validCenters.zip(validBoxes).sortedBy { it.first.y }
        return DetectionResult(
            screenCenters = paired.map { it.first },
            localBoxes = paired.map { it.second }
        )
    }

    private fun isHeartGeometryValid(
        pixels: IntArray,
        borderMask: BooleanArray,
        cropW: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
        boxW: Int,
        boxH: Int,
        borderPixels: Int,
        bgLuma: Int
    ): Boolean {
        // 1. Size check
        if (boxW !in minHeartPx..maxHeartPx || boxH !in minHeartPx..maxHeartPx) {
            return false
        }

        // 2. Aspect ratio check (TikTok heart is slightly wider than tall: ~1.05 to 1.25)
        val ratio = boxW.toFloat() / boxH.toFloat()
        if (ratio < 0.85f || ratio > 1.32f) {
            return false
        }

        // 3. Outline density check (hollow outline is 18% to 58% of box area)
        val area = boxW * boxH
        val fillRatio = borderPixels.toFloat() / area.toFloat()
        if (fillRatio < 0.18f || fillRatio > 0.58f) {
            return false
        }

        // 4. Reject if ANY red pixel is inside the box (already liked heart)
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val c = pixels[y * cropW + x]
                if (isRedLikeColor(Color.red(c), Color.green(c), Color.blue(c))) {
                    return false
                }
            }
        }

        // 5. Center must be hollow (matches background brightness)
        val centerX = (minX + maxX) / 2
        val centerY = (minY + maxY) / 2
        val centerColor = pixels[centerY * cropW + centerX]
        val centerLuma = (Color.red(centerColor) * 299 +
                Color.green(centerColor) * 587 +
                Color.blue(centerColor) * 114) / 1000
        if (abs(centerLuma - bgLuma) > 35) {
            return false
        }

        // 6. Heart taper signature:
        //    Upper half has wider horizontal span than lower quarter (V-shape bottom)
        val upperY = minY + (boxH * 0.28f).toInt()
        val lowerY = maxY - (boxH * 0.18f).toInt()

        var upperWidth = 0
        var lowerWidth = 0
        for (x in minX..maxX) {
            if (borderMask[upperY * cropW + x]) upperWidth++
            if (borderMask[lowerY * cropW + x]) lowerWidth++
        }
        // Reject squares/rectangles where bottom is as wide as top
        var upperSpan = 0
        var lowerSpan = 0
        var uFirst = -1
        var uLast = -1
        var lFirst = -1
        var lLast = -1
        for (x in minX..maxX) {
            if (borderMask[upperY * cropW + x]) {
                if (uFirst == -1) uFirst = x
                uLast = x
            }
            if (borderMask[lowerY * cropW + x]) {
                if (lFirst == -1) lFirst = x
                lLast = x
            }
        }
        if (uFirst != -1 && uLast != -1) upperSpan = uLast - uFirst
        if (lFirst != -1 && lLast != -1) lowerSpan = lLast - lFirst

        if (upperSpan <= lowerSpan + 2) {
            return false
        }

        // 7. Left-right symmetry check (distinguishes hearts from numbers/letters like '0', '6', '9', 'p')
        var leftCount = 0
        var rightCount = 0
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (borderMask[y * cropW + x]) {
                    if (x < centerX) leftCount++ else if (x > centerX) rightCount++
                }
            }
        }
        val maxSide = max(leftCount, rightCount).coerceAtLeast(1)
        val minSide = min(leftCount, rightCount)
        if (minSide.toFloat() / maxSide.toFloat() < 0.70f) {
            return false
        }

        return true
    }

    private fun isRedLikeColor(r: Int, g: Int, b: Int): Boolean {
        return (r > 140 && r - g > 50 && r - b > 35)
    }

    private fun estimateBackgroundLuminance(pixels: IntArray, w: Int, h: Int): Int {
        val histogram = IntArray(256)
        val stepX = (w / 40).coerceAtLeast(1)
        val stepY = (h / 40).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = pixels[y * w + x]
                val luma = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                histogram[luma]++
                x += stepX
            }
            y += stepY
        }
        var dominantLuma = 255
        var maxFreq = -1
        for (i in 0..255) {
            if (histogram[i] > maxFreq) {
                maxFreq = histogram[i]
                dominantLuma = i
            }
        }
        return dominantLuma
    }
}
