package com.salespipeline.dialer.shell

import android.media.AudioRecord
import android.media.MediaRecorder.AudioSource
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import com.salespipeline.dialer.core.Handshake
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The app's own recorder. It is NOT part of the app's process: the phone's shell user starts it through wireless
 * debugging (see RecorderControl), because only system programs may read the sound of a call.
 *
 * It listens on 127.0.0.1, answers only callers that know the secret key, records only while the app asks for it,
 * writes nothing to disk and sends the sound to the app only.
 */
object RecorderMain {
    const val PROTOCOL = 1
    private val busy = AtomicBoolean(false)

    @JvmStatic fun main(args: Array<String>) {
        val port = args[0].toInt()
        val key = System.getenv("SALES_DIALER_KEY") ?: exitProcess(2)
        val apk = System.getenv("CLASSPATH") ?: exitProcess(2)
        @Suppress("DEPRECATION") Looper.prepareMainLooper()
        ShellContext.prepare()
        val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
        println("recorder ready, pid ${android.os.Process.myPid()}")
        // The app was removed or updated: this copy is of no use any more.
        thread(isDaemon = true) { while (true) { SystemClock.sleep(30_000); if (!File(apk).exists()) exitProcess(0) } }
        thread {
            while (true) {
                val socket = server.accept()
                thread { runCatching { socket.use { serve(it, key) } }.onFailure { println("client: $it") } }
            }
        }
        Looper.loop()
    }

    private fun serve(socket: Socket, key: String) {
        socket.soTimeout = 5000
        val input = DataInputStream(socket.getInputStream().buffered())
        val output = DataOutputStream(socket.getOutputStream().buffered(1 shl 16))
        Handshake.asRecorder(key, input, output)
        val words = input.readUTF().split(' ')
        when (words[0]) {
            "PING" -> { output.writeUTF("OK $PROTOCOL"); output.flush() }
            "QUIT" -> { output.writeUTF("OK"); output.flush(); exitProcess(0) }
            "REC" -> {
                if (!busy.compareAndSet(false, true)) { output.writeUTF("ERR busy"); output.flush(); return }
                try { record(Mode.of(words.getOrNull(1)), input, output) } finally { busy.set(false) }
            }
            else -> { output.writeUTF("ERR unknown"); output.flush() }
        }
    }

    /** Sends "OK rate channels", then blocks of [length, sound], then length 0. Any byte from the app means stop. */
    private fun record(mode: Mode, input: DataInputStream, output: DataOutputStream) {
        val errors = StringBuilder()
        val capture = open(mode, errors)
        if (capture == null) { output.writeUTF("ERR $errors".take(500)); output.flush(); return }
        capture.use {
            output.writeUTF("OK ${capture.rate} ${capture.channels}"); output.flush()
            val block = ByteArray(capture.rate / 10 * capture.channels * 2)
            while (input.available() == 0) {
                val n = capture.read(block)
                if (n < 0) break
                if (n == 0) { SystemClock.sleep(10); continue }
                output.writeInt(n); output.write(block, 0, n); output.flush()
            }
            output.writeInt(0); output.flush()
        }
    }

    private fun open(mode: Mode, errors: StringBuilder): Capture? {
        val rates = listOf(16000, 48000, 44100, 8000)
        for (attempt in mode.attempts) for (rate in rates) {
            val opened = ArrayList<AudioRecord>()
            try {
                for (source in attempt.sources) {
                    val r = ShellAudioRecord.open(source, rate, attempt.channels)
                    opened += r
                    check(r.state == AudioRecord.STATE_INITIALIZED) { "not ready" }
                    r.startRecording()
                    check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "did not start" }
                }
                println("recording ${attempt.name} at $rate")
                return Capture(opened, rate, attempt.channels)
            } catch (e: Throwable) {
                opened.forEach { runCatching { it.release() } }
                val cause = generateSequence(e) { it.cause }.last()
                errors.append("${attempt.name}/$rate: ${cause.message ?: cause.javaClass.simpleName}; ")
            }
        }
        println("could not record: $errors")
        return null
    }

    private class Attempt(val name: String, val sources: List<Int>, val channels: Int)

    private enum class Mode(val attempts: List<Attempt>) {
        NORMAL(listOf(Attempt("call-mono", listOf(AudioSource.VOICE_CALL), 1), Attempt("call-stereo", listOf(AudioSource.VOICE_CALL), 2))),
        STEREO(listOf(Attempt("call-stereo", listOf(AudioSource.VOICE_CALL), 2))),
        SPLIT(listOf(Attempt("two-lines", listOf(AudioSource.VOICE_UPLINK, AudioSource.VOICE_DOWNLINK), 1)));

        companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: NORMAL }
    }

    /** One recorder as it is, or two mono recorders joined as left (me) and right (the other person). */
    private class Capture(private val records: List<AudioRecord>, val rate: Int, private val each: Int) : AutoCloseable {
        val channels = if (records.size == 2) 2 else each
        private var side = ByteArray(0)

        fun read(out: ByteArray): Int {
            if (records.size == 1) return records[0].read(out, 0, out.size)
            val half = out.size / 2
            if (side.size != half) side = ByteArray(half)
            for (c in 0..1) {
                val n = records[c].read(side, 0, half)
                if (n < 0) return n
                if (n < half) side.fill(0, n, half)
                for (i in 0 until half / 2) { out[i * 4 + c * 2] = side[i * 2]; out[i * 4 + c * 2 + 1] = side[i * 2 + 1] }
            }
            return out.size
        }

        override fun close() = records.forEach { runCatching { it.stop() }; it.release() }
    }

    init { check(Build.VERSION.SDK_INT >= 31) { "needs Android 12" } }
}
