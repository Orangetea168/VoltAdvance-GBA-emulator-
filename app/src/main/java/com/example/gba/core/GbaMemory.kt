package com.example.gba.core

class GbaMemory {
    val bios = ByteArray(16 * 1024)
    val ewram = ByteArray(256 * 1024)
    val iwram = ByteArray(32 * 1024)
    val io = ByteArray(1024)
    val pram = ByteArray(1024)
    val vram = ByteArray(96 * 1024)
    val oam = ByteArray(1024)

    var rom: ByteArray = ByteArray(0)
        private set
    var saveType: SaveType = SaveType.SRAM_32K
        private set
    var saveData: ByteArray = ByteArray(32 * 1024)
        private set
    var saveDirty: Boolean = false

    // Flash state machine
    var flashState: Int = FLASH_READY
    var flashBank: Int = 0
    var flashIdMode: Boolean = false
    var flashEraseMode: Boolean = false

    // Cartridge EEPROM & GPIO Real-Time Clock
    val eeprom = GbaEeprom(saveData = { saveData }, onDirty = { saveDirty = true })
    val rtc = GbaRtc()

    // Keypad state (1 = released, 0 = pressed)
    @Volatile
    var keyInput: Int = 0x03FF

    // Fast cached IRQ registers (kept strictly in sync with io[])
    var ieCache: Int = 0
        private set
    var ifCache: Int = 0
        private set
    var imeCache: Int = 0
        private set

    // Callbacks wired by GbaSystem
    var onDmaControlWrite: ((channel: Int, value: Int) -> Unit)? = null
    var onTimerReloadWrite: ((timer: Int, value: Int) -> Unit)? = null
    var onTimerControlWrite: ((timer: Int, value: Int) -> Unit)? = null
    var onTimerReadCounter: ((timer: Int) -> Int)? = null
    var onHaltWrite: ((value: Int) -> Unit)? = null
    var onBgRefPointWrite: ((bg: Int, isY: Boolean) -> Unit)? = null
    var onFifoWrite: ((fifo: Int, word: Int) -> Unit)? = null
    var onSoundIoWrite: ((offset: Int, value: Int) -> Unit)? = null
    var onSoundStatusRead: (() -> Int)? = null

    init {
        installHleBiosStub()
    }

    fun loadRom(romBytes: ByteArray, detectedSaveType: SaveType, existingSave: ByteArray? = null) {
        rom = romBytes
        saveType = detectedSaveType
        val targetSize = when (detectedSaveType) {
            SaveType.FLASH_128K -> 128 * 1024
            SaveType.FLASH_64K -> 64 * 1024
            SaveType.EEPROM -> 8 * 1024
            SaveType.SRAM_32K, SaveType.NONE -> 32 * 1024
        }
        saveData = ByteArray(targetSize) { 0xFF.toByte() }
        if (existingSave != null && existingSave.isNotEmpty()) {
            val copyLen = minOf(existingSave.size, saveData.size)
            System.arraycopy(existingSave, 0, saveData, 0, copyLen)
        }
        saveDirty = false
        reset()
    }

    fun reset() {
        ewram.fill(0)
        iwram.fill(0)
        io.fill(0)
        pram.fill(0)
        vram.fill(0)
        oam.fill(0)
        flashState = FLASH_READY
        flashBank = 0
        flashIdMode = false
        flashEraseMode = false
        eeprom.reset()
        rtc.reset()
        keyInput = 0x03FF

        // Default post-BIOS IO register values
        writeIo16Raw(GbaConstants.REG_DISPCNT, 0x0080)
        writeIo16Raw(GbaConstants.REG_BG2PA, 0x0100)
        writeIo16Raw(GbaConstants.REG_BG2PD, 0x0100)
        writeIo16Raw(GbaConstants.REG_BG3PA, 0x0100)
        writeIo16Raw(GbaConstants.REG_BG3PD, 0x0100)
        writeIo16Raw(GbaConstants.REG_SOUNDBIAS, 0x0200)
        writeIo16Raw(GbaConstants.REG_KEYINPUT, 0x03FF)
        io[GbaConstants.REG_POSTFLG] = 1
        syncIrqCaches()
    }

    private fun installHleBiosStub() {
        bios.fill(0)
        // Reset vector 0x00: B 0x00000040 (unused since we boot directly to 0x08000000)
        writeBiosWord(0x00, 0xEA00000E.toInt())
        // IRQ vector 0x18: B 0x00000128 -> offset = (0x128 - 0x20) / 4 = 0x42
        writeBiosWord(0x18, 0xEA000042.toInt())

        // Standard GBA BIOS IRQ handler at 0x00000128:
        // STMFD SP!, {R0-R3, R12, LR}
        writeBiosWord(0x128, 0xE92D500F.toInt())
        // MOV R0, #0x04000000
        writeBiosWord(0x12C, 0xE3A00301.toInt())
        // ADD LR, PC, #0   (LR = 0x00000138)
        writeBiosWord(0x130, 0xE28FE000.toInt())
        // LDR PC, [R0, #-4]  (jump to [0x03FFFFFC] -> IWRAM 0x03007FFC)
        writeBiosWord(0x134, 0xE510F004.toInt())
        // LDMFD SP!, {R0-R3, R12, LR}
        writeBiosWord(0x138, 0xE8BD500F.toInt())
        // SUBS PC, LR, #4  (return from IRQ, restoring CPSR from SPSR_irq)
        writeBiosWord(0x13C, 0xE25EF004.toInt())
    }

    private fun writeBiosWord(offset: Int, word: Int) {
        bios[offset] = (word and 0xFF).toByte()
        bios[offset + 1] = ((word ushr 8) and 0xFF).toByte()
        bios[offset + 2] = ((word ushr 16) and 0xFF).toByte()
        bios[offset + 3] = ((word ushr 24) and 0xFF).toByte()
    }

    fun readIo16Raw(offset: Int): Int {
        val o = offset and 0x3FE
        return (io[o].toInt() and 0xFF) or ((io[o + 1].toInt() and 0xFF) shl 8)
    }

    fun writeIo16Raw(offset: Int, value: Int) {
        val o = offset and 0x3FE
        io[o] = (value and 0xFF).toByte()
        io[o + 1] = ((value ushr 8) and 0xFF).toByte()
        when (o) {
            GbaConstants.REG_IE -> ieCache = value and 0xFFFF
            GbaConstants.REG_IF -> ifCache = value and 0xFFFF
            GbaConstants.REG_IME -> imeCache = value and 1
        }
    }

    fun syncIrqCaches() {
        ieCache = readIo16Raw(GbaConstants.REG_IE)
        ifCache = readIo16Raw(GbaConstants.REG_IF)
        imeCache = readIo16Raw(GbaConstants.REG_IME) and 1
    }

    fun readIo32Raw(offset: Int): Int {
        val o = offset and 0x3FC
        return (io[o].toInt() and 0xFF) or
            ((io[o + 1].toInt() and 0xFF) shl 8) or
            ((io[o + 2].toInt() and 0xFF) shl 16) or
            ((io[o + 3].toInt() and 0xFF) shl 24)
    }

    fun requestIrq(irqBit: Int) {
        val currentIf = readIo16Raw(GbaConstants.REG_IF)
        writeIo16Raw(GbaConstants.REG_IF, currentIf or irqBit)
    }

    fun read8(address: Int): Int {
        return when ((address ushr 24) and 0xFF) {
            0x00 -> if (address < 0x4000) bios[address].toInt() and 0xFF else 0
            0x02 -> ewram[address and 0x3FFFF].toInt() and 0xFF
            0x03 -> iwram[address and 0x7FFF].toInt() and 0xFF
            0x04 -> readIoByte(address and 0x3FF)
            0x05 -> pram[address and 0x3FF].toInt() and 0xFF
            0x06 -> vram[mapVramAddr(address)].toInt() and 0xFF
            0x07 -> oam[address and 0x3FF].toInt() and 0xFF
            0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D -> {
                val romOff = address and 0x01FFFFFF
                if (romOff < rom.size) rom[romOff].toInt() and 0xFF
                else ((romOff ushr 1) and 0xFF)
            }
            0x0E, 0x0F -> readCartSave8(address and 0xFFFF)
            else -> 0
        }
    }

    fun read16(address: Int): Int {
        val aligned = address and 0xFFFFFFFE.toInt()
        return when ((aligned ushr 24) and 0xFF) {
            0x00 -> if (aligned < 0x4000) {
                (bios[aligned].toInt() and 0xFF) or ((bios[aligned + 1].toInt() and 0xFF) shl 8)
            } else 0
            0x02 -> {
                val o = aligned and 0x3FFFE
                (ewram[o].toInt() and 0xFF) or ((ewram[o + 1].toInt() and 0xFF) shl 8)
            }
            0x03 -> {
                val o = aligned and 0x7FFE
                (iwram[o].toInt() and 0xFF) or ((iwram[o + 1].toInt() and 0xFF) shl 8)
            }
            0x04 -> readIoHalf(aligned and 0x3FE)
            0x05 -> {
                val o = aligned and 0x3FE
                (pram[o].toInt() and 0xFF) or ((pram[o + 1].toInt() and 0xFF) shl 8)
            }
            0x06 -> {
                val o = mapVramAddr(aligned)
                (vram[o].toInt() and 0xFF) or ((vram[o + 1].toInt() and 0xFF) shl 8)
            }
            0x07 -> {
                val o = aligned and 0x3FE
                (oam[o].toInt() and 0xFF) or ((oam[o + 1].toInt() and 0xFF) shl 8)
            }
            0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D -> {
                if (saveType == SaveType.EEPROM && isEepromAddr(aligned)) {
                    return eeprom.readBit()
                }
                if ((aligned == 0x080000C4 || aligned == 0x080000C6 || aligned == 0x080000C8) && rtc.isReadable()) {
                    return rtc.readRegister16(aligned)
                }
                val romOff = aligned and 0x01FFFFFE
                if (romOff + 1 < rom.size) {
                    (rom[romOff].toInt() and 0xFF) or ((rom[romOff + 1].toInt() and 0xFF) shl 8)
                } else {
                    (romOff ushr 1) and 0xFFFF
                }
            }
            0x0E, 0x0F -> {
                val b = readCartSave8(address and 0xFFFF)
                b or (b shl 8)
            }
            else -> 0
        }
    }

    fun read32(address: Int): Int {
        val aligned = address and 0xFFFFFFFC.toInt()
        return when ((aligned ushr 24) and 0xFF) {
            0x00 -> if (aligned < 0x4000) readWordArray(bios, aligned) else 0
            0x02 -> readWordArray(ewram, aligned and 0x3FFFC)
            0x03 -> readWordArray(iwram, aligned and 0x7FFC)
            0x04 -> {
                val o = aligned and 0x3FC
                readIoHalf(o) or (readIoHalf(o + 2) shl 16)
            }
            0x05 -> readWordArray(pram, aligned and 0x3FC)
            0x06 -> readWordArray(vram, mapVramAddr(aligned))
            0x07 -> readWordArray(oam, aligned and 0x3FC)
            0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D -> {
                val romOff = aligned and 0x01FFFFFC
                if (romOff + 3 < rom.size) readWordArray(rom, romOff)
                else {
                    val lo = (romOff ushr 1) and 0xFFFF
                    val hi = ((romOff ushr 1) + 1) and 0xFFFF
                    lo or (hi shl 16)
                }
            }
            0x0E, 0x0F -> {
                val b = readCartSave8(address and 0xFFFF)
                b or (b shl 8) or (b shl 16) or (b shl 24)
            }
            else -> 0
        }
    }

    fun write8(address: Int, value: Int) {
        val b = value and 0xFF
        when ((address ushr 24) and 0xFF) {
            0x02 -> ewram[address and 0x3FFFF] = b.toByte()
            0x03 -> iwram[address and 0x7FFF] = b.toByte()
            0x04 -> writeIoByte(address and 0x3FF, b)
            0x05 -> {
                // 8-bit writes to Palette RAM write duplicated halfword
                val o = address and 0x3FE
                pram[o] = b.toByte()
                pram[o + 1] = b.toByte()
            }
            0x06 -> {
                // 8-bit writes to BG VRAM write duplicated halfword; OBJ VRAM ignores 8-bit writes
                val o = mapVramAddr(address and 0xFFFFFFFE.toInt())
                val mode = readIo16Raw(GbaConstants.REG_DISPCNT) and 7
                val bgLimit = if (mode >= 3) 0x14000 else 0x10000
                if (o < bgLimit) {
                    vram[o] = b.toByte()
                    vram[o + 1] = b.toByte()
                }
            }
            0x0E, 0x0F -> writeCartSave8(address and 0xFFFF, b)
        }
    }

    fun write16(address: Int, value: Int) {
        val aligned = address and 0xFFFFFFFE.toInt()
        val lo = (value and 0xFF).toByte()
        val hi = ((value ushr 8) and 0xFF).toByte()
        when ((aligned ushr 24) and 0xFF) {
            0x02 -> {
                val o = aligned and 0x3FFFE
                ewram[o] = lo
                ewram[o + 1] = hi
            }
            0x03 -> {
                val o = aligned and 0x7FFE
                iwram[o] = lo
                iwram[o + 1] = hi
            }
            0x04 -> writeIoHalf(aligned and 0x3FE, value and 0xFFFF)
            0x05 -> {
                val o = aligned and 0x3FE
                pram[o] = lo
                pram[o + 1] = hi
            }
            0x06 -> {
                val o = mapVramAddr(aligned)
                vram[o] = lo
                vram[o + 1] = hi
            }
            0x07 -> {
                val o = aligned and 0x3FE
                oam[o] = lo
                oam[o + 1] = hi
            }
            0x08 -> {
                if (aligned == 0x080000C4 || aligned == 0x080000C6 || aligned == 0x080000C8) {
                    rtc.writeRegister16(aligned, value)
                }
            }
            0x0D -> {
                if (saveType == SaveType.EEPROM && isEepromAddr(aligned)) {
                    eeprom.writeBit(value and 1)
                }
            }
            0x0E, 0x0F -> writeCartSave8(address and 0xFFFF, value and 0xFF)
        }
    }

    fun write32(address: Int, value: Int) {
        val aligned = address and 0xFFFFFFFC.toInt()
        when ((aligned ushr 24) and 0xFF) {
            0x02 -> writeWordArray(ewram, aligned and 0x3FFFC, value)
            0x03 -> writeWordArray(iwram, aligned and 0x7FFC, value)
            0x04 -> {
                val o = aligned and 0x3FC
                if (o == GbaConstants.REG_FIFO_A) {
                    onFifoWrite?.invoke(0, value)
                    return
                }
                if (o == GbaConstants.REG_FIFO_B) {
                    onFifoWrite?.invoke(1, value)
                    return
                }
                writeIoHalf(o, value and 0xFFFF)
                writeIoHalf(o + 2, (value ushr 16) and 0xFFFF)
            }
            0x05 -> writeWordArray(pram, aligned and 0x3FC, value)
            0x06 -> writeWordArray(vram, mapVramAddr(aligned), value)
            0x07 -> writeWordArray(oam, aligned and 0x3FC, value)
            0x0E, 0x0F -> writeCartSave8(address and 0xFFFF, value and 0xFF)
        }
    }

    private fun readIoByte(offset: Int): Int {
        val half = readIoHalf(offset and 0x3FE)
        return if ((offset and 1) == 0) half and 0xFF else (half ushr 8) and 0xFF
    }

    private fun readIoHalf(offset: Int): Int {
        return when (offset) {
            GbaConstants.REG_KEYINPUT -> keyInput and 0x03FF
            GbaConstants.REG_SOUNDCNT_X -> (readIo16Raw(offset) and 0x80) or (onSoundStatusRead?.invoke() ?: 0)
            0x100 -> onTimerReadCounter?.invoke(0) ?: readIo16Raw(0x100)
            0x104 -> onTimerReadCounter?.invoke(1) ?: readIo16Raw(0x104)
            0x108 -> onTimerReadCounter?.invoke(2) ?: readIo16Raw(0x108)
            0x10C -> onTimerReadCounter?.invoke(3) ?: readIo16Raw(0x10C)
            else -> readIo16Raw(offset)
        }
    }

    private fun writeIoByte(offset: Int, value: Int) {
        if (offset == GbaConstants.REG_HALTCNT) {
            onHaltWrite?.invoke(value)
            return
        }
        val aligned = offset and 0x3FE
        val cur = readIo16Raw(aligned)
        val merged = if ((offset and 1) == 0) {
            (cur and 0xFF00) or (value and 0xFF)
        } else {
            (cur and 0x00FF) or ((value and 0xFF) shl 8)
        }
        if (aligned == GbaConstants.REG_IF) {
            val clearMask = if ((offset and 1) == 0) (value and 0xFF) else ((value and 0xFF) shl 8)
            writeIo16Raw(GbaConstants.REG_IF, cur and clearMask.inv())
            return
        }
        writeIoHalf(aligned, merged)
    }

    private fun writeIoHalf(offset: Int, value: Int) {
        when (offset) {
            GbaConstants.REG_DISPSTAT -> {
                // Lower 3 bits (VBlank, HBlank, VCount flags) are read-only
                val ro = readIo16Raw(offset) and 0x0007
                writeIo16Raw(offset, (value and 0xFFF8) or ro)
            }
            GbaConstants.REG_VCOUNT, GbaConstants.REG_KEYINPUT -> {
                // Read-only
            }
            GbaConstants.REG_BG2X_L, GbaConstants.REG_BG2X_H -> {
                writeIo16Raw(offset, value)
                onBgRefPointWrite?.invoke(2, false)
            }
            GbaConstants.REG_BG2Y_L, GbaConstants.REG_BG2Y_H -> {
                writeIo16Raw(offset, value)
                onBgRefPointWrite?.invoke(2, true)
            }
            GbaConstants.REG_BG3X_L, GbaConstants.REG_BG3X_H -> {
                writeIo16Raw(offset, value)
                onBgRefPointWrite?.invoke(3, false)
            }
            GbaConstants.REG_BG3Y_L, GbaConstants.REG_BG3Y_H -> {
                writeIo16Raw(offset, value)
                onBgRefPointWrite?.invoke(3, true)
            }
            in 0x060..0x09E -> {
                // Strip write-only reset/trigger strobe bits before storing so 8-bit RMW writes never re-fire them
                val stored = when (offset) {
                    GbaConstants.REG_SOUNDCNT_H -> value and 0x77FF
                    GbaConstants.REG_SOUND1CNT_X,
                    GbaConstants.REG_SOUND2CNT_H,
                    GbaConstants.REG_SOUND3CNT_X,
                    GbaConstants.REG_SOUND4CNT_H -> value and 0x7FFF
                    GbaConstants.REG_SOUNDCNT_X -> value and 0x0080
                    else -> value
                }
                writeIo16Raw(offset, stored)
                onSoundIoWrite?.invoke(offset, value)
            }
            0x0BA -> {
                writeIo16Raw(offset, value)
                onDmaControlWrite?.invoke(0, value)
            }
            0x0C6 -> {
                writeIo16Raw(offset, value)
                onDmaControlWrite?.invoke(1, value)
            }
            0x0D2 -> {
                writeIo16Raw(offset, value)
                onDmaControlWrite?.invoke(2, value)
            }
            0x0DE -> {
                writeIo16Raw(offset, value)
                onDmaControlWrite?.invoke(3, value)
            }
            0x100 -> onTimerReloadWrite?.invoke(0, value)
            0x102 -> {
                writeIo16Raw(offset, value)
                onTimerControlWrite?.invoke(0, value)
            }
            0x104 -> onTimerReloadWrite?.invoke(1, value)
            0x106 -> {
                writeIo16Raw(offset, value)
                onTimerControlWrite?.invoke(1, value)
            }
            0x108 -> onTimerReloadWrite?.invoke(2, value)
            0x10A -> {
                writeIo16Raw(offset, value)
                onTimerControlWrite?.invoke(2, value)
            }
            0x10C -> onTimerReloadWrite?.invoke(3, value)
            0x10E -> {
                writeIo16Raw(offset, value)
                onTimerControlWrite?.invoke(3, value)
            }
            GbaConstants.REG_IF -> {
                // Writing 1 clears the corresponding IRQ flag
                val cur = readIo16Raw(GbaConstants.REG_IF)
                writeIo16Raw(GbaConstants.REG_IF, cur and value.inv())
            }
            GbaConstants.REG_POSTFLG -> {
                io[GbaConstants.REG_POSTFLG] = (value and 0xFF).toByte()
                val halt = (value ushr 8) and 0xFF
                if (halt != 0) onHaltWrite?.invoke(halt)
            }
            else -> writeIo16Raw(offset, value)
        }
    }

    private fun readCartSave8(offset: Int): Int {
        if (saveType == SaveType.FLASH_64K || saveType == SaveType.FLASH_128K) {
            if (flashIdMode) {
                return when (offset) {
                    0 -> if (saveType == SaveType.FLASH_128K) 0x62 else 0xBF // Sanyo / SST
                    1 -> if (saveType == SaveType.FLASH_128K) 0x13 else 0xD4
                    else -> 0xFF
                }
            }
            val idx = (flashBank * 65536) + (offset and 0xFFFF)
            return if (idx < saveData.size) saveData[idx].toInt() and 0xFF else 0xFF
        }
        val idx = offset and (saveData.size - 1)
        return if (idx < saveData.size) saveData[idx].toInt() and 0xFF else 0xFF
    }

    private fun writeCartSave8(offset: Int, value: Int) {
        if (saveType == SaveType.FLASH_64K || saveType == SaveType.FLASH_128K) {
            handleFlashWrite(offset, value)
            return
        }
        val idx = offset and (saveData.size - 1)
        if (idx < saveData.size) {
            saveData[idx] = value.toByte()
            saveDirty = true
        }
    }

    private fun handleFlashWrite(offset: Int, value: Int) {
        when (flashState) {
            FLASH_WRITE_BYTE -> {
                val idx = (flashBank * 65536) + (offset and 0xFFFF)
                if (idx < saveData.size) {
                    saveData[idx] = value.toByte()
                    saveDirty = true
                }
                flashState = FLASH_READY
            }
            FLASH_BANK_SWITCH -> {
                if (offset == 0x0000) {
                    flashBank = if (saveType == SaveType.FLASH_128K) value and 1 else 0
                }
                flashState = FLASH_READY
            }
            FLASH_CMD1 -> {
                if (offset == 0x2AAA && value == 0x55) {
                    flashState = FLASH_CMD2
                } else {
                    flashState = FLASH_READY
                }
            }
            FLASH_CMD2 -> {
                if (offset == 0x5555) {
                    when (value) {
                        0x90 -> {
                            flashIdMode = true
                            flashState = FLASH_READY
                        }
                        0xF0 -> {
                            flashIdMode = false
                            flashEraseMode = false
                            flashState = FLASH_READY
                        }
                        0x80 -> {
                            flashEraseMode = true
                            flashState = FLASH_READY
                        }
                        0x10 -> {
                            if (flashEraseMode) {
                                saveData.fill(0xFF.toByte())
                                saveDirty = true
                            }
                            flashEraseMode = false
                            flashState = FLASH_READY
                        }
                        0xA0 -> flashState = FLASH_WRITE_BYTE
                        0xB0 -> flashState = FLASH_BANK_SWITCH
                        else -> flashState = FLASH_READY
                    }
                } else if (flashEraseMode && value == 0x30) {
                    val sectorBase = (flashBank * 65536) + (offset and 0xF000)
                    for (i in 0 until 4096) {
                        if (sectorBase + i < saveData.size) {
                            saveData[sectorBase + i] = 0xFF.toByte()
                        }
                    }
                    saveDirty = true
                    flashEraseMode = false
                    flashState = FLASH_READY
                } else {
                    flashState = FLASH_READY
                }
            }
            else -> {
                if (offset == 0x5555 && value == 0xAA) {
                    flashState = FLASH_CMD1
                } else if (value == 0xF0) {
                    flashIdMode = false
                    flashEraseMode = false
                }
            }
        }
    }

    private fun isEepromAddr(address: Int): Boolean {
        val region = (address ushr 24) and 0xFF
        if (region != 0x0D) return false
        return rom.size <= 16 * 1024 * 1024 || (address and 0x01FFFF00) == 0x01FFFF00
    }

    private fun mapVramAddr(address: Int): Int {
        val o = address and 0x1FFFF
        return if (o >= 0x18000) o - 0x8000 else o
    }

    private fun readWordArray(arr: ByteArray, offset: Int): Int {
        return (arr[offset].toInt() and 0xFF) or
            ((arr[offset + 1].toInt() and 0xFF) shl 8) or
            ((arr[offset + 2].toInt() and 0xFF) shl 16) or
            ((arr[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun writeWordArray(arr: ByteArray, offset: Int, value: Int) {
        arr[offset] = (value and 0xFF).toByte()
        arr[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        arr[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        arr[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    companion object {
        const val FLASH_READY = 0
        const val FLASH_CMD1 = 1
        const val FLASH_CMD2 = 2
        const val FLASH_WRITE_BYTE = 3
        const val FLASH_BANK_SWITCH = 4
    }
}
