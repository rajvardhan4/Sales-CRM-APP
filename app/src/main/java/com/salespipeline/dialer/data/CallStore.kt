package com.salespipeline.dialer.data

import android.content.Context
import android.util.AtomicFile
import com.salespipeline.dialer.core.CheckedCall
import com.salespipeline.dialer.core.Heard
import com.salespipeline.dialer.core.number
import com.salespipeline.dialer.core.text
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Stage { CALLING, IN_CALL, SEARCHING, DONE }

/** A recording the phone made by itself. Only its address is kept; the file stays where it is. */
data class PhoneFile(val uri: String, val name: String, val folder: String, val durationMs: Long)

/** A recording this app made. The file is in the app's private storage. [detail] is technical: rate, channels, loudness. */
data class OwnFile(val path: String, val durationMs: Long, val silent: Boolean, val mode: String, val detail: String = "")

/** Why there is no recording by the app, in words for the user. */
enum class OwnProblem(val text: String) {
    RECORDER_OFF("The app recorder was off during this call. Open Check and start it again."),
    NOT_STARTED("Recording did not start in this mode. Open Check and try another mode."),
}

/** What has to reach the CRM for one call, and how far that is. */
data class Delivery(
    /** Server and user the call belongs to. Only this login may send it. null = made while signed out. */
    val account: String? = null,
    val leadId: Long? = null,
    val leadName: String? = null,
    val leadSearched: Boolean = false,
    /** Test call or personal call: stays on this phone. */
    val keep: Boolean = false,
    val test: Boolean = false,
    /** Safe copy of the phone's recording (or its .m4a version) with the name it is sent under. Removed after the CRM confirmed it. */
    val copyPath: String? = null,
    val copyName: String? = null,
    val recordingId: Long? = null,
    val leadChecked: Boolean = false,
    val status: String? = null,
    val verdict: String? = null,
    val refused: Boolean = false,
    val outcome: String? = null,
    val notes: String? = null,
    val followUp: Long? = null,
    /** Newest history entry of the lead before the first try to send the result. */
    val newestBefore: Long? = null,
    val resultSent: Boolean = false,
    val sentAt: Long = 0,
    /** Last problem, in words for the user. */
    val problem: String? = null,
)

data class CallEntry(
    val id: Long,
    val number: String,
    val startedAt: Long,
    val endedAt: Long = 0,
    val stage: Stage = Stage.CALLING,
    /** Seconds of talk from the phone's call log. null = the phone did not tell. 0 = not picked up. */
    val talkSec: Int? = null,
    val phoneFile: PhoneFile? = null,
    val phoneHeard: Heard? = null,
    val ownTried: Boolean = false,
    val ownFile: OwnFile? = null,
    val ownHeard: Heard? = null,
    val ownMode: String? = null,
    val ownProblem: OwnProblem? = null,
    /** What the phone answered when recording failed. Technical, for the report only. */
    val ownError: String? = null,
    val crm: Delivery = Delivery(),
) {
    val connected: Boolean get() = stage == Stage.DONE && (talkSec ?: 0) > 0

    fun checked() = CheckedCall(connected, phoneFile != null, phoneHeard, ownTried, ownFile != null, ownFile?.silent == true, ownHeard, ownFile?.mode ?: ownMode)
}

/** The list of calls made from this app, newest first. One small JSON file in private storage. */
class CallStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "calls.json"))
    val recordingsDir: File = File(context.filesDir, "recordings").apply { mkdirs() }
    private val state = MutableStateFlow(load())
    val calls: StateFlow<List<CallEntry>> = state.asStateFlow()

    fun get(id: Long): CallEntry? = state.value.firstOrNull { it.id == id }

    @Synchronized fun add(number: String, crm: Delivery = Delivery()): CallEntry {
        val now = System.currentTimeMillis()
        val entry = CallEntry(id = maxOf(now, (state.value.firstOrNull()?.id ?: 0) + 1), number = number, startedAt = now, crm = crm)
        save(listOf(entry) + state.value)
        return entry
    }

    @Synchronized fun update(id: Long, change: (CallEntry) -> CallEntry) =
        save(state.value.map { if (it.id == id) change(it) else it })

    /** Removes the call and the app's own recording of it. The phone's recording is never touched. */
    @Synchronized fun delete(id: Long) {
        get(id)?.let(::deleteFiles)
        save(state.value.filter { it.id != id })
    }

    private fun deleteFiles(c: CallEntry) {
        c.ownFile?.let { File(it.path).delete() }
        c.crm.copyPath?.let { File(it).delete() }
    }

    /**
     * Keeps the phone tidy. Only calls that are finished for good are touched: confirmed by the CRM, or meant to stay here.
     * The app's own recordings of sent calls go after a week, the list entries after a month.
     */
    @Synchronized fun tidy(now: Long = System.currentTimeMillis()) {
        fun old(c: CallEntry, days: Int) = now - maxOf(c.startedAt, c.crm.sentAt) > days * 86_400_000L
        val sent = { c: CallEntry -> (c.crm.recordingId != null && c.crm.leadChecked) || c.crm.resultSent }
        val (gone, stay) = state.value.partition { (sent(it) || it.crm.keep) && old(it, 30) }
        gone.forEach(::deleteFiles)
        val list = stay.map { c ->
            if (sent(c) && c.ownFile != null && old(c, 7)) { File(c.ownFile.path).delete(); c.copy(ownFile = null) } else c
        }
        if (list != state.value) save(list)
    }

    /** After a logout: calls of this login that the CRM already has. Unsent ones stay until the same person signs in again. */
    @Synchronized fun forgetSent(account: String) {
        val (gone, stay) = state.value.partition { it.crm.account == account && ((it.crm.recordingId != null && it.crm.leadChecked) || it.crm.resultSent) }
        gone.forEach(::deleteFiles)
        save(stay)
    }

    private fun save(list: List<CallEntry>) {
        state.value = list
        val out = file.startWrite()
        try {
            out.write(JSONArray(list.map(::toJson)).toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    private fun load(): List<CallEntry> = runCatching {
        val array = JSONArray(String(file.readFully()))
        List(array.length()) { fromJson(array.getJSONObject(it)) }
            // The app was closed in the middle of a call: the call is over, "search again" still works.
            .map { if (it.stage == Stage.DONE) it else it.copy(stage = Stage.DONE, endedAt = if (it.endedAt > 0) it.endedAt else it.startedAt) }
    }.getOrDefault(emptyList())

    private fun toJson(c: CallEntry) = JSONObject().apply {
        put("id", c.id); put("number", c.number); put("startedAt", c.startedAt); put("endedAt", c.endedAt); put("stage", c.stage.name)
        putOpt("talkSec", c.talkSec)
        c.phoneFile?.let { put("phoneFile", JSONObject().put("uri", it.uri).put("name", it.name).put("folder", it.folder).put("ms", it.durationMs)) }
        putOpt("phoneHeard", c.phoneHeard?.name)
        put("ownTried", c.ownTried)
        c.ownFile?.let { put("ownFile", JSONObject().put("path", it.path).put("ms", it.durationMs).put("silent", it.silent).put("mode", it.mode).put("detail", it.detail)) }
        putOpt("ownHeard", c.ownHeard?.name); putOpt("ownMode", c.ownMode)
        putOpt("ownProblem", c.ownProblem?.name); putOpt("ownErrorDetail", c.ownError)
        put("crm", crmToJson(c.crm))
    }

    private fun fromJson(o: JSONObject) = CallEntry(
        id = o.getLong("id"), number = o.getString("number"), startedAt = o.getLong("startedAt"), endedAt = o.optLong("endedAt"),
        stage = Stage.valueOf(o.getString("stage")),
        talkSec = if (o.has("talkSec")) o.getInt("talkSec") else null,
        phoneFile = o.optJSONObject("phoneFile")?.let { PhoneFile(it.getString("uri"), it.getString("name"), it.getString("folder"), it.getLong("ms")) },
        phoneHeard = Heard.of(o.optString("phoneHeard")),
        ownTried = o.optBoolean("ownTried"),
        ownFile = o.optJSONObject("ownFile")?.let { OwnFile(it.getString("path"), it.getLong("ms"), it.getBoolean("silent"), it.getString("mode"), it.optString("detail")) },
        ownHeard = Heard.of(o.optString("ownHeard")),
        ownMode = o.optString("ownMode").ifEmpty { null },
        ownProblem = OwnProblem.entries.firstOrNull { it.name == o.optString("ownProblem") },
        ownError = o.optString("ownErrorDetail").ifEmpty { null },
        // Calls from the test version (0.1) were test calls.
        crm = o.optJSONObject("crm")?.let(::crmFromJson) ?: Delivery(keep = true, test = true),
    )

    private fun crmToJson(d: Delivery) = JSONObject().apply {
        putOpt("account", d.account); putOpt("leadId", d.leadId); putOpt("leadName", d.leadName); put("leadSearched", d.leadSearched)
        put("keep", d.keep); put("test", d.test); putOpt("copyPath", d.copyPath); putOpt("copyName", d.copyName)
        putOpt("recordingId", d.recordingId); put("leadChecked", d.leadChecked); putOpt("status", d.status); putOpt("verdict", d.verdict); put("refused", d.refused)
        putOpt("outcome", d.outcome); putOpt("notes", d.notes); putOpt("followUp", d.followUp); putOpt("newestBefore", d.newestBefore)
        put("resultSent", d.resultSent); put("sentAt", d.sentAt); putOpt("problem", d.problem)
    }

    private fun crmFromJson(o: JSONObject) = Delivery(
        o.text("account"), o.number("leadId"), o.text("leadName"), o.optBoolean("leadSearched"), o.optBoolean("keep"), o.optBoolean("test"),
        o.text("copyPath"), o.text("copyName"), o.number("recordingId"), o.optBoolean("leadChecked"), o.text("status"), o.text("verdict"), o.optBoolean("refused"),
        o.text("outcome"), o.text("notes"), o.number("followUp"), o.number("newestBefore"), o.optBoolean("resultSent"), o.optLong("sentAt"), o.text("problem"),
    )
}
