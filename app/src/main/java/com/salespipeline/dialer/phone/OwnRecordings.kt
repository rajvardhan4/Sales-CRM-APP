package com.salespipeline.dialer.phone

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.salespipeline.dialer.core.LevelMeter
import com.salespipeline.dialer.core.VoiceFile
import com.salespipeline.dialer.core.WavInfo
import com.salespipeline.dialer.core.WavWriter
import com.salespipeline.dialer.data.CallStore
import com.salespipeline.dialer.data.OwnFile
import com.salespipeline.dialer.data.RecordMode
import com.salespipeline.dialer.data.Stage
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlin.math.abs

/**
 * Turns what the app recorder wrote (.wav, 2-11 MB a minute) into a small .m4a. The .wav goes away only after the new
 * file was opened and checked; if anything fails the .wav stays the recording.
 */
class OwnRecordings(private val calls: CallStore) {
    fun newFile(id: Long, mode: RecordMode) = File(calls.recordingsDir, "$id.${mode.name}.wav")

    @Synchronized fun finish(id: Long, wav: File, mode: String) {
        val info = WavInfo.read(wav)
        if (info == null || info.durationMs == 0L) return
        val meter = LevelMeter(info.channels)
        val small = File(wav.parentFile, wav.name.removeSuffix(".wav") + ".m4a")
        val packed = try { pack(wav, info, small, meter); true } catch (e: Exception) { Log.w(TAG, "could not pack the recording", e); false }
        if (!packed) measure(wav, meter)
        val detail = "${info.sampleRate / 1000.0} kHz, ${if (info.channels == 2) "2 channels" else "1 channel"}, level ${meter.db().joinToString(" / ")} dB"
        val file = if (packed) small else wav
        calls.update(id) { it.copy(ownFile = OwnFile(file.path, info.durationMs, meter.isSilent, mode, detail), ownProblem = null) }
        // Only after the call points to the new file. Without a call the user removed it in the meantime.
        val now = calls.get(id)
        if (now == null) { small.delete(); wav.delete() } else if (packed && now.ownFile?.path == small.path) wav.delete()
    }

    /** Recordings the app could not finish, because it was stopped in the middle of a call or while packing. */
    fun recover() {
        calls.recordingsDir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
        for (wav in calls.recordingsDir.listFiles { f -> f.name.endsWith(".wav") }.orEmpty()) {
            val parts = wav.name.split('.')
            val call = parts[0].toLongOrNull()?.let(calls::get) ?: continue
            if (call.stage != Stage.DONE) continue // a call that is going on right now
            if (WavInfo.read(wav) == null) { wav.delete(); continue } // only a header: no sound was ever written
            val mode = call.ownFile?.mode ?: RecordMode.entries.firstOrNull { it.name == parts.getOrNull(1) }?.label ?: RecordMode.NORMAL.label
            runCatching { finish(call.id, wav, mode) }.onFailure { Log.w(TAG, "recover failed", it) }
        }
    }

    private fun measure(wav: File, meter: LevelMeter) = runCatching {
        FileInputStream(wav).use { input ->
            input.skip(WavWriter.HEADER.toLong())
            val part = ByteArray(1 shl 16)
            while (true) { val n = input.readFullyOrLess(part); if (n <= 0) break; meter.add(part, n) }
        }
    }

    private fun pack(wav: File, info: WavInfo, out: File, meter: LevelMeter) {
        val part = File(out.parentFile, out.name + ".part").apply { delete() }
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, info.sampleRate, info.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, VoiceFile.bitRate(info.sampleRate, info.channels, info.durationMs))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 14)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            FileInputStream(wav).use { input -> input.skip(WavWriter.HEADER.toLong()); encode(input, info, codec, muxer, meter) }
            muxer.stop()
            val ms = lengthOf(part)
            if (abs(ms - info.durationMs) > 500 + info.durationMs / 100) throw IOException("packed file has $ms ms instead of ${info.durationMs}")
            if (!part.renameTo(out)) throw IOException("rename failed")
        } finally {
            runCatching { codec.stop() }; codec.release()
            runCatching { muxer.release() }
            part.delete()
        }
    }

    private fun encode(input: FileInputStream, info: WavInfo, codec: MediaCodec, muxer: MediaMuxer, meter: LevelMeter) {
        val frame = info.channels * 2
        val about = MediaCodec.BufferInfo()
        var frames = 0L
        var left = info.dataBytes
        var fed = false
        var track = -1
        while (true) {
            if (!fed) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buffer = codec.getInputBuffer(i) ?: throw IOException("no buffer")
                    val part = ByteArray(minOf(buffer.remaining().toLong(), left).toInt() / frame * frame)
                    val n = input.readFullyOrLess(part) / frame * frame
                    val time = frames * 1_000_000 / info.sampleRate
                    if (n <= 0) { codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else {
                        meter.add(part, n); buffer.put(part, 0, n)
                        codec.queueInputBuffer(i, 0, n, time, 0)
                        frames += n / frame; left -= n
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(about, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
            if (o < 0) continue
            val config = about.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (about.size > 0 && !config) muxer.writeSampleData(track, codec.getOutputBuffer(o) ?: throw IOException("no buffer"), about)
            codec.releaseOutputBuffer(o, false)
            if (about.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    /** Makes an .m4a from any sound file this phone can play. The given file is only read. */
    fun repack(from: File, out: File) {
        val wav = File(out.parentFile, out.name + ".wav.part")
        try {
            decode(from, wav)
            val info = WavInfo.read(wav) ?: throw IOException("no sound in the file")
            pack(wav, info, out, LevelMeter(info.channels))
        } finally { wav.delete() }
    }

    private fun decode(from: File, wav: File) {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        var out: WavWriter? = null
        try {
            x.setDataSource(from.path)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: throw IOException("no sound track")
            x.selectTrack(track)
            val format = x.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            val about = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = x.readSampleData(c.getInputBuffer(i) ?: throw IOException("no buffer"), 0)
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { c.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(about, 10_000)
                if (o < 0) continue
                if (about.size > 0) {
                    val f = c.outputFormat
                    val w = out ?: WavWriter(wav, f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)).also { out = it }
                    val b = c.getOutputBuffer(o) ?: throw IOException("no buffer")
                    w.write(ByteArray(about.size).also { b.position(about.offset); b.get(it) })
                }
                c.releaseOutputBuffer(o, false)
                if (about.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        } finally {
            out?.close()
            runCatching { codec?.stop() }; codec?.release()
            x.release()
        }
    }

    private fun FileInputStream.readFullyOrLess(into: ByteArray): Int {
        var n = 0
        while (n < into.size) { val r = read(into, n, into.size - n); if (r < 0) break; n += r }
        return n
    }

    private fun lengthOf(file: File): Long {
        val x = MediaExtractor()
        return try { x.setDataSource(file.path); x.getTrackFormat(0).getLong(MediaFormat.KEY_DURATION) / 1000 } finally { x.release() }
    }

    private companion object { const val TAG = "SalesDialer" }
}
