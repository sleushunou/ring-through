package com.sl.notification

import android.app.Notification
import android.app.Person
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log

class CallListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val notification = sbn.notification
        if (sbn.packageName == packageName || sbn.packageName == defaultDialerPackage()) return
        if (notification.category != Notification.CATEGORY_CALL) {
            if (notification.fullScreenIntent != null) {
                Log.i(TAG, "full-screen non-call notification from ${sbn.packageName}: ${describe(notification)}")
            }
            return
        }

        val ranking = Ranking()
        rankingMap.getRanking(sbn.key, ranking)
        val suppressedByDnd = !ranking.matchesInterruptionFilter()
        val incoming = isIncoming(notification)
        val caller = callerName(notification)
        Log.i(
            TAG,
            "call notification pkg=${sbn.packageName} key=${sbn.key} incoming=$incoming " +
                "suppressedByDnd=$suppressedByDnd caller=$caller ${describe(notification)}"
        )

        if (!incoming) {
            if (Ringer.activeKey == sbn.key) Ringer.stop(this)
            return
        }
        // Checking only suppressedByDnd is not enough: even when DND lets the call notification through,
        // apps see RINGER_MODE_SILENT and STREAM_RING is muted, so the messenger's own ringtone never plays.
        // Alarms-only and total-silence modes block calls by design, so only priority mode is mirrored.
        if (currentInterruptionFilter != INTERRUPTION_FILTER_PRIORITY) return

        val reason = Rules.allowReason(this, caller, people(notification))
        if (reason == null) {
            Log.i(TAG, "caller '$caller' is not allowed, staying silent")
            return
        }
        Log.i(TAG, "ringing for '$caller' ($reason)")
        Ringer.start(this, sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (Ringer.activeKey == sbn.key) {
            Log.i(TAG, "call notification removed (reason=$reason), stop ringing")
            Ringer.stop(this)
        }
    }

    // CallStyle sets android.callType: 1 = incoming, 2 = ongoing, 3 = screening.
    // Apps without CallStyle are treated as incoming while they carry a full-screen intent.
    private fun isIncoming(notification: Notification): Boolean =
        when (notification.extras.getInt(EXTRA_CALL_TYPE, 0)) {
            1 -> true
            0 -> notification.fullScreenIntent != null
            else -> false
        }

    private fun callerName(notification: Notification): String? {
        val extras = notification.extras
        val callPerson = extras.getParcelable(EXTRA_CALL_PERSON, Person::class.java)
        return callPerson?.name?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    }

    private fun people(notification: Notification): List<Person> {
        val extras = notification.extras
        val list = extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java).orEmpty()
        val callPerson = extras.getParcelable(EXTRA_CALL_PERSON, Person::class.java)
        return listOfNotNull(callPerson) + list
    }

    private fun describe(notification: Notification): String {
        val extras = notification.extras
        val people = people(notification).joinToString { "${it.name}<${it.uri}>" }
        return "title=${extras.getCharSequence(Notification.EXTRA_TITLE)} " +
            "text=${extras.getCharSequence(Notification.EXTRA_TEXT)} people=[$people] " +
            "callType=${extras.getInt(EXTRA_CALL_TYPE, 0)} fullScreen=${notification.fullScreenIntent != null}"
    }

    private fun defaultDialerPackage(): String? =
        getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    companion object {
        const val TAG = "CallGuard"
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"
    }
}
