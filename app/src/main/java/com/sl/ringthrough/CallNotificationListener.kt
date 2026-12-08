package com.sl.ringthrough

import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Even when DND lets a messenger's call notification through, apps see RINGER_MODE_SILENT and the ring
 * stream is muted, so the messenger's own ringtone never plays. This listener rings in its place.
 */
class CallNotificationListener : NotificationListenerService() {

    private val policyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateWarning(currentInterruptionFilter)
    }

    override fun onListenerConnected() {
        Log.i(TAG, "listener connected")
        _connected.value = true
        registerReceiver(
            policyReceiver,
            IntentFilter(NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED),
            RECEIVER_NOT_EXPORTED
        )
        updateWarning(currentInterruptionFilter)
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "listener disconnected")
        _connected.value = false
        runCatching { unregisterReceiver(policyReceiver) }
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) = updateWarning(interruptionFilter)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification
        if (notification.category != Notification.CATEGORY_CALL) return
        if (sbn.packageName == packageName || sbn.packageName == defaultDialerPackage()) return

        if (!isIncoming(notification)) {
            if (Ringer.activeKey == sbn.key) Ringer.stop(this)
            return
        }
        // Alarms-only and total-silence modes block calls by design, so only priority mode is mirrored.
        if (currentInterruptionFilter != INTERRUPTION_FILTER_PRIORITY) return

        val caller = callerName(notification)
        val match = CallPolicy.match(this, caller, people(notification))
        Log.i(TAG, "incoming call from ${sbn.packageName}, caller=$caller, match=$match")
        if (match == null) return

        RingAudibility.problem(this)?.let { Log.w(TAG, "ringing will not be heard: $it") }
        Ringer.start(this, sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (Ringer.activeKey == sbn.key) Ringer.stop(this)
    }

    private fun updateWarning(interruptionFilter: Int) =
        RingAudibility.updateWarning(this, interruptionFilter == INTERRUPTION_FILTER_PRIORITY)

    // CallStyle sets android.callType: 1 = incoming, 2 = ongoing, 3 = screening.
    // Apps without CallStyle are treated as incoming while they carry a full-screen intent.
    private fun isIncoming(notification: Notification): Boolean =
        when (notification.extras.getInt(EXTRA_CALL_TYPE, 0)) {
            1 -> true
            0 -> notification.fullScreenIntent != null
            else -> false
        }

    private fun callerName(notification: Notification): String? =
        notification.extras.getParcelable(EXTRA_CALL_PERSON, Person::class.java)?.name?.toString()
            ?: notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun people(notification: Notification): List<Person> {
        val extras = notification.extras
        val callPerson = extras.getParcelable(EXTRA_CALL_PERSON, Person::class.java)
        val list = extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java).orEmpty()
        return listOfNotNull(callPerson) + list
    }

    private fun defaultDialerPackage(): String? =
        getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    companion object {
        const val TAG = "RingThrough"
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected

        /**
         * requestRebind only undoes requestUnbind, so it cannot bring the listener back after the system
         * (ColorOS in particular) kills the process and does not restart it. Toggling the component makes
         * the notification manager re-read its listeners and bind them again.
         */
        fun forceRebind(context: Context) {
            Log.i(TAG, "forcing listener rebind")
            val component = ComponentName(context, CallNotificationListener::class.java)
            val packageManager = context.packageManager
            packageManager.setComponentEnabledSetting(
                component, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
            )
            packageManager.setComponentEnabledSetting(
                component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP
            )
        }
    }
}
