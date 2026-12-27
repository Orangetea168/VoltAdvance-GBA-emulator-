package com.example.gba.core

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GbaBiosHle(private val mem: GbaMemory) {

    fun executeSwi(swiNum: Int, cpu: Arm7TdmiCpu) {
        when (swiNum and 0xFF) {
            0x00 -> softReset(cpu)
            0x01 -> registerRamReset(cpu.r[0])
            0x02 -> cpu.halted = true
            0x03 -> cpu.halted = true
            0x04 -> intrWait(cpu, cpu.r[0] != 0, cpu.r[1])
            0x05 -> intrWait(cpu, true, GbaConstants.IRQ_VBLANK)
            0x06 -> div(cpu, cpu.r[0], cpu.r[1])
            0x07 -> div(cpu, cpu.r[1], cpu.r[0])
            0x08 -> {
                val v = cpu.r[0].toLong() and 0xFFFFFFFFL
                cpu.r[0] = sqrt(v.toDouble()).toInt()
            }
            0x09 -> arcTan(cpu)
            0x0A -> arcTan2(cpu)
            0x0B -> cpuSet(cpu.r[0], cpu.r[1], cpu.r[2])
            0x0C -> cpuFastSet(cpu.r[0], cpu.r[1], cpu.r[2])
            0x0D -> cpu.r[0] = 0xBAAE187F.toInt() // GetBiosChecksum
            0x0E -> bgAffineSet(cpu.r[0], cpu.r[1], cpu.r[2])
            0x0F -> objAffineSet(cpu.r[0], cpu.r[1], cpu.r[2], cpu.r[3])
            0x10 -> bitUnPack(cpu.r[0], cpu.r[1], cpu.r[2])
            0x11 -> lz77UnComp(cpu.r[0], cpu.r[1], vramMode = false)
            0x12 -> lz77UnComp(cpu.r[0], cpu.r[1], vramMode = true)
            0x13 -> huffUnComp(cpu.r[0], cpu.r[1])
            0x14 -> rlUnComp(cpu.r[0], cpu.r[1], vramMode = false)
            0x15 -> rlUnComp(cpu.r[0], cpu.r[1], vramMode = true)
            0x16 -> diffUnFilter8(cpu.r[0], cpu.r[1], vramMode = false)
            0x17 -> diffUnFilter8(cpu.r[0], cpu.r[1], vramMode = true)
            0x18 -> diffUnFilter16(cpu.r[0], cpu.r[1])
            0x1F -> midiKey2Freq(cpu)
        }
    }

    private fun softReset(cpu: Arm7TdmiCpu) {
        val flag = mem.iwram[0x7FFA].toInt() and 0xFF
        cpu.reset()
        cpu.r[15] = if (flag != 0) 0x02000000 else 0x08000000
        cpu.branched = true
    }

    private fun registerRamReset(flags: Int) {
        if ((flags and 0x01) != 0) mem.ewram.fill(0)
        if ((flags and 0x02) != 0) mem.iwram.fill(0, 0, 0x7E00)
        if ((flags and 0x04) != 0) mem.pram.fill(0)
        if ((flags and 0x08) != 0) mem.vram.fill(0)
        if ((flags and 0x10) != 0) mem.oam.fill(0)
        if ((flags and 0x80) != 0) {
            mem.writeIo16Raw(GbaConstants.REG_DISPCNT, 0x0080)
        }
    }

    private fun intrWait(cpu: Arm7TdmiCpu, discardOld: Boolean, flags: Int) {
        // Enable master interrupts
        mem.writeIo16Raw(GbaConstants.REG_IME, 1)
        val biosFlagsAddr = 0x03007FF8
        if (discardOld) {
            val cur = mem.read16(biosFlagsAddr)
            mem.write16(biosFlagsAddr, cur and flags.inv())
            // Also clear raw IF if no custom IRQ handler is installed
            if (mem.read32(0x03007FFC) == 0) {
                val rawIf = mem.readIo16Raw(GbaConstants.REG_IF)
                mem.writeIo16Raw(GbaConstants.REG_IF, rawIf and flags.inv())
            }
        }
        val cur = mem.read16(biosFlagsAddr)
        if ((cur and flags) != 0) {
            mem.write16(biosFlagsAddr, cur and flags.inv())
            return
        }
        // Real GBA BIOS clears CPSR I-bit while halted in IntrWait so IRQs can fire
        cpu.cpsr = cpu.cpsr and Arm7TdmiCpu.FLAG_I.inv()
        cpu.halted = true
        cpu.intrWaitActive = true
        cpu.intrWaitMask = flags
    }

    private fun div(cpu: Arm7TdmiCpu, num: Int, den: Int) {
        if (den == 0) {
            cpu.r[0] = if (num < 0) -1 else 1
            cpu.r[1] = num
            cpu.r[3] = 1
            return
        }
        val q = num / den
        val r = num % den
        cpu.r[0] = q
        cpu.r[1] = r
        cpu.r[3] = if (q < 0) -q else q
    }

    private fun arcTan(cpu: Arm7TdmiCpu) {
        val x = cpu.r[0].toShort().toDouble() / 16384.0
        val angle = atan(x) * (16384.0 / (Math.PI / 2.0))
        cpu.r[0] = angle.toInt()
    }

    private fun arcTan2(cpu: Arm7TdmiCpu) {
        val x = cpu.r[0].toShort().toDouble()
        val y = cpu.r[1].toShort().toDouble()
        var angle = atan2(y, x) / (2.0 * Math.PI)
        if (angle < 0.0) angle += 1.0
        cpu.r[0] = (angle * 65536.0).toInt() and 0xFFFF
    }

    private fun cpuSet(srcAddr: Int, dstAddr: Int, cnt: Int) {
        val count = cnt and 0x1FFFFF
        val fixed = (cnt and (1 shl 24)) != 0
        val word32 = (cnt and (1 shl 26)) != 0
        var src = srcAddr
        var dst = dstAddr
        if (word32) {
            src = src and 0xFFFFFFFC.toInt()
            dst = dst and 0xFFFFFFFC.toInt()
            val fixedVal = if (fixed) mem.read32(src) else 0
            for (i in 0 until count) {
                val v = if (fixed) fixedVal else mem.read32(src)
                mem.write32(dst, v)
                if (!fixed) src += 4
                dst += 4
            }
        } else {
            src = src and 0xFFFFFFFE.toInt()
            dst = dst and 0xFFFFFFFE.toInt()
            val fixedVal = if (fixed) mem.read16(src) else 0
            for (i in 0 until count) {
                val v = if (fixed) fixedVal else mem.read16(src)
                mem.write16(dst, v)
                if (!fixed) src += 2
                dst += 2
            }
        }
    }

    private fun cpuFastSet(srcAddr: Int, dstAddr: Int, cnt: Int) {
        val rawCount = cnt and 0x1FFFFF
        val count = (rawCount + 7) and 0x1FFFF8
        val fixed = (cnt and (1 shl 24)) != 0
        var src = srcAddr and 0xFFFFFFFC.toInt()
        var dst = dstAddr and 0xFFFFFFFC.toInt()
        val fixedVal = if (fixed) mem.read32(src) else 0
        for (i in 0 until count) {
            val v = if (fixed) fixedVal else mem.read32(src)
            mem.write32(dst, v)
            if (!fixed) src += 4
            dst += 4
        }
    }

    private fun bgAffineSet(srcAddr: Int, dstAddr: Int, count: Int) {
        var src = srcAddr
        var dst = dstAddr
        for (i in 0 until count) {
            val bgX = mem.read32(src)
            val bgY = mem.read32(src + 4)
            val dispX = mem.read16(src + 8).toShort().toInt()
            val dispY = mem.read16(src + 10).toShort().toInt()
            val sx = mem.read16(src + 12).toShort().toDouble() / 256.0
            val sy = mem.read16(src + 14).toShort().toDouble() / 256.0
            val angle = ((mem.read16(src + 16) ushr 8) and 0xFF) * (2.0 * Math.PI / 256.0)
            src += 20

            val cosA = cos(angle)
            val sinA = sin(angle)
            val pa = (cosA * sx * 256.0).toInt()
            val pb = (-sinA * sx * 256.0).toInt()
            val pc = (sinA * sy * 256.0).toInt()
            val pd = (cosA * sy * 256.0).toInt()

            val rx = bgX - (pa * dispX + pb * dispY)
            val ry = bgY - (pc * dispX + pd * dispY)

            mem.write16(dst, pa)
            mem.write16(dst + 2, pb)
            mem.write16(dst + 4, pc)
            mem.write16(dst + 6, pd)
            mem.write32(dst + 8, rx)
            mem.write32(dst + 12, ry)
            dst += 16
        }
    }

    private fun objAffineSet(srcAddr: Int, dstAddr: Int, count: Int, offset: Int) {
        var src = srcAddr
        var dst = dstAddr
        for (i in 0 until count) {
            val sx = mem.read16(src).toShort().toDouble() / 256.0
            val sy = mem.read16(src + 2).toShort().toDouble() / 256.0
            val angle = ((mem.read16(src + 4) ushr 8) and 0xFF) * (2.0 * Math.PI / 256.0)
            src += 8

            val cosA = cos(angle)
            val sinA = sin(angle)
            mem.write16(dst, (cosA * sx * 256.0).toInt())
            mem.write16(dst + offset, (-sinA * sx * 256.0).toInt())
            mem.write16(dst + offset * 2, (sinA * sy * 256.0).toInt())
            mem.write16(dst + offset * 3, (cosA * sy * 256.0).toInt())
            dst += offset * 4
        }
    }

    private fun bitUnPack(srcAddr: Int, dstAddr: Int, infoAddr: Int) {
        val len = mem.read16(infoAddr)
        val srcWidth = mem.read8(infoAddr + 2)
        val dstWidth = mem.read8(infoAddr + 3)
        val dataOffsetField = mem.read32(infoAddr + 4)
        val dataOffset = dataOffsetField and 0x7FFFFFFF
        val zeroFlag = (dataOffsetField and Int.MIN_VALUE) != 0
        if (srcWidth == 0 || dstWidth == 0) return

        val srcMask = (1 shl srcWidth) - 1
        var src = srcAddr
        var dst = dstAddr
        var outBuf = 0
        var outBits = 0

        for (i in 0 until len) {
            var byteVal = mem.read8(src++)
            var bitsLeft = 8
            while (bitsLeft > 0) {
                var unit = byteVal and srcMask
                byteVal = byteVal ushr srcWidth
                bitsLeft -= srcWidth
                if (unit != 0 || zeroFlag) unit += dataOffset
                outBuf = outBuf or (unit shl outBits)
                outBits += dstWidth
                if (outBits >= 32) {
                    mem.write32(dst, outBuf)
                    dst += 4
                    outBuf = 0
                    outBits = 0
                }
            }
        }
        if (outBits > 0) {
            mem.write32(dst, outBuf)
        }
    }

    private fun lz77UnComp(srcAddr: Int, dstAddr: Int, vramMode: Boolean) {
        val header = mem.read32(srcAddr)
        val decompSize = header ushr 8
        var src = srcAddr + 4
        var dst = dstAddr
        var written = 0
        var halfBuf = 0
        var halfPending = false
        val outHistory = ByteArray(decompSize.coerceAtMost(256 * 1024))

        fun emitByte(b: Int) {
            if (written < outHistory.size) outHistory[written] = b.toByte()
            if (vramMode) {
                if (!halfPending) {
                    halfBuf = b and 0xFF
                    halfPending = true
                } else {
                    mem.write16(dst, halfBuf or ((b and 0xFF) shl 8))
                    dst += 2
                    halfPending = false
                }
            } else {
                mem.write8(dst++, b)
            }
            written++
        }

        while (written < decompSize) {
            val flags = mem.read8(src++)
            for (bit in 7 downTo 0) {
                if (written >= decompSize) break
                if (((flags ushr bit) and 1) == 0) {
                    emitByte(mem.read8(src++))
                } else {
                    val b1 = mem.read8(src++)
                    val b2 = mem.read8(src++)
                    val length = ((b1 ushr 4) and 0xF) + 3
                    val disp = (((b1 and 0xF) shl 8) or b2) + 1
                    for (k in 0 until length) {
                        if (written >= decompSize) break
                        val refIdx = written - disp
                        val b = if (refIdx in outHistory.indices) outHistory[refIdx].toInt() and 0xFF else 0
                        emitByte(b)
                    }
                }
            }
        }
        if (vramMode && halfPending) {
            mem.write16(dst, halfBuf)
        }
    }

    private fun huffUnComp(srcAddr: Int, dstAddr: Int) {
        val header = mem.read32(srcAddr)
        val bitDepth = header and 0xF
        if (bitDepth != 4 && bitDepth != 8) return
        val decompSize = header ushr 8
        val treeSize = (mem.read8(srcAddr + 4) + 1) * 2
        val treeBase = srcAddr + 5
        var src = srcAddr + 4 + treeSize
        var dst = dstAddr
        var written = 0
        var nodeAddr = treeBase
        var outWord = 0
        var outBits = 0

        while (written < decompSize) {
            val data = mem.read32(src)
            src += 4
            for (bit in 31 downTo 0) {
                if (written >= decompSize) break
                val node = mem.read8(nodeAddr)
                val right = ((data ushr bit) and 1) != 0
                val isLeaf = if (right) (node and 0x40) != 0 else (node and 0x80) != 0
                val nextOffset = ((node and 0x3F) + 1) * 2
                nodeAddr = (nodeAddr and 0xFFFFFFFE.toInt()) + nextOffset + if (right) 1 else 0
                if (isLeaf) {
                    val value = mem.read8(nodeAddr)
                    outWord = outWord or (value shl outBits)
                    outBits += bitDepth
                    if (outBits == 32) {
                        mem.write32(dst, outWord)
                        dst += 4
                        written += 4
                        outWord = 0
                        outBits = 0
                    }
                    nodeAddr = treeBase
                }
            }
        }
    }

    private fun rlUnComp(srcAddr: Int, dstAddr: Int, vramMode: Boolean) {
        val header = mem.read32(srcAddr)
        val decompSize = header ushr 8
        var src = srcAddr + 4
        var dst = dstAddr
        var written = 0
        var halfBuf = 0
        var halfPending = false

        fun emitByte(b: Int) {
            if (vramMode) {
                if (!halfPending) {
                    halfBuf = b and 0xFF
                    halfPending = true
                } else {
                    mem.write16(dst, halfBuf or ((b and 0xFF) shl 8))
                    dst += 2
                    halfPending = false
                }
            } else {
                mem.write8(dst++, b)
            }
            written++
        }

        while (written < decompSize) {
            val flag = mem.read8(src++)
            if ((flag and 0x80) != 0) {
                val len = (flag and 0x7F) + 3
                val b = mem.read8(src++)
                for (i in 0 until len) {
                    if (written >= decompSize) break
                    emitByte(b)
                }
            } else {
                val len = (flag and 0x7F) + 1
                for (i in 0 until len) {
                    if (written >= decompSize) break
                    emitByte(mem.read8(src++))
                }
            }
        }
        if (vramMode && halfPending) {
            mem.write16(dst, halfBuf)
        }
    }

    private fun diffUnFilter8(srcAddr: Int, dstAddr: Int, vramMode: Boolean) {
        val header = mem.read32(srcAddr)
        val size = header ushr 8
        var src = srcAddr + 4
        var dst = dstAddr
        var acc = 0
        var halfBuf = 0
        var halfPending = false
        for (i in 0 until size) {
            acc = (acc + mem.read8(src++)) and 0xFF
            if (vramMode) {
                if (!halfPending) {
                    halfBuf = acc
                    halfPending = true
                } else {
                    mem.write16(dst, halfBuf or (acc shl 8))
                    dst += 2
                    halfPending = false
                }
            } else {
                mem.write8(dst++, acc)
            }
        }
        if (vramMode && halfPending) {
            mem.write16(dst, halfBuf)
        }
    }

    private fun diffUnFilter16(srcAddr: Int, dstAddr: Int) {
        val header = mem.read32(srcAddr)
        val size = (header ushr 8) / 2
        var src = srcAddr + 4
        var dst = dstAddr
        var acc = 0
        for (i in 0 until size) {
            acc = (acc + mem.read16(src)) and 0xFFFF
            src += 2
            mem.write16(dst, acc)
            dst += 2
        }
    }

    private fun midiKey2Freq(cpu: Arm7TdmiCpu) {
        val waveDataAddr = cpu.r[0]
        val mk = cpu.r[1] and 0xFF
        val fp = cpu.r[2] and 0xFF
        val baseFreq = mem.read32(waveDataAddr + 4).toLong() and 0xFFFFFFFFL
        val semi = (180.0 - mk.toDouble() - (fp.toDouble() / 256.0)) / 12.0
        val result = baseFreq.toDouble() / Math.pow(2.0, semi)
        cpu.r[0] = result.toLong().toInt()
    }
}
