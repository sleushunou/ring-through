package com.sl.notification

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }

        status = TextView(this).apply { textSize = 15f }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "Кому можно дозвониться, берётся из системных настроек «Не беспокоить»."
            setPadding(0, padding / 2, 0, padding / 2)
        })
        root.addView(button("Доступ к уведомлениям") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(button("Доступ к «Не беспокоить»") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        })
        root.addView(button("Доступ к контактам") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1)
        })

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        updateStatus()
    }

    private fun updateStatus() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        val listener = notificationManager.isNotificationListenerAccessGranted(
            ComponentName(this, CallListenerService::class.java)
        )
        val contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val dnd = notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        status.text = buildString {
            appendLine("Доступ к уведомлениям: ${mark(listener)}")
            appendLine("Доступ к «Не беспокоить»: ${mark(notificationManager.isNotificationPolicyAccessGranted)}")
            appendLine("Контакты: ${mark(contacts)}")
            appendLine("«Не беспокоить» сейчас: ${if (dnd) "включён" else "выключен"}")
            appendLine("Правило: ${Rules.describePolicy(this@MainActivity)}")
        }
    }

    private fun mark(granted: Boolean) = if (granted) "есть" else "НЕТ"

    private fun button(title: String, onClick: (View) -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        setOnClickListener(onClick)
    }
}
