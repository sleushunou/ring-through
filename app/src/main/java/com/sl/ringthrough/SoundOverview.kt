package com.sl.ringthrough

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings

enum class SoundStatus { CUSTOM, DEFAULT, SILENT, OFF }

data class ChannelSound(
    val id: String,
    val name: String,
    val status: SoundStatus,
    /** Null when the sound has no title of its own, for example a file inside the app. */
    val soundTitle: String?,
    val isCall: Boolean,
)

data class AppSound(
    val packageName: String,
    val label: String,
    val notificationsEnabled: Boolean,
    val hasRule: Boolean,
    /** The vibration set by SoundThrough, null when channels keep their own. */
    val vibration: VibrationStyle?,
    val canChangeSound: Boolean,
    val channels: List<ChannelSound>,
) {
    /** Calls have ringtones of their own, so they say nothing about the notification sound. */
    val audibleChannels = channels.filter {
        !it.isCall && (it.status == SoundStatus.CUSTOM || it.status == SoundStatus.DEFAULT)
    }

    val status = when {
        !notificationsEnabled || channels.all { it.status == SoundStatus.OFF } -> SoundStatus.OFF
        audibleChannels.isEmpty() -> SoundStatus.SILENT
        audibleChannels.any { it.status == SoundStatus.CUSTOM } -> SoundStatus.CUSTOM
        else -> SoundStatus.DEFAULT
    }
}

/** Reads what every launchable app sounds like now. Slow: several system calls per app. */
class SoundOverview(private val listener: CallNotificationListener) {
    private val context: Context = listener
    private val packageManager = context.packageManager
    private val titles = mutableMapOf<Uri, String?>()

    fun load(): List<AppSound> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .mapNotNull(::loadApp)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    private fun loadApp(app: ApplicationInfo): AppSound? {
        val user = Process.myUserHandle()
        val channels = listener.getNotificationChannels(app.packageName, user).orEmpty()
        val enabled = areNotificationsEnabled(app.packageName)
        val neverNotifies = channels.isEmpty() && (enabled || !requestsNotifications(app.packageName))
        if (neverNotifies) return null

        val blockedGroups = listener.getNotificationChannelGroups(app.packageName, user).orEmpty()
            .filter { it.isBlocked }
            .map { it.id }
        val vibration = AppSounds.vibrationFor(context, app.packageName)
        return AppSound(
            packageName = app.packageName,
            label = app.loadLabel(packageManager).toString(),
            notificationsEnabled = enabled,
            hasRule = AppSounds.soundFor(context, app.packageName) != null || vibration != null,
            vibration = vibration,
            canChangeSound = channels.any(AppSounds::isReplaceable),
            channels = channels
                .map { channelSound(it, blocked = !enabled || it.group in blockedGroups) }
                .sortedWith(compareBy<ChannelSound> { it.status }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
        )
    }

    private fun channelSound(channel: NotificationChannel, blocked: Boolean): ChannelSound {
        val status = when {
            blocked || channel.importance == NotificationManager.IMPORTANCE_NONE -> SoundStatus.OFF
            !AppSounds.isAudible(channel) -> SoundStatus.SILENT
            channel.sound in DEFAULT_SOUNDS -> SoundStatus.DEFAULT
            else -> SoundStatus.CUSTOM
        }
        return ChannelSound(
            id = channel.id,
            name = channel.name?.toString().orEmpty().ifBlank { channel.id },
            status = status,
            soundTitle = if (status == SoundStatus.CUSTOM) title(channel.sound) else null,
            isCall = AppSounds.isCallOrAlarm(channel),
        )
    }

    // Since Android 13 the switch for all notifications of an app is this permission, for old apps too.
    private fun areNotificationsEnabled(packageName: String) =
        packageManager.checkPermission(Manifest.permission.POST_NOTIFICATIONS, packageName) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestsNotifications(packageName: String) = runCatching {
        packageManager.getPackageInfo(
            packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
        ).requestedPermissions.orEmpty().contains(Manifest.permission.POST_NOTIFICATIONS)
    }.getOrDefault(false)

    private fun title(sound: Uri): String? = titles.getOrPut(sound) {
        if (sound.authority != MediaStore.AUTHORITY) return@getOrPut null
        val title = sound.getQueryParameter("title") ?: runCatching {
            context.contentResolver.query(sound, arrayOf(MediaStore.MediaColumns.TITLE), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        title?.let(SoundLibrary::readableTitle)
    }

    private companion object {
        val DEFAULT_SOUNDS = setOf(Settings.System.DEFAULT_NOTIFICATION_URI, Settings.System.DEFAULT_RINGTONE_URI)
    }
}
