package com.salespipeline.dialer.core

/** Whose voice did the user hear when they played the recording? */
enum class Heard(val label: String) {
    BOTH("Both voices"), ONLY_ME("Only mine"), ONLY_OTHER("Only the other person"), NONE("Nothing");

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } }
}

enum class Result { NOT_TESTED, WORKS, ONE_SIDE, SILENT, NOT_FOUND, FAILED, NEEDS_ANSWER }

/** What is known about one call, as far as the verdict needs it. */
data class CheckedCall(
    val connected: Boolean,
    val phoneFileFound: Boolean,
    val phoneHeard: Heard?,
    val ownTried: Boolean,
    val ownFileMade: Boolean,
    val ownSilent: Boolean,
    val ownHeard: Heard?,
    val ownMode: String? = null,
)

/** Can the next call be recorded? Decides what the dialer says before a call. */
enum class Readiness { PHONE, APP, APP_NOT_TESTED, APP_OFF, NOT_CHECKED, NO_RECORDING }

/** Turns test calls into a plain answer: which way of recording works on this phone. */
object PhoneCheck {
    /**
     * Newest call first. The newest connected call decides whether a recording arrives at all. Whose voices are on it
     * was answered once, so later calls that nobody rated keep the last answer.
     */
    fun phoneRecording(calls: List<CheckedCall>): Result {
        val talked = calls.filter { it.connected }
        val newest = talked.firstOrNull() ?: return Result.NOT_TESTED
        return if (!newest.phoneFileFound) Result.NOT_FOUND else fromHeard(talked.firstNotNullOfOrNull { if (it.phoneFileFound) it.phoneHeard else null })
    }

    fun ownRecording(calls: List<CheckedCall>): Result {
        val tried = calls.filter { it.connected && it.ownTried }
        val newest = tried.firstOrNull() ?: return Result.NOT_TESTED
        return when {
            !newest.ownFileMade -> Result.FAILED
            newest.ownHeard != null -> fromHeard(newest.ownHeard)
            newest.ownSilent -> Result.SILENT
            // An answer counts only for the way of recording it was given for.
            else -> fromHeard(tried.firstNotNullOfOrNull { if (it.ownMode == newest.ownMode && it.ownFileMade) it.ownHeard else null })
        }
    }

    private fun fromHeard(h: Heard?) = when (h) {
        null -> Result.NEEDS_ANSWER
        Heard.BOTH -> Result.WORKS
        Heard.NONE -> Result.SILENT
        else -> Result.ONE_SIDE
    }

    fun readiness(phone: Result, own: Result, recorderRunning: Boolean, recorderWanted: Boolean, ownSupported: Boolean): Readiness = when {
        phone == Result.WORKS -> Readiness.PHONE
        recorderRunning -> if (own == Result.WORKS) Readiness.APP else Readiness.APP_NOT_TESTED
        recorderWanted || own == Result.WORKS -> Readiness.APP_OFF
        phone == Result.NOT_TESTED || phone == Result.NEEDS_ANSWER || (ownSupported && own == Result.NOT_TESTED) -> Readiness.NOT_CHECKED
        else -> Readiness.NO_RECORDING
    }

    data class Advice(val title: String, val text: String, val good: Boolean = false)

    fun advice(phone: Result, own: Result, googleDialer: Boolean, ownSupported: Boolean): Advice = when {
        phone == Result.WORKS -> Advice("Phone recording works", "The phone records calls by itself and this app can read the files, with both voices. Nothing else to do.", true)
        own == Result.WORKS -> Advice("App recording works", "This app can record calls on this phone, with both voices.", true)
        phone == Result.NEEDS_ANSWER || own == Result.NEEDS_ANSWER -> Advice("Listen to your test call", "Open the call, play the recording and tell the app whose voice you hear.")
        phone == Result.NOT_TESTED -> Advice(
            "Make one test call",
            if (googleDialer) "This phone uses Google's dialer. It does not share its recordings with other apps, so turn on the app recorder below and then make a test call."
            else "First turn on automatic call recording in your phone app. Then call your own second number and talk for 20 seconds.",
        )
        own == Result.NOT_TESTED && ownSupported -> Advice("Try the app recorder", "The phone's own recording did not come through properly. Turn on the app recorder below and make another test call.")
        ownSupported && own in setOf(Result.ONE_SIDE, Result.SILENT, Result.FAILED) -> Advice("Try another recording mode", "The app recording was not good. Change the recording mode below and make another test call. If all three modes fail, this phone cannot record SIM calls.")
        else -> Advice("This phone cannot record calls", "Use another phone for calling, or write down the result after each call.")
    }
}
