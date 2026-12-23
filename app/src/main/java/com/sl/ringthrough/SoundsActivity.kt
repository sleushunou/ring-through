package com.sl.ringthrough

import android.Manifest
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.CompanionDeviceManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.sl.ringthrough.ui.RingThroughTheme
import com.sl.ringthrough.ui.SoundsActions
import com.sl.ringthrough.ui.SoundsScreen
import com.sl.ringthrough.ui.SoundsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SoundsActivity : ComponentActivity() {
    private var state by mutableStateOf<SoundsState>(SoundsState.Loading)
    private var refreshJob: Job? = null

    // The process may die while the ringtone picker is open, so the app being edited is saved with the activity.
    private var pickingFor: String? = null
    private var pickedSound: Uri? = null

    private var preview: Ringtone? = null

    private val associationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { refresh() }

    private val pickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                ?.let(::onSoundPicked)
        }

    private val fileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { document ->
        val packageName = pickingFor
        if (document != null && packageName != null) {
            changeSounds { AppSounds.setSound(it, packageName, SoundLibrary.import(this, document)) }
        }
    }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) applyPickedSound() else showError(R.string.sounds_audio_denied)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickingFor = savedInstanceState?.getString(STATE_PICKING_FOR)
        pickedSound = savedInstanceState?.getParcelable(STATE_PICKED_SOUND, Uri::class.java)
        enableEdgeToEdge()
        val actions = SoundsActions(
            back = ::finish,
            associate = ::associate,
            pickSound = ::pickSound,
            pickFile = ::pickFile,
            setTone = { app, tone -> changeSounds { AppSounds.setSound(it, app.packageName, tone.uri) } },
            previewTone = ::previewTone,
            setVibration = { app, style -> changeSounds { AppSounds.setVibration(it, app.packageName, style) } },
            previewVibration = ::previewVibration,
            stopPreview = ::stopPreview,
            reset = { app -> changeSounds { AppSounds.reset(it, app.packageName) } },
            openAppSettings = ::openAppSettings,
            openChannelSettings = ::openChannelSettings,
        )
        setContent {
            RingThroughTheme { SoundsScreen(state, actions) }
        }
        lifecycleScope.launch {
            CallNotificationListener.connected.collect { refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        stopPreview()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PICKING_FOR, pickingFor)
        outState.putParcelable(STATE_PICKED_SOUND, pickedSound)
    }

    private fun refresh() {
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            val listener = CallNotificationListener.instance
            state = when {
                listener == null -> SoundsState.ListenerStopped
                !isAssociated() -> SoundsState.NotAssociated
                else -> withContext(Dispatchers.Default) {
                    runCatching {
                        SoundsState.Ready(
                            apps = SoundOverview(listener).load(),
                            dynamicTones = SoundLibrary.dynamicTones(this@SoundsActivity),
                        )
                    }.getOrElse {
                        EventLog.add(this@SoundsActivity, "cannot read channels: $it")
                        SoundsState.Failed(it.toString())
                    }
                }
            }
        }
    }

    private fun isAssociated() =
        getSystemService(CompanionDeviceManager::class.java)?.myAssociations.orEmpty().isNotEmpty()

    private fun associate() {
        val manager = getSystemService(CompanionDeviceManager::class.java)
            ?: return showError(R.string.sounds_associate_failed)
        val callback = object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) =
                associationLauncher.launch(IntentSenderRequest.Builder(intentSender).build())

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                EventLog.add(this@SoundsActivity, "companion association created")
                refresh()
            }

            override fun onFailure(error: CharSequence?) {
                EventLog.add(this@SoundsActivity, "companion association failed: $error")
                showError(R.string.sounds_associate_failed)
            }
        }
        runCatching { manager.associate(AssociationRequest.Builder().build(), mainExecutor, callback) }
            .onFailure { callback.onFailure(it.toString()) }
    }

    private fun pickSound(app: AppSound) {
        pickingFor = app.packageName
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, app.label)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AppSounds.soundFor(this, app.packageName))
        try {
            pickerLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            showError(R.string.sounds_no_picker)
        }
    }

    private fun pickFile(app: AppSound) {
        pickingFor = app.packageName
        try {
            fileLauncher.launch(arrayOf("audio/*"))
        } catch (e: ActivityNotFoundException) {
            showError(R.string.sounds_no_picker)
        }
    }

    private fun previewTone(tone: Tone) {
        stopPreview()
        preview = RingtoneManager.getRingtone(this, tone.uri)?.apply { play() }
    }

    private fun previewVibration(style: VibrationStyle) {
        stopPreview()
        style.pattern?.let { vibrator().vibrate(VibrationEffect.createWaveform(it, -1)) }
    }

    private fun stopPreview() {
        preview?.stop()
        preview = null
        vibrator().cancel()
    }

    private fun vibrator() = getSystemService(VibratorManager::class.java).defaultVibrator

    private fun openAppSettings(app: AppSound) = startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
    )

    private fun openChannelSettings(app: AppSound, channel: ChannelSound) = startActivity(
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel.id)
    )

    // The system lets us put a sound into a channel only if we can read it ourselves. Built-in sounds are
    // readable by everyone, the user's own files need the permission.
    private fun onSoundPicked(sound: Uri) {
        pickedSound = sound
        val isUserFile = sound.authority == MediaStore.AUTHORITY && !AppSounds.isInternal(sound)
        val canReadAudio = checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (isUserFile && !canReadAudio) {
            audioPermissionLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            applyPickedSound()
        }
    }

    private fun applyPickedSound() {
        val packageName = pickingFor ?: return
        val sound = pickedSound ?: return
        changeSounds { AppSounds.setSound(it, packageName, sound) }
    }

    private fun changeSounds(change: (CallNotificationListener) -> Unit) {
        val listener = CallNotificationListener.instance ?: return showError(R.string.sounds_change_failed)
        lifecycleScope.launch {
            withContext(Dispatchers.Default) { runCatching { change(listener) } }.onFailure {
                EventLog.add(this@SoundsActivity, "cannot change sounds: $it")
                showError(R.string.sounds_change_failed)
            }
            refresh()
        }
    }

    private fun showError(@StringRes message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val STATE_PICKING_FOR = "pickingFor"
        private const val STATE_PICKED_SOUND = "pickedSound"

        fun intent(context: Context) = Intent(context, SoundsActivity::class.java)
    }
}
