package com.heartrobot

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager

class ScreenCaptureService(private val context: Context) {

    private val projectionManager =
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

    fun createScreenCaptureIntent(): Intent {
        return projectionManager.createScreenCaptureIntent()
    }

    fun getMediaProjection(resultCode: Int, data: Intent): MediaProjection {
        return projectionManager.getMediaProjection(resultCode, data)
    }
}
