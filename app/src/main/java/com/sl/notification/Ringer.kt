package com.sl.notification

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
import android.util.Log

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
    private var screenReceiver: BroadcastReceiver? = null

    var activeKey: String? = null
        private set

    fun start(context: Context, key: String) {
        if (activeKey == key) return
        stop(context)
        activeKey = key
        val appContext = context.applicationContext

        player = runCatching { createPlayer(appContext) }
            .onFailure { Log.e(CallListenerService.TAG, "cannot start ringtone", it) }
            .getOrNull()

        vibrator = appContext.getSystemService(VibratorManager::class.java).defaultVibrator.also {
            it.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
            )
        }

        screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                Log.i(CallListenerService.TAG, "${intent.action} while ringing")
                if (intent.action == Intent.ACTION_SCREEN_OFF) stop(context)
            }
        }.also {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
            appContext.registerReceiver(it, filter, Context.RECEIVER_NOT_EXPORTED)
        }

        timeout = Runnable { stop(appContext) }.also { handler.postDelayed(it, MAX_RING_MS) }
    }

    fun stop(context: Context) {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        screenReceiver?.let { context.applicationContext.unregisterReceiver(it) }
        screenReceiver = null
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
