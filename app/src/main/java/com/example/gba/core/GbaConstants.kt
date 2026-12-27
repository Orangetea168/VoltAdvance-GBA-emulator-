package com.example.gba.core

import java.security.MessageDigest

object GbaConstants {
    const val SCREEN_WIDTH = 240
    const val SCREEN_HEIGHT = 160
    const val VISIBLE_SCANLINES = 160
    const val TOTAL_SCANLINES = 228
    const val CYCLES_HDRAW = 960
    const val CYCLES_HBLANK = 272
    const val CYCLES_PER_SCANLINE = CYCLES_HDRAW + CYCLES_HBLANK
    const val CYCLES_PER_FRAME = CYCLES_PER_SCANLINE * TOTAL_SCANLINES
    const val CPU_CLOCK_HZ = 16_777_216

    // Keypad bits (active-low in KEYINPUT 0x04000130)
    const val KEY_A = 1 shl 0
    const val KEY_B = 1 shl 1
    const val KEY_SELECT = 1 shl 2
    const val KEY_START = 1 shl 3
    const val KEY_RIGHT = 1 shl 4
    const val KEY_LEFT = 1 shl 5
    const val KEY_UP = 1 shl 6
    const val KEY_DOWN = 1 shl 7
    const val KEY_R = 1 shl 8
    const val KEY_L = 1 shl 9

    // IRQ bits (IE 0x04000200, IF 0x04000202)
    const val IRQ_VBLANK = 1 shl 0
    const val IRQ_HBLANK = 1 shl 1
    const val IRQ_VCOUNT = 1 shl 2
    const val IRQ_TIMER0 = 1 shl 3
    const val IRQ_TIMER1 = 1 shl 4
    const val IRQ_TIMER2 = 1 shl 5
    const val IRQ_TIMER3 = 1 shl 6
    const val IRQ_SERIAL = 1 shl 7
    const val IRQ_DMA0 = 1 shl 8
    const val IRQ_DMA1 = 1 shl 9
    const val IRQ_DMA2 = 1 shl 10
    const val IRQ_DMA3 = 1 shl 11
    const val IRQ_KEYPAD = 1 shl 12
    const val IRQ_GAMEPAK = 1 shl 13

    // IO Register offsets relative to 0x04000000
    const val REG_DISPCNT = 0x000
    const val REG_DISPSTAT = 0x004
    const val REG_VCOUNT = 0x006
    const val REG_BG0CNT = 0x008
    const val REG_BG1CNT = 0x00A
    const val REG_BG2CNT = 0x00C
    const val REG_BG3CNT = 0x00E
    const val REG_BG0HOFS = 0x010
    const val REG_BG0VOFS = 0x012
    const val REG_BG1HOFS = 0x014
    const val REG_BG1VOFS = 0x016
    const val REG_BG2HOFS = 0x018
    const val REG_BG2VOFS = 0x01A
    const val REG_BG3HOFS = 0x01C
    const val REG_BG3VOFS = 0x01E
    const val REG_BG2PA = 0x020
    const val REG_BG2PB = 0x022
    const val REG_BG2PC = 0x024
    const val REG_BG2PD = 0x026
    const val REG_BG2X_L = 0x028
    const val REG_BG2X_H = 0x02A
    const val REG_BG2Y_L = 0x02C
    const val REG_BG2Y_H = 0x02E
    const val REG_BG3PA = 0x030
    const val REG_BG3PB = 0x032
    const val REG_BG3PC = 0x034
    const val REG_BG3PD = 0x036
    const val REG_BG3X_L = 0x038
    const val REG_BG3X_H = 0x03A
    const val REG_BG3Y_L = 0x03C
    const val REG_BG3Y_H = 0x03E
    const val REG_WIN0H = 0x040
    const val REG_WIN1H = 0x042
    const val REG_WIN0V = 0x044
    const val REG_WIN1V = 0x046
    const val REG_WININ = 0x048
    const val REG_WINOUT = 0x04A
    const val REG_MOSAIC = 0x04C
    const val REG_BLDCNT = 0x050
    const val REG_BLDALPHA = 0x052
    const val REG_BLDY = 0x054

    const val REG_SOUND1CNT_L = 0x060
    const val REG_SOUND1CNT_H = 0x062
    const val REG_SOUND1CNT_X = 0x064
    const val REG_SOUND2CNT_L = 0x068
    const val REG_SOUND2CNT_H = 0x06C
    const val REG_SOUND3CNT_L = 0x070
    const val REG_SOUND3CNT_H = 0x072
    const val REG_SOUND3CNT_X = 0x074
    const val REG_SOUND4CNT_L = 0x078
    const val REG_SOUND4CNT_H = 0x07C
    const val REG_SOUNDCNT_L = 0x080
    const val REG_SOUNDCNT_H = 0x082
    const val REG_SOUNDCNT_X = 0x084
    const val REG_SOUNDBIAS = 0x088
    const val REG_WAVE_RAM = 0x090
    const val REG_FIFO_A = 0x0A0
    const val REG_FIFO_B = 0x0A4

    const val REG_DMA0SAD = 0x0B0
    const val REG_DMA0DAD = 0x0B4
    const val REG_DMA0CNT_L = 0x0B8
    const val REG_DMA0CNT_H = 0x0BA

    const val REG_TM0CNT_L = 0x100
    const val REG_TM0CNT_H = 0x102

    const val REG_KEYINPUT = 0x130
    const val REG_KEYCNT = 0x132

    const val REG_IE = 0x200
    const val REG_IF = 0x202
    const val REG_WAITCNT = 0x204
    const val REG_IME = 0x208
    const val REG_POSTFLG = 0x300
    const val REG_HALTCNT = 0x301
}

enum class SaveType(val displayName: String, val sizeBytes: Int) {
    NONE("No Battery", 0),
    SRAM_32K("SRAM 32KB", 32 * 1024),
    FLASH_64K("Flash 64KB", 64 * 1024),
    FLASH_128K("Flash 128KB", 128 * 1024),
    EEPROM("EEPROM 8KB", 8 * 1024)
}

data class GbaRomHeader(
    val romId: String,
    val title: String,
    val gameCode: String,
    val makerCode: String,
    val sizeBytes: Int,
    val saveType: SaveType,
    val headerValid: Boolean
) {
    val formattedSize: String
        get() = when {
            sizeBytes >= 1024 * 1024 -> String.format("%.1f MB", sizeBytes / (1024f * 1024f))
            sizeBytes >= 1024 -> "${sizeBytes / 1024} KB"
            else -> "$sizeBytes B"
        }

    companion object {
        fun parse(rom: ByteArray, fallbackName: String = "Untitled ROM"): GbaRomHeader {
            val rawTitle = if (rom.size >= 0xAC) {
                buildString {
                    for (i in 0xA0 until 0xAC) {
                        val c = rom[i].toInt() and 0xFF
                        if (c == 0) break
                        if (c in 0x20..0x7E) append(c.toChar())
                    }
                }.trim()
            } else ""

            val title = rawTitle.ifBlank {
                fallbackName.removeSuffix(".gba").removeSuffix(".GBA").take(24)
            }

            val gameCode = if (rom.size >= 0xB0) {
                buildString {
                    for (i in 0xAC until 0xB0) {
                        val c = rom[i].toInt() and 0xFF
                        append(if (c in 0x20..0x7E) c.toChar() else '-')
                    }
                }
            } else "----"

            val makerCode = if (rom.size >= 0xB2) {
                buildString {
                    for (i in 0xB0 until 0xB2) {
                        val c = rom[i].toInt() and 0xFF
                        append(if (c in 0x20..0x7E) c.toChar() else '0')
                    }
                }
            } else "00"

            var headerValid = false
            if (rom.size >= 0xC0) {
                var chk = 0
                for (i in 0xA0..0xBC) {
                    chk -= (rom[i].toInt() and 0xFF)
                }
                chk = (chk - 0x19) and 0xFF
                headerValid = chk == (rom[0xBD].toInt() and 0xFF)
            }

            val saveType = detectSaveType(rom)
            val romId = computeRomId(rom)

            return GbaRomHeader(
                romId = romId,
                title = title,
                gameCode = gameCode,
                makerCode = makerCode,
                sizeBytes = rom.size,
                saveType = saveType,
                headerValid = headerValid
            )
        }

        private fun computeRomId(rom: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            // Hash header + sampled slices so even 32MB ROMs hash in <1ms
            val len = rom.size
            md.update(rom, 0, minOf(len, 4096))
            if (len > 4096) {
                md.update(rom, len / 2, minOf(4096, len - len / 2))
                md.update(rom, maxOf(0, len - 4096), minOf(4096, len))
            }
            val sizeBytes = byteArrayOf(
                (len ushr 24).toByte(),
                (len ushr 16).toByte(),
                (len ushr 8).toByte(),
                len.toByte()
            )
            md.update(sizeBytes)
            return md.digest().take(8).joinToString("") { "%02x".format(it) }
        }

        private fun detectSaveType(rom: ByteArray): SaveType {
            // Scan all byte offsets for official Nintendo SDK backup ID strings
            val signatures = listOf(
                "FLASH1M_V".encodeToByteArray() to SaveType.FLASH_128K,
                "FLASH512_V".encodeToByteArray() to SaveType.FLASH_64K,
                "FLASH_V".encodeToByteArray() to SaveType.FLASH_64K,
                "SRAM_F_V".encodeToByteArray() to SaveType.SRAM_32K,
                "SRAM_V".encodeToByteArray() to SaveType.SRAM_32K,
                "EEPROM_V".encodeToByteArray() to SaveType.EEPROM
            )
            val limit = rom.size - 6
            var offset = 0
            while (offset < limit) {
                val b0 = rom[offset]
                if (b0 == 'F'.code.toByte() || b0 == 'S'.code.toByte() || b0 == 'E'.code.toByte()) {
                    for ((sig, type) in signatures) {
                        if (matchesAt(rom, offset, sig)) return type
                    }
                }
                offset++
            }
            return SaveType.SRAM_32K
        }

        private fun matchesAt(data: ByteArray, offset: Int, pattern: ByteArray): Boolean {
            if (offset + pattern.size > data.size) return false
            for (i in pattern.indices) {
                if (data[offset + i] != pattern[i]) return false
            }
            return true
        }
    }
}
