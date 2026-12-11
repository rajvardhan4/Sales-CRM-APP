package com.salespipeline.dialer.recorder

import com.salespipeline.dialer.core.Handshake
import com.salespipeline.dialer.core.LevelMeter
import com.salespipeline.dialer.core.WavWriter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Talks to the recorder (RecorderMain) on this phone. All calls block: use a background thread. */
class RecorderClient(private val port: Int, private val key: String) {
    private fun <T> connect(work: (Socket, DataInputStream, DataOutputStream) -> T): T = Socket().use { s ->
        s.connect(InetSocketAddress("127.0.0.1", port), 1500)
        s.soTimeout = 8000
        val input = DataInputStream(s.getInputStream().buffered(1 shl 16))
        val output = DataOutputStream(s.getOutputStream())
        Handshake.asApp(key, input, output)
        work(s, input, output)
    }

    fun isRunning(): Boolean = port > 0 && runCatching { connect { _, i, o -> o.writeUTF("PING"); i.readUTF().startsWith("OK") } }.getOrDefault(false)

    fun quit() { runCatching { connect { _, i, o -> o.writeUTF("QUIT"); i.readUTF() } } }

    class Recorded(val durationMs: Long, val silent: Boolean)

    /** Records until [stop] says so. Keeps what was recorded even when the connection breaks in between. */
    fun record(mode: String, file: File, stop: () -> Boolean): Recorded = connect { _, input, output ->
        output.writeUTF("REC $mode")
        val answer = input.readUTF().split(' ', limit = 3)
        if (answer[0] != "OK") throw IOException(answer.drop(1).joinToString(" ").ifEmpty { "recorder refused" })
        val channels = answer[2].toInt()
        val meter = LevelMeter(channels)
        WavWriter(file, answer[1].toInt(), channels).use { wav ->
            var told = false
            try {
                while (true) {
                    if (!told && stop()) { output.writeByte(1); told = true }
                    val n = input.readInt()
                    if (n <= 0) break
                    if (n > 1 shl 20) throw IOException("bad block")
                    val block = ByteArray(n).also { input.readFully(it) }
                    wav.write(block); meter.add(block)
                }
            } catch (e: IOException) {
                if (wav.durationMs == 0L) throw e
            }
            Recorded(wav.durationMs, meter.isSilent)
        }
    }
}
