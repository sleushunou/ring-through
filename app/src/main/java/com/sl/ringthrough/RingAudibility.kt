package com.sl.ringthrough

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.annotation.StringRes

enum class AudibilityProblem(@StringRes val message: Int) {
    ALARMS_BLOCKED(R.string.warning_alarms_blocked),
    ALARM_MUTED(R.string.warning_alarm_muted),
}

/** SoundThrough rings on the alarm stream, so a muted alarm or a DND policy without alarms silences it. */
object RingAudibility {
    private const val CHANNEL_ID = "warnings"
    private const val NOTIFICATION_ID = 1

    fun problem(context: Context): AudibilityProblem? {
        val policy = context.getSystemService(NotificationManager::class.java).notificationPolicy
        if (policy.priorityCategories and Policy.PRIORITY_CATEGORY_ALARMS == 0) {
            return AudibilityProblem.ALARMS_BLOCKED
        }
        if (context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
            return AudibilityProblem.ALARM_MUTED
        }
        return null
    }

    fun updateWarning(context: Context, dndActive: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val problem = if (dndActive) problem(context) else null
        if (problem == null) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.warning_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        val text = context.getString(problem.message)
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(context.getString(R.string.warning_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }
}
