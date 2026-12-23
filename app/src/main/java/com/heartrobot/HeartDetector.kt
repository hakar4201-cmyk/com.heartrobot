package com.heartrobot

import android.graphics.Bitmap

data class HeartPoint(
    val x: Float,
    val y: Float
)

class HeartDetector {

    fun detect(bitmap: Bitmap): List<HeartPoint> {
        return emptyList()
    }
}
