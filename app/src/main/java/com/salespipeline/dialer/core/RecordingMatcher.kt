package com.salespipeline.dialer.core

import kotlin.math.abs

/** One audio file on the phone that may be the recording of a call. Times are in seconds. */
data class AudioCandidate(
    val uri: String,
    val name: String,
    val folder: String,
    val modifiedSec: Long,
    val sizeBytes: Long,
    val durationMs: Long,
)

/** Finds the file the phone itself recorded for one call. Wrong file is worse than no file, so it needs real proof. */
object RecordingMatcher {
    /** The phone finishes the file when the call ends. A little earlier is fine, clocks and events are not exact. */
    private const val BEFORE_END_SEC = 10
    private const val INTO_NEXT_SEC = 5
    const val AFTER_SEC = 180
    private val CALL_WORDS = listOf("call", "record", "phonerecord", "通话", "录音")
    private val OTHER_APPS = listOf("whatsapp", "telegram", "signal", "instagram", "ringtone", "alarm", "notification", "podcast")

    fun looksLikeCallFolder(folder: String): Boolean {
        val f = folder.lowercase()
        return OTHER_APPS.none { it in f } && CALL_WORDS.any { it in f }
    }

    /** [nextStartSec]: when the next call from this app began. A file finished after that belongs to the next call. [taken]: files of other calls. */
    fun best(files: List<AudioCandidate>, number: String, startSec: Long, endSec: Long, talkSec: Int, nextStartSec: Long? = null, taken: Set<String> = emptySet()): AudioCandidate? =
        files.filter { it.uri !in taken && (nextStartSec == null || it.modifiedSec <= nextStartSec + INTO_NEXT_SEC) }
            .map { it to score(it, number, startSec, endSec, talkSec) }
            .filter { it.second >= 3 }
            .maxWithOrNull(compareBy({ it.second }, { -abs(it.first.modifiedSec - endSec) }))
            ?.first

    /** 0 = not possible. 3 or more = good enough to show. */
    fun score(f: AudioCandidate, number: String, startSec: Long, endSec: Long, talkSec: Int): Int {
        if (f.sizeBytes <= 0) return 0
        if (f.modifiedSec < maxOf(startSec, endSec - BEFORE_END_SEC) || f.modifiedSec > endSec + AFTER_SEC) return 0
        val place = "${f.folder}/${f.name}".lowercase()
        if (OTHER_APPS.any { it in place }) return 0
        if (namesOtherNumber(f.name, number)) return 0
        var s = 0
        if (looksLikeCallFolder(place)) s += 3
        val tail = PhoneNumbers.digits(number).takeLast(8)
        if (tail.length >= 7 && tail in PhoneNumbers.digits(f.name)) s += 3
        val tookSec = f.durationMs / 1000
        val callSec = endSec - startSec
        // A recording can start at the ringing or at the answer, so both lengths are fine.
        if (tookSec > 0 && (abs(tookSec - talkSec) <= 4 || abs(tookSec - callSec) <= 6)) s += 2
        if (tookSec > callSec + 30) s -= 4
        return maxOf(s, 0)
    }

    private val LONG_NUMBER = Regex("""(?<!\d)\+?\d{10,13}(?!\d)""")

    /** True when the file name holds a full phone number, and it is not the one that was called. */
    private fun namesOtherNumber(name: String, number: String): Boolean {
        val found = LONG_NUMBER.findAll(name.replace(Regex("(?<=\\d)[ -](?=\\d)"), "")).map { it.value }.filterNot(::isTime).toList()
        return found.isNotEmpty() && found.none { PhoneNumbers.same(it, number) }
    }

    /** "20261211…", "261211101500" (Samsung's date and time) and Unix times are no phone numbers. */
    private fun isTime(s: String): Boolean {
        if (s.startsWith("+")) return false
        if (s.startsWith("20") || s.startsWith("1") && (s.length == 10 || s.length == 13)) return true
        if (s.length != 12) return false
        fun part(at: Int) = s.substring(at, at + 2).toInt()
        return part(2) in 1..12 && part(4) in 1..31 && part(6) < 24 && part(8) < 60 && part(10) < 60
    }
}
