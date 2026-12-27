package com.example.gba.core

class Arm7TdmiCpu(
    val mem: GbaMemory,
    val biosHle: GbaBiosHle
) {
    val r = IntArray(16)
    var cpsr: Int = MODE_SYS
    var spsr: Int = 0

    // Banked registers per mode
    val usrR8to12 = IntArray(5)
    val fiqR8to12 = IntArray(5)
    val bankSp = IntArray(6) // 0=USR/SYS, 1=FIQ, 2=IRQ, 3=SVC, 4=ABT, 5=UND
    val bankLr = IntArray(6)
    val bankSpsr = IntArray(6)

    var halted: Boolean = false
    var intrWaitActive: Boolean = false
    var intrWaitMask: Int = 0
    var branched: Boolean = false
    var totalCycles: Long = 0L

    private val thumbDecoder = ThumbDecoder(this, mem)

    // Reusable shift carry out to avoid allocations
    var shiftCarry: Boolean = false

    fun reset() {
        r.fill(0)
        usrR8to12.fill(0)
        fiqR8to12.fill(0)
        bankSp.fill(0)
        bankLr.fill(0)
        bankSpsr.fill(0)

        // Post-BIOS GBA initial stack pointers
        bankSp[0] = 0x03007F00 // USR/SYS
        bankSp[2] = 0x03007FA0 // IRQ
        bankSp[3] = 0x03007FE0 // SVC

        cpsr = MODE_SYS
        spsr = 0
        r[13] = bankSp[0]
        r[14] = 0
        r[15] = 0x08000000
        halted = false
        intrWaitActive = false
        intrWaitMask = 0
        branched = false
        totalCycles = 0L
    }

    fun isThumb(): Boolean = (cpsr and FLAG_T) != 0

    fun modeIndex(mode: Int): Int = when (mode and 0x1F) {
        MODE_FIQ -> 1
        MODE_IRQ -> 2
        MODE_SVC -> 3
        MODE_ABT -> 4
        MODE_UND -> 5
        else -> 0
    }

    fun setMode(newMode: Int) {
        val oldMode = cpsr and 0x1F
        val targetMode = newMode and 0x1F
        if (oldMode == targetMode) return

        val oldIdx = modeIndex(oldMode)
        val newIdx = modeIndex(targetMode)

        // Save current banked registers
        bankSp[oldIdx] = r[13]
        bankLr[oldIdx] = r[14]
        if (oldIdx != 0) bankSpsr[oldIdx] = spsr

        if (oldMode == MODE_FIQ) {
            for (i in 0..4) fiqR8to12[i] = r[8 + i]
            for (i in 0..4) r[8 + i] = usrR8to12[i]
        } else if (targetMode == MODE_FIQ) {
            for (i in 0..4) usrR8to12[i] = r[8 + i]
            for (i in 0..4) r[8 + i] = fiqR8to12[i]
        }

        // Load new banked registers
        r[13] = bankSp[newIdx]
        r[14] = bankLr[newIdx]
        if (newIdx != 0) spsr = bankSpsr[newIdx]

        cpsr = (cpsr and 0x1F.inv()) or targetMode
    }

    fun checkInterrupts(): Boolean {
        val pending = mem.ieCache and mem.ifCache
        if (pending == 0) return false

        // Wake from HALT whenever any enabled IRQ is pending
        halted = false

        if (mem.imeCache == 0 || (cpsr and FLAG_I) != 0) return false

        val userHandler = mem.read32(0x03007FFC)
        if (userHandler == 0) {
            // Minimal homebrew without custom IRQ handler: satisfy IntrWait directly
            if (intrWaitActive && (pending and intrWaitMask) != 0) {
                mem.writeIo16Raw(GbaConstants.REG_IF, mem.ifCache and intrWaitMask.inv())
                intrWaitActive = false
                intrWaitMask = 0
            }
            return false
        }

        // Dispatch hardware IRQ to BIOS vector 0x00000018
        val savedCpsr = cpsr
        val returnAddr = r[15] + 4
        setMode(MODE_IRQ)
        spsr = savedCpsr
        cpsr = (cpsr and FLAG_T.inv()) or FLAG_I
        r[14] = returnAddr
        r[15] = 0x00000018
        return true
    }

    fun step(): Int {
        if (checkInterrupts()) {
            totalCycles += 4
            return 4
        }

        // If returning to non-IRQ mode while in IntrWait, check BIOS IRQ flags at 0x03007FF8
        if (intrWaitActive && (cpsr and 0x1F) != MODE_IRQ) {
            val biosFlags = mem.read16(0x03007FF8)
            if ((biosFlags and intrWaitMask) != 0) {
                mem.write16(0x03007FF8, biosFlags and intrWaitMask.inv())
                intrWaitActive = false
                intrWaitMask = 0
                halted = false
            } else {
                halted = true
            }
        }

        if (halted) {
            totalCycles += 4
            return 4
        }

        branched = false
        val cycles = if ((cpsr and FLAG_T) != 0) {
            val fetchAddr = r[15] and 0xFFFFFFFE.toInt()
            val instr = mem.read16(fetchAddr)
            val nextPc = fetchAddr + 2
            r[15] = fetchAddr + 4
            val c = thumbDecoder.execute(instr, nextPc)
            if (!branched) r[15] = nextPc
            c
        } else {
            val fetchAddr = r[15] and 0xFFFFFFFC.toInt()
            val instr = mem.read32(fetchAddr)
            val nextPc = fetchAddr + 4
            r[15] = fetchAddr + 8
            val c = executeArm(instr, fetchAddr)
            if (!branched) r[15] = nextPc
            c
        }
        totalCycles += cycles
        return cycles
    }

    fun checkCondition(cond: Int): Boolean {
        val n = (cpsr and FLAG_N) != 0
        val z = (cpsr and FLAG_Z) != 0
        val c = (cpsr and FLAG_C) != 0
        val v = (cpsr and FLAG_V) != 0
        return when (cond) {
            0x0 -> z                  // EQ
            0x1 -> !z                 // NE
            0x2 -> c                  // CS/HS
            0x3 -> !c                 // CC/LO
            0x4 -> n                  // MI
            0x5 -> !n                 // PL
            0x6 -> v                  // VS
            0x7 -> !v                 // VC
            0x8 -> c && !z            // HI
            0x9 -> !c || z            // LS
            0xA -> n == v             // GE
            0xB -> n != v             // LT
            0xC -> !z && (n == v)     // GT
            0xD -> z || (n != v)      // LE
            0xE -> true               // AL
            else -> false
        }
    }

    private fun executeArm(instr: Int, fetchAddr: Int): Int {
        val cond = (instr ushr 28) and 0xF
        if (cond != 0xE && !checkCondition(cond)) return 1

        // Branch and Exchange (BX)
        if ((instr and 0x0FFFFFF0) == 0x012FFF10) {
            val rm = instr and 0xF
            val target = r[rm]
            if ((target and 1) != 0) {
                cpsr = cpsr or FLAG_T
                r[15] = target and 0xFFFFFFFE.toInt()
            } else {
                cpsr = cpsr and FLAG_T.inv()
                r[15] = target and 0xFFFFFFFC.toInt()
            }
            branched = true
            return 3
        }

        // Software Interrupt (SWI)
        if ((instr and 0x0F000000) == 0x0F000000) {
            val swiNum = (instr ushr 16) and 0xFF
            biosHle.executeSwi(swiNum, this)
            return 8
        }

        // Branch / Branch with Link (B / BL)
        if ((instr and 0x0E000000) == 0x0A000000) {
            if ((instr and 0x01000000) != 0) {
                r[14] = fetchAddr + 4
            }
            val offset = ((instr shl 8) shr 6) // sign-extend 24-bit and * 4
            r[15] = (r[15] + offset) and 0xFFFFFFFC.toInt()
            branched = true
            return 3
        }

        // Block Data Transfer (LDM / STM)
        if ((instr and 0x0E000000) == 0x08000000) {
            return executeBlockTransfer(instr)
        }

        // Single Data Transfer (LDR / STR / LDRB / STRB)
        if ((instr and 0x0C000000) == 0x04000000) {
            return executeSingleTransfer(instr)
        }

        val bits27to25 = (instr ushr 25) and 7
        if (bits27to25 == 0) {
            val bits7to4 = (instr ushr 4) and 0xF
            // Multiply / Multiply Long
            if (bits7to4 == 0x9) {
                if ((instr and 0x0FB00FF0) == 0x01000090) {
                    return executeSwap(instr)
                }
                if ((instr and 0x0F8000F0) == 0x00800090) {
                    return executeMultiplyLong(instr)
                }
                if ((instr and 0x0FC000F0) == 0x00000090) {
                    return executeMultiply(instr)
                }
            }
            // Halfword & Signed Data Transfer
            if ((instr and 0x90) == 0x90 && (bits7to4 == 0xB || bits7to4 == 0xD || bits7to4 == 0xF)) {
                return executeHalfwordTransfer(instr)
            }
        }

        // PSR Transfer (MRS / MSR)
        if ((instr and 0x0FBF0FFF) == 0x010F0000) {
            val rd = (instr ushr 12) and 0xF
            val useSpsr = (instr and (1 shl 22)) != 0
            r[rd] = if (useSpsr) spsr else cpsr
            return 1
        }
        if ((instr and 0x0FB0FFF0) == 0x0120F000 || (instr and 0x0FB0F000) == 0x0320F000) {
            return executeMsr(instr)
        }

        // Data Processing
        if ((instr and 0x0C000000) == 0x00000000) {
            return executeDataProcessing(instr)
        }

        return 1
    }

    private fun executeMsr(instr: Int): Int {
        val imm = (instr and (1 shl 25)) != 0
        val useSpsr = (instr and (1 shl 22)) != 0
        val value = if (imm) {
            val imm8 = instr and 0xFF
            val rot = ((instr ushr 8) and 0xF) * 2
            Integer.rotateRight(imm8, rot)
        } else {
            r[instr and 0xF]
        }
        var mask = 0
        if ((instr and (1 shl 16)) != 0) mask = mask or 0x000000FF
        if ((instr and (1 shl 17)) != 0) mask = mask or 0x0000FF00
        if ((instr and (1 shl 18)) != 0) mask = mask or 0x00FF0000
        if ((instr and (1 shl 19)) != 0) mask = mask or 0xFF000000.toInt()

        if (useSpsr) {
            if (modeIndex(cpsr) != 0) {
                spsr = (spsr and mask.inv()) or (value and mask)
            }
        } else {
            val oldMode = cpsr and 0x1F
            if (oldMode == MODE_USR) mask = mask and 0xFF000000.toInt()
            val newCpsr = (cpsr and mask.inv()) or (value and mask)
            if ((newCpsr and 0x1F) != oldMode) {
                cpsr = (newCpsr and 0x1F.inv()) or oldMode
                setMode(newCpsr and 0x1F)
            } else {
                cpsr = newCpsr
            }
        }
        return 1
    }

    private fun executeDataProcessing(instr: Int): Int {
        val imm = (instr and (1 shl 25)) != 0
        val opcode = (instr ushr 21) and 0xF
        val setFlags = (instr and (1 shl 20)) != 0
        val rn = (instr ushr 16) and 0xF
        val rd = (instr ushr 12) and 0xF

        shiftCarry = (cpsr and FLAG_C) != 0
        var rnVal = r[rn]
        val op2: Int
        if (imm) {
            val imm8 = instr and 0xFF
            val rot = ((instr ushr 8) and 0xF) * 2
            op2 = if (rot == 0) imm8 else {
                val res = Integer.rotateRight(imm8, rot)
                shiftCarry = (res and Int.MIN_VALUE) != 0
                res
            }
        } else {
            val rm = instr and 0xF
            val shiftType = (instr ushr 5) and 3
            val byReg = (instr and (1 shl 4)) != 0
            val rmVal = if (byReg && rm == 15) r[15] + 4 else r[rm]
            if (byReg && rn == 15) rnVal += 4
            val shiftAmt = if (byReg) r[(instr ushr 8) and 0xF] and 0xFF else (instr ushr 7) and 0x1F
            op2 = applyBarrelShift(rmVal, shiftType, shiftAmt, !byReg)
        }

        val cIn = if ((cpsr and FLAG_C) != 0) 1 else 0
        var writeResult = true
        val result: Int = when (opcode) {
            0x0 -> rnVal and op2                                    // AND
            0x1 -> rnVal xor op2                                    // EOR
            0x2 -> subWithFlags(rnVal, op2, setFlags)               // SUB
            0x3 -> subWithFlags(op2, rnVal, setFlags)               // RSB
            0x4 -> addWithFlags(rnVal, op2, setFlags)               // ADD
            0x5 -> adcWithFlags(rnVal, op2, cIn, setFlags)          // ADC
            0x6 -> sbcWithFlags(rnVal, op2, cIn, setFlags)          // SBC
            0x7 -> sbcWithFlags(op2, rnVal, cIn, setFlags)          // RSC
            0x8 -> { writeResult = false; rnVal and op2 }           // TST
            0x9 -> { writeResult = false; rnVal xor op2 }           // TEQ
            0xA -> { writeResult = false; subWithFlags(rnVal, op2, true) } // CMP
            0xB -> { writeResult = false; addWithFlags(rnVal, op2, true) } // CMN
            0xC -> rnVal or op2                                     // ORR
            0xD -> op2                                              // MOV
            0xE -> rnVal and op2.inv()                              // BIC
            0xF -> op2.inv()                                        // MVN
            else -> 0
        }

        if (setFlags && rd != 15) {
            if (opcode == 0x0 || opcode == 0x1 || opcode == 0x8 || opcode == 0x9 ||
                opcode == 0xC || opcode == 0xD || opcode == 0xE || opcode == 0xF
            ) {
                setLogicFlags(result, shiftCarry)
            }
        }

        if (writeResult) {
            if (rd == 15) {
                if (setFlags) {
                    val saved = spsr
                    setMode(saved and 0x1F)
                    cpsr = saved
                }
                r[15] = if ((cpsr and FLAG_T) != 0) result and 0xFFFFFFFE.toInt() else result and 0xFFFFFFFC.toInt()
                branched = true
                return 3
            } else {
                r[rd] = result
            }
        }
        return 1
    }

    private fun executeMultiply(instr: Int): Int {
        val accumulate = (instr and (1 shl 21)) != 0
        val setFlags = (instr and (1 shl 20)) != 0
        val rd = (instr ushr 16) and 0xF
        val rn = (instr ushr 12) and 0xF
        val rs = (instr ushr 8) and 0xF
        val rm = instr and 0xF
        val res = if (accumulate) r[rm] * r[rs] + r[rn] else r[rm] * r[rs]
        r[rd] = res
        if (setFlags) setNZFlags(res)
        return 3
    }

    private fun executeMultiplyLong(instr: Int): Int {
        val signed = (instr and (1 shl 22)) != 0
        val accumulate = (instr and (1 shl 21)) != 0
        val setFlags = (instr and (1 shl 20)) != 0
        val rdHi = (instr ushr 16) and 0xF
        val rdLo = (instr ushr 12) and 0xF
        val rs = (instr ushr 8) and 0xF
        val rm = instr and 0xF

        var res = if (signed) {
            r[rm].toLong() * r[rs].toLong()
        } else {
            (r[rm].toLong() and 0xFFFFFFFFL) * (r[rs].toLong() and 0xFFFFFFFFL)
        }
        if (accumulate) {
            val acc = ((r[rdHi].toLong() and 0xFFFFFFFFL) shl 32) or (r[rdLo].toLong() and 0xFFFFFFFFL)
            res += acc
        }
        r[rdLo] = res.toInt()
        r[rdHi] = (res ushr 32).toInt()
        if (setFlags) {
            cpsr = cpsr and (FLAG_N or FLAG_Z).inv()
            if (res < 0L) cpsr = cpsr or FLAG_N
            if (res == 0L) cpsr = cpsr or FLAG_Z
        }
        return 4
    }

    private fun executeSwap(instr: Int): Int {
        val isByte = (instr and (1 shl 22)) != 0
        val rn = (instr ushr 16) and 0xF
        val rd = (instr ushr 12) and 0xF
        val rm = instr and 0xF
        val addr = r[rn]
        if (isByte) {
            val old = mem.read8(addr)
            mem.write8(addr, r[rm])
            r[rd] = old
        } else {
            val old = read32Rotated(addr)
            mem.write32(addr, r[rm])
            r[rd] = old
        }
        return 4
    }

    private fun executeSingleTransfer(instr: Int): Int {
        val regOffset = (instr and (1 shl 25)) != 0
        val pre = (instr and (1 shl 24)) != 0
        val up = (instr and (1 shl 23)) != 0
        val isByte = (instr and (1 shl 22)) != 0
        val writeback = (instr and (1 shl 21)) != 0
        val isLoad = (instr and (1 shl 20)) != 0
        val rn = (instr ushr 16) and 0xF
        val rd = (instr ushr 12) and 0xF

        val offset = if (regOffset) {
            val rm = instr and 0xF
            val shiftType = (instr ushr 5) and 3
            val shiftAmt = (instr ushr 7) and 0x1F
            applyBarrelShift(r[rm], shiftType, shiftAmt, true)
        } else {
            instr and 0xFFF
        }

        val base = r[rn]
        val finalAddr = if (up) base + offset else base - offset
        val addr = if (pre) finalAddr else base

        if (isLoad) {
            val value = if (isByte) mem.read8(addr) else read32Rotated(addr)
            if (!pre || writeback) {
                if (rn != rd) r[rn] = finalAddr
            }
            if (rd == 15) {
                r[15] = value and 0xFFFFFFFC.toInt()
                branched = true
                return 5
            } else {
                r[rd] = value
            }
            return 3
        } else {
            val value = if (rd == 15) r[15] + 4 else r[rd]
            if (isByte) mem.write8(addr, value) else mem.write32(addr, value)
            if (!pre || writeback) r[rn] = finalAddr
            return 2
        }
    }

    private fun executeHalfwordTransfer(instr: Int): Int {
        val pre = (instr and (1 shl 24)) != 0
        val up = (instr and (1 shl 23)) != 0
        val imm = (instr and (1 shl 22)) != 0
        val writeback = (instr and (1 shl 21)) != 0
        val isLoad = (instr and (1 shl 20)) != 0
        val rn = (instr ushr 16) and 0xF
        val rd = (instr ushr 12) and 0xF
        val sh = (instr ushr 5) and 3

        val offset = if (imm) (((instr ushr 8) and 0xF) shl 4) or (instr and 0xF) else r[instr and 0xF]
        val base = r[rn]
        val finalAddr = if (up) base + offset else base - offset
        val addr = if (pre) finalAddr else base

        if (isLoad) {
            val value = when (sh) {
                1 -> read16Rotated(addr)                                   // LDRH
                2 -> mem.read8(addr).toByte().toInt()                      // LDRSB
                3 -> {                                                     // LDRSH
                    if ((addr and 1) != 0) mem.read8(addr).toByte().toInt()
                    else mem.read16(addr).toShort().toInt()
                }
                else -> 0
            }
            if (!pre || writeback) {
                if (rn != rd) r[rn] = finalAddr
            }
            if (rd == 15) {
                r[15] = value and 0xFFFFFFFC.toInt()
                branched = true
                return 5
            } else {
                r[rd] = value
            }
            return 3
        } else {
            val value = if (rd == 15) r[15] + 4 else r[rd]
            mem.write16(addr, value)
            if (!pre || writeback) r[rn] = finalAddr
            return 2
        }
    }

    private fun executeBlockTransfer(instr: Int): Int {
        val pre = (instr and (1 shl 24)) != 0
        val up = (instr and (1 shl 23)) != 0
        val psrUser = (instr and (1 shl 22)) != 0
        val writeback = (instr and (1 shl 21)) != 0
        val isLoad = (instr and (1 shl 20)) != 0
        val rn = (instr ushr 16) and 0xF
        val regList = instr and 0xFFFF

        val count = Integer.bitCount(regList)
        val base = r[rn]
        if (count == 0) {
            // ARM7TDMI quirk: empty register list transfers R15 and offsets base by 0x40
            val finalAddr = if (up) base + 0x40 else base - 0x40
            val addr = when {
                up && !pre -> base
                up && pre -> base + 4
                !up && !pre -> finalAddr + 4
                else -> finalAddr
            }
            if (isLoad) {
                r[15] = mem.read32(addr) and 0xFFFFFFFC.toInt()
                branched = true
            } else {
                mem.write32(addr, r[15] + 4)
            }
            if (writeback) r[rn] = finalAddr
            return 3
        }
        val finalAddr = if (up) base + count * 4 else base - count * 4
        var addr = when {
            up && !pre -> base               // IA
            up && pre -> base + 4            // IB
            !up && !pre -> finalAddr + 4     // DA
            else -> finalAddr                // DB
        }

        val loadPc = (regList and (1 shl 15)) != 0
        val userBankSwitch = psrUser && (!isLoad || !loadPc)
        val savedMode = cpsr and 0x1F
        if (userBankSwitch) setMode(MODE_USR)

        if (isLoad) {
            if (writeback && (regList and (1 shl rn)) == 0) {
                if (userBankSwitch) setMode(savedMode)
                r[rn] = finalAddr
                if (userBankSwitch) setMode(MODE_USR)
            }
            for (reg in 0..15) {
                if ((regList and (1 shl reg)) != 0) {
                    val v = mem.read32(addr)
                    addr += 4
                    if (reg == 15) {
                        if (psrUser) {
                            val restored = spsr
                            setMode(restored and 0x1F)
                            cpsr = restored
                        }
                        r[15] = if ((cpsr and FLAG_T) != 0) v and 0xFFFFFFFE.toInt() else v and 0xFFFFFFFC.toInt()
                        branched = true
                    } else {
                        r[reg] = v
                    }
                }
            }
        } else {
            var first = true
            for (reg in 0..15) {
                if ((regList and (1 shl reg)) != 0) {
                    val v = if (reg == 15) r[15] + 4 else if (reg == rn && writeback && !first) finalAddr else r[reg]
                    mem.write32(addr, v)
                    addr += 4
                    first = false
                }
            }
            if (writeback) {
                if (userBankSwitch) setMode(savedMode)
                r[rn] = finalAddr
                if (userBankSwitch) setMode(MODE_USR)
            }
        }

        if (userBankSwitch) setMode(savedMode)
        return 2 + count
    }

    fun applyBarrelShift(value: Int, shiftType: Int, amount: Int, isImmediate: Boolean): Int {
        if (!isImmediate && amount == 0) return value
        return when (shiftType) {
            0 -> { // LSL
                when {
                    amount == 0 -> value
                    amount < 32 -> {
                        shiftCarry = ((value ushr (32 - amount)) and 1) != 0
                        value shl amount
                    }
                    amount == 32 -> {
                        shiftCarry = (value and 1) != 0
                        0
                    }
                    else -> {
                        shiftCarry = false
                        0
                    }
                }
            }
            1 -> { // LSR
                val amt = if (isImmediate && amount == 0) 32 else amount
                when {
                    amt < 32 -> {
                        shiftCarry = ((value ushr (amt - 1)) and 1) != 0
                        value ushr amt
                    }
                    amt == 32 -> {
                        shiftCarry = (value and Int.MIN_VALUE) != 0
                        0
                    }
                    else -> {
                        shiftCarry = false
                        0
                    }
                }
            }
            2 -> { // ASR
                val amt = if (isImmediate && amount == 0) 32 else amount
                if (amt < 32) {
                    shiftCarry = ((value ushr (amt - 1)) and 1) != 0
                    value shr amt
                } else {
                    shiftCarry = value < 0
                    if (value < 0) -1 else 0
                }
            }
            else -> { // ROR / RRX
                if (isImmediate && amount == 0) {
                    val oldC = if ((cpsr and FLAG_C) != 0) Int.MIN_VALUE else 0
                    shiftCarry = (value and 1) != 0
                    (value ushr 1) or oldC
                } else {
                    val rot = amount and 31
                    val res = if (rot == 0) value else Integer.rotateRight(value, rot)
                    shiftCarry = (res and Int.MIN_VALUE) != 0
                    res
                }
            }
        }
    }

    fun read32Rotated(addr: Int): Int {
        val raw = mem.read32(addr)
        val rot = (addr and 3) * 8
        return if (rot == 0) raw else Integer.rotateRight(raw, rot)
    }

    fun read16Rotated(addr: Int): Int {
        val raw = mem.read16(addr)
        return if ((addr and 1) != 0) Integer.rotateRight(raw, 8) else raw
    }

    fun setNZFlags(result: Int) {
        var f = cpsr and (FLAG_N or FLAG_Z).inv()
        if (result < 0) f = f or FLAG_N
        if (result == 0) f = f or FLAG_Z
        cpsr = f
    }

    fun setLogicFlags(result: Int, carry: Boolean) {
        var f = cpsr and (FLAG_N or FLAG_Z or FLAG_C).inv()
        if (result < 0) f = f or FLAG_N
        if (result == 0) f = f or FLAG_Z
        if (carry) f = f or FLAG_C
        cpsr = f
    }

    fun addWithFlags(a: Int, b: Int, setFlags: Boolean): Int {
        val res = a + b
        if (setFlags) {
            val ua = a.toLong() and 0xFFFFFFFFL
            val ub = b.toLong() and 0xFFFFFFFFL
            val carry = (ua + ub) > 0xFFFFFFFFL
            val overflow = (((a xor res) and (b xor res)) and Int.MIN_VALUE) != 0
            setArithFlags(res, carry, overflow)
        }
        return res
    }

    fun adcWithFlags(a: Int, b: Int, cIn: Int, setFlags: Boolean): Int {
        val res = a + b + cIn
        if (setFlags) {
            val ua = a.toLong() and 0xFFFFFFFFL
            val ub = b.toLong() and 0xFFFFFFFFL
            val carry = (ua + ub + cIn.toLong()) > 0xFFFFFFFFL
            val overflow = (((a xor res) and (b xor res)) and Int.MIN_VALUE) != 0
            setArithFlags(res, carry, overflow)
        }
        return res
    }

    fun subWithFlags(a: Int, b: Int, setFlags: Boolean): Int {
        val res = a - b
        if (setFlags) {
            val ua = a.toLong() and 0xFFFFFFFFL
            val ub = b.toLong() and 0xFFFFFFFFL
            val carry = ua >= ub
            val overflow = (((a xor b) and (a xor res)) and Int.MIN_VALUE) != 0
            setArithFlags(res, carry, overflow)
        }
        return res
    }

    fun sbcWithFlags(a: Int, b: Int, cIn: Int, setFlags: Boolean): Int {
        val borrow = 1 - cIn
        val res = a - b - borrow
        if (setFlags) {
            val ua = a.toLong() and 0xFFFFFFFFL
            val ub = (b.toLong() and 0xFFFFFFFFL) + borrow.toLong()
            val carry = ua >= ub
            val overflow = (((a xor b) and (a xor res)) and Int.MIN_VALUE) != 0
            setArithFlags(res, carry, overflow)
        }
        return res
    }

    private fun setArithFlags(res: Int, carry: Boolean, overflow: Boolean) {
        var f = cpsr and (FLAG_N or FLAG_Z or FLAG_C or FLAG_V).inv()
        if (res < 0) f = f or FLAG_N
        if (res == 0) f = f or FLAG_Z
        if (carry) f = f or FLAG_C
        if (overflow) f = f or FLAG_V
        cpsr = f
    }

    companion object {
        const val FLAG_N = 1 shl 31
        const val FLAG_Z = 1 shl 30
        const val FLAG_C = 1 shl 29
        const val FLAG_V = 1 shl 28
        const val FLAG_I = 1 shl 7
        const val FLAG_F = 1 shl 6
        const val FLAG_T = 1 shl 5

        const val MODE_USR = 0x10
        const val MODE_FIQ = 0x11
        const val MODE_IRQ = 0x12
        const val MODE_SVC = 0x13
        const val MODE_ABT = 0x17
        const val MODE_UND = 0x1B
        const val MODE_SYS = 0x1F
    }
}
