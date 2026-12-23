package com.sl.ringthrough

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sl.ringthrough.ui.RingThroughTheme
import com.sl.ringthrough.ui.SetupActions
import com.sl.ringthrough.ui.SetupScreen
import com.sl.ringthrough.ui.SetupState

class MainActivity : ComponentActivity() {
    private var state by mutableStateOf<SetupState?>(null)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    private val handler = Handler(Looper.getMainLooper())

    private val rebindIfStopped = Runnable {
        if (isListenerGranted() && !CallNotificationListener.connected.value) {
            CallNotificationListener.forceRebind(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val packageUri = Uri.fromParts("package", packageName, null)
        val actions = SetupActions(
            openListenerSettings = { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            restartListener = { CallNotificationListener.forceRebind(this) },
            openDndAccessSettings = { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
            requestContacts = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
            requestNotifications = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            openDndSettings = { open(Intent(ZEN_MODE_SETTINGS), fallback = Intent(Settings.ACTION_SOUND_SETTINGS)) },
            requestBatteryUnrestricted = {
                open(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                    fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                )
            },
            openUnusedAppSettings = {
                open(
                    Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, packageUri),
                    fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
                )
            },
            openSounds = { startActivity(SoundsActivity.intent(this)) },
            openAppSettings = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) },
        )
        setContent {
            LaunchedEffect(Unit) {
                CallNotificationListener.connected.collect { refresh() }
            }
            RingThroughTheme {
                state?.let { SetupScreen(it, actions) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        // When this activity starts the process, the system may still be reconnecting the listener on its
        // own, so give it a moment before forcing a rebind.
        handler.postDelayed(rebindIfStopped, REBIND_DELAY_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(rebindIfStopped)
        super.onPause()
    }

    private fun refresh() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        state = SetupState(
            listenerGranted = isListenerGranted(),
            listenerConnected = CallNotificationListener.connected.value,
            dndAccessGranted = notificationManager.isNotificationPolicyAccessGranted,
            contactsGranted = isGranted(Manifest.permission.READ_CONTACTS),
            notificationsGranted = isGranted(Manifest.permission.POST_NOTIFICATIONS),
            batteryUnrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
            backgroundRestricted = getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            unusedAppExempt = packageManager.isAutoRevokeWhitelisted,
            dndOn = notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL,
            rule = CallPolicy.currentRule(this),
            problem = RingAudibility.problem(this),
        )
    }

    private fun isListenerGranted() = getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(this, CallNotificationListener::class.java))

    private fun isGranted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun open(intent: Intent, fallback: Intent? = null) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            fallback?.let(::startActivity)
        }
    }

    private companion object {
        // Not part of the public SDK, but handled by the Settings app on stock Android and One UI.
        const val ZEN_MODE_SETTINGS = "android.settings.ZEN_MODE_SETTINGS"
        const val REBIND_DELAY_MS = 1_500L
    }
}
