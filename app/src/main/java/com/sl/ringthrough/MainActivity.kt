package com.sl.ringthrough

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = SetupActions(
            openListenerSettings = { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
            openDndAccessSettings = { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
            requestContacts = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
            requestNotifications = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            openDndSettings = { open(ZEN_MODE_SETTINGS, fallback = Settings.ACTION_SOUND_SETTINGS) },
        )
        setContent {
            RingThroughTheme {
                state?.let { SetupScreen(it, actions) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        state = SetupState(
            listenerGranted = notificationManager.isNotificationListenerAccessGranted(
                ComponentName(this, CallNotificationListener::class.java)
            ),
            dndAccessGranted = notificationManager.isNotificationPolicyAccessGranted,
            contactsGranted = isGranted(Manifest.permission.READ_CONTACTS),
            notificationsGranted = isGranted(Manifest.permission.POST_NOTIFICATIONS),
            dndOn = notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL,
            rule = CallPolicy.currentRule(this),
            problem = RingAudibility.problem(this),
        )
    }

    private fun isGranted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun open(action: String, fallback: String? = null) {
        try {
            startActivity(Intent(action))
        } catch (e: ActivityNotFoundException) {
            fallback?.let { startActivity(Intent(it)) }
        }
    }

    private companion object {
        // Not part of the public SDK, but handled by the Settings app on stock Android and One UI.
        const val ZEN_MODE_SETTINGS = "android.settings.ZEN_MODE_SETTINGS"
    }
}
