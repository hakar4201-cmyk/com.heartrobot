package com.heartrobot

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

data class HeartPoint(
    val x: Float,
    val y: Float
)

class HeartDetector {

    fun detect(bitmap: Bitmap): List<HeartPoint> {
        val results = mutableListOf<HeartPoint>()
        val width = bitmap.width
        val height = bitmap.height

        val scales = listOf(7, 9, 11, 13, 15, 17)

        for (scale in scales) {
            val points = (0 until 48).map { i ->
                val t = 2.0 * PI * i / 48
                val x = 16 * sin(t) * sin(t) * sin(t)
                val y = 13 * cos(t) - 5 * cos(2 * t) -
                    2 * cos(3 * t) - cos(4 * t)

                Pair(
                    (x / 16.0 * scale).roundToInt(),
                    ((-y - 2.5) / 14.5 * scale * 0.9).roundToInt()
                )
            }

            for (cy in scale + 2 until height - scale - 2 step 3) {
                for (cx in scale + 2 until width - scale - 2 step 3) {

                    if (results.any {
                        kotlin.math.abs(it.x - cx) < scale &&
                        kotlin.math.abs(it.y - cy) < scale
                    }) continue

                    var white = 0

                    for ((dx, dy) in points) {
                        val color = bitmap.getPixel(cx + dx, cy + dy)
                        val r = Color.red(color)
                        val g = Color.green(color)
                        val b = Color.blue(color)

                        if (r > 205 && g > 205 && b > 205) {
                            white++
                        }
                    }

                    if (white < 34) continue

                    val center = bitmap.getPixel(cx, cy)
                    val brightness = (
                        Color.red(center) +
                        Color.green(center) +
                        Color.blue(center)
                    ) / 3

                    if (brightness < 180) {
                        results.add(
                            HeartPoint(cx.toFloat(), cy.toFloat())
                        )
                    }
                }
            }
        }

        return results
    }
}
