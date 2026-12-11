package com.salespipeline.dialer.sync

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.salespipeline.dialer.App
import com.salespipeline.dialer.core.CallFacts
import com.salespipeline.dialer.core.Outbox
import com.salespipeline.dialer.core.PhoneCheck
import com.salespipeline.dialer.core.Step
import com.salespipeline.dialer.core.User
import com.salespipeline.dialer.data.CallEntry
import com.salespipeline.dialer.data.CallStore
import com.salespipeline.dialer.data.Delivery
import com.salespipeline.dialer.data.SessionStore
import com.salespipeline.dialer.data.Stage
import com.salespipeline.dialer.net.CrmApi
import com.salespipeline.dialer.net.OfflineError
import com.salespipeline.dialer.net.ServerError
import com.salespipeline.dialer.net.SignedOutError
import com.salespipeline.dialer.phone.OwnRecordings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Which recording would be sent for this call, if any. */
fun CallEntry.source(all: List<CallEntry>): Outbox.Source? {
    val checked = all.map { it.checked() }
    return Outbox.source(phoneFile != null, phoneHeard, PhoneCheck.phoneRecording(checked), ownFile != null, ownFile?.silent == true, ownHeard, PhoneCheck.ownRecording(checked))
}

fun CallEntry.step(all: List<CallEntry>, user: User?): Step = Outbox.next(
    CallFacts(
        over = stage == Stage.DONE, keep = crm.keep, leadKnown = crm.leadId != null, leadSearched = crm.leadSearched, talkSec = talkSec,
        hasRecording = crm.copyPath != null || source(all) != null, canSendRecordings = user?.canSendRecordings == true, refused = crm.refused,
        resultChosen = crm.outcome != null, resultSent = crm.resultSent, recordingSent = crm.recordingId != null && crm.leadChecked,
    ),
)

/** Brings finished calls to the CRM, one after the other. Survives no internet, a closed app and a phone restart. */
class Sender(
    private val context: Context, private val calls: CallStore, private val sessions: SessionStore, private val api: CrmApi,
    private val packer: OwnRecordings, private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    /** The call that is being uploaded right now. */
    val sending = MutableStateFlow(0L)
    /** A call just ended and needs something from the user: the main screen opens it. */
    val attention = MutableStateFlow(0L)

    private fun mine(c: CallEntry) = sessions.current().let { it != null && c.crm.account == it.account }
    private fun step(c: CallEntry) = c.step(calls.calls.value, sessions.current()?.user)
    private fun change(id: Long, f: (Delivery) -> Delivery) = calls.update(id) { it.copy(crm = f(it.crm)) }

    /** Starts sending now, and makes sure Android tries again later if this does not finish. */
    fun kick() {
        if (sessions.current() == null || waiting().isEmpty()) return
        later()
        scope.launch { if (!run()) later() }
    }

    fun callEnded(id: Long) {
        scope.launch {
            val c = calls.get(id) ?: return@launch
            if (!mine(c)) return@launch
            if (waiting().isNotEmpty()) later()
            if (!run()) later()
            val now = calls.get(id) ?: return@launch
            if (step(now) in ASK) { attention.value = id; Notes.askResult(context) }
        }
    }

    private fun waiting() = calls.calls.value.filter { mine(it) && step(it) in AUTOMATIC }

    private fun later() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "send", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SendWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS).build(),
        )
    }

    /** Sends everything that can be sent. true = nothing is left to try again. */
    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            var clean = true
            val tried = HashSet<Pair<Long, Step>>()
            while (true) {
                val c = waiting().lastOrNull { (it.id to step(it)) !in tried } ?: break // oldest first
                tried += c.id to step(c)
                try {
                    advance(c)
                } catch (e: OfflineError) {
                    change(c.id) { it.copy(problem = "Waiting for internet") }
                    // Meanwhile bring the other recordings to safety: the phone could delete its own files.
                    waiting().filter { step(it) == Step.SEND_RECORDING && it.crm.recordingId == null }.forEach { w -> runCatching { prepare(w) } }
                    return@withLock false
                } catch (e: SignedOutError) {
                    return@withLock true // goes on after the next sign-in
                } catch (e: Exception) {
                    Log.w(TAG, "sending failed: ${e.javaClass.simpleName} ${(e as? ServerError)?.code ?: ""}")
                    change(c.id) { it.copy(problem = (e as? ServerError)?.message ?: "Could not send. It will be tried again.") }
                    clean = false
                }
            }
            clean
        }
    }

    private fun advance(c: CallEntry) {
        when (step(c)) {
            Step.FIND_LEAD -> api.findLead(c.number).let { l ->
                change(c.id) { it.copy(leadSearched = true, leadId = it.leadId ?: l?.id, leadName = it.leadName ?: l?.name, problem = null) }
                if (l == null) Notes.askResult(context) // found out later, for example when the internet came back
            }
            Step.SEND_RECORDING -> sendRecording(c)
            Step.SEND_RESULT -> sendResult(c)
            else -> {}
        }
    }

    // ---- recording ----

    private fun sendRecording(call: CallEntry) {
        var c = call
        if (c.crm.recordingId == null) {
            val (file, name) = try { prepare(c) } catch (e: IOException) {
                Log.w(TAG, "recording cannot be prepared: $e")
                change(c.id) { it.copy(refused = true, problem = "The recording could not be read. Please write the result.") }
                return
            }
            sending.value = c.id
            val sent = try {
                api.sendRecording(file, name, c.number, c.startedAt)
            } catch (e: ServerError) {
                when (e.code) {
                    403 -> { api.refresh(); throw e } // new token, or the role has changed: the next step is decided again
                    400, 413, 415 -> { change(c.id) { it.copy(refused = true, problem = "The CRM did not take the recording: ${e.message}") }; return }
                    else -> throw e
                }
            } finally { sending.value = 0 }
            change(c.id) { it.copy(recordingId = sent.recordingId, leadChecked = sent.leadId == it.leadId, status = "pending", sentAt = System.currentTimeMillis(), problem = null) }
            c = calls.get(c.id) ?: return
        }
        if (!c.crm.leadChecked) putOnLead(c)
        dropCopy(c.id)
    }

    /** The same number can be on two leads, or the CRM already had this recording: it belongs to the lead that was called. */
    private fun putOnLead(c: CallEntry) {
        val rid = c.crm.recordingId ?: return
        val want = c.crm.leadId ?: return
        try {
            val r = api.recording(rid)
            if (r.leadId != want && !r.logged) api.assignRecording(rid, want)
        } catch (e: ServerError) {
            if (e.code !in setOf(404, 409)) throw e // 409: already in another lead's history, 404: deleted in the CRM
        }
        change(c.id) { it.copy(leadChecked = true) }
    }

    /**
     * The file that is sent, under a name. The phone's recording is copied into the app first, so it cannot get lost
     * before it is sent; the phone's own file is never changed. Every new try sends the same bytes, so the CRM
     * recognises a recording that did arrive although its answer got lost.
     */
    private fun prepare(c: CallEntry): Pair<File, String> {
        c.crm.copyPath?.let { p -> File(p).takeIf { it.length() > 0 }?.let { return it to (c.crm.copyName ?: OWN_NAME) } }
        if (c.source(calls.calls.value) == Outbox.Source.APP) {
            val own = File(c.ownFile!!.path)
            if (own.length() == 0L) throw IOException("own file is gone")
            if (!Outbox.mustRepack(own.name, own.length())) return own to OWN_NAME.replace("m4a", own.extension)
            val small = File(calls.recordingsDir, "${c.id}.send.m4a")
            packer.repack(own, small)
            change(c.id) { it.copy(copyPath = small.path, copyName = OWN_NAME) }
            return small to OWN_NAME
        }
        val phone = c.phoneFile ?: throw IOException("no recording")
        val ending = phone.name.substringAfterLast('.', "m4a").lowercase()
        val copy = File(calls.recordingsDir, "${c.id}.send.$ending")
        copyWhenFinished(Uri.parse(phone.uri), copy)
        var file = copy
        var name = phone.name
        if (Outbox.mustRepack(phone.name, copy.length())) {
            val small = File(calls.recordingsDir, "${c.id}.small.m4a")
            // If this phone cannot read its own file, the original is still better than nothing: the CRM keeps the sound.
            if (runCatching { packer.repack(copy, small) }.onFailure { Log.w(TAG, "repack failed", it) }.isSuccess) {
                copy.delete(); file = small; name = phone.name.substringBeforeLast('.') + ".m4a"
            }
        }
        change(c.id) { it.copy(copyPath = file.path, copyName = name) }
        return file to name
    }

    /** The phone may still be writing the end of the file: copies until two copies have the same length. */
    private fun copyWhenFinished(from: Uri, to: File) {
        var before = -1L
        repeat(6) {
            val n = try {
                context.contentResolver.openInputStream(from)?.use { i -> to.outputStream().use(i::copyTo) } ?: throw IOException("cannot open")
            } catch (e: SecurityException) { throw IOException("no permission") }
            if (n > 0 && n == before) return
            before = n
            Thread.sleep(1500)
        }
        if (before <= 0) throw IOException("empty file")
    }

    private fun dropCopy(id: Long) {
        val c = calls.get(id) ?: return
        if (c.crm.recordingId == null || !c.crm.leadChecked) return
        val path = c.crm.copyPath ?: return
        change(id) { it.copy(copyPath = null, copyName = null) }
        File(path).delete()
    }

    // ---- result typed by the user ----

    private fun sendResult(c: CallEntry) {
        val user = sessions.current()?.user ?: return
        val lead = c.crm.leadId ?: return
        val outcome = c.crm.outcome ?: return
        val history = api.lead(lead).activities
        val before = c.crm.newestBefore
        if (before == null) change(c.id) { it.copy(newestBefore = history.maxOfOrNull { a -> a.id } ?: 0) }
        // Tried before without an answer: look first, so the call is not written twice.
        if (before == null || !Outbox.alreadyThere(history, before, user.name, outcome, c.crm.notes)) {
            try {
                api.logActivity(lead, "call", outcome, c.crm.notes, c.crm.followUp)
            } catch (e: ServerError) {
                if (e.code == 403) api.refresh()
                throw e
            }
        }
        change(c.id) { it.copy(resultSent = true, sentAt = System.currentTimeMillis(), problem = null) }
        dropUnused(c.id)
    }

    /** The call is in the CRM as a typed result, so a safe copy of the phone's recording is not needed any more. */
    private fun dropUnused(id: Long) {
        val path = calls.get(id)?.crm?.copyPath ?: return
        change(id) { it.copy(copyPath = null, copyName = null) }
        File(path).delete()
    }

    // ---- choices of the user ----

    /** Returns false when the call has moved on in the meantime (for example its recording was found and sent). */
    fun chooseResult(id: Long, outcome: String, notes: String?, followUp: Long?): Boolean {
        val c = calls.get(id) ?: return false
        if (step(c) != Step.ASK_RESULT) return false
        change(id) { if (it.recordingId != null) it else it.copy(outcome = outcome, notes = notes?.trim()?.ifEmpty { null }, followUp = followUp, problem = null) }
        kick()
        return true
    }

    fun linkLead(id: Long, leadId: Long, name: String) { change(id) { if (it.recordingId != null || it.resultSent) it else it.copy(leadId = leadId, leadName = name, keep = false, problem = null) }; kick() }

    fun keepHere(id: Long) { change(id) { if (it.recordingId != null || it.resultSent) it else it.copy(keep = true, problem = null) } }

    /** Asks the CRM how far transcript and AI result are. */
    suspend fun refreshStatus() = withContext(Dispatchers.IO) {
        val s = sessions.current() ?: return@withContext
        if (!s.user.canSendRecordings) return@withContext
        val open = calls.calls.value.filter { mine(it) && it.crm.recordingId != null && it.crm.status != "done" }.take(50)
        if (open.isEmpty()) return@withContext
        runCatching {
            val byId = api.recordings(limit = 100).first.associateBy { it.id }
            for (c in open) byId[c.crm.recordingId]?.let { r -> if (r.status != c.crm.status || r.verdict != c.crm.verdict) change(c.id) { it.copy(status = r.status, verdict = r.verdict) } }
        }
    }

    suspend fun followStatus() { while (true) { refreshStatus(); delay(10_000) } }

    companion object {
        private const val TAG = "SalesDialer"
        private const val OWN_NAME = "Sales Dialer call.m4a"
        val AUTOMATIC = setOf(Step.FIND_LEAD, Step.SEND_RECORDING, Step.SEND_RESULT)
        val ASK = setOf(Step.ASK_LEAD, Step.ASK_RESULT)
    }
}

/** Started by Android when there is internet again, also after a phone restart. */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if ((applicationContext as App).sender.run()) Result.success() else Result.retry()
}
