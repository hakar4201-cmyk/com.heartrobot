package com.heartrobot

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var captureManager: MediaProjectionManager

    private val captureRequest = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        captureManager = getSystemService(
            MEDIA_PROJECTION_SERVICE
        ) as MediaProjectionManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
        }

        val title = TextView(this).apply {
            text = "Heart Robot"
            textSize = 28f
        }

        val startButton = Button(this).apply {
            text = "START"
            setOnClickListener {
                startActivityForResult(
                    captureManager.createScreenCaptureIntent(),
                    captureRequest
                )
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                stopService(
                    Intent(this@MainActivity, ScreenCaptureService::class.java)
                )
            }
        }

        layout.addView(title)
        layout.addView(startButton)
        layout.addView(stopButton)

        setContentView(layout)
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == captureRequest &&
            resultCode == RESULT_OK &&
            data != null
        ) {
            val serviceIntent = Intent(
                this,
                ScreenCaptureService::class.java
            ).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            }

            startForegroundService(serviceIntent)
        }
    }
}
