package com.salespipeline.dialer.core

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** Writes 16-bit PCM to a .wav file. The header is completed on close, so a cut-short file still keeps its sound. */
class WavWriter(val file: File, private val sampleRate: Int, private val channels: Int) : Closeable {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0); write(header(0, sampleRate, channels)) }
    private var bytes = 0L

    fun write(pcm: ByteArray, length: Int = pcm.size) {
        out.write(pcm, 0, length)
        bytes += length
    }

    val durationMs: Long get() = bytes * 1000 / (sampleRate.toLong() * channels * 2)

    override fun close() {
        out.seek(0)
        out.write(header(bytes, sampleRate, channels))
        out.close()
    }

    companion object {
        const val HEADER = 44

        fun header(dataBytes: Long, sampleRate: Int, channels: Int): ByteArray =
            ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt((36 + dataBytes).toInt()); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort())
                putInt(sampleRate); putInt(sampleRate * channels * 2); putShort((channels * 2).toShort()); putShort(16)
                put("data".toByteArray()); putInt(dataBytes.toInt())
            }.array()
    }
}

/** Measures how loud 16-bit PCM is, for each channel, to notice silent recordings. */
class LevelMeter(private val channels: Int) {
    private val squares = DoubleArray(channels)
    private val peaks = IntArray(channels)
    private var frames = 0L

    fun add(pcm: ByteArray, length: Int = pcm.size) {
        val frameBytes = channels * 2
        var i = 0
        while (i + frameBytes <= length) {
            for (c in 0 until channels) {
                val p = i + c * 2
                val v = (pcm[p].toInt() and 0xff) or (pcm[p + 1].toInt() shl 8)
                squares[c] += (v * v).toDouble()
                peaks[c] = maxOf(peaks[c], abs(v))
            }
            frames++
            i += frameBytes
        }
    }

    /** Average loudness in dB below the maximum, for each channel. Total silence is -120. */
    fun db(): List<Int> = squares.map { s ->
        if (frames == 0L || s <= 0.0) -120 else (20 * log10(sqrt(s / frames) / 32768.0)).toInt().coerceIn(-120, 0)
    }

    fun peakOf(channel: Int): Int = peaks[channel]

    companion object {
        /** Below this peak nobody can hear anything (32768 is the maximum). */
        const val SILENT_PEAK = 250
    }

    val isSilent: Boolean get() = peaks.all { it < SILENT_PEAK }
}

/** What is inside a .wav file written by [WavWriter]. The length comes from the file itself, so a file that was cut short still counts. */
data class WavInfo(val sampleRate: Int, val channels: Int, val dataBytes: Long) {
    val durationMs: Long get() = dataBytes * 1000 / (sampleRate.toLong() * channels * 2)

    companion object {
        fun read(file: File): WavInfo? {
            if (file.length() <= WavWriter.HEADER) return null
            val h = ByteArray(WavWriter.HEADER).also { b -> RandomAccessFile(file, "r").use { it.readFully(b) } }
            if (String(h, 0, 4) != "RIFF" || String(h, 8, 4) != "WAVE") return null
            val n = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
            val channels = n.getShort(22).toInt()
            val rate = n.getInt(24)
            if (channels !in 1..2 || rate !in 4000..96000) return null
            val frame = channels * 2
            return WavInfo(rate, channels, (file.length() - WavWriter.HEADER) / frame * frame)
        }
    }
}

/** How a recording is packed for sending. */
object VoiceFile {
    /** The free online transcription takes at most 25 MB a file; a little room is left for the packaging. */
    const val MAX_BYTES = 24_000_000L

    /** Bits per second for AAC: clear speech, but never more than the sample rate allows or than fits into [MAX_BYTES]. */
    fun bitRate(sampleRate: Int, channels: Int, durationMs: Long): Int {
        val wanted = if (channels == 2) 96_000L else 64_000L
        val most = sampleRate * 5L * channels
        val fits = if (durationMs > 0) MAX_BYTES * 8 * 1000 / durationMs else wanted
        return minOf(wanted, most, fits).coerceAtLeast(12_000L * channels).toInt()
    }
}
