package com.sl.ringthrough

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.service.notification.NotificationListenerService
import androidx.core.content.edit

/**
 * One notification sound and vibration for a whole app. Android keeps them per channel, so they are written
 * into every channel of the app. The system allows that only to a listener with a companion device
 * association.
 */
object AppSounds {

    /** Null when the app has no sound rule. */
    fun soundFor(context: Context, packageName: String): Uri? =
        soundRules(context).getString(packageName, null)?.let(Uri::parse)

    /** Null when the app has no vibration rule. */
    fun vibrationFor(context: Context, packageName: String): VibrationStyle? =
        vibrationRules(context).getString(packageName, null)
            ?.let { name -> VibrationStyle.entries.find { it.name == name } }

    @Synchronized
    fun setSound(listener: NotificationListenerService, packageName: String, sound: Uri) {
        replaceableChannels(listener, packageName).forEach { replaceSound(listener, packageName, it, sound) }
        soundRules(listener).edit { putString(packageName, sound.toString()) }
        EventLog.add(listener, "sound of $packageName set to $sound")
    }

    @Synchronized
    fun setVibration(listener: NotificationListenerService, packageName: String, style: VibrationStyle) {
        replaceableChannels(listener, packageName).forEach { replaceVibration(listener, packageName, it, style) }
        vibrationRules(listener).edit { putString(packageName, style.name) }
        EventLog.add(listener, "vibration of $packageName set to $style")
    }

    @Synchronized
    fun reset(listener: NotificationListenerService, packageName: String) {
        val sound = soundFor(listener, packageName)
        val vibration = vibrationFor(listener, packageName)
        replaceableChannels(listener, packageName).forEach { channel ->
            val key = originalKey(packageName, channel.id)
            val originalSound = originalSounds(listener).getString(key, null)
            val originalVibration = originalVibrations(listener).getString(key, null)
            // Anything else than our own value means the user has changed the channel in system settings since.
            val restoreSound = originalSound != null && sound != null && isSameSound(channel.sound, sound)
            val restoreVibration = originalVibration != null && vibration?.matches(channel) == true
            if (restoreSound) channel.setSound(Uri.parse(originalSound), channel.audioAttributes)
            if (restoreVibration) decodeVibration(originalVibration!!, channel)
            if (restoreSound || restoreVibration) update(listener, packageName, channel)
        }
        listOf(originalSounds(listener), originalVibrations(listener)).forEach { originals ->
            originals.edit {
                originals.all.keys.filter { it.startsWith(originalKey(packageName, "")) }.forEach(::remove)
            }
        }
        soundRules(listener).edit { remove(packageName) }
        vibrationRules(listener).edit { remove(packageName) }
        EventLog.add(listener, "sound and vibration of $packageName reset")
    }

    /** Covers channels the apps created while the listener was not running. */
    @Synchronized
    fun applyToNewChannels(listener: NotificationListenerService) {
        (soundRules(listener).all.keys + vibrationRules(listener).all.keys).forEach { packageName ->
            runCatching {
                replaceableChannels(listener, packageName).forEach { applyToNewChannel(listener, packageName, it) }
            }.onFailure { EventLog.add(listener, "cannot update channels of $packageName: $it") }
        }
    }

    @Synchronized
    fun applyToNewChannel(listener: NotificationListenerService, packageName: String, channel: NotificationChannel) {
        if (!isReplaceable(channel)) return
        val key = originalKey(packageName, channel.id)
        val sound = soundFor(listener, packageName)?.takeUnless { originalSounds(listener).contains(key) }
        val vibration = vibrationFor(listener, packageName)?.takeUnless { originalVibrations(listener).contains(key) }
        if (sound == null && vibration == null) return
        runCatching {
            sound?.let { replaceSound(listener, packageName, channel, it) }
            vibration?.let { replaceVibration(listener, packageName, channel, it) }
        }
            .onSuccess { EventLog.add(listener, "rule applied to new channel ${channel.id} of $packageName") }
            .onFailure { EventLog.add(listener, "cannot update channel ${channel.id} of $packageName: $it") }
    }

    /** Silent channels stay silent, and call or alarm channels keep their long ringtones. */
    fun isReplaceable(channel: NotificationChannel): Boolean = isAudible(channel) && !isCallOrAlarm(channel)

    fun isAudible(channel: NotificationChannel): Boolean =
        channel.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            channel.sound != null &&
            channel.sound != Uri.EMPTY

    fun isCallOrAlarm(channel: NotificationChannel): Boolean =
        channel.audioAttributes?.usage in LONG_SOUND_USAGES

    fun isInternal(mediaSound: Uri): Boolean = mediaSound.pathSegments.firstOrNull() == "internal"

    private fun replaceableChannels(listener: NotificationListenerService, packageName: String) =
        listener.getNotificationChannels(packageName, Process.myUserHandle()).orEmpty().filter(::isReplaceable)

    private fun replaceSound(
        listener: NotificationListenerService,
        packageName: String,
        channel: NotificationChannel,
        sound: Uri,
    ) {
        val original = channel.sound.toString()
        channel.setSound(sound, channel.audioAttributes)
        update(listener, packageName, channel)
        rememberOriginal(originalSounds(listener), originalKey(packageName, channel.id), original)
    }

    private fun replaceVibration(
        listener: NotificationListenerService,
        packageName: String,
        channel: NotificationChannel,
        style: VibrationStyle,
    ) {
        val original = encodeVibration(channel)
        style.applyTo(channel)
        update(listener, packageName, channel)
        rememberOriginal(originalVibrations(listener), originalKey(packageName, channel.id), original)
    }

    private fun update(listener: NotificationListenerService, packageName: String, channel: NotificationChannel) =
        listener.updateNotificationChannel(packageName, Process.myUserHandle(), channel)

    private fun rememberOriginal(originals: SharedPreferences, key: String, value: String) {
        if (!originals.contains(key)) originals.edit { putString(key, value) }
    }

    // "true:0,120,80" is the switch followed by the pattern, which is empty when the app has set none.
    private fun encodeVibration(channel: NotificationChannel) =
        "${channel.shouldVibrate()}:${channel.vibrationPattern?.joinToString(",").orEmpty()}"

    private fun decodeVibration(encoded: String, channel: NotificationChannel) {
        val (enabled, pattern) = encoded.split(":", limit = 2)
        channel.vibrationPattern =
            pattern.takeIf { it.isNotEmpty() }?.split(",")?.map { it.toLong() }?.toLongArray()
        // Setting a pattern also flips the switch, so the switch goes last.
        channel.enableVibration(enabled.toBoolean())
    }

    // The system rewrites media URIs when it saves channels: it adds or drops the query and may turn
    // "external" into "external_primary".
    private fun isSameSound(first: Uri?, second: Uri): Boolean {
        if (first?.authority != MediaStore.AUTHORITY || second.authority != MediaStore.AUTHORITY) return first == second
        return isInternal(first) == isInternal(second) && first.lastPathSegment == second.lastPathSegment
    }

    private fun originalKey(packageName: String, channelId: String) = "$packageName/$channelId"

    private fun soundRules(context: Context) = context.getSharedPreferences("app_sounds", Context.MODE_PRIVATE)

    private fun vibrationRules(context: Context) = context.getSharedPreferences("app_vibrations", Context.MODE_PRIVATE)

    private fun originalSounds(context: Context) = context.getSharedPreferences("original_sounds", Context.MODE_PRIVATE)

    private fun originalVibrations(context: Context) =
        context.getSharedPreferences("original_vibrations", Context.MODE_PRIVATE)

    private val LONG_SOUND_USAGES = setOf(AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioAttributes.USAGE_ALARM)
}
