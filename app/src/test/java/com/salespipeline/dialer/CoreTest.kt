package com.salespipeline.dialer

import com.salespipeline.dialer.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.security.KeyPairGenerator
import kotlin.concurrent.thread
import kotlin.math.sin

class CoreTest {
    // ---- numbers (made up) ----
    @Test fun `numbers are cleaned and compared`() {
        assertEquals("+919000000001", PhoneNumbers.clean(" +91 90000-00001 "))
        assertTrue(PhoneNumbers.same("+919000000001", "09000000001"))
        assertFalse(PhoneNumbers.same("9000000001", "9000000002"))
        assertFalse(PhoneNumbers.same("", ""))
        assertEquals("90000 00001", PhoneNumbers.pretty("9000000001"))
        assertEquals("+91 90000 00001", PhoneNumbers.pretty("+919000000001"))
    }

    @Test fun `service codes are never callable as codes`() {
        assertEquals("21", PhoneNumbers.clean("**21#"))
        assertFalse(PhoneNumbers.isCallable("**21#"))
        assertFalse(PhoneNumbers.isCallable(""))
        assertTrue(PhoneNumbers.isCallable("9000000001"))
        assertFalse(PhoneNumbers.isCallable("1".repeat(16)))
    }

    // ---- finding the phone's recording ----
    private val start = 1_000_000L
    private val end = start + 40
    private fun f(name: String, folder: String, at: Long = end + 1, ms: Long = 30_000, size: Long = 50_000) =
        AudioCandidate("content://$name", name, folder, at, size, ms)

    private fun best(vararg files: AudioCandidate) = RecordingMatcher.best(files.toList(), "+919000000001", start, end, 30)?.name

    @Test fun `samsung style recording is found`() =
        assertEquals("Call recording Asha_261211_101500.m4a", best(f("Call recording Asha_261211_101500.m4a", "Recordings/Call/")))

    @Test fun `file with the number wins over another call file`() =
        assertEquals("9000000001_1.mp3", best(f("x.mp3", "Recordings/Call/"), f("9000000001_1.mp3", "Music/Recordings/Call Recordings/")))

    @Test fun `old, empty and chat files are ignored`() {
        assertNull(best(f("a.m4a", "Recordings/Call/", at = start - 60)))
        assertNull(best(f("a.m4a", "Recordings/Call/", at = end + 600)))
        assertNull(best(f("a.m4a", "Recordings/Call/", size = 0)))
        assertNull(best(f("AUD-1.opus", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/")))
        assertNull(best(f("song.mp3", "Download/")))
    }

    @Test fun `a much longer file is not this call`() =
        assertNull(best(f("Voice 1.m4a", "Recordings/Voice Recorder/", ms = 600_000)))

    // ---- sound ----
    private fun tone(frames: Int, channels: Int, loud: (Int) -> Int) = ByteArray(frames * channels * 2).also { b ->
        for (i in 0 until frames) for (c in 0 until channels) {
            val v = (sin(i / 5.0) * loud(c)).toInt()
            b[(i * channels + c) * 2] = v.toByte(); b[(i * channels + c) * 2 + 1] = (v shr 8).toByte()
        }
    }

    @Test fun `wav file has a correct header and length`() {
        val file = File.createTempFile("tone", ".wav")
        WavWriter(file, 16000, 1).use { w -> w.write(tone(16000, 1) { 9000 }); assertEquals(1000, w.durationMs) }
        val b = file.readBytes()
        assertEquals(44 + 32000, b.size)
        assertEquals("RIFF", String(b, 0, 4)); assertEquals("data", String(b, 36, 4))
        javax.sound.sampled.AudioSystem.getAudioInputStream(file).use {
            assertEquals(16000f, it.format.sampleRate, 0f); assertEquals(16000L, it.frameLength)
        }
        file.delete()
    }

    @Test fun `silence is noticed, also on one side only`() {
        assertTrue(LevelMeter(1).apply { add(ByteArray(3200)) }.isSilent)
        val m = LevelMeter(2).apply { add(tone(8000, 2) { if (it == 0) 8000 else 0 }) }
        assertFalse(m.isSilent)
        assertTrue(m.peakOf(0) > 7000); assertEquals(0, m.peakOf(1))
        assertTrue(m.db()[0] > -20); assertEquals(-120, m.db()[1])
    }

    // ---- secret handshake between app and recorder ----
    private fun shake(appKey: String, recorderKey: String): Pair<Throwable?, Throwable?> {
        val a = PipedInputStream(); val aOut = PipedOutputStream(a)
        val b = PipedInputStream(); val bOut = PipedOutputStream(b)
        var recorder: Throwable? = null
        val t = thread { recorder = runCatching { Handshake.asRecorder(recorderKey, DataInputStream(a), DataOutputStream(bOut)) }.exceptionOrNull(); bOut.close() }
        val app = runCatching { Handshake.asApp(appKey, DataInputStream(b), DataOutputStream(aOut)) }.exceptionOrNull()
        t.join(3000)
        return app to recorder
    }

    @Test fun `handshake works only with the same key`() {
        val key = Handshake.newKey()
        assertEquals(64, key.length)
        assertEquals(null to null, shake(key, key))
        val (app, recorder) = shake(key, Handshake.newKey())
        assertTrue(app is IOException); assertTrue(recorder is IOException)
    }

    @Test fun `certificate is valid`() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val cert = SelfSignedCert.create(pair, "Sales Dialer")
        cert.verify(pair.public); cert.checkValidity()
        assertEquals("CN=Sales Dialer", cert.subjectX500Principal.name)
    }

    // ---- verdict ----
    private fun call(found: Boolean = false, heard: Heard? = null, tried: Boolean = false, made: Boolean = false, silent: Boolean = false, own: Heard? = null, connected: Boolean = true, mode: String = "Standard") =
        CheckedCall(connected, found, heard, tried, made, silent, own, mode)

    @Test fun `verdict follows the newest connected call`() {
        assertEquals(Result.NOT_TESTED, PhoneCheck.phoneRecording(listOf(call(connected = false))))
        assertEquals(Result.NOT_FOUND, PhoneCheck.phoneRecording(listOf(call(), call(found = true, heard = Heard.BOTH))))
        assertEquals(Result.WORKS, PhoneCheck.phoneRecording(listOf(call(found = true, heard = Heard.BOTH), call())))
        assertEquals(Result.NEEDS_ANSWER, PhoneCheck.phoneRecording(listOf(call(found = true))))
        assertEquals(Result.ONE_SIDE, PhoneCheck.ownRecording(listOf(call(tried = true, made = true, own = Heard.ONLY_ME))))
        assertEquals(Result.SILENT, PhoneCheck.ownRecording(listOf(call(tried = true, made = true, silent = true))))
        assertEquals(Result.FAILED, PhoneCheck.ownRecording(listOf(call(tried = true))))
        assertEquals(Result.NOT_TESTED, PhoneCheck.ownRecording(listOf(call())))
    }

    @Test fun `daily calls that nobody rated keep the last answer`() {
        assertEquals(Result.WORKS, PhoneCheck.phoneRecording(listOf(call(found = true), call(connected = false), call(found = true, heard = Heard.BOTH))))
        assertEquals(Result.WORKS, PhoneCheck.ownRecording(listOf(call(tried = true, made = true), call(tried = true, made = true, own = Heard.BOTH))))
        // Another mode, or a silent file, is a new question.
        assertEquals(Result.NEEDS_ANSWER, PhoneCheck.ownRecording(listOf(call(tried = true, made = true, mode = "Stereo"), call(tried = true, made = true, own = Heard.BOTH))))
        assertEquals(Result.SILENT, PhoneCheck.ownRecording(listOf(call(tried = true, made = true, silent = true), call(tried = true, made = true, own = Heard.BOTH))))
    }

    @Test fun `dialer says before a call whether it will be recorded`() {
        fun r(p: Result, o: Result, running: Boolean, wanted: Boolean = running, supported: Boolean = true) = PhoneCheck.readiness(p, o, running, wanted, supported)
        assertEquals(Readiness.PHONE, r(Result.WORKS, Result.NOT_TESTED, false))
        assertEquals(Readiness.APP, r(Result.NOT_FOUND, Result.WORKS, true))
        assertEquals(Readiness.APP_NOT_TESTED, r(Result.NOT_FOUND, Result.NEEDS_ANSWER, true))
        assertEquals(Readiness.APP_OFF, r(Result.NOT_FOUND, Result.WORKS, false, wanted = true))
        assertEquals(Readiness.NOT_CHECKED, r(Result.NOT_TESTED, Result.NOT_TESTED, false))
        assertEquals(Readiness.NO_RECORDING, r(Result.NOT_FOUND, Result.NOT_TESTED, false, supported = false))
        assertEquals(Readiness.NO_RECORDING, r(Result.NOT_FOUND, Result.SILENT, false))
    }

    // ---- report ----
    @Test fun `report shows patterns, never names or numbers`() {
        assertEquals("aaaa aaaaaaaaa aaaa_999999_999999.m4a", Report.pattern("Call recording Asha_261211_101500.m4a"))
        assertEquals("+999999999999(9).mp3", Report.pattern("+919000000001(1).mp3"))
        assertEquals("aaa.aaaa", Report.pattern("Web.Asha"))
        assertEquals("Recordings/Call", Report.folder("Recordings/Call/"))
        assertEquals("Recordings/Call", Report.folder("Recordings/Call/Asha"))
        assertEquals("MIUI/sound_recorder/call_rec", Report.folder("MIUI/sound_recorder/call_rec/"))
    }

    // ---- packing ----
    @Test fun `a recording that was cut short can still be read`() {
        val file = File.createTempFile("cut", ".wav")
        WavWriter(file, 16000, 2).apply { write(tone(8000, 2) { 5000 }) } // never closed: the app was stopped
        file.appendBytes(byteArrayOf(1)) // half a sample
        val info = WavInfo.read(file)!!
        assertEquals(WavInfo(16000, 2, 32000), info); assertEquals(500, info.durationMs)
        file.writeBytes(ByteArray(44)); assertNull(WavInfo.read(file))
        file.writeText("x".repeat(100)); assertNull(WavInfo.read(file))
        file.delete()
    }

    @Test fun `packed calls stay small enough for the transcription`() {
        val hour = 3_600_000L
        assertEquals(64_000, VoiceFile.bitRate(16000, 1, 60_000))
        assertEquals(40_000, VoiceFile.bitRate(8000, 1, 60_000))
        assertEquals(96_000, VoiceFile.bitRate(48000, 2, 60_000))
        for (ch in 1..2) for (ms in listOf(60_000L, hour / 2, hour, 2 * hour)) assertTrue(VoiceFile.bitRate(16000, ch, ms) * ms / 8000 <= VoiceFile.MAX_BYTES)
    }

    @Test fun `advice never promises what was not proven`() {
        for (p in Result.entries) for (o in Result.entries) {
            val good = PhoneCheck.advice(p, o, googleDialer = false, ownSupported = true).good
            assertEquals(p == Result.WORKS || o == Result.WORKS, good)
        }
        assertTrue("Google" in PhoneCheck.advice(Result.NOT_TESTED, Result.NOT_TESTED, true, true).text)
        assertTrue("cannot record" in PhoneCheck.advice(Result.NOT_FOUND, Result.NOT_TESTED, false, false).title)
    }
}
