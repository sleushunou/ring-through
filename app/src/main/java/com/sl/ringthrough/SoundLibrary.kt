package com.sl.ringthrough

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.IOException

data class Tone(val title: String, val uri: Uri)

object SoundLibrary {
    private const val DYNAMIC_TONES_DIR = "/dynamic/notifications/"
    private val variantSuffix = Regex("""\d+_\d+$""")
    private val wordBoundary = Regex("(?<=[a-z])(?=[A-Z])")

    /**
     * ColorOS shows its dynamic tones in the ringtone picker only to the Settings app, and for Settings the
     * picker overwrites the phone-wide sound. The tones are plain system files, so they are listed here
     * instead. Each one is a set of variants; the system uses the first variant to stand for the set.
     */
    fun dynamicTones(context: Context): List<Tone> {
        val collection = MediaStore.Audio.Media.INTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.TITLE)
        val where = "${MediaStore.MediaColumns.DATA} LIKE ? AND ${MediaStore.MediaColumns.TITLE} LIKE ? ESCAPE '!'"
        return context.contentResolver.query(collection, columns, where, arrayOf("%$DYNAMIC_TONES_DIR%", "%1!_1"), null)
            ?.use { cursor ->
                generateSequence { if (cursor.moveToNext()) cursor else null }
                    .map { Tone(readableTitle(it.getString(1)), ContentUris.withAppendedId(collection, it.getLong(0))) }
                    .sortedBy { it.title }
                    .toList()
            }
            .orEmpty()
    }

    /** "KeyboardPresses1_1" becomes "Keyboard Presses"; other titles stay as they are. */
    fun readableTitle(title: String): String =
        if (variantSuffix.containsMatchIn(title)) title.replace(variantSuffix, "").replace(wordBoundary, " ") else title

    /**
     * Copies a picked file into the shared Notifications folder. A document URI would stop working once the
     * file is moved or its provider is gone, and System UI has to be able to play the sound at any time.
     */
    fun import(context: Context, document: Uri): Uri {
        val resolver = context.contentResolver
        val (name, size) = resolver.query(document, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null }
            ?: throw IOException("cannot read $document")
        findImported(context, name, size)?.let { return it }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, resolver.getType(document))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_NOTIFICATIONS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("cannot create $name")
        try {
            val input = resolver.openInputStream(document) ?: throw IOException("cannot open $document")
            val output = resolver.openOutputStream(target) ?: throw IOException("cannot write $target")
            input.use { from -> output.use { to -> from.copyTo(to) } }
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
        return target
    }

    private fun findImported(context: Context, name: String, size: Long): Uri? {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val where = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ? AND " +
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?"
        val args = arrayOf(name, size.toString(), context.packageName)
        return context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), where, args, null)
            ?.use { if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)) else null }
    }
}
