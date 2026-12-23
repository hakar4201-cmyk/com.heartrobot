package com.heartrobot

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

data class HeartPoint(val x: Float, val y: Float)

class HeartDetector {

    private data class Sample(val x: Int, val y: Int)

    fun detect(bitmap: Bitmap): List<HeartPoint> {
        val found = mutableListOf<HeartPoint>()
        val w = bitmap.width
        val h = bitmap.height

        for (size in 9..17 step 2) {
            val outline = (0 until 64).map { i ->
                val t = 2.0 * PI * i / 64
                val hx = 16 * sin(t) * sin(t) * sin(t)
                val hy = 13 * cos(t) - 5 * cos(2 * t) -
                    2 * cos(3 * t) - cos(4 * t)

                Sample(
                    (hx / 16.0 * size).roundToInt(),
                    ((-hy - 2.5) / 14.5 * size * 0.9).roundToInt()
                )
            }

            for (cy in size + 2 until h - size - 2 step 3) {
                for (cx in size + 2 until w - size - 2 step 3) {

                    if (found.any {
                        abs(it.x - cx) < size &&
                        abs(it.y - cy) < size
                    }) continue

                    var white = 0
                    var red = 0

                    for (p in outline) {
                        var sampleWhite = false
                        var sampleRed = false

                        for (oy in -1..1) {
                            for (ox in -1..1) {
                                val c = bitmap.getPixel(
                                    cx + p.x + ox,
                                    cy + p.y + oy
                                )
                                val r = Color.red(c)
                                val g = Color.green(c)
                                val b = Color.blue(c)

                                if (r > 190 && g > 190 && b > 190 &&
                                    abs(r - g) < 40 &&
                                    abs(g - b) < 40
                                ) sampleWhite = true

                                if (r > 150 && r > g * 1.35 &&
                                    r > b * 1.25
                                ) sampleRed = true
                            }
                        }

                        if (sampleWhite) white++
                        if (sampleRed) red++
                    }

                    val center = bitmap.getPixel(cx, cy)
                    val centerRed = Color.red(center)
                    val centerGreen = Color.green(center)
                    val centerBlue = Color.blue(center)

                    val centerIsRed =
                        centerRed > 150 &&
                        centerRed > centerGreen * 1.35 &&
                        centerRed > centerBlue * 1.25

                    if (white >= 48 && red < 8 && !centerIsRed) {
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
