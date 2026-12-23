package com.heartrobot

import android.graphics.Bitmap
import android.graphics.Color

data class HeartPoint(
    val x: Float,
    val y: Float
)

class HeartDetector {

    fun detect(bitmap: Bitmap): List<HeartPoint> {
        val points = mutableListOf<HeartPoint>()

        val width = bitmap.width
        val height = bitmap.height

        for (y in 0 until height step 4) {
            for (x in 0 until width step 4) {
                val pixel = bitmap.getPixel(x, y)

                val red = Color.red(pixel)
                val green = Color.green(pixel)
                val blue = Color.blue(pixel)

                if (red > 220 && green > 220 && blue > 220) {
                    points.add(
                        HeartPoint(x.toFloat(), y.toFloat())
                    )
                }
            }
        }

        return points
    }
}
