package com.heartrobot

class RobotController {

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start() {
        isRunning = true
    }

    fun stop() {
        isRunning = false
    }
}
