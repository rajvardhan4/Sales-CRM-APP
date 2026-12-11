package com.salespipeline.dialer.phone

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import com.salespipeline.dialer.core.AudioCandidate
import com.salespipeline.dialer.core.RecordingMatcher
import com.salespipeline.dialer.data.CallEntry
import com.salespipeline.dialer.data.PhoneFile

/** Reads the recordings that the phone itself made. Only reads: never changes, moves or deletes them. */
class PhoneRecordings(private val context: Context) {

    /** [others]: the other calls of this app, so that two calls in a row never swap their files. */
    fun find(call: CallEntry, others: List<CallEntry>): PhoneFile? {
        val start = call.startedAt / 1000
        val end = (if (call.endedAt > 0) call.endedAt else call.startedAt) / 1000
        val files = fromMediaStore(start - 10, end + RecordingMatcher.AFTER_SEC)
        return RecordingMatcher.best(files, call.number, start, end, call.talkSec ?: 0,
            nextStartSec = others.filter { it.startedAt > call.startedAt }.minOfOrNull { it.startedAt / 1000 },
            taken = others.mapNotNull { o -> o.phoneFile?.uri.takeIf { o.id != call.id } }.toSet())
            ?.let { PhoneFile(it.uri, it.name, it.folder, it.durationMs) }
    }

    data class Folder(val name: String, val count: Int, val newestMs: Long)

    /** Folders on this phone that already hold call recordings. Tells at once whether the app can see them. */
    fun callFolders(): List<Folder> = fromMediaStore(0, Long.MAX_VALUE / 1000)
        .filter { f -> RecordingMatcher.looksLikeCallFolder(f.folder) && "${f.folder}/${f.name}".lowercase().let { "call" in it || "phonerecord" in it } }
        .groupBy { it.folder.trimEnd('/') }
        .map { (folder, files) -> Folder(folder, files.size, files.maxOf { it.modifiedSec } * 1000) }
        .sortedByDescending { it.newestMs }

    private fun fromMediaStore(fromSec: Long, toSec: Long): List<AudioCandidate> = safely {
        val table = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION,
        )
        val list = ArrayList<AudioCandidate>()
        context.contentResolver.query(
            table, columns, "${MediaStore.Audio.Media.DATE_MODIFIED} BETWEEN ? AND ?", arrayOf(fromSec.toString(), toSec.toString()),
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC",
        )?.use { c ->
            while (c.moveToNext() && list.size < 5000) list += AudioCandidate(
                ContentUris.withAppendedId(table, c.getLong(0)).toString(), c.getString(1).orEmpty(), c.getString(2).orEmpty(),
                c.getLong(3), c.getLong(4), c.getLong(5),
            )
        }
        list
    }

    private fun <T> safely(read: () -> List<T>): List<T> = try {
        read()
    } catch (e: Exception) { // no permission
        Log.w("SalesDialer", "cannot read recordings: ${e.javaClass.simpleName}")
        emptyList()
    }
}
