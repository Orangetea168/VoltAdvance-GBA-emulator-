package com.example.gba.core

class GbaDmaTimers(private val mem: GbaMemory) {
    // 4 DMA channels
    val dmaSrc = IntArray(4)
    val dmaDst = IntArray(4)
    val dmaCount = IntArray(4)
    val dmaCtrl = IntArray(4)

    // 4 Timers
    val timerCounter = IntArray(4)
    val timerReload = IntArray(4)
    val timerCtrl = IntArray(4)
    val timerSubCycles = IntArray(4)

    var activeTimerMask: Int = 0
        private set

    var onTimerOverflow: ((timer: Int) -> Unit)? = null

    fun reset() {
        dmaSrc.fill(0)
        dmaDst.fill(0)
        dmaCount.fill(0)
        dmaCtrl.fill(0)
        timerCounter.fill(0)
        timerReload.fill(0)
        timerCtrl.fill(0)
        timerSubCycles.fill(0)
        activeTimerMask = 0
    }

    fun syncActiveTimerMask() {
        var mask = 0
        for (t in 0..3) {
            val ctrl = timerCtrl[t]
            if ((ctrl and 0x80) != 0 && (t == 0 || (ctrl and 0x04) == 0)) {
                mask = mask or (1 shl t)
            }
        }
        activeTimerMask = mask
    }

    fun onDmaControlWrite(ch: Int, value: Int) {
        val wasEnabled = (dmaCtrl[ch] and 0x8000) != 0
        val nowEnabled = (value and 0x8000) != 0
        dmaCtrl[ch] = value

        if (!wasEnabled && nowEnabled) {
            val base = 0x0B0 + ch * 12
            dmaSrc[ch] = mem.readIo32Raw(base) and (if (ch == 0) 0x07FFFFFF else 0x0FFFFFFF)
            dmaDst[ch] = mem.readIo32Raw(base + 4) and (if (ch == 3) 0x0FFFFFFF else 0x07FFFFFF)
            var cnt = mem.readIo16Raw(base + 8)
            if (cnt == 0) cnt = if (ch == 3) 0x10000 else 0x4000
            dmaCount[ch] = cnt

            val timing = (value ushr 12) and 3
            if (timing == 0) {
                executeDma(ch)
            }
        }
    }

    fun triggerVBlankDma() {
        for (ch in 0..3) {
            if ((dmaCtrl[ch] and 0x8000) != 0 && ((dmaCtrl[ch] ushr 12) and 3) == 1) {
                executeDma(ch)
            }
        }
    }

    fun triggerHBlankDma() {
        for (ch in 0..3) {
            if ((dmaCtrl[ch] and 0x8000) != 0 && ((dmaCtrl[ch] ushr 12) and 3) == 2) {
                executeDma(ch)
            }
        }
    }

    fun triggerSoundFifoDma(fifo: Int) {
        val ch = if (fifo == 0) 1 else 2
        if ((dmaCtrl[ch] and 0x8000) != 0 && ((dmaCtrl[ch] ushr 12) and 3) == 3) {
            val targetAddr = if (fifo == 0) 0x040000A0 else 0x040000A4
            if (dmaDst[ch] == targetAddr) {
                executeSoundDma(ch, targetAddr)
            }
        }
    }

    private fun executeSoundDma(ch: Int, fifoAddr: Int) {
        val ctrl = dmaCtrl[ch]
        val srcMode = (ctrl ushr 7) and 3
        var src = dmaSrc[ch] and 0xFFFFFFFC.toInt()
        for (i in 0 until 4) {
            mem.write32(fifoAddr, mem.read32(src))
            src = when (srcMode) {
                0 -> src + 4
                1 -> src - 4
                else -> src
            }
        }
        dmaSrc[ch] = src
        if ((ctrl and 0x4000) != 0) {
            mem.requestIrq(GbaConstants.IRQ_DMA0 shl ch)
        }
    }

    private fun executeDma(ch: Int) {
        val ctrl = dmaCtrl[ch]
        val is32 = (ctrl and 0x0400) != 0
        val step = if (is32) 4 else 2
        val dstMode = (ctrl ushr 5) and 3
        val srcMode = (ctrl ushr 7) and 3
        val repeat = (ctrl and 0x0200) != 0
        val timing = (ctrl ushr 12) and 3

        var src = dmaSrc[ch] and if (is32) 0xFFFFFFFC.toInt() else 0xFFFFFFFE.toInt()
        var dst = dmaDst[ch] and if (is32) 0xFFFFFFFC.toInt() else 0xFFFFFFFE.toInt()
        val count = dmaCount[ch]

        if (ch == 3 && mem.saveType == SaveType.EEPROM && ((dst ushr 24) and 0xFF) == 0x0D) {
            mem.eeprom.configureAddressWidthFromDmaCount(count)
        }

        for (i in 0 until count) {
            if (is32) {
                mem.write32(dst, mem.read32(src))
            } else {
                mem.write16(dst, mem.read16(src))
            }
            src = when (srcMode) {
                0 -> src + step
                1 -> src - step
                else -> src
            }
            dst = when (dstMode) {
                0, 3 -> dst + step
                1 -> dst - step
                else -> dst
            }
        }

        dmaSrc[ch] = src
        dmaDst[ch] = dst

        if ((ctrl and 0x4000) != 0) {
            mem.requestIrq(GbaConstants.IRQ_DMA0 shl ch)
        }

        if (repeat && timing != 0) {
            val base = 0x0B0 + ch * 12
            var cnt = mem.readIo16Raw(base + 8)
            if (cnt == 0) cnt = if (ch == 3) 0x10000 else 0x4000
            dmaCount[ch] = cnt
            if (dstMode == 3) {
                dmaDst[ch] = mem.readIo32Raw(base + 4) and (if (ch == 3) 0x0FFFFFFF else 0x07FFFFFF)
            }
        } else {
            dmaCtrl[ch] = ctrl and 0x7FFF
            val ctrlOffset = 0x0BA + ch * 12
            mem.writeIo16Raw(ctrlOffset, dmaCtrl[ch])
        }
    }

    fun onTimerReloadWrite(timer: Int, value: Int) {
        timerReload[timer] = value and 0xFFFF
    }

    fun onTimerControlWrite(timer: Int, value: Int) {
        val wasEnabled = (timerCtrl[timer] and 0x80) != 0
        val nowEnabled = (value and 0x80) != 0
        timerCtrl[timer] = value and 0xFF
        if (!wasEnabled && nowEnabled) {
            timerCounter[timer] = timerReload[timer]
            timerSubCycles[timer] = 0
        }
        syncActiveTimerMask()
    }

    fun readTimerCounter(timer: Int): Int = timerCounter[timer] and 0xFFFF

    fun cyclesUntilNextOverflow(): Int {
        val mask = activeTimerMask
        if (mask == 0) return Int.MAX_VALUE
        var minCycles = Int.MAX_VALUE
        for (t in 0..3) {
            if ((mask and (1 shl t)) == 0) continue
            val prescaler = PRESCALERS[timerCtrl[t] and 3]
            val ticksRemaining = 0x10000 - (timerCounter[t] and 0xFFFF)
            val cyclesNeeded = (ticksRemaining * prescaler - timerSubCycles[t]).coerceAtLeast(1)
            if (cyclesNeeded < minCycles) minCycles = cyclesNeeded
        }
        return minCycles
    }

    fun stepTimers(cycles: Int) {
        val mask = activeTimerMask
        if (mask == 0) return
        for (t in 0..3) {
            if ((mask and (1 shl t)) == 0) continue
            val prescaler = PRESCALERS[timerCtrl[t] and 3]
            val acc = timerSubCycles[t] + cycles
            val ticks = acc / prescaler
            timerSubCycles[t] = acc - ticks * prescaler
            if (ticks > 0) {
                advanceTimer(t, ticks)
            }
        }
    }

    private fun advanceTimer(t: Int, ticks: Int) {
        var total = timerCounter[t] + ticks
        while (total >= 0x10000) {
            total = timerReload[t] + (total - 0x10000)
            if ((timerCtrl[t] and 0x40) != 0) {
                mem.requestIrq(GbaConstants.IRQ_TIMER0 shl t)
            }
            onTimerOverflow?.invoke(t)
            if (t < 3 && (timerCtrl[t + 1] and 0x84) == 0x84) {
                advanceTimer(t + 1, 1)
            }
        }
        timerCounter[t] = total and 0xFFFF
    }

    companion object {
        private val PRESCALERS = intArrayOf(1, 64, 256, 1024)
    }
}
