package com.gbalink.online

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/**
 * Smooth audio for an emulator paced by its own clock.
 *
 * The core produces ~65.5 kHz stereo; we resample it to the device's native
 * rate (so Android's mixer does no extra resampling) and keep ~60 ms queued in
 * a large AudioTrack buffer. The two clocks (our frame pacer and the DAC)
 * never match exactly, so the resampling ratio is nudged by up to ±0.5 %
 * towards the target fill level ("dynamic rate control"): inaudible, and the
 * buffer neither runs dry (clicks) nor overflows (dropped chunks). After a
 * real underrun (a network stall) the cushion is re-primed with silence.
 */
class AudioOut(private val inRate: Int) {
    private val outRate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it in 22050..192000 } ?: 48000
    private val target = outRate * 60 / 1000          // frames queued we aim for
    private val capacity = outRate * 250 / 1000        // AudioTrack buffer size in frames
    private val track: AudioTrack? = try {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(outRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(capacity * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    } catch (e: Exception) { null }

    init {
        // Android only starts a streaming track once its start threshold is reached, and by
        // default that threshold is the WHOLE buffer (250 ms). We deliberately keep just ~60 ms
        // queued, so without this the track never starts and the game is silent.
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            try { track?.setStartThresholdInFrames(target) } catch (_: Exception) {}
        }
    }

    private var written = 0L     // frames handed to the track
    private var playing = false
    private var pos = -1.0        // resampler position, relative to the previous chunk's last frame
    private var lastL = 0
    private var lastR = 0
    private var out = ShortArray(4096)
    private val silence = ShortArray(target * 2)

    private fun queued(): Long {
        val t = track ?: return 0
        val head = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        return written - head
    }

    private fun write(buf: ShortArray, frames: Int) {
        val t = track ?: return
        if (frames <= 0) return
        val n = t.write(buf, 0, frames * 2, AudioTrack.WRITE_NON_BLOCKING)
        if (n > 0) written += n / 2
    }

    /** Push one emulated frame's worth of interleaved stereo samples. */
    fun push(src: ShortArray, frames: Int) {
        val t = track ?: return
        if (frames <= 0) return
        var fill = queued()
        if (playing && fill <= 0) {
            // Underrun: start again from a fresh cushion instead of stuttering.
            write(silence, target)
            fill = queued()
        }
        if (fill > capacity - 4096) return // way too far ahead (should not happen): drop this chunk

        val adj = ((target - fill).toDouble() / target * 0.005).coerceIn(-0.005, 0.005)
        val step = inRate.toDouble() / outRate * (1.0 - adj) // input frames per output frame
        val need = (frames / step).toInt() + 4
        if (out.size < need * 2) out = ShortArray(need * 2)

        var p = pos
        var o = 0
        val last = frames - 1
        while (p < last) {
            val i = if (p < 0) -1 else p.toInt()
            val fr = p - i
            val l0: Int; val r0: Int
            if (i < 0) { l0 = lastL; r0 = lastR } else { l0 = src[i * 2].toInt(); r0 = src[i * 2 + 1].toInt() }
            val l1 = src[(i + 1) * 2].toInt(); val r1 = src[(i + 1) * 2 + 1].toInt()
            out[o++] = (l0 + (l1 - l0) * fr).toInt().toShort()
            out[o++] = (r0 + (r1 - r0) * fr).toInt().toShort()
            p += step
        }
        pos = p - frames
        lastL = src[last * 2].toInt(); lastR = src[last * 2 + 1].toInt()
        write(out, o / 2)

        if (!playing && queued() >= target) {
            if (android.os.Build.VERSION.SDK_INT < 31) {
                // No way to lower the threshold: fill the rest of the buffer with silence so it
                // starts; the rate control then slowly drains it back towards the target.
                val pad = ShortArray(1024 * 2)
                while (queued() < capacity - 1024) { val before = written; write(pad, 1024); if (written == before) break }
            }
            t.play(); playing = true
        }
    }

    fun release() {
        try { track?.stop() } catch (_: Exception) {}
        track?.release()
    }
}
