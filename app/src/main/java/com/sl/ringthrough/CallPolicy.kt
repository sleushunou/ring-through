package com.sl.ringthrough

import android.Manifest
import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

enum class CallRule { NONE, ANYONE, CONTACTS, STARRED, UNKNOWN }

/** Applies the call rule of the system DND policy to apps the system does not recognize as callers. */
object CallPolicy {

    fun currentRule(context: Context): CallRule {
        val policy = context.getSystemService(NotificationManager::class.java).notificationPolicy
        if (policy.priorityCategories and Policy.PRIORITY_CATEGORY_CALLS == 0) return CallRule.NONE
        return when (policy.priorityCallSenders) {
            Policy.PRIORITY_SENDERS_ANY -> CallRule.ANYONE
            Policy.PRIORITY_SENDERS_CONTACTS -> CallRule.CONTACTS
            Policy.PRIORITY_SENDERS_STARRED -> CallRule.STARRED
            else -> CallRule.UNKNOWN
        }
    }

    /** Returns how the caller matched the rule, or null if they may not ring through. */
    fun match(context: Context, caller: String?, people: List<Person>): String? =
        when (currentRule(context)) {
            CallRule.ANYONE -> "anyone allowed"
            CallRule.CONTACTS -> findContact(context, caller, people, starredOnly = false)
            CallRule.STARRED -> findContact(context, caller, people, starredOnly = true)
            CallRule.NONE, CallRule.UNKNOWN -> null
        }

    private fun findContact(context: Context, caller: String?, people: List<Person>, starredOnly: Boolean): String? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val phone = people.mapNotNull { it.uri }
            .filter { it.startsWith("tel:") }
            .map { toInternational(it.removePrefix("tel:")) }
            .firstOrNull { matchesPhone(context, it, starredOnly) }
        if (phone != null) return "contact by phone $phone"
        if (caller != null && matchesName(context, caller, starredOnly)) return "contact by name"
        return null
    }

    private fun matchesPhone(context: Context, number: String, starredOnly: Boolean): Boolean {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.STARRED), null, null, null)
            ?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (!starredOnly || cursor.getInt(0) == 1) return true
                }
            }
        return false
    }

    private fun matchesName(context: Context, name: String, starredOnly: Boolean): Boolean {
        val target = normalize(name)
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
            if (starredOnly) "${ContactsContract.Contacts.STARRED} = 1" else null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(0)?.let(::normalize) == target) return true
            }
        }
        return false
    }

    // Telegram sends the full international number without the leading "+" (tel:375...), and without it
    // PhoneLookup reads the number as a national one in the device's country and finds no contact.
    private fun toInternational(number: String) =
        if (number.all(Char::isDigit) && number.length > 10) "+$number" else number

    private fun normalize(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()
}
