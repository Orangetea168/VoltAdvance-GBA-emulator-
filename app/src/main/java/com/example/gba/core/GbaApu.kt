package com.example.gba.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

class GbaApu(private val mem: GbaMemory) {
    // Direct Sound FIFOs A & B (32-byte circular queues)
    private val fifoA = ByteArray(32)
    private var fifoARead = 0
    private var fifoAWrite = 0
    private var fifoACount = 0
    private var fifoASample = 0

    private val fifoB = ByteArray(32)
    private var fifoBRead = 0
    private var fifoBWrite = 0
    private var fifoBCount = 0
    private var fifoBSample = 0

    // PSG Square Channel 1 & 2 state
    private var ch1Enabled = false
    private var ch1Phase = 0f
    private var ch1Freq = 0f
    private var ch1Vol = 0
    private var ch1Duty = 2
    private var ch1EnvTimer = 0
    private var ch1EnvStep = 0
    private var ch1EnvDir = 0
    private var ch1Length = 0
    private var ch1UseLength = false

    private var ch2Enabled = false
    private var ch2Phase = 0f
    private var ch2Freq = 0f
    private var ch2Vol = 0
    private var ch2Duty = 2
    private var ch2EnvTimer = 0
    private var ch2EnvStep = 0
    private var ch2EnvDir = 0
    private var ch2Length = 0
    private var ch2UseLength = false

    // PSG Wave Channel 3 state
    private var ch3Enabled = false
    private var ch3DacOn = false
    private var ch3Phase = 0f
    private var ch3Freq = 0f
    private var ch3VolCode = 0
    private var ch3Length = 0
    private var ch3UseLength = false

    // PSG Noise Channel 4 state
    private var ch4Enabled = false
    private var ch4Lfsr = 0x7FFF
    private var ch4Width7 = false
    private var ch4Vol = 0
    private var ch4Timer = 0f
    private var ch4Period = 1f
    private var ch4EnvTimer = 0
    private var ch4EnvStep = 0
    private var ch4EnvDir = 0
    private var ch4Length = 0
    private var ch4UseLength = false

    private var cycleAccum = 0
    private var envTickAccum = 0

    // Stereo output buffer per frame (~548 stereo frames at 32768 Hz -> 1096 shorts)
    private val sampleBuffer = ShortArray(2048)
    private var samplePos = 0

    @Volatile
    var muted: Boolean = false

    var onRequestFifoDma: ((fifo: Int) -> Unit)? = null

    private var audioTrack: AudioTrack? = null

    fun reset() {
        fifoARead = 0; fifoAWrite = 0; fifoACount = 0; fifoASample = 0
        fifoBRead = 0; fifoBWrite = 0; fifoBCount = 0; fifoBSample = 0
        ch1Enabled = false; ch2Enabled = false; ch3Enabled = false; ch4Enabled = false
        ch1Vol = 0; ch2Vol = 0; ch3DacOn = false; ch4Vol = 0
        ch4Lfsr = 0x7FFF
        ch4Width7 = false
        cycleAccum = 0
        envTickAccum = 0
        samplePos = 0
    }

    fun getPsgStatusMask(): Int {
        var mask = 0
        if (ch1Enabled) mask = mask or 1
        if (ch2Enabled) mask = mask or 2
        if (ch3Enabled) mask = mask or 4
        if (ch4Enabled) mask = mask or 8
        return mask
    }

    fun getFifoACount(): Int = fifoACount
    fun getFifoBCount(): Int = fifoBCount

    fun startAudioOutput() {
        if (audioTrack != null) return
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            audioTrack = track
        } catch (_: Throwable) {
            // Safe fallback in headless JVM test environments
            audioTrack = null
        }
    }

    fun setPaused(paused: Boolean) {
        val track = audioTrack ?: return
        try {
            if (paused) {
                track.pause()
                track.flush()
            } else {
                track.play()
            }
        } catch (_: Throwable) {
            // Ignore transient state errors
        }
    }

    fun stopAudioOutput() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Throwable) {
            // Ignore cleanup errors
        } finally {
            audioTrack = null
        }
    }

    fun writeFifo(fifo: Int, word: Int) {
        if (fifo == 0) {
            for (i in 0 until 4) {
                if (fifoACount < 32) {
                    fifoA[fifoAWrite] = ((word ushr (i * 8)) and 0xFF).toByte()
                    fifoAWrite = (fifoAWrite + 1) and 31
                    fifoACount++
                }
            }
        } else {
            for (i in 0 until 4) {
                if (fifoBCount < 32) {
                    fifoB[fifoBWrite] = ((word ushr (i * 8)) and 0xFF).toByte()
                    fifoBWrite = (fifoBWrite + 1) and 31
                    fifoBCount++
                }
            }
        }
    }

    fun onTimerOverflow(timer: Int) {
        if (timer > 1) return
        val sndCntH = mem.readIo16Raw(GbaConstants.REG_SOUNDCNT_H)
        val timerA = (sndCntH ushr 10) and 1
        val timerB = (sndCntH ushr 14) and 1

        if (timerA == timer) {
            if (fifoACount > 0) {
                fifoASample = fifoA[fifoARead].toInt()
                fifoARead = (fifoARead + 1) and 31
                fifoACount--
            }
            if (fifoACount <= 16) onRequestFifoDma?.invoke(0)
        }
        if (timerB == timer) {
            if (fifoBCount > 0) {
                fifoBSample = fifoB[fifoBRead].toInt()
                fifoBRead = (fifoBRead + 1) and 31
                fifoBCount--
            }
            if (fifoBCount <= 16) onRequestFifoDma?.invoke(1)
        }
    }

    fun onSoundIoWrite(offset: Int, value: Int) {
        when (offset) {
            GbaConstants.REG_SOUNDCNT_X -> {
                if ((value and 0x0080) == 0) {
                    ch1Enabled = false
                    ch2Enabled = false
                    ch3Enabled = false
                    ch4Enabled = false
                    ch3DacOn = false
                }
            }
            GbaConstants.REG_SOUNDCNT_H -> {
                if ((value and 0x0800) != 0) {
                    fifoARead = 0; fifoAWrite = 0; fifoACount = 0; fifoASample = 0
                }
                if ((value and 0x8000) != 0) {
                    fifoBRead = 0; fifoBWrite = 0; fifoBCount = 0; fifoBSample = 0
                }
            }
            GbaConstants.REG_SOUND1CNT_H -> {
                ch1Duty = (value ushr 6) and 3
                ch1Length = 64 - (value and 0x3F)
                ch1Vol = (value ushr 12) and 0xF
                ch1EnvDir = if ((value and 0x0800) != 0) 1 else -1
                ch1EnvStep = (value ushr 8) and 7
                ch1EnvTimer = ch1EnvStep
            }
            GbaConstants.REG_SOUND1CNT_X -> {
                val rawRate = value and 0x7FF
                ch1Freq = 131072f / (2048 - rawRate).coerceAtLeast(1)
                ch1UseLength = (value and 0x4000) != 0
                if ((value and 0x8000) != 0) {
                    val h = mem.readIo16Raw(GbaConstants.REG_SOUND1CNT_H)
                    ch1Vol = (h ushr 12) and 0xF
                    ch1EnvTimer = ch1EnvStep
                    if (ch1Length == 0) ch1Length = 64
                    ch1Enabled = ch1Vol > 0
                }
            }
            GbaConstants.REG_SOUND2CNT_L -> {
                ch2Duty = (value ushr 6) and 3
                ch2Length = 64 - (value and 0x3F)
                ch2Vol = (value ushr 12) and 0xF
                ch2EnvDir = if ((value and 0x0800) != 0) 1 else -1
                ch2EnvStep = (value ushr 8) and 7
                ch2EnvTimer = ch2EnvStep
            }
            GbaConstants.REG_SOUND2CNT_H -> {
                val rawRate = value and 0x7FF
                ch2Freq = 131072f / (2048 - rawRate).coerceAtLeast(1)
                ch2UseLength = (value and 0x4000) != 0
                if ((value and 0x8000) != 0) {
                    val l = mem.readIo16Raw(GbaConstants.REG_SOUND2CNT_L)
                    ch2Vol = (l ushr 12) and 0xF
                    ch2EnvTimer = ch2EnvStep
                    if (ch2Length == 0) ch2Length = 64
                    ch2Enabled = ch2Vol > 0
                }
            }
            GbaConstants.REG_SOUND3CNT_L -> {
                ch3DacOn = (value and 0x0080) != 0
                if (!ch3DacOn) ch3Enabled = false
            }
            GbaConstants.REG_SOUND3CNT_H -> {
                ch3Length = 256 - (value and 0xFF)
                ch3VolCode = if ((value and 0x8000) != 0) 4 else ((value ushr 13) and 3)
            }
            GbaConstants.REG_SOUND3CNT_X -> {
                val rawRate = value and 0x7FF
                ch3Freq = 2097152f / (2048 - rawRate).coerceAtLeast(1)
                ch3UseLength = (value and 0x4000) != 0
                if ((value and 0x8000) != 0 && ch3DacOn) {
                    if (ch3Length == 0) ch3Length = 256
                    ch3Phase = 0f
                    ch3Enabled = true
                }
            }
            GbaConstants.REG_SOUND4CNT_L -> {
                ch4Length = 64 - (value and 0x3F)
                ch4Vol = (value ushr 12) and 0xF
                ch4EnvDir = if ((value and 0x0800) != 0) 1 else -1
                ch4EnvStep = (value ushr 8) and 7
                ch4EnvTimer = ch4EnvStep
            }
            GbaConstants.REG_SOUND4CNT_H -> {
                val r = value and 7
                val s = (value ushr 4) and 0xF
                val div = if (r == 0) 0.5f else r.toFloat()
                val freq = 524288f / (div * (1 shl (s + 1)))
                ch4Period = (SAMPLE_RATE / freq.coerceAtLeast(60f)).coerceAtLeast(1f)
                ch4Width7 = (value and 0x0008) != 0
                ch4UseLength = (value and 0x4000) != 0
                if ((value and 0x8000) != 0) {
                    val l = mem.readIo16Raw(GbaConstants.REG_SOUND4CNT_L)
                    ch4Vol = (l ushr 12) and 0xF
                    ch4Lfsr = if (ch4Width7) 0x7F else 0x7FFF
                    ch4EnvTimer = ch4EnvStep
                    if (ch4Length == 0) ch4Length = 64
                    ch4Enabled = ch4Vol > 0
                }
            }
        }
    }

    fun step(cycles: Int) {
        cycleAccum += cycles
        while (cycleAccum >= CYCLES_PER_SAMPLE) {
            cycleAccum -= CYCLES_PER_SAMPLE
            generateSample()
        }
    }

    private fun generateSample() {
        envTickAccum++
        if (envTickAccum >= 512) { // ~64 Hz envelope / length sequencer
            envTickAccum = 0
            tickEnvelopes()
        }

        val masterOn = (mem.readIo16Raw(GbaConstants.REG_SOUNDCNT_X) and 0x80) != 0
        if (!masterOn || muted) {
            pushStereo(0, 0)
            return
        }

        val sndH = mem.readIo16Raw(GbaConstants.REG_SOUNDCNT_H)
        var left = 0
        var right = 0

        // Direct Sound A
        val shiftA = if ((sndH and 0x0004) != 0) 6 else 5
        val sA = fifoASample shl shiftA
        if ((sndH and 0x0200) != 0) left += sA
        if ((sndH and 0x0100) != 0) right += sA

        // Direct Sound B
        val shiftB = if ((sndH and 0x0008) != 0) 6 else 5
        val sB = fifoBSample shl shiftB
        if ((sndH and 0x2000) != 0) left += sB
        if ((sndH and 0x1000) != 0) right += sB

        // PSG Channels 1-4 routed through SOUNDCNT_L stereo enable & volume
        val sndL = mem.readIo16Raw(GbaConstants.REG_SOUNDCNT_L)
        var psgLeft = 0
        var psgRight = 0

        if (ch1Enabled && ch1Vol > 0) {
            ch1Phase = (ch1Phase + ch1Freq / SAMPLE_RATE) % 1f
            val high = ch1Phase < DUTY_THRESHOLDS[ch1Duty]
            val s1 = (if (high) ch1Vol else -ch1Vol) * 260
            if ((sndL and 0x1000) != 0) psgLeft += s1
            if ((sndL and 0x0100) != 0) psgRight += s1
        }
        if (ch2Enabled && ch2Vol > 0) {
            ch2Phase = (ch2Phase + ch2Freq / SAMPLE_RATE) % 1f
            val high = ch2Phase < DUTY_THRESHOLDS[ch2Duty]
            val s2 = (if (high) ch2Vol else -ch2Vol) * 260
            if ((sndL and 0x2000) != 0) psgLeft += s2
            if ((sndL and 0x0200) != 0) psgRight += s2
        }
        if (ch3Enabled && ch3DacOn && ch3VolCode != 0) {
            ch3Phase = (ch3Phase + ch3Freq / SAMPLE_RATE) % 32f
            val sampleIdx = ch3Phase.toInt() and 31
            val waveByte = mem.io[GbaConstants.REG_WAVE_RAM + (sampleIdx ushr 1)].toInt() and 0xFF
            val nibble = if ((sampleIdx and 1) == 0) (waveByte ushr 4) and 0xF else waveByte and 0xF
            val centered = (nibble - 8) * 320
            val s3 = when (ch3VolCode) {
                1 -> centered
                2 -> centered shr 1
                3 -> centered shr 2
                4 -> (centered * 3) shr 2
                else -> 0
            }
            if ((sndL and 0x4000) != 0) psgLeft += s3
            if ((sndL and 0x0400) != 0) psgRight += s3
        }
        if (ch4Enabled && ch4Vol > 0) {
            ch4Timer += 1f
            if (ch4Timer >= ch4Period) {
                ch4Timer -= ch4Period
                val xorBit = (ch4Lfsr and 1) xor ((ch4Lfsr ushr 1) and 1)
                ch4Lfsr = (ch4Lfsr ushr 1) or (xorBit shl 14)
                if (ch4Width7) {
                    ch4Lfsr = (ch4Lfsr and (1 shl 6).inv()) or (xorBit shl 6)
                }
            }
            val s4 = (if ((ch4Lfsr and 1) == 0) ch4Vol else -ch4Vol) * 200
            if ((sndL and 0x8000) != 0) psgLeft += s4
            if ((sndL and 0x0800) != 0) psgRight += s4
        }

        val psgShift = when (sndH and 3) {
            0 -> 2
            1 -> 1
            else -> 0
        }
        if (psgLeft != 0) {
            val leftVol = ((sndL ushr 4) and 7) + 1
            left += ((psgLeft * leftVol) shr 3) shr psgShift
        }
        if (psgRight != 0) {
            val rightVol = (sndL and 7) + 1
            right += ((psgRight * rightVol) shr 3) shr psgShift
        }

        pushStereo(left.coerceIn(-32767, 32767), right.coerceIn(-32767, 32767))
    }

    private fun tickEnvelopes() {
        if (ch1Enabled) {
            if (ch1UseLength) {
                ch1Length--
                if (ch1Length <= 0) ch1Enabled = false
            }
            if (ch1EnvStep > 0) {
                ch1EnvTimer--
                if (ch1EnvTimer <= 0) {
                    ch1EnvTimer = ch1EnvStep
                    ch1Vol = (ch1Vol + ch1EnvDir).coerceIn(0, 15)
                }
            }
        }
        if (ch2Enabled) {
            if (ch2UseLength) {
                ch2Length--
                if (ch2Length <= 0) ch2Enabled = false
            }
            if (ch2EnvStep > 0) {
                ch2EnvTimer--
                if (ch2EnvTimer <= 0) {
                    ch2EnvTimer = ch2EnvStep
                    ch2Vol = (ch2Vol + ch2EnvDir).coerceIn(0, 15)
                }
            }
        }
        if (ch3Enabled && ch3UseLength) {
            ch3Length--
            if (ch3Length <= 0) ch3Enabled = false
        }
        if (ch4Enabled) {
            if (ch4UseLength) {
                ch4Length--
                if (ch4Length <= 0) ch4Enabled = false
            }
            if (ch4EnvStep > 0) {
                ch4EnvTimer--
                if (ch4EnvTimer <= 0) {
                    ch4EnvTimer = ch4EnvStep
                    ch4Vol = (ch4Vol + ch4EnvDir).coerceIn(0, 15)
                }
            }
        }
    }

    private fun pushStereo(l: Int, r: Int) {
        if (samplePos + 1 < sampleBuffer.size) {
            sampleBuffer[samplePos++] = l.toShort()
            sampleBuffer[samplePos++] = r.toShort()
        }
    }

    fun flushFrameAudio(skipPlayback: Boolean = false) {
        val count = samplePos
        samplePos = 0
        if (count == 0 || muted || skipPlayback) return
        val track = audioTrack ?: return
        try {
            track.write(sampleBuffer, 0, count, AudioTrack.WRITE_NON_BLOCKING)
        } catch (_: Throwable) {
            // Ignore transient audio track errors
        }
    }

    companion object {
        const val SAMPLE_RATE = 32768
        private const val CYCLES_PER_SAMPLE = GbaConstants.CPU_CLOCK_HZ / SAMPLE_RATE // 512 cycles
        private val DUTY_THRESHOLDS = floatArrayOf(0.125f, 0.25f, 0.5f, 0.75f)
    }
}
