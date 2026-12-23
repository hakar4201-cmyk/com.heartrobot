package com.heartrobot

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Intent

class MainActivity : Activity() {

    private val robot = RobotController()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
                startActivity(
                    Intent("android.settings.ACCESSIBILITY_SETTINGS")
                )
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                robot.stop()
            }
        }

        layout.addView(title)
        layout.addView(startButton)
        layout.addView(stopButton)

        setContentView(layout)
    }
}
