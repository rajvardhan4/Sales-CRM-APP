package com.salespipeline.dialer.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** What the CRM sends, in the shape the screens need. Unknown or missing fields never crash the app. */
data class Choice(val key: String, val label: String)

data class User(val id: Long, val name: String, val email: String, val role: String) {
    val isAdmin: Boolean get() = role == "admin"
    val isManager: Boolean get() = role == "admin" || role == "manager"
    /** The server takes recordings only from managers and admins. */
    val canSendRecordings: Boolean get() = isManager
    val roleLabel: String get() = when (role) { "admin" -> "Admin"; "manager" -> "Manager"; else -> "Caller" }

    companion object { fun of(o: JSONObject) = User(o.getLong("id"), o.text("name") ?: "", o.text("email") ?: "", o.text("role") ?: "caller") }
}

data class Meta(
    val stages: List<Choice>, val outcomes: List<Choice>, val campaigns: List<Pair<Long, String>>, val users: List<Pair<Long, String>>,
    val aiEnabled: Boolean, val hotFrom: Int = 70, val warmFrom: Int = 40, val origin: String = "",
) {
    fun stage(key: String?) = label(stages, key)
    fun outcome(key: String?) = label(outcomes, key)
    /** Results that make sense for a phone call. */
    val callOutcomes: List<Choice> get() = outcomes.filter { it.key != "sent" && it.key != "replied" }

    private fun label(from: List<Choice>, key: String?) = from.firstOrNull { it.key == key }?.label ?: key.orEmpty().replace('_', ' ').replaceFirstChar(Char::uppercase)

    companion object {
        val NOT_REACHED = listOf("no_answer", "busy", "switched_off", "wrong_number")

        fun of(o: JSONObject) = Meta(
            o.list("stages") { Choice(it.getString("key"), it.getString("label")) },
            o.list("outcomes") { Choice(it.getString("key"), it.getString("label")) },
            o.list("campaigns") { it.getLong("id") to it.getString("name") },
            o.list("users") { it.getLong("id") to it.getString("name") },
            o.optBoolean("aiEnabled"), o.optJSONObject("scoreLevels")?.optInt("hot") ?: 70, o.optJSONObject("scoreLevels")?.optInt("warm") ?: 40, o.text("appOrigin").orEmpty(),
        )
    }
}

data class Lead(
    val id: Long, val name: String, val phone: String?, val email: String?, val website: String?, val company: String?, val campaign: String?,
    val platform: String?, val ad: String?, val form: String?, val stage: String, val ownerId: Long?, val owner: String?, val score: Int, val scoreLabel: String,
    val calls: Int, val messages: Int, val lastContact: Long?, val lastOutcome: String?, val followUp: Long?, val leadDate: Long?,
    /** "followup" or "not_connected", only in the Due now list. */
    val dueGroup: String?,
    val duplicate: Boolean = false, val adset: String? = null, val adCampaign: String? = null,
) {
    companion object {
        fun of(o: JSONObject) = Lead(
            o.getLong("id"), o.text("full_name") ?: "No name", o.text("phone"), o.text("email"), o.text("website"), o.text("company"), o.text("campaign_name"),
            o.text("platform"), o.text("ad_name"), o.text("form_name"), o.text("stage") ?: "new", o.number("owner_id"), o.text("owner_name"), o.optInt("score"), o.text("score_label") ?: "cold",
            o.optInt("call_count"), o.optInt("message_count"), o.time("last_contacted_at"), o.text("last_outcome"), o.time("next_followup_at"),
            o.time("lead_created_at") ?: o.time("created_at"), o.text("due_group"), o.number("duplicate_of") != null, o.text("adset_name"), o.text("source_campaign"),
        )
        fun page(o: JSONObject) = LeadList(o.list("leads", ::of), o.optInt("total"), o.optInt("due_total"))
    }
}

data class LeadList(val leads: List<Lead>, val total: Int, val dueTotal: Int = 0)

data class Activity(val id: Long, val type: String, val outcome: String?, val notes: String?, val via: String?, val at: Long?, val by: String?, val from: String?, val to: String?, val recordingId: Long?) {
    companion object {
        fun of(o: JSONObject): Activity {
            val meta = o.optJSONObject("meta")
            return Activity(o.getLong("id"), o.text("type") ?: "note", o.text("outcome"), o.text("notes"), o.text("via"), o.time("created_at"), o.text("user_name"), meta?.text("from"), meta?.text("to"), meta?.number("recording_id"))
        }
    }
}

data class LeadDetail(val lead: Lead, val answers: List<Pair<String, String>>, val reasons: List<Pair<Int, String>>, val activities: List<Activity>, val duplicates: List<Choice>) {
    companion object {
        fun of(o: JSONObject): LeadDetail {
            val answers = o.optJSONObject("answers")
            return LeadDetail(
                Lead.of(o), answers?.keys()?.asSequence()?.mapNotNull { k -> answers.text(k)?.let { k to it } }?.toList().orEmpty(),
                o.list("score_reasons") { it.optInt("points") to (it.text("text") ?: "") }, o.list("activities", Activity::of),
                o.list("duplicates") { Choice(it.getLong("id").toString(), it.text("full_name") ?: "No name") },
            )
        }
    }
}

data class Recording(
    val id: Long, val leadId: Long?, val leadName: String?, val phone: String?, val calledAt: Long?, val seconds: Int?, val status: String, val verdict: String?,
    val summary: String?, val error: String?, val audioGone: Boolean, val by: String?, val isTest: Boolean,
    // only on the detail page
    val transcript: String? = null, val original: String? = null, val points: List<String> = emptyList(), val objections: List<String> = emptyList(),
    val nextStep: String? = null, val interest: Int? = null, val logged: Boolean = false,
) {
    val working: Boolean get() = status in setOf("pending", "transcribing", "transcribed", "analyzing")

    companion object {
        fun of(o: JSONObject): Recording {
            val a = o.optJSONObject("analysis")
            return Recording(
                o.getLong("id"), o.number("lead_id"), o.text("lead_name"), o.text("phone_normalized") ?: o.text("phone"), o.time("called_at") ?: o.time("created_at"),
                o.number("duration_sec")?.toInt(), o.text("status") ?: "pending", o.text("verdict"), o.text("summary") ?: a?.text("summary"), o.text("error"),
                o.text("audio_deleted_at") != null, o.text("uploaded_by_name"), o.optBoolean("is_test"), o.text("transcript"), o.text("transcript_original"),
                a.words("key_points"), a.words("objections"), a?.text("next_step"), a?.number("interest")?.toInt(), o.number("activity_id") != null,
            )
        }

        fun verdictLabel(v: String?) = when (v) {
            "hot" -> "Hot"; "follow_up" -> "Follow up"; "not_interested" -> "Not interested"; "no_answer" -> "No conversation"
            "wrong_number" -> "Wrong number"; "unclear" -> "Unclear"; else -> null
        }
    }
}

data class TeamRow(val name: String, val calls: Int, val messages: Int, val talked: Int, val interested: Int, val meetings: Int, val leads: Int = 0) {
    companion object { fun of(o: JSONObject) = TeamRow(o.text("name") ?: "", o.optInt("calls"), o.optInt("messages"), o.optInt("connects"), o.optInt("interested"), o.optInt("meetings"), o.optInt("leads_touched")) }
}

data class SourceRow(val name: String, val leads: Int, val hot: Int, val contacted: Int, val qualified: Int, val won: Int, val score: Int = 0, val meetings: Int = 0, val junk: Int = 0) {
    companion object { fun of(o: JSONObject) = SourceRow(o.text("name") ?: "", o.optInt("leads"), o.optInt("hot"), o.optInt("contacted"), o.optInt("qualified"), o.optInt("won"), o.number("avg_score")?.toInt() ?: 0, o.optInt("meetings"), o.optInt("junk")) }
}

data class Dashboard(val due: Int, val untouched: Int, val hot: Int, val total: Int, val today: List<TeamRow>, val next: List<Lead>, val hotLeads: List<Lead>, val stages: List<Triple<String, String, Int>>,
    val dueTotal: Int, val called: Int, val messaged: Int, val wonPct: String, val perDay: List<Int>, val ads: List<SourceRow>) {
    companion object {
        fun of(o: JSONObject): Dashboard {
            val s = o.optJSONObject("summary") ?: JSONObject()
            return Dashboard(
                o.optInt("followupsTotal"), s.optInt("untouched"), s.optInt("hot_open"), s.optInt("total_leads"), o.list("today", TeamRow::of),
                o.list("followups", Lead::of), o.list("hot", Lead::of), s.list("by_stage") { Triple(it.getString("stage"), it.text("label") ?: "", it.optInt("count")) },
                o.optInt("dueTotal"), s.optInt("called"), s.optInt("messaged"), s.optString("conversion_rate_pct", "0"), o.list("perDay") { it.optInt("leads") }, o.list("ads", SourceRow::of),
            )
        }
    }
}

// ---- reading JSON without surprises ----
fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().ifEmpty { null }
fun JSONObject.number(key: String): Long? = if (isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }?.toLong()
fun JSONObject.time(key: String): Long? = text(key)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
fun <T> JSONObject.list(key: String, read: (JSONObject) -> T): List<T> = optJSONArray(key).objects().mapNotNull { runCatching { read(it) }.getOrNull() }
private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull()
private fun JSONObject?.words(key: String): List<String> = this?.optJSONArray(key)?.let { a -> List(a.length()) { a.optString(it).trim() }.filter(String::isNotEmpty) }.orEmpty()
