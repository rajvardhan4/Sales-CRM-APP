package com.salespipeline.dialer.core

/** The next thing that has to happen with a finished call, so that it reaches the CRM exactly once. */
enum class Step {
    /** Still calling, or still looking for the recording. */
    WAIT,
    /** Nothing to do: test call, or the user keeps it on the phone. */
    KEEP,
    /** Number typed by hand: is it a lead? */
    FIND_LEAD,
    /** The number is on no lead. It may be a personal call, so the user decides. */
    ASK_LEAD,
    SEND_RECORDING,
    /** No usable recording: the user picks the result. */
    ASK_RESULT,
    SEND_RESULT,
    DONE,
}

/** What the decision needs to know about a call. */
data class CallFacts(
    val over: Boolean,
    val keep: Boolean,
    val leadKnown: Boolean,
    val leadSearched: Boolean,
    /** Seconds of talk; 0 = not picked up; null = the phone did not tell. */
    val talkSec: Int?,
    val hasRecording: Boolean,
    val canSendRecordings: Boolean,
    /** The server said this file can never be taken. */
    val refused: Boolean,
    val resultChosen: Boolean,
    val resultSent: Boolean,
    val recordingSent: Boolean,
)

object Outbox {
    /**
     * One call = one entry in the CRM. The server writes the entry itself for a recording, so a call is sent EITHER as a
     * recording OR as a result typed by the user, never both. Whatever happened first wins.
     */
    fun next(f: CallFacts): Step = when {
        f.recordingSent || f.resultSent -> Step.DONE
        f.keep -> Step.KEEP
        !f.over -> Step.WAIT
        !f.leadKnown -> if (f.leadSearched) Step.ASK_LEAD else Step.FIND_LEAD
        f.resultChosen -> Step.SEND_RESULT
        f.talkSec == 0 -> Step.ASK_RESULT
        f.hasRecording && f.canSendRecordings && !f.refused -> Step.SEND_RECORDING
        else -> Step.ASK_RESULT
    }

    enum class Source { PHONE, APP }

    /** Which recording goes to the CRM when there may be two: the phone's own, unless it is known to be the worse one. */
    fun source(phoneFound: Boolean, phoneHeard: Heard?, phoneWay: Result, ownMade: Boolean, ownSilent: Boolean, ownHeard: Heard?, ownWay: Result): Source? {
        val own = ownMade && !ownSilent && ownHeard != Heard.NONE
        val phone = phoneFound && phoneHeard != Heard.NONE
        val phoneBad = phoneHeard in ONE_SIDE || (phoneHeard == null && phoneWay in setOf(Result.ONE_SIDE, Result.SILENT))
        val ownGood = ownHeard == Heard.BOTH || (ownHeard == null && ownWay == Result.WORKS)
        return when {
            phone && own -> if (phoneBad && ownGood) Source.APP else Source.PHONE
            phone -> Source.PHONE
            own -> Source.APP
            else -> null
        }
    }

    private val ONE_SIDE = setOf(Heard.ONLY_ME, Heard.ONLY_OTHER)

    /** The free transcription cannot read these, so a copy is turned into .m4a first. Everything else is sent byte for byte. */
    fun mustRepack(fileName: String, bytes: Long): Boolean =
        fileName.substringAfterLast('.', "").lowercase() !in setOf("m4a", "mp3", "wav", "ogg", "opus", "mp4", "flac", "webm") || bytes > VoiceFile.MAX_BYTES

    /**
     * A result was sent but no answer came back. It arrived if the lead's history has a new call entry that looks the same.
     * [newestBefore] is the newest entry on the lead before sending.
     */
    fun alreadyThere(history: List<Activity>, newestBefore: Long, userName: String, outcome: String, notes: String?): Boolean =
        history.any { it.id > newestBefore && it.type == "call" && it.outcome == outcome && it.by == userName && it.recordingId == null && it.notes.orEmpty().trim() == notes.orEmpty().trim() }
}
