package com.heartrobot

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.roundToInt

data class HeartPoint(val x: Float, val y: Float)

class HeartDetector {

    private data class Point(val x: Int, val y: Int)

    fun detect(bitmap: Bitmap): List<HeartPoint> {
        val found = mutableListOf<HeartPoint>()
        val w = bitmap.width
        val h = bitmap.height

        fun isGray(c: Int): Boolean {
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)

            val brightness = (r + g + b) / 3

            return brightness in 85..235 &&
                max(r, max(g, b)) - min(r, min(g, b)) < 55 &&
                !(r > g * 1.3 && r > b * 1.2)
        }

        fun isRed(c: Int): Boolean {
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)

            return r > 150 && r > g * 1.3 && r > b * 1.2
        }

        for (size in 14..30 step 2) {
            val outline = (0 until 64).map { i ->
                val t = 2.0 * PI * i / 64
                val x = 16 * sin(t) * sin(t) * sin(t)
                val y = 13 * cos(t) - 5 * cos(2 * t) -
                    2 * cos(3 * t) - cos(4 * t)

                Point(
                    (x / 32.0 * size).roundToInt(),
                    ((-y + 2.5) / 29.0 * size).roundToInt()
                )
            }

            for (cy in size until h - size step 2) {
                for (cx in size until w - size step 2) {

                    if (found.any {
                        abs(it.x - cx) < size &&
                            abs(it.y - cy) < size
                    }) continue

                    var gray = 0
                    var red = 0

                    for (p in outline) {
                        var grayFound = false

                        for (oy in -1..1) {
                            for (ox in -1..1) {
                                val c = bitmap.getPixel(
                                    cx + p.x + ox,
                                    cy + p.y + oy
                                )

                                if (isGray(c)) grayFound = true
                                if (isRed(c)) red++
                            }
                        }

                        if (grayFound) gray++
                    }

                    if (gray >= 46 && red <= 2) {
                        found.add(
                            HeartPoint(cx.toFloat(), cy.toFloat())
                        )
                    }
                }
            }
        }

        return found
    }
}
