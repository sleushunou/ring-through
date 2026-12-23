package com.sl.ringthrough

import android.app.NotificationChannel
import androidx.annotation.StringRes

/** The pattern alternates pauses and pulses in milliseconds, starting with a pause. */
enum class VibrationStyle(@StringRes val title: Int, val pattern: LongArray?) {
    OFF(R.string.vibration_off, null),
    SHORT(R.string.vibration_short, longArrayOf(0, 120)),
    LONG(R.string.vibration_long, longArrayOf(0, 700)),
    DOUBLE(R.string.vibration_double, longArrayOf(0, 180, 120, 180)),
    TRIPLE(R.string.vibration_triple, longArrayOf(0, 150, 100, 150, 100, 150)),
    HEARTBEAT(R.string.vibration_heartbeat, longArrayOf(0, 80, 100, 250, 400, 80, 100, 250));

    fun applyTo(channel: NotificationChannel) {
        if (pattern == null) channel.enableVibration(false) else channel.vibrationPattern = pattern
    }

    fun matches(channel: NotificationChannel): Boolean =
        if (pattern == null) !channel.shouldVibrate() else channel.vibrationPattern.contentEquals(pattern)
}
