package com.example.gba.homebrew

import java.io.ByteArrayOutputStream

/**
 * Compact ARM7TDMI 32-bit machine code assembler for generating valid,
 * self-contained .gba homebrew ROM binaries with proper cartridge headers.
 */
class ArmAssembler {
    private val words = ArrayList<Int>()
    private val labels = HashMap<String, Int>()
    private val branchFixups = ArrayList<BranchFixup>()
    private val literalFixups = ArrayList<LiteralFixup>()
    private val literals = ArrayList<Int>()

    private data class BranchFixup(val wordIdx: Int, val label: String, val cond: Int, val link: Boolean)
    private data class LiteralFixup(val wordIdx: Int, val rd: Int, val litIdx: Int)

    fun pcWord(): Int = words.size

    fun label(name: String) {
        labels[name] = words.size
    }

    fun emit(word: Int) {
        words.add(word)
    }

    fun nop() = emit(0xE1A00000.toInt())

    fun movImm(rd: Int, imm8: Int, rotHalf: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0xD shl 21) or (rd shl 12) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun movReg(rd: Int, rm: Int, shiftType: Int = 0, shiftImm: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (0xD shl 21) or (rd shl 12) or ((shiftImm and 0x1F) shl 7) or ((shiftType and 3) shl 5) or (rm and 0xF))
    }

    fun addImm(rd: Int, rn: Int, imm8: Int, rotHalf: Int = 0, setFlags: Boolean = false, cond: Int = COND_AL) {
        val s = if (setFlags) (1 shl 20) else 0
        emit((cond shl 28) or (1 shl 25) or (0x4 shl 21) or s or (rn shl 16) or (rd shl 12) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun subImm(rd: Int, rn: Int, imm8: Int, rotHalf: Int = 0, setFlags: Boolean = false, cond: Int = COND_AL) {
        val s = if (setFlags) (1 shl 20) else 0
        emit((cond shl 28) or (1 shl 25) or (0x2 shl 21) or s or (rn shl 16) or (rd shl 12) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun addReg(rd: Int, rn: Int, rm: Int, shiftType: Int = 0, shiftImm: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (0x4 shl 21) or (rn shl 16) or (rd shl 12) or ((shiftImm and 0x1F) shl 7) or ((shiftType and 3) shl 5) or (rm and 0xF))
    }

    fun subReg(rd: Int, rn: Int, rm: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (0x2 shl 21) or (rn shl 16) or (rd shl 12) or (rm and 0xF))
    }

    fun rsbImm(rd: Int, rn: Int, imm8: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0x3 shl 21) or (rn shl 16) or (rd shl 12) or (imm8 and 0xFF))
    }

    fun andImm(rd: Int, rn: Int, imm8: Int, rotHalf: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0x0 shl 21) or (rn shl 16) or (rd shl 12) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun orrImm(rd: Int, rn: Int, imm8: Int, rotHalf: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0xC shl 21) or (rn shl 16) or (rd shl 12) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun orrReg(rd: Int, rn: Int, rm: Int, shiftType: Int = 0, shiftImm: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (0xC shl 21) or (rn shl 16) or (rd shl 12) or ((shiftImm and 0x1F) shl 7) or ((shiftType and 3) shl 5) or (rm and 0xF))
    }

    fun eorImm(rd: Int, rn: Int, imm8: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0x1 shl 21) or (rn shl 16) or (rd shl 12) or (imm8 and 0xFF))
    }

    fun cmpImm(rn: Int, imm8: Int, rotHalf: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0xA shl 21) or (1 shl 20) or (rn shl 16) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun cmpReg(rn: Int, rm: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (0xA shl 21) or (1 shl 20) or (rn shl 16) or (rm and 0xF))
    }

    fun tstImm(rn: Int, imm8: Int, rotHalf: Int = 0, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 25) or (0x8 shl 21) or (1 shl 20) or (rn shl 16) or ((rotHalf and 0xF) shl 8) or (imm8 and 0xFF))
    }

    fun mul(rd: Int, rm: Int, rs: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (rd shl 16) or (rs shl 8) or 0x90 or (rm and 0xF))
    }

    fun ldrImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFFF
        emit((cond shl 28) or (1 shl 26) or (1 shl 24) or up or (1 shl 20) or (rn shl 16) or (rd shl 12) or absOff)
    }

    fun strImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFFF
        emit((cond shl 28) or (1 shl 26) or (1 shl 24) or up or (rn shl 16) or (rd shl 12) or absOff)
    }

    fun ldrbImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFFF
        emit((cond shl 28) or (1 shl 26) or (1 shl 24) or up or (1 shl 22) or (1 shl 20) or (rn shl 16) or (rd shl 12) or absOff)
    }

    fun strbImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFFF
        emit((cond shl 28) or (1 shl 26) or (1 shl 24) or up or (1 shl 22) or (rn shl 16) or (rd shl 12) or absOff)
    }

    fun ldrhImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        require(kotlin.math.abs(offset) <= 0xFF) { "LDRH immediate offset out of 8-bit range: $offset" }
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFF
        val hi = (absOff ushr 4) and 0xF
        val lo = absOff and 0xF
        emit((cond shl 28) or (1 shl 24) or up or (1 shl 22) or (1 shl 20) or (rn shl 16) or (rd shl 12) or (hi shl 8) or 0xB0 or lo)
    }

    fun strhImm(rd: Int, rn: Int, offset: Int = 0, cond: Int = COND_AL) {
        require(kotlin.math.abs(offset) <= 0xFF) { "STRH immediate offset out of 8-bit range: $offset" }
        val up = if (offset >= 0) (1 shl 23) else 0
        val absOff = kotlin.math.abs(offset) and 0xFF
        val hi = (absOff ushr 4) and 0xF
        val lo = absOff and 0xF
        emit((cond shl 28) or (1 shl 24) or up or (1 shl 22) or (rn shl 16) or (rd shl 12) or (hi shl 8) or 0xB0 or lo)
    }

    fun strhReg(rd: Int, rn: Int, rm: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or (1 shl 24) or (1 shl 23) or (rn shl 16) or (rd shl 12) or 0xB0 or (rm and 0xF))
    }

    fun ldrLit(rd: Int, value: Int) {
        var idx = literals.indexOf(value)
        if (idx < 0) {
            idx = literals.size
            literals.add(value)
        }
        literalFixups.add(LiteralFixup(words.size, rd, idx))
        emit(0)
    }

    fun b(label: String, cond: Int = COND_AL) {
        branchFixups.add(BranchFixup(words.size, label, cond, link = false))
        emit(0)
    }

    fun bl(label: String, cond: Int = COND_AL) {
        branchFixups.add(BranchFixup(words.size, label, cond, link = true))
        emit(0)
    }

    fun bx(rm: Int, cond: Int = COND_AL) {
        emit((cond shl 28) or 0x012FFF10 or (rm and 0xF))
    }

    fun push(regMask: Int) {
        emit(0xE92D0000.toInt() or (regMask and 0xFFFF))
    }

    fun pop(regMask: Int) {
        emit(0xE8BD0000.toInt() or (regMask and 0xFFFF))
    }

    fun swi(num: Int) {
        emit(0xEF000000.toInt() or ((num and 0xFF) shl 16))
    }

    /**
     * Packages the assembled code + literal pool into a valid GBA ROM binary
     * with a 192-byte header starting at 0x08000000 and entry point at 0x080000C0.
     */
    fun buildGbaRom(title: String, gameCode: String, makerCode: String = "VA"): ByteArray {
        val literalBaseWord = words.size
        for (lit in literals) {
            words.add(lit)
        }

        // Patch branches
        for (fix in branchFixups) {
            val targetWord = labels[fix.label] ?: error("Missing label: ${fix.label}")
            val diff = targetWord - (fix.wordIdx + 2)
            val linkBit = if (fix.link) (1 shl 24) else 0
            words[fix.wordIdx] = (fix.cond shl 28) or (0xA shl 24) or linkBit or (diff and 0x00FFFFFF)
        }

        // Patch PC-relative literal loads
        for (fix in literalFixups) {
            val litWord = literalBaseWord + fix.litIdx
            val byteOffset = (litWord - (fix.wordIdx + 2)) * 4
            val up = if (byteOffset >= 0) (1 shl 23) else 0
            val absOff = kotlin.math.abs(byteOffset) and 0xFFF
            words[fix.wordIdx] = (COND_AL shl 28) or (1 shl 26) or (1 shl 24) or up or (1 shl 20) or
                (15 shl 16) or (fix.rd shl 12) or absOff
        }

        val header = ByteArray(0xC0)
        // Entry point branch at 0x00 -> jump to 0xC0: offset = (0xC0 - 0x08) / 4 = 0x2E
        writeWord(header, 0x00, 0xEA00002E.toInt())

        // Title (12 bytes at 0xA0)
        val cleanTitle = title.uppercase().take(12)
        for (i in cleanTitle.indices) header[0xA0 + i] = cleanTitle[i].code.toByte()

        // Game code (4 bytes at 0xAC)
        val cleanCode = gameCode.uppercase().padEnd(4, 'X').take(4)
        for (i in 0 until 4) header[0xAC + i] = cleanCode[i].code.toByte()

        // Maker code (2 bytes at 0xB0)
        val cleanMaker = makerCode.uppercase().padEnd(2, '0').take(2)
        header[0xB0] = cleanMaker[0].code.toByte()
        header[0xB1] = cleanMaker[1].code.toByte()

        // Fixed value 0x96 at 0xB2
        header[0xB2] = 0x96.toByte()

        // Header complement checksum at 0xBD
        var chk = 0
        for (i in 0xA0..0xBC) chk -= (header[i].toInt() and 0xFF)
        header[0xBD] = ((chk - 0x19) and 0xFF).toByte()

        val baos = ByteArrayOutputStream(0xC0 + words.size * 4 + 256)
        baos.write(header)
        for (w in words) {
            baos.write(w and 0xFF)
            baos.write((w ushr 8) and 0xFF)
            baos.write((w ushr 16) and 0xFF)
            baos.write((w ushr 24) and 0xFF)
        }
        // Pad to 32KB minimum cartridge size with SRAM_V signature
        val sig = "SRAM_V113".encodeToByteArray()
        baos.write(sig)
        while (baos.size() < 32 * 1024) baos.write(0)
        return baos.toByteArray()
    }

    private fun writeWord(buf: ByteArray, offset: Int, word: Int) {
        buf[offset] = (word and 0xFF).toByte()
        buf[offset + 1] = ((word ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((word ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((word ushr 24) and 0xFF).toByte()
    }

    companion object {
        const val COND_EQ = 0x0
        const val COND_NE = 0x1
        const val COND_GE = 0xA
        const val COND_LT = 0xB
        const val COND_GT = 0xC
        const val COND_LE = 0xD
        const val COND_AL = 0xE

        fun rgb555(r: Int, g: Int, b: Int): Int = (r and 31) or ((g and 31) shl 5) or ((b and 31) shl 10)
    }
}
