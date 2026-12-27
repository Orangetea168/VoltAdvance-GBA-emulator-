package com.example.gba.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

data class HardwareDebugState(
    val pc: Int = 0x08000000,
    val sp: Int = 0x03007F00,
    val lr: Int = 0,
    val cpsr: Int = 0x1F,
    val isThumb: Boolean = false,
    val videoMode: Int = 0,
    val dispcnt: Int = 0,
    val ie: Int = 0,
    val ifReg: Int = 0,
    val ime: Int = 0,
    val frameCount: Long = 0,
    val fps: Int = 0
)

class GbaSystem {
    val memory = GbaMemory()
    val biosHle = GbaBiosHle(memory)
    val cpu = Arm7TdmiCpu(memory, biosHle)
    val ppu = GbaPpu(memory)
    val dmaTimers = GbaDmaTimers(memory)
    val apu = GbaApu(memory)

    var frameCount: Long = 0L
        private set
    var romLoaded: Boolean = false
        private set

    private var pendingApuCycles: Int = 0

    init {
        memory.onDmaControlWrite = { ch, value -> dmaTimers.onDmaControlWrite(ch, value) }
        memory.onTimerReloadWrite = { t, value -> dmaTimers.onTimerReloadWrite(t, value) }
        memory.onTimerControlWrite = { t, value -> dmaTimers.onTimerControlWrite(t, value) }
        memory.onTimerReadCounter = { t -> dmaTimers.readTimerCounter(t) }
        memory.onHaltWrite = { _ -> cpu.halted = true }
        memory.onBgRefPointWrite = { bg, isY -> ppu.latchAffineRef(bg, isY) }
        memory.onFifoWrite = { fifo, word ->
            flushApuCycles()
            apu.writeFifo(fifo, word)
        }
        memory.onSoundIoWrite = { offset, value ->
            flushApuCycles()
            apu.onSoundIoWrite(offset, value)
        }
        memory.onSoundStatusRead = { apu.getPsgStatusMask() }
        dmaTimers.onTimerOverflow = { t ->
            flushApuCycles()
            apu.onTimerOverflow(t)
        }
        apu.onRequestFifoDma = { fifo -> dmaTimers.triggerSoundFifoDma(fifo) }
    }

    fun loadRom(romBytes: ByteArray, saveType: SaveType, existingSave: ByteArray? = null) {
        memory.loadRom(romBytes, saveType, existingSave)
        cpu.reset()
        ppu.reset()
        dmaTimers.reset()
        apu.reset()
        pendingApuCycles = 0
        frameCount = 0L
        romLoaded = true
    }

    fun reset() {
        memory.reset()
        cpu.reset()
        ppu.reset()
        dmaTimers.reset()
        apu.reset()
        pendingApuCycles = 0
        frameCount = 0L
    }

    fun setPressedButtons(pressedMask: Int) {
        // KEYINPUT is active-low: 0 = pressed, 1 = released
        memory.keyInput = (pressedMask.inv()) and 0x03FF
    }

    fun runFrame(skipAudioPlayback: Boolean = false, skipRender: Boolean = false) {
        if (!romLoaded) return

        for (line in 0 until GbaConstants.TOTAL_SCANLINES) {
            memory.writeIo16Raw(GbaConstants.REG_VCOUNT, line)

            // Update DISPSTAT flags (VBlank, HBlank=0, VCount match)
            var dispstat = memory.readIo16Raw(GbaConstants.REG_DISPSTAT)
            val lyc = (dispstat ushr 8) and 0xFF
            val vBlank = line >= GbaConstants.VISIBLE_SCANLINES && line < 227
            val vMatch = line == lyc

            dispstat = dispstat and 0xFFF8 // clear VBlank, HBlank, VCount
            if (vBlank) dispstat = dispstat or 0x0001
            if (vMatch) dispstat = dispstat or 0x0004
            memory.writeIo16Raw(GbaConstants.REG_DISPSTAT, dispstat)

            if (vMatch && (dispstat and 0x0020) != 0) {
                memory.requestIrq(GbaConstants.IRQ_VCOUNT)
            }

            if (line == GbaConstants.VISIBLE_SCANLINES) {
                ppu.latchAllAffineRefs()
                if ((dispstat and 0x0008) != 0) {
                    memory.requestIrq(GbaConstants.IRQ_VBLANK)
                }
                dmaTimers.triggerVBlankDma()
            }

            // HDraw phase (960 cycles)
            runCycles(GbaConstants.CYCLES_HDRAW)

            // Render visible scanline at start of HBlank
            if (line < GbaConstants.VISIBLE_SCANLINES) {
                if (skipRender) ppu.advanceScanlineAffineRefs()
                else ppu.renderScanline(line)
            }

            // Enter HBlank
            dispstat = memory.readIo16Raw(GbaConstants.REG_DISPSTAT) or 0x0002
            memory.writeIo16Raw(GbaConstants.REG_DISPSTAT, dispstat)

            if ((dispstat and 0x0010) != 0) {
                memory.requestIrq(GbaConstants.IRQ_HBLANK)
            }
            if (line < GbaConstants.VISIBLE_SCANLINES) {
                dmaTimers.triggerHBlankDma()
            }

            // HBlank phase (272 cycles)
            runCycles(GbaConstants.CYCLES_HBLANK)
        }

        flushApuCycles()
        frameCount++
        apu.flushFrameAudio(skipAudioPlayback)
    }

    private fun flushApuCycles() {
        val c = pendingApuCycles
        if (c > 0) {
            pendingApuCycles = 0
            apu.step(c)
        }
    }

    private fun runCycles(targetCycles: Int) {
        var executed = 0
        while (executed < targetCycles) {
            if (cpu.halted && (memory.ieCache and memory.ifCache) == 0) {
                val remaining = targetCycles - executed
                val jump = if (dmaTimers.activeTimerMask == 0) {
                    remaining
                } else {
                    minOf(remaining, dmaTimers.cyclesUntilNextOverflow())
                }
                cpu.totalCycles += jump
                if (dmaTimers.activeTimerMask != 0) {
                    dmaTimers.stepTimers(jump)
                }
                pendingApuCycles += jump
                if (pendingApuCycles >= 512) flushApuCycles()
                executed += jump
                continue
            }
            val c = cpu.step()
            if (dmaTimers.activeTimerMask != 0) {
                dmaTimers.stepTimers(c)
            }
            pendingApuCycles += c
            if (pendingApuCycles >= 512) flushApuCycles()
            executed += c
        }
        flushApuCycles()
    }

    fun getDebugState(currentFps: Int): HardwareDebugState {
        val dispcnt = memory.readIo16Raw(GbaConstants.REG_DISPCNT)
        return HardwareDebugState(
            pc = cpu.r[15],
            sp = cpu.r[13],
            lr = cpu.r[14],
            cpsr = cpu.cpsr,
            isThumb = cpu.isThumb(),
            videoMode = dispcnt and 7,
            dispcnt = dispcnt,
            ie = memory.readIo16Raw(GbaConstants.REG_IE),
            ifReg = memory.readIo16Raw(GbaConstants.REG_IF),
            ime = memory.readIo16Raw(GbaConstants.REG_IME) and 1,
            frameCount = frameCount,
            fps = currentFps
        )
    }

    fun saveStateToBytes(): ByteArray {
        val baos = ByteArrayOutputStream(460 * 1024)
        DataOutputStream(baos).use { out ->
            out.writeInt(STATE_MAGIC)
            out.writeInt(STATE_VERSION)
            out.writeLong(frameCount)

            // CPU state
            for (v in cpu.r) out.writeInt(v)
            out.writeInt(cpu.cpsr)
            out.writeInt(cpu.spsr)
            for (v in cpu.usrR8to12) out.writeInt(v)
            for (v in cpu.fiqR8to12) out.writeInt(v)
            for (v in cpu.bankSp) out.writeInt(v)
            for (v in cpu.bankLr) out.writeInt(v)
            for (v in cpu.bankSpsr) out.writeInt(v)
            out.writeBoolean(cpu.halted)
            out.writeBoolean(cpu.intrWaitActive)
            out.writeInt(cpu.intrWaitMask)

            // PPU internal affine refs
            out.writeInt(ppu.bg2RefX)
            out.writeInt(ppu.bg2RefY)
            out.writeInt(ppu.bg3RefX)
            out.writeInt(ppu.bg3RefY)

            // DMA & Timers
            for (v in dmaTimers.dmaSrc) out.writeInt(v)
            for (v in dmaTimers.dmaDst) out.writeInt(v)
            for (v in dmaTimers.dmaCount) out.writeInt(v)
            for (v in dmaTimers.dmaCtrl) out.writeInt(v)
            for (v in dmaTimers.timerCounter) out.writeInt(v)
            for (v in dmaTimers.timerReload) out.writeInt(v)
            for (v in dmaTimers.timerCtrl) out.writeInt(v)
            for (v in dmaTimers.timerSubCycles) out.writeInt(v)

            // Memory blocks
            out.write(memory.ewram)
            out.write(memory.iwram)
            out.write(memory.io)
            out.write(memory.pram)
            out.write(memory.vram)
            out.write(memory.oam)

            // Save RAM & Flash state
            out.writeInt(memory.flashState)
            out.writeInt(memory.flashBank)
            out.writeBoolean(memory.flashIdMode)
            out.writeBoolean(memory.flashEraseMode)
            out.writeInt(memory.saveData.size)
            out.write(memory.saveData)
        }
        return baos.toByteArray()
    }

    fun loadStateFromBytes(bytes: ByteArray): Boolean {
        return try {
            DataInputStream(ByteArrayInputStream(bytes)).use { inp ->
                if (inp.readInt() != STATE_MAGIC) return false
                if (inp.readInt() != STATE_VERSION) return false
                frameCount = inp.readLong()

                for (i in 0..15) cpu.r[i] = inp.readInt()
                cpu.cpsr = inp.readInt()
                cpu.spsr = inp.readInt()
                for (i in 0..4) cpu.usrR8to12[i] = inp.readInt()
                for (i in 0..4) cpu.fiqR8to12[i] = inp.readInt()
                for (i in 0..5) cpu.bankSp[i] = inp.readInt()
                for (i in 0..5) cpu.bankLr[i] = inp.readInt()
                for (i in 0..5) cpu.bankSpsr[i] = inp.readInt()
                cpu.halted = inp.readBoolean()
                cpu.intrWaitActive = inp.readBoolean()
                cpu.intrWaitMask = inp.readInt()

                ppu.bg2RefX = inp.readInt()
                ppu.bg2RefY = inp.readInt()
                ppu.bg3RefX = inp.readInt()
                ppu.bg3RefY = inp.readInt()

                for (i in 0..3) dmaTimers.dmaSrc[i] = inp.readInt()
                for (i in 0..3) dmaTimers.dmaDst[i] = inp.readInt()
                for (i in 0..3) dmaTimers.dmaCount[i] = inp.readInt()
                for (i in 0..3) dmaTimers.dmaCtrl[i] = inp.readInt()
                for (i in 0..3) dmaTimers.timerCounter[i] = inp.readInt()
                for (i in 0..3) dmaTimers.timerReload[i] = inp.readInt()
                for (i in 0..3) dmaTimers.timerCtrl[i] = inp.readInt()
                for (i in 0..3) dmaTimers.timerSubCycles[i] = inp.readInt()

                inp.readFully(memory.ewram)
                inp.readFully(memory.iwram)
                inp.readFully(memory.io)
                inp.readFully(memory.pram)
                inp.readFully(memory.vram)
                inp.readFully(memory.oam)

                memory.flashState = inp.readInt()
                memory.flashBank = inp.readInt()
                memory.flashIdMode = inp.readBoolean()
                memory.flashEraseMode = inp.readBoolean()
                val saveLen = inp.readInt()
                if (saveLen == memory.saveData.size) {
                    inp.readFully(memory.saveData)
                } else {
                    val tmp = ByteArray(saveLen)
                    inp.readFully(tmp)
                    System.arraycopy(tmp, 0, memory.saveData, 0, minOf(tmp.size, memory.saveData.size))
                }
                memory.syncIrqCaches()
                dmaTimers.syncActiveTimerMask()
                pendingApuCycles = 0
                apu.reset()
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val STATE_MAGIC = 0x56414742 // "VAGB"
        private const val STATE_VERSION = 1
    }
}
