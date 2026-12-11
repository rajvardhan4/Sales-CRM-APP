package com.salespipeline.dialer

import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.Address
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Everything here is made up: names, numbers, answers. */
class CrmTest {
    private val f = CallFacts(over = true, keep = false, leadKnown = true, leadSearched = false, talkSec = 30, hasRecording = true, canSendRecordings = true, refused = false, resultChosen = false, resultSent = false, recordingSent = false)

    @Test fun `a call goes to the CRM as a recording or as a result, never both`() {
        assertEquals(Step.SEND_RECORDING, Outbox.next(f))
        assertEquals(Step.SEND_RESULT, Outbox.next(f.copy(resultChosen = true)))
        assertEquals(Step.DONE, Outbox.next(f.copy(recordingSent = true, resultChosen = true)))
        assertEquals(Step.DONE, Outbox.next(f.copy(resultSent = true)))
    }

    @Test fun `without a usable recording the user is asked`() {
        assertEquals(Step.ASK_RESULT, Outbox.next(f.copy(hasRecording = false)))
        assertEquals(Step.ASK_RESULT, Outbox.next(f.copy(canSendRecordings = false)))
        assertEquals(Step.ASK_RESULT, Outbox.next(f.copy(refused = true)))
        assertEquals(Step.ASK_RESULT, Outbox.next(f.copy(talkSec = 0)))
        assertEquals(Step.SEND_RECORDING, Outbox.next(f.copy(talkSec = null)))
    }

    @Test fun `test, running and unknown calls are not sent`() {
        assertEquals(Step.KEEP, Outbox.next(f.copy(keep = true)))
        assertEquals(Step.WAIT, Outbox.next(f.copy(over = false)))
        assertEquals(Step.FIND_LEAD, Outbox.next(f.copy(leadKnown = false)))
        assertEquals(Step.ASK_LEAD, Outbox.next(f.copy(leadKnown = false, leadSearched = true)))
    }

    @Test fun `the better recording is sent`() {
        fun s(phone: Boolean, own: Boolean, phoneWay: Result = Result.NOT_TESTED, ownWay: Result = Result.NOT_TESTED, silent: Boolean = false) = Outbox.source(phone, null, phoneWay, own, silent, null, ownWay)
        assertEquals(Outbox.Source.PHONE, s(true, true))
        assertEquals(Outbox.Source.APP, s(true, true, Result.ONE_SIDE, Result.WORKS))
        assertEquals(Outbox.Source.PHONE, s(true, true, Result.ONE_SIDE, Result.ONE_SIDE))
        assertEquals(Outbox.Source.APP, s(false, true))
        assertNull(s(false, true, silent = true))
        assertNull(s(false, false))
    }

    @Test fun `a result that did arrive is recognised`() {
        fun a(id: Long, outcome: String = "busy", by: String = "Asha", notes: String? = "later", rec: Long? = null) = Activity(id, "call", outcome, notes, "web", 0, by, null, null, rec)
        assertTrue(Outbox.alreadyThere(listOf(a(11)), 10, "Asha", "busy", "later "))
        assertFalse(Outbox.alreadyThere(listOf(a(10)), 10, "Asha", "busy", "later"))
        assertFalse(Outbox.alreadyThere(listOf(a(11, by = "Ravi")), 10, "Asha", "busy", "later"))
        assertFalse(Outbox.alreadyThere(listOf(a(11, rec = 5)), 10, "Asha", "busy", "later"))
    }

    @Test fun `only safe addresses are accepted`() {
        assertEquals("https://crm.example.com", Address.clean(" crm.example.com/#/leads ", false))
        assertEquals("https://crm.example.com:8443", Address.clean("https://CRM.example.com:8443/", false))
        assertNull(Address.clean("http://crm.example.com", true))
        assertNull(Address.clean("http://10.0.2.2:3100", false))
        assertEquals("http://10.0.2.2:3100", Address.clean("http://10.0.2.2:3100", true))
        assertNull(Address.clean("https://user:pw@crm.example.com", false))
        assertNull(Address.clean("javascript:alert(1)", false))
        assertNull(Address.clean("", false))
    }

    @Test fun `answers are split into rows with leads`() {
        val l = Answer.lines("**Call first**\n• #12 Asha Test\n  Hot, waiting 2 days\n• Follow up soon\n\nThat is all.")
        assertEquals(listOf(AnswerLine.Kind.TITLE, AnswerLine.Kind.ROW, AnswerLine.Kind.DETAIL, AnswerLine.Kind.ROW, AnswerLine.Kind.TEXT), l.map { it.kind })
        assertEquals(12L, l[1].leadId); assertEquals("Asha Test", l[1].text); assertNull(l[3].leadId)
    }

    @Test fun `missing fields do not break a lead`() {
        val l = Lead.of(JSONObject("""{"id":5,"full_name":null,"phone":"+919000000001","score":70,"score_label":"hot"}"""))
        assertEquals("No name", l.name); assertNull(l.followUp); assertEquals("new", l.stage)
        val p = Lead.page(JSONObject("""{"leads":[{"id":1},{"nonsense":true}],"total":2}"""))
        assertEquals(1, p.leads.size)
    }

    @Test fun `follow-ups are at eleven`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.of(2026, 12, 31, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val tomorrow = Times.followUps(now, zone).first { it.first == "Tomorrow" }.second
        assertEquals("2027-01-01T05:30:00Z", Times.iso(tomorrow))
        assertEquals("Tomorrow, 11:00 AM", Times.show(tomorrow, now, zone).replace(' ', ' ').replace("am", "AM"))
    }

    private fun file(name: String, at: Long, uri: String = name) = AudioCandidate(uri, name, "Recordings/Call/", at, 50_000, 30_000)
    private fun best(files: List<AudioCandidate>, next: Long? = null, taken: Set<String> = emptySet()) = RecordingMatcher.best(files, "9000000001", 1000, 1040, 30, next, taken)?.name

    @Test fun `recordings of other calls are never used`() {
        assertEquals("a.m4a", best(listOf(file("a.m4a", 1041), file("b.m4a", 1100)), next = 1060))
        assertNull(best(listOf(file("b.m4a", 1100)), next = 1060))
        assertNull(best(listOf(file("a.m4a", 1041)), taken = setOf("a.m4a")))
        assertNull(best(listOf(file("Call 9000000002.m4a", 1041))))
        assertEquals("Asha_261211101500.m4a", best(listOf(file("Asha_261211101500.m4a", 1041))))
    }
}
