package com.heartrobot

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var manager: MediaProjectionManager
    private val overlayCode = 100
    private val captureCode = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        manager = getSystemService(MEDIA_PROJECTION_SERVICE)
            as MediaProjectionManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
        }

        layout.addView(TextView(this).apply {
            text = "Heart Robot"
            textSize = 28f
        })

        layout.addView(Button(this).apply {
            text = "START"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val i = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivityForResult(i, overlayCode)
                } else {
                    requestCapture()
                }
            }
        })

        layout.addView(Button(this).apply {
            text = "STOP"
            setOnClickListener {
                stopService(
                    Intent(this@MainActivity, ScreenCaptureService::class.java)
                )
            }
        })

        setContentView(layout)
    }

    private fun requestCapture() {
        startActivityForResult(
            manager.createScreenCaptureIntent(),
            captureCode
        )
    }

    @Deprecated("Deprecated")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == overlayCode && Settings.canDrawOverlays(this)) {
            requestCapture()
        }

        if (requestCode == captureCode &&
            resultCode == RESULT_OK &&
            data != null
        ) {
            val i = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            }
            startForegroundService(i)
        }
    }
}
