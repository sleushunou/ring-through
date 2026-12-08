package com.sl.ringthrough

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Logcat on a busy phone keeps only an hour or two, which is not enough to see what happened overnight.
 * Read it with `adb shell run-as com.sl.ringthrough cat files/events.log`. A pid change between lines
 * means the process was killed and started again.
 */
object EventLog {
    private const val FILE_NAME = "events.log"
    private const val MAX_BYTES = 256 * 1024
    private val timeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    @Synchronized
    fun add(context: Context, event: String) {
        Log.i(CallNotificationListener.TAG, event)
        val file = File(context.filesDir, FILE_NAME)
        if (file.length() > MAX_BYTES) file.renameTo(File(context.filesDir, "$FILE_NAME.old"))
        runCatching { file.appendText("${LocalDateTime.now().format(timeFormat)} pid=${Process.myPid()} $event\n") }
            .onFailure { Log.e(CallNotificationListener.TAG, "cannot write event log", it) }
    }
}
