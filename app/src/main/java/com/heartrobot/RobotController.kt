package com.heartrobot

class RobotController {

    @Volatile
    var isRunning: Boolean = false
        private set

    private var worker: Thread? = null

    fun start(action: () -> Unit) {
        if (isRunning) return

        isRunning = true

        worker = Thread {
            while (isRunning) {
                action()
                Thread.sleep(1200)
            }
        }.also { it.start() }
    }

    fun stop() {
        isRunning = false
        worker?.interrupt()
        worker = null
    }
}
