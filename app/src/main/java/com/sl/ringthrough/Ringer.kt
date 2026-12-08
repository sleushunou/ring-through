package com.sl.ringthrough

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Rings on the alarm usage: DND mutes the ring stream and reports RINGER_MODE_SILENT to apps,
 * but alarms stay audible as long as the DND policy allows alarms.
 */
object Ringer {
    private const val MAX_RING_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var timeout: Runnable? = null
    private var screenOffReceiver: BroadcastReceiver? = null

    var activeKey: String? = null
        private set

    fun start(context: Context, key: String) {
        if (activeKey == key) return
        stop(context, "another call")
        activeKey = key
        val appContext = context.applicationContext

        player = runCatching { createPlayer(appContext) }
            .onFailure { EventLog.add(appContext, "cannot start ringtone: $it") }
            .getOrNull()

        vibrator = appContext.getSystemService(VibratorManager::class.java).defaultVibrator.also {
            it.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
            )
        }

        // The power button silences a regular call, so it silences ours too.
        screenOffReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = stop(context, "screen off")
        }.also {
            appContext.registerReceiver(it, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        }

        timeout = Runnable { stop(appContext, "timeout") }.also { handler.postDelayed(it, MAX_RING_MS) }
        EventLog.add(appContext, "ringing started")
    }

    fun stop(context: Context, reason: String) {
        if (activeKey != null) EventLog.add(context, "ringing stopped: $reason")
        timeout?.let(handler::removeCallbacks)
        timeout = null
        screenOffReceiver?.let(context.applicationContext::unregisterReceiver)
        screenOffReceiver = null
        player?.run {
            runCatching { stop() }
            release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
        activeKey = null
    }

    private fun createPlayer(context: Context): MediaPlayer {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        return MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            setDataSource(context, uri)
            isLooping = true
            prepare()
            start()
        }
    }
}
