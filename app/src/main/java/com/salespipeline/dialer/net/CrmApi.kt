package com.salespipeline.dialer.net

import com.salespipeline.dialer.BuildConfig
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.data.Session
import com.salespipeline.dialer.data.SessionStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** Something went wrong while talking to the CRM. The message is written for the user. */
sealed class ApiError(message: String) : Exception(message)
class OfflineError : ApiError("No connection to the CRM. Check the internet and try again.")
class SignedOutError : ApiError("Please sign in again.")
class ServerError(val code: Int, message: String) : ApiError(message)

/**
 * The CRM's existing web API. All calls block: use a background thread. HTTPS only, the session cookie goes to the one
 * server the user signed in to, and redirects are not followed.
 */
class CrmApi(private val sessions: SessionStore) {

    // ---- signing in ----

    fun login(address: String, email: String, password: String) {
        val server = Address.clean(address, BuildConfig.LOCAL_HTTP) ?: throw ServerError(0, "Check the CRM address. It starts with https://")
        var cookie: String? = null
        send(server, "POST", "/auth/login", null, null, json(JSONObject().put("email", email.trim()).put("password", password))) { c ->
            cookie = c.headerFields.entries.firstOrNull { it.key.equals("Set-Cookie", true) }?.value.orEmpty().map { it.substringBefore(';').trim() }.firstOrNull { COOKIE.matches(it) }
        }
        val sid = cookie ?: throw ServerError(0, "This address is not your CRM.")
        sessions.save(server, sid, send(server, "GET", "/auth/me", sid, null, null))
    }

    /** New CSRF token, role and lists. */
    fun refresh() {
        val s = need()
        val me = call("GET", "/auth/me")
        if (sessions.current()?.cookie == s.cookie) sessions.save(s.server, s.cookie, me)
    }

    fun logout() {
        runCatching { call("POST", "/auth/logout", JSONObject()) }
        sessions.clear()
    }

    // ---- reading ----

    fun dashboard() = Dashboard.of(call("GET", "/dashboard"))
    fun leads(filter: Map<String, String?>, offset: Int = 0, limit: Int = 40) = Lead.page(call("GET", "/leads" + query(filter + mapOf("limit" to "$limit", "offset" to "$offset"))))
    fun lead(id: Long) = LeadDetail.of(call("GET", "/leads/$id"))
    fun recordings(filter: String? = null, leadId: Long? = null, offset: Int = 0, limit: Int = 50): Pair<List<Recording>, Int> =
        call("GET", "/calls/recordings" + query(mapOf("filter" to filter, "lead_id" to leadId?.toString(), "limit" to "$limit", "offset" to "$offset"))).let { it.list("recordings", Recording::of) to it.optInt("total") }
    fun recording(id: Long) = Recording.of(call("GET", "/calls/recordings/$id"))
    fun reports(groupBy: String, from: String?, to: String?, campaign: String? = null): Pair<List<TeamRow>, List<SourceRow>> =
        call("GET", "/reports" + query(mapOf("group_by" to groupBy, "from" to from, "to" to to, "campaign_id" to campaign))).let { it.list("team", TeamRow::of) to it.list("rows", SourceRow::of) }

    fun findLead(number: String): Lead? {
        val digits = PhoneNumbers.digits(number).takeLast(10)
        if (digits.length < 8) return null
        return leads(mapOf("q" to digits), limit = 20).leads.filter { PhoneNumbers.same(it.phone.orEmpty(), number) }.minWithOrNull(compareBy({ it.duplicate }, { it.id }))
    }

    /** Saves the sound of a recording to [into]. */
    fun audio(id: Long, into: File) {
        val s = need()
        val c = open(s.server, "GET", "/calls/recordings/$id/audio", s.cookie, null)
        try {
            check(c) { if (it == 401) signedOut(s) }
            io { c.inputStream.use { i -> into.outputStream().use(i::copyTo) } }
        } finally { c.disconnect() }
    }

    // ---- writing ----

    fun logActivity(leadId: Long, type: String, outcome: String?, notes: String?, followUp: Long?) {
        val b = JSONObject().put("type", type)
        if (outcome != null) b.put("outcome", outcome)
        if (!notes.isNullOrBlank()) b.put("notes", notes.trim().take(5000))
        if (followUp != null) b.put("next_followup_at", Times.iso(followUp))
        call("POST", "/leads/$leadId/activities", b)
    }

    /** [change] as the API takes it: stage, next_followup_at (null clears it), owner_id. */
    fun updateLead(id: Long, change: Map<String, Any?>) { call("PATCH", "/leads/$id", JSONObject().apply { change.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }) }

    fun createLead(name: String, phone: String): Long = call("POST", "/leads", JSONObject().put("full_name", name.trim()).put("phone", phone)).getLong("id")
    fun assignRecording(id: Long, leadId: Long) = Recording.of(call("PATCH", "/calls/recordings/$id", JSONObject().put("lead_id", leadId)))
    fun retryRecording(id: Long) = Recording.of(call("POST", "/calls/recordings/$id/retry", JSONObject()))

    fun ask(messages: List<Pair<String, String>>): String =
        call("POST", "/ai/ask", JSONObject().put("messages", JSONArray(messages.map { JSONObject().put("role", it.first).put("content", it.second) })), timeoutMs = 120_000).text("answer") ?: "No answer."

    class Sent(val recordingId: Long, val duplicate: Boolean, val leadId: Long?)

    fun sendRecording(file: File, name: String, phone: String, startedAt: Long): Sent {
        val mark = "----dialer${UUID.randomUUID()}"
        fun field(key: String, value: String) = "--$mark\r\nContent-Disposition: form-data; name=\"$key\"\r\n\r\n$value\r\n"
        val safe = name.map { if (it == '"' || it == '\\' || it < ' ') '_' else it }.joinToString("")
        val head = (field("phone", phone) + field("modified", "[$startedAt]") +
            "--$mark\r\nContent-Disposition: form-data; name=\"files\"; filename=\"$safe\"\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray()
        val tail = "\r\n--$mark--\r\n".toByteArray()
        val s = need()
        val answer = try {
            send(s.server, "POST", "/calls/recordings", s.cookie, s.csrf, Body("multipart/form-data; boundary=$mark", head.size + file.length() + tail.size) { out ->
                out.write(head); file.inputStream().use { it.copyTo(out, 1 shl 16) }; out.write(tail)
            }, 180_000)
        } catch (e: ServerError) { if (e.code == 401) signedOut(s); throw e }
        val r = answer.optJSONArray("results")?.optJSONObject(0) ?: throw ServerError(502, "The CRM gave no answer for this recording.")
        return when (r.text("status")) {
            "created" -> Sent(r.getLong("id"), false, r.optJSONObject("lead")?.number("id"))
            "duplicate" -> Sent(r.getLong("id"), true, null)
            else -> throw ServerError(500, r.text("error") ?: "The CRM could not save the recording.")
        }
    }

    // ---- pages of managers and admins ----

    /** Any page of the API. A list comes back as "items". */
    fun get(path: String, q: Map<String, String?> = emptyMap()): JSONObject = call("GET", path + query(q))
    fun items(path: String): List<JSONObject> = get(path).list("items") { it }
    fun write(method: String, path: String, vararg body: Pair<String, Any?>): JSONObject =
        call(method, path, if (method == "DELETE") null else JSONObject().apply { body.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }, 60_000)

    /** A file chosen by the user, sent with a few form fields. */
    fun upload(path: String, key: String, files: List<Pair<String, ByteArray>>, vararg fields: Pair<String, String>): JSONObject {
        val mark = "----dialer${UUID.randomUUID()}"
        val parts = ArrayList<ByteArray>()
        fields.forEach { (k, v) -> parts += "--$mark\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray() }
        files.forEach { (name, data) ->
            val safe = name.map { if (it == '"' || it == '\\' || it < ' ') '_' else it }.joinToString("")
            parts += "--$mark\r\nContent-Disposition: form-data; name=\"$key\"; filename=\"$safe\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray()
            parts += data; parts += "\r\n".toByteArray()
        }
        parts += "--$mark--\r\n".toByteArray()
        val s = need()
        return try { send(s.server, "POST", path, s.cookie, s.csrf, Body("multipart/form-data; boundary=$mark", parts.sumOf { it.size.toLong() }) { out -> parts.forEach(out::write) }, 180_000) }
        catch (e: ServerError) { if (e.code == 401) signedOut(s); throw e }
    }

    /** The lead list as a CSV file, with the filters of the list. */
    fun exportLeads(q: Map<String, String?>, out: java.io.OutputStream) {
        val s = need()
        val c = open(s.server, "GET", "/leads/export.csv" + query(q), s.cookie, null, 120_000)
        try { check(c) { if (it == 401) signedOut(s) }; io { c.inputStream.use { it.copyTo(out) } } } finally { c.disconnect() }
    }

    /** Before signing in: a reset link goes to the admin's mailbox. */
    fun forgot(address: String, login: String) {
        val server = Address.clean(address, BuildConfig.LOCAL_HTTP) ?: throw ServerError(0, "Check the CRM address. It starts with https://")
        send(server, "POST", "/auth/forgot", null, null, json(JSONObject().put("login", login.trim())))
    }

    // ---- plumbing ----

    private class Body(val type: String, val length: Long, val write: (java.io.OutputStream) -> Unit)

    private fun json(o: JSONObject) = o.toString().toByteArray().let { b -> Body("application/json", b.size.toLong()) { it.write(b) } }
    private fun need(): Session = sessions.current() ?: throw SignedOutError()

    /** The server no longer knows this session. Only forgets it if nobody signed in again in the meantime. */
    private fun signedOut(s: Session): Nothing {
        if (sessions.current()?.cookie == s.cookie) sessions.clear("You were signed out. Please sign in again.")
        throw SignedOutError()
    }

    private fun call(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 30_000): JSONObject {
        val s = need()
        return try {
            send(s.server, method, path, s.cookie, s.csrf, body?.let(::json), timeoutMs)
        } catch (e: ServerError) { if (e.code == 401) signedOut(s) else throw e }
    }

    private fun send(server: String, method: String, path: String, cookie: String?, csrf: String?, body: Body?, timeoutMs: Int = 30_000, seen: (HttpURLConnection) -> Unit = {}): JSONObject {
        val c = open(server, method, path, cookie, if (method == "GET") null else csrf, timeoutMs)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", body.type)
                c.setFixedLengthStreamingMode(body.length)
                // A server that refuses early closes the connection while we still write: its answer says why.
                try { c.outputStream.use(body.write) } catch (e: IOException) { if (runCatching { c.responseCode }.getOrDefault(-1) < 400) throw OfflineError() }
            }
            check(c) {}
            seen(c)
            val text = io { c.inputStream.use { it.readText() } }
            return runCatching { if (text.startsWith("[")) JSONObject().put("items", JSONArray(text)) else JSONObject(text) }.getOrElse { throw ServerError(0, "This address is not your CRM.") }
        } finally { c.disconnect() }
    }

    private fun open(server: String, method: String, path: String, cookie: String?, csrf: String?, timeoutMs: Int = 60_000) = (URL("$server/api$path").openConnection() as HttpURLConnection).apply {
        requestMethod = method
        instanceFollowRedirects = false
        connectTimeout = 15_000
        readTimeout = timeoutMs
        useCaches = false
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "SalesDialer/${BuildConfig.VERSION_NAME}")
        if (cookie != null) setRequestProperty("Cookie", cookie)
        if (csrf != null) setRequestProperty("X-CSRF-Token", csrf)
    }

    private fun check(c: HttpURLConnection, onError: (Int) -> Unit) {
        val code = io { c.responseCode }
        if (code in 200..299) return
        onError(code)
        if (code in 300..399) throw ServerError(code, "The CRM address has changed. Check the address.")
        val text = runCatching { c.errorStream?.use { it.readText() } }.getOrNull().orEmpty()
        throw ServerError(code, runCatching { JSONObject(text).text("error") }.getOrNull() ?: when (code) {
            429 -> "Too many requests. Wait a minute and try again."
            in 500..599 -> "The CRM is not working right now. Try again in a few minutes."
            else -> "The CRM did not accept this ($code)."
        })
    }

    private fun InputStream.readText(): String = readBytes().toString(Charsets.UTF_8)
    private fun <T> io(work: () -> T): T = try { work() } catch (e: IOException) { throw OfflineError() }

    private fun query(q: Map<String, String?>): String = q.filterValues { !it.isNullOrEmpty() }.entries.joinToString("&", "?") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }.takeIf { it != "?" }.orEmpty()

    private companion object { val COOKIE = Regex("""(__Host-)?crm_sid=[A-Za-z0-9_%-]{20,200}""") }
}

/** The address typed at login. */
object Address {
    /** "crm.example.com/#/leads" → "https://crm.example.com". null when it is not a safe web address. Plain http only for the emulator's host in test builds. */
    fun clean(text: String, localHttp: Boolean): String? {
        val t = text.trim().let { if ("://" in it) it else "https://$it" }
        val u = runCatching { URI(t) }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (u.userInfo != null || ('.' !in host)) return null
        val port = if (u.port > 0) ":${u.port}" else ""
        return when {
            u.scheme.equals("https", true) -> "https://$host$port"
            u.scheme.equals("http", true) && localHttp && host == "10.0.2.2" -> "http://$host$port"
            else -> null
        }
    }
}
