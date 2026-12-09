package app.milaffat

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlin.math.sin

/** Skapar en riktig mp4 (H.264, och AAC-ljud om [withAudio]) med telefonens egna kodare. */
object TestVideo {
    private class Sample(val data: ByteArray, val pts: Long, val flags: Int)

    fun write(f: File, withAudio: Boolean, seconds: Int = 2) {
        val w = 320
        val h = 240
        val fps = 15
        val vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        vEnc.configure(
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 300_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        vEnc.start()
        val video = encode(vEnc, seconds * fps) { n, i ->
            val img = vEnc.getInputImage(i)!!
            img.planes.forEachIndexed { p, plane ->
                val pw = if (p == 0) w else w / 2
                val ph = if (p == 0) h else h / 2
                val buf = plane.buffer
                for (y in 0 until ph) for (x in 0 until pw) {
                    val v = if (p == 0) (x + y + n * 6) and 0xff else if (p == 1) 90 else 200
                    buf.put(y * plane.rowStride + x * plane.pixelStride, v.toByte())
                }
            }
            vEnc.queueInputBuffer(i, 0, w * h * 3 / 2, n * 1_000_000L / fps, 0)
        }

        var audio: Pair<MediaFormat, List<Sample>>? = null
        if (withAudio) {
            val rate = 44100
            val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aEnc.configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 2)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            aEnc.start()
            audio = encode(aEnc, seconds * rate / 1024) { n, i ->
                val buf = aEnc.getInputBuffer(i)!!
                buf.clear()
                for (k in 0 until 1024) {
                    val t = n * 1024 + k
                    val s = (sin(2 * Math.PI * 440 * t / rate) * 6000).toInt()
                    buf.put((s and 0xff).toByte()); buf.put((s shr 8 and 0xff).toByte())
                }
                aEnc.queueInputBuffer(i, 0, 2048, n * 1024L * 1_000_000L / rate, 0)
            }
        }

        f.delete()
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vt = mux.addTrack(video.first)
        val at = audio?.let { mux.addTrack(it.first) }
        mux.start()
        val all = video.second.map { vt to it } + (audio?.second?.map { at!! to it } ?: emptyList())
        val info = MediaCodec.BufferInfo()
        for ((track, s) in all.sortedBy { it.second.pts }) {
            info.set(0, s.data.size, s.pts, s.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
            mux.writeSampleData(track, java.nio.ByteBuffer.wrap(s.data), info)
        }
        mux.stop()
        mux.release()
    }

    private fun encode(codec: MediaCodec, count: Int, feed: (frame: Int, inputIndex: Int) -> Unit): Pair<MediaFormat, List<Sample>> {
        val out = mutableListOf<Sample>()
        var format: MediaFormat? = null
        var fed = 0
        var eos = false
        val info = MediaCodec.BufferInfo()
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            if (!eos) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    if (fed < count) { feed(fed, i); fed++ }
                    else { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
            else if (o >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                    val b = codec.getOutputBuffer(o)!!
                    b.position(info.offset)
                    b.limit(info.offset + info.size)
                    out += Sample(ByteArray(info.size).also { b.get(it) }, info.presentationTimeUs, info.flags)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.stop()
        codec.release()
        return (format ?: error("kodaren gav inget format")) to out
    }
}
