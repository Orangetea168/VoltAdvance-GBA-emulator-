package com.example.gba.core

class ThumbDecoder(
    private val cpu: Arm7TdmiCpu,
    private val mem: GbaMemory
) {
    fun execute(instr: Int, nextPc: Int): Int {
        val top3 = (instr ushr 13) and 7
        return when (top3) {
            0 -> {
                if ((instr and 0x1800) == 0x1800) format2AddSub(instr)
                else format1MoveShifted(instr)
            }
            1 -> format3ImmOps(instr)
            2 -> {
                when {
                    (instr and 0x1C00) == 0x0000 -> format4Alu(instr)
                    (instr and 0x1C00) == 0x0400 -> format5HiRegBx(instr)
                    (instr and 0x1800) == 0x0800 -> format6PcRelLoad(instr)
                    (instr and 0x1200) == 0x1000 -> format7LoadStoreReg(instr)
                    else -> format8LoadStoreSignExt(instr)
                }
            }
            3 -> format9LoadStoreImm(instr)
            4 -> {
                if ((instr and 0x1000) == 0) format10LoadStoreHalf(instr)
                else format11SpRelLoadStore(instr)
            }
            5 -> {
                when {
                    (instr and 0x1000) == 0 -> format12LoadAddress(instr)
                    (instr and 0x0F00) == 0x0000 -> format13AddOffsetSp(instr)
                    else -> format14PushPop(instr)
                }
            }
            6 -> {
                if ((instr and 0x1000) == 0) format15MultiLoadStore(instr)
                else if ((instr and 0x0F00) == 0x0F00) format17Swi(instr)
                else format16CondBranch(instr)
            }
            else -> {
                if ((instr and 0x1000) == 0) format18UncondBranch(instr)
                else format19LongBranchLink(instr, nextPc)
            }
        }
    }

    // Format 1: Move shifted register (LSL, LSR, ASR)
    private fun format1MoveShifted(instr: Int): Int {
        val op = (instr ushr 11) and 3
        val offset = (instr ushr 6) and 0x1F
        val rs = (instr ushr 3) and 7
        val rd = instr and 7
        cpu.shiftCarry = (cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0
        val res = cpu.applyBarrelShift(cpu.r[rs], op, offset, true)
        cpu.r[rd] = res
        cpu.setLogicFlags(res, cpu.shiftCarry)
        return 1
    }

    // Format 2: Add / Subtract
    private fun format2AddSub(instr: Int): Int {
        val imm = (instr and (1 shl 10)) != 0
        val sub = (instr and (1 shl 9)) != 0
        val rnOrImm = (instr ushr 6) and 7
        val rs = (instr ushr 3) and 7
        val rd = instr and 7
        val op2 = if (imm) rnOrImm else cpu.r[rnOrImm]
        cpu.r[rd] = if (sub) cpu.subWithFlags(cpu.r[rs], op2, true)
        else cpu.addWithFlags(cpu.r[rs], op2, true)
        return 1
    }

    // Format 3: Move / Compare / Add / Subtract immediate
    private fun format3ImmOps(instr: Int): Int {
        val op = (instr ushr 11) and 3
        val rd = (instr ushr 8) and 7
        val imm = instr and 0xFF
        when (op) {
            0 -> {
                cpu.r[rd] = imm
                cpu.setNZFlags(imm)
            }
            1 -> cpu.subWithFlags(cpu.r[rd], imm, true)
            2 -> cpu.r[rd] = cpu.addWithFlags(cpu.r[rd], imm, true)
            3 -> cpu.r[rd] = cpu.subWithFlags(cpu.r[rd], imm, true)
        }
        return 1
    }

    // Format 4: ALU operations
    private fun format4Alu(instr: Int): Int {
        val op = (instr ushr 6) and 0xF
        val rs = (instr ushr 3) and 7
        val rd = instr and 7
        val a = cpu.r[rd]
        val b = cpu.r[rs]
        val cIn = if ((cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0) 1 else 0
        when (op) {
            0x0 -> { val r = a and b; cpu.r[rd] = r; cpu.setNZFlags(r) } // AND
            0x1 -> { val r = a xor b; cpu.r[rd] = r; cpu.setNZFlags(r) } // EOR
            0x2 -> { // LSL
                cpu.shiftCarry = (cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0
                val r = cpu.applyBarrelShift(a, 0, b and 0xFF, false)
                cpu.r[rd] = r; cpu.setLogicFlags(r, cpu.shiftCarry)
            }
            0x3 -> { // LSR
                cpu.shiftCarry = (cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0
                val r = cpu.applyBarrelShift(a, 1, b and 0xFF, false)
                cpu.r[rd] = r; cpu.setLogicFlags(r, cpu.shiftCarry)
            }
            0x4 -> { // ASR
                cpu.shiftCarry = (cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0
                val r = cpu.applyBarrelShift(a, 2, b and 0xFF, false)
                cpu.r[rd] = r; cpu.setLogicFlags(r, cpu.shiftCarry)
            }
            0x5 -> cpu.r[rd] = cpu.adcWithFlags(a, b, cIn, true) // ADC
            0x6 -> cpu.r[rd] = cpu.sbcWithFlags(a, b, cIn, true) // SBC
            0x7 -> { // ROR
                cpu.shiftCarry = (cpu.cpsr and Arm7TdmiCpu.FLAG_C) != 0
                val r = cpu.applyBarrelShift(a, 3, b and 0xFF, false)
                cpu.r[rd] = r; cpu.setLogicFlags(r, cpu.shiftCarry)
            }
            0x8 -> cpu.setNZFlags(a and b) // TST
            0x9 -> cpu.r[rd] = cpu.subWithFlags(0, b, true) // NEG
            0xA -> cpu.subWithFlags(a, b, true) // CMP
            0xB -> cpu.addWithFlags(a, b, true) // CMN
            0xC -> { val r = a or b; cpu.r[rd] = r; cpu.setNZFlags(r) } // ORR
            0xD -> { val r = a * b; cpu.r[rd] = r; cpu.setNZFlags(r); return 3 } // MUL
            0xE -> { val r = a and b.inv(); cpu.r[rd] = r; cpu.setNZFlags(r) } // BIC
            0xF -> { val r = b.inv(); cpu.r[rd] = r; cpu.setNZFlags(r) } // MVN
        }
        return 1
    }

    // Format 5: Hi register operations / Branch exchange
    private fun format5HiRegBx(instr: Int): Int {
        val op = (instr ushr 8) and 3
        val h1 = (instr ushr 7) and 1
        val h2 = (instr ushr 6) and 1
        val rs = ((instr ushr 3) and 7) or (h2 shl 3)
        val rd = (instr and 7) or (h1 shl 3)
        when (op) {
            0 -> { // ADD
                val res = cpu.r[rd] + cpu.r[rs]
                if (rd == 15) {
                    cpu.r[15] = res and 0xFFFFFFFE.toInt()
                    cpu.branched = true
                    return 3
                } else {
                    cpu.r[rd] = res
                }
            }
            1 -> cpu.subWithFlags(cpu.r[rd], cpu.r[rs], true) // CMP
            2 -> { // MOV
                val res = cpu.r[rs]
                if (rd == 15) {
                    cpu.r[15] = res and 0xFFFFFFFE.toInt()
                    cpu.branched = true
                    return 3
                } else {
                    cpu.r[rd] = res
                }
            }
            3 -> { // BX
                val target = cpu.r[rs]
                if ((target and 1) != 0) {
                    cpu.cpsr = cpu.cpsr or Arm7TdmiCpu.FLAG_T
                    cpu.r[15] = target and 0xFFFFFFFE.toInt()
                } else {
                    cpu.cpsr = cpu.cpsr and Arm7TdmiCpu.FLAG_T.inv()
                    cpu.r[15] = target and 0xFFFFFFFC.toInt()
                }
                cpu.branched = true
                return 3
            }
        }
        return 1
    }

    // Format 6: PC-relative load
    private fun format6PcRelLoad(instr: Int): Int {
        val rd = (instr ushr 8) and 7
        val imm = (instr and 0xFF) shl 2
        val addr = (cpu.r[15] and 0xFFFFFFFC.toInt()) + imm
        cpu.r[rd] = mem.read32(addr)
        return 3
    }

    // Format 7: Load/Store with register offset
    private fun format7LoadStoreReg(instr: Int): Int {
        val op = (instr ushr 10) and 3
        val ro = (instr ushr 6) and 7
        val rb = (instr ushr 3) and 7
        val rd = instr and 7
        val addr = cpu.r[rb] + cpu.r[ro]
        when (op) {
            0 -> mem.write32(addr, cpu.r[rd])
            1 -> mem.write8(addr, cpu.r[rd])
            2 -> cpu.r[rd] = cpu.read32Rotated(addr)
            3 -> cpu.r[rd] = mem.read8(addr)
        }
        return if (op >= 2) 3 else 2
    }

    // Format 8: Load/Store sign-extended byte/halfword
    private fun format8LoadStoreSignExt(instr: Int): Int {
        val op = (instr ushr 10) and 3
        val ro = (instr ushr 6) and 7
        val rb = (instr ushr 3) and 7
        val rd = instr and 7
        val addr = cpu.r[rb] + cpu.r[ro]
        when (op) {
            0 -> mem.write16(addr, cpu.r[rd]) // STRH
            1 -> cpu.r[rd] = mem.read8(addr).toByte().toInt() // LDSB
            2 -> cpu.r[rd] = cpu.read16Rotated(addr) // LDRH
            3 -> cpu.r[rd] = if ((addr and 1) != 0) mem.read8(addr).toByte().toInt()
            else mem.read16(addr).toShort().toInt() // LDSH
        }
        return if (op == 0) 2 else 3
    }

    // Format 9: Load/Store with immediate offset
    private fun format9LoadStoreImm(instr: Int): Int {
        val isByte = (instr and (1 shl 12)) != 0
        val isLoad = (instr and (1 shl 11)) != 0
        val offset = (instr ushr 6) and 0x1F
        val rb = (instr ushr 3) and 7
        val rd = instr and 7
        val addr = cpu.r[rb] + if (isByte) offset else (offset shl 2)
        if (isLoad) {
            cpu.r[rd] = if (isByte) mem.read8(addr) else cpu.read32Rotated(addr)
            return 3
        } else {
            if (isByte) mem.write8(addr, cpu.r[rd]) else mem.write32(addr, cpu.r[rd])
            return 2
        }
    }

    // Format 10: Load/Store halfword
    private fun format10LoadStoreHalf(instr: Int): Int {
        val isLoad = (instr and (1 shl 11)) != 0
        val offset = ((instr ushr 6) and 0x1F) shl 1
        val rb = (instr ushr 3) and 7
        val rd = instr and 7
        val addr = cpu.r[rb] + offset
        if (isLoad) {
            cpu.r[rd] = cpu.read16Rotated(addr)
            return 3
        } else {
            mem.write16(addr, cpu.r[rd])
            return 2
        }
    }

    // Format 11: SP-relative load/store
    private fun format11SpRelLoadStore(instr: Int): Int {
        val isLoad = (instr and (1 shl 11)) != 0
        val rd = (instr ushr 8) and 7
        val imm = (instr and 0xFF) shl 2
        val addr = cpu.r[13] + imm
        if (isLoad) {
            cpu.r[rd] = cpu.read32Rotated(addr)
            return 3
        } else {
            mem.write32(addr, cpu.r[rd])
            return 2
        }
    }

    // Format 12: Load address (PC or SP)
    private fun format12LoadAddress(instr: Int): Int {
        val sp = (instr and (1 shl 11)) != 0
        val rd = (instr ushr 8) and 7
        val imm = (instr and 0xFF) shl 2
        cpu.r[rd] = if (sp) cpu.r[13] + imm else (cpu.r[15] and 0xFFFFFFFC.toInt()) + imm
        return 1
    }

    // Format 13: Add offset to SP
    private fun format13AddOffsetSp(instr: Int): Int {
        val neg = (instr and (1 shl 7)) != 0
        val imm = (instr and 0x7F) shl 2
        cpu.r[13] = if (neg) cpu.r[13] - imm else cpu.r[13] + imm
        return 1
    }

    // Format 14: Push / Pop registers
    private fun format14PushPop(instr: Int): Int {
        val isPop = (instr and (1 shl 11)) != 0
        val pcLr = (instr and (1 shl 8)) != 0
        val regList = instr and 0xFF
        var count = 0
        if (isPop) {
            var sp = cpu.r[13]
            for (reg in 0..7) {
                if ((regList and (1 shl reg)) != 0) {
                    cpu.r[reg] = mem.read32(sp)
                    sp += 4
                    count++
                }
            }
            if (pcLr) {
                cpu.r[15] = mem.read32(sp) and 0xFFFFFFFE.toInt()
                sp += 4
                count++
                cpu.branched = true
            }
            cpu.r[13] = sp
        } else {
            var sp = cpu.r[13]
            if (pcLr) {
                sp -= 4
                mem.write32(sp, cpu.r[14])
                count++
            }
            for (reg in 7 downTo 0) {
                if ((regList and (1 shl reg)) != 0) {
                    sp -= 4
                    mem.write32(sp, cpu.r[reg])
                    count++
                }
            }
            cpu.r[13] = sp
        }
        return 2 + count
    }

    // Format 15: Multiple load/store (STMIA / LDMIA)
    private fun format15MultiLoadStore(instr: Int): Int {
        val isLoad = (instr and (1 shl 11)) != 0
        val rb = (instr ushr 8) and 7
        val regList = instr and 0xFF
        var addr = cpu.r[rb]
        val count = Integer.bitCount(regList)
        if (count == 0) {
            if (isLoad) {
                cpu.r[15] = mem.read32(addr) and 0xFFFFFFFE.toInt()
                cpu.branched = true
            } else {
                mem.write32(addr, cpu.r[15] + 2)
            }
            cpu.r[rb] = addr + 0x40
            return 3
        }
        if (isLoad) {
            for (reg in 0..7) {
                if ((regList and (1 shl reg)) != 0) {
                    cpu.r[reg] = mem.read32(addr)
                    addr += 4
                }
            }
            if ((regList and (1 shl rb)) == 0) cpu.r[rb] = addr
        } else {
            val finalAddr = addr + count * 4
            var first = true
            for (reg in 0..7) {
                if ((regList and (1 shl reg)) != 0) {
                    val v = if (reg == rb && !first) finalAddr else cpu.r[reg]
                    mem.write32(addr, v)
                    addr += 4
                    first = false
                }
            }
            cpu.r[rb] = finalAddr
        }
        return 2 + count
    }

    // Format 16: Conditional branch
    private fun format16CondBranch(instr: Int): Int {
        val cond = (instr ushr 8) and 0xF
        if (!cpu.checkCondition(cond)) return 1
        val offset = (instr and 0xFF).toByte().toInt() shl 1
        cpu.r[15] = (cpu.r[15] + offset) and 0xFFFFFFFE.toInt()
        cpu.branched = true
        return 3
    }

    // Format 17: Software interrupt
    private fun format17Swi(instr: Int): Int {
        val swiNum = instr and 0xFF
        cpu.biosHle.executeSwi(swiNum, cpu)
        return 8
    }

    // Format 18: Unconditional branch
    private fun format18UncondBranch(instr: Int): Int {
        val offset = ((instr and 0x7FF) shl 21) shr 20
        cpu.r[15] = (cpu.r[15] + offset) and 0xFFFFFFFE.toInt()
        cpu.branched = true
        return 3
    }

    // Format 19: Long branch with link (two-part)
    private fun format19LongBranchLink(instr: Int, nextPc: Int): Int {
        val second = (instr and (1 shl 11)) != 0
        val offset = instr and 0x7FF
        if (!second) {
            val signedOff = (offset shl 21) shr 9 // sign-extend 11-bit << 12
            cpu.r[14] = cpu.r[15] + signedOff
            return 1
        } else {
            val target = (cpu.r[14] + (offset shl 1)) and 0xFFFFFFFE.toInt()
            cpu.r[14] = nextPc or 1
            cpu.r[15] = target
            cpu.branched = true
            return 3
        }
    }
}
