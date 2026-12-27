package com.example

import com.example.gba.core.GbaConstants
import com.example.gba.core.GbaRomHeader
import com.example.gba.core.GbaSystem
import com.example.gba.core.SaveType
import com.example.gba.homebrew.BuiltInHomebrewRoms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GbaEmulatorCoreTest {

    @Test
    fun starfieldBreakerRomExecutesAndRespondsToDpadInput() {
        val hb = BuiltInHomebrewRoms.allRoms.first { it.id == "homebrew_star_breaker" }
        val header = GbaRomHeader.parse(hb.romBytes, hb.displayTitle)
        assertTrue("Header complement checksum should be valid", header.headerValid)
        assertEquals("STBK", header.gameCode)

        val gba = GbaSystem()
        gba.loadRom(hb.romBytes, header.saveType)

        // Run initial frames
        repeat(10) { gba.runFrame(skipAudioPlayback = true) }

        val dispcnt = gba.memory.readIo16Raw(GbaConstants.REG_DISPCNT)
        assertEquals("Should be in Video Mode 3 with BG2 enabled", 0x0403, dispcnt)

        // Framebuffer should contain non-uniform rendered pixels (bricks, border, paddle, ball)
        val distinctColors = gba.ppu.framebuffer.toSet()
        assertTrue("Expected at least 5 distinct colors rendered in Mode 3, got ${distinctColors.size}", distinctColors.size >= 5)

        val initialPaddleX = gba.memory.read32(0x03000000)
        // Press D-Pad RIGHT for 8 frames
        gba.setPressedButtons(GbaConstants.KEY_RIGHT)
        repeat(8) { gba.runFrame(skipAudioPlayback = true) }
        val movedRightPaddleX = gba.memory.read32(0x03000000)
        assertTrue("Paddle X should increase when RIGHT held ($initialPaddleX -> $movedRightPaddleX)", movedRightPaddleX > initialPaddleX)

        // Save state roundtrip
        val savedState = gba.saveStateToBytes()
        val savedBallX = gba.memory.read32(0x03000004)
        gba.setPressedButtons(GbaConstants.KEY_LEFT)
        repeat(12) { gba.runFrame(skipAudioPlayback = true) }
        assertNotEquals(savedBallX, gba.memory.read32(0x03000004))

        assertTrue("Save state should load cleanly", gba.loadStateFromBytes(savedState))
        assertEquals(savedBallX, gba.memory.read32(0x03000004))
        assertEquals(movedRightPaddleX, gba.memory.read32(0x03000000))
    }

    @Test
    fun neonDriftRomRendersMode0TilesAndOamSprites() {
        val hb = BuiltInHomebrewRoms.allRoms.first { it.id == "homebrew_neon_drift" }
        val header = GbaRomHeader.parse(hb.romBytes, hb.displayTitle)
        assertTrue(header.headerValid)
        assertEquals("NDRF", header.gameCode)

        val gba = GbaSystem()
        gba.loadRom(hb.romBytes, header.saveType)

        repeat(5) { gba.runFrame(skipAudioPlayback = true) }

        val dispcnt = gba.memory.readIo16Raw(GbaConstants.REG_DISPCNT)
        assertEquals("Should be in Video Mode 0 with BG0 & 1D OBJ", 0x1140, dispcnt)

        val distinctColors = gba.ppu.framebuffer.toSet()
        assertTrue("Expected Mode 0 BG + OAM sprite colors, got ${distinctColors.size}", distinctColors.size >= 4)

        val shipYBefore = gba.memory.read32(0x03000004)
        gba.setPressedButtons(GbaConstants.KEY_UP or GbaConstants.KEY_A)
        repeat(6) { gba.runFrame(skipAudioPlayback = true) }
        val shipYAfter = gba.memory.read32(0x03000004)
        assertTrue("Ship Y should move up ($shipYBefore -> $shipYAfter)", shipYAfter < shipYBefore)
        assertEquals("Laser should be active after pressing A", 1, gba.memory.read32(0x03000018))
    }

    @Test
    fun flash128KBankSwitchAndSectorWriteWorks() {
        val gba = GbaSystem()
        gba.loadRom(ByteArray(1024), SaveType.FLASH_128K)

        // Enter Chip ID mode
        gba.memory.write8(0x0E005555, 0xAA)
        gba.memory.write8(0x0E002AAA, 0x55)
        gba.memory.write8(0x0E005555, 0x90)
        assertEquals(0x62, gba.memory.read8(0x0E000000))
        assertEquals(0x13, gba.memory.read8(0x0E000001))

        // Exit ID mode
        gba.memory.write8(0x0E005555, 0xAA)
        gba.memory.write8(0x0E002AAA, 0x55)
        gba.memory.write8(0x0E005555, 0xF0)

        // Write byte to bank 0
        gba.memory.write8(0x0E005555, 0xAA)
        gba.memory.write8(0x0E002AAA, 0x55)
        gba.memory.write8(0x0E005555, 0xA0)
        gba.memory.write8(0x0E000010, 0x42)
        assertEquals(0x42, gba.memory.read8(0x0E000010))

        // Switch to bank 1 and write different byte at same offset
        gba.memory.write8(0x0E005555, 0xAA)
        gba.memory.write8(0x0E002AAA, 0x55)
        gba.memory.write8(0x0E005555, 0xB0)
        gba.memory.write8(0x0E000000, 0x01)

        gba.memory.write8(0x0E005555, 0xAA)
        gba.memory.write8(0x0E002AAA, 0x55)
        gba.memory.write8(0x0E005555, 0xA0)
        gba.memory.write8(0x0E000010, 0x99)
        assertEquals(0x99, gba.memory.read8(0x0E000010))
        assertTrue(gba.memory.saveDirty)
    }

    @Test
    fun eepromSerialWriteAndReadRoundtripWorks() {
        val gba = GbaSystem()
        gba.loadRom(ByteArray(1024), SaveType.EEPROM)

        // Write 64-bit block 0x0123456789ABCDEF to 6-bit EEPROM address 5 (73-bit DMA3 stream)
        val payload = 0x0123456789ABCDEFL
        val writeBits = IntArray(73)
        writeBits[0] = 1; writeBits[1] = 0 // Command 10 = Write
        val addr = 5
        for (i in 0 until 6) writeBits[2 + i] = (addr ushr (5 - i)) and 1
        for (i in 0 until 64) writeBits[8 + i] = ((payload ushr (63 - i)) and 1L).toInt()
        writeBits[72] = 0 // trailing 0

        gba.memory.eeprom.configureAddressWidthFromDmaCount(73)
        for (b in writeBits) gba.memory.write16(0x0D000000, b)
        assertTrue(gba.memory.saveDirty)

        // Issue read request for address 5 (9-bit stream: 11 + 6-bit addr + 0)
        gba.memory.eeprom.configureAddressWidthFromDmaCount(9)
        gba.memory.write16(0x0D000000, 1)
        gba.memory.write16(0x0D000000, 1)
        for (i in 0 until 6) gba.memory.write16(0x0D000000, (addr ushr (5 - i)) and 1)
        gba.memory.write16(0x0D000000, 0)

        // Read 4 dummy bits + 64 data bits
        repeat(4) { gba.memory.read16(0x0D000000) }
        var readBack = 0L
        repeat(64) {
            readBack = (readBack shl 1) or (gba.memory.read16(0x0D000000).toLong() and 1L)
        }
        assertEquals(payload, readBack)
    }

    @Test
    fun biosChecksumAndMidiKey2FreqSwiWork() {
        val gba = GbaSystem()
        gba.loadRom(ByteArray(1024), SaveType.SRAM_32K)

        gba.biosHle.executeSwi(0x0D, gba.cpu)
        assertEquals(0xBAAE187F.toInt(), gba.cpu.r[0])

        // Setup wave header with baseFreq = 16777216 at IWRAM 0x03000100 (+4)
        gba.memory.write32(0x03000104, 16_777_216)
        gba.cpu.r[0] = 0x03000100
        gba.cpu.r[1] = 180 // mk = 180 -> 2^0 = 1 -> returns baseFreq
        gba.cpu.r[2] = 0
        gba.biosHle.executeSwi(0x1F, gba.cpu)
        assertEquals(16_777_216, gba.cpu.r[0])
    }

    @Test
    fun zipRomExtractionUnpacksValidGbaEntry() {
        val hb = BuiltInHomebrewRoms.allRoms.first()
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("StarBreaker.gba"))
            zos.write(hb.romBytes)
            zos.closeEntry()
        }
        val (extracted, name) = com.example.gba.data.GbaRepository.extractGbaFromZipOrRaw(
            baos.toByteArray(),
            "archive.zip"
        )
        assertEquals("StarBreaker.gba", name)
        assertEquals(hb.romBytes.size, extracted.size)
    }

    @Test
    fun spriteBeatsBgOnEqualPriorityAndWinObjMasksCorrectly() {
        val gba = GbaSystem()
        gba.loadRom(ByteArray(1024), SaveType.SRAM_32K)

        // Mode 0, BG0 + OBJ + 1D mapping (0x1140)
        gba.memory.write16(0x04000000, 0x1140)
        // BG0CNT: priority 1, charBase 0, screenBase 1 (0x0800), 4bpp
        gba.memory.write16(0x04000008, 0x0101)

        // BG palette 1 = pure blue (0x7C00), OBJ palette 1 = pure red (0x001F)
        gba.memory.write16(0x05000002, 0x7C00)
        gba.memory.write16(0x05000202, 0x001F)

        // BG Tile 1 filled with color index 1
        for (i in 0 until 32) gba.memory.vram[32 + i] = 0x11
        // Place BG Tile 1 at (0, 0) in screenBase 1 (0x0800)
        gba.memory.write16(0x06000800, 1)

        // OBJ Tile 0 filled with color index 1
        for (i in 0 until 32) gba.memory.vram[0x10000 + i] = 0x11
        // OAM #0: 8x8 sprite at (0, 0), priority 1 (same as BG0!), tile 0
        gba.memory.write16(0x07000000, 0x0000) // y=0, normal, 4bpp, square
        gba.memory.write16(0x07000002, 0x0000) // x=0, 8x8
        gba.memory.write16(0x07000004, 0x0400) // tile 0, priority 1

        gba.ppu.renderScanline(0)
        val pixel0 = gba.ppu.framebuffer[0]
        // Expected pure red (0xFFFF0000) because OBJ beats BG0 on equal priority
        assertEquals(0xFFFF0000.toInt(), pixel0)

        // Now test WINOBJ: enable WINOBJ (bit 15), hide BG0 outside, show BG0 inside OBJ window
        gba.memory.write16(0x04000000, 0x9140)
        // WINOUT: outside = 0x00 (all hidden), inside WINOBJ (high byte) = 0x01 (BG0 visible)
        gba.memory.write16(0x0400004A, 0x0100)
        // OAM #0 becomes OBJ window sprite (gfxMode = 2 -> bits 10-11 = 0x0800) at (0,0) 8x8
        gba.memory.write16(0x07000000, 0x0800)
        gba.ppu.renderScanline(0)
        // Inside OBJ window (x = 0): BG0 blue visible (0xFF0000FF)
        assertEquals(0xFF0000FF.toInt(), gba.ppu.framebuffer[0])
        // Outside OBJ window (x = 12): backdrop black (0xFF000000)
        assertEquals(0xFF000000.toInt(), gba.ppu.framebuffer[12])
    }

    @Test
    fun soundCntHStrobeBitDoesNotWipeFifoOnSubsequentLowByteWrite() {
        val gba = GbaSystem()
        gba.loadRom(ByteArray(1024), SaveType.SRAM_32K)

        // Reset FIFO A via bit 11 (0x0800) and enable Direct Sound A left/right
        gba.memory.write16(0x04000082, 0x0B0C)
        // Stored SOUNDCNT_H must have bit 11 cleared
        assertEquals(0x030C, gba.memory.read16(0x04000082))

        // Push 4 samples (1 word) into FIFO A
        gba.memory.write32(0x040000A0, 0x11223344)
        assertEquals(4, gba.apu.getFifoACount())

        // Perform an 8-bit write to low byte of SOUNDCNT_H; must NOT re-trigger FIFO A reset!
        gba.memory.write8(0x04000082, 0x0E)
        assertEquals(4, gba.apu.getFifoACount())
    }

    @Test
    fun biosCpuFastSetRoundsUpToMultipleOf8WordsAndUnalignedSaveSignatureDetected() {
        val gba = GbaSystem()
        val rom = ByteArray(1024)
        // Place FLASH1M_V at an unaligned offset (offset 501)
        val sig = "FLASH1M_V103".encodeToByteArray()
        System.arraycopy(sig, 0, rom, 501, sig.size)
        val header = GbaRomHeader.parse(rom, "TestUnaligned")
        assertEquals(SaveType.FLASH_128K, header.saveType)

        gba.loadRom(rom, header.saveType)
        // Source value at IWRAM 0x03000100
        gba.memory.write32(0x03000100, 0xCAFEBABE.toInt())
        // Call SWI 0x0C (CpuFastSet) with fixed source (bit 24) and count = 3 -> must round up to 8 words!
        gba.cpu.r[0] = 0x03000100
        gba.cpu.r[1] = 0x03000200
        gba.cpu.r[2] = (1 shl 24) or 3
        gba.biosHle.executeSwi(0x0C, gba.cpu)

        for (i in 0 until 8) {
            assertEquals(0xCAFEBABE.toInt(), gba.memory.read32(0x03000200 + i * 4))
        }
    }

    @Test
    fun haltedCpuFastForwardWakesAccuratelyOnTimerIrq() {
        val gba = GbaSystem()
        // Tiny ARM ROM: endless branch-to-self at 0x08000000 (0xEAFFFFFE)
        val rom = ByteArray(1024)
        rom[0] = 0xFE.toByte(); rom[1] = 0xFF.toByte(); rom[2] = 0xFF.toByte(); rom[3] = 0xEA.toByte()
        gba.loadRom(rom, SaveType.SRAM_32K)

        // Enable Timer 0 IRQ in IE and IME, start Timer 0 with reload 0xFF00 (256 cycles to overflow)
        gba.memory.write16(0x04000200, GbaConstants.IRQ_TIMER0)
        gba.memory.write16(0x04000208, 1)
        gba.memory.write16(0x04000100, 0xFF00)
        gba.memory.write16(0x04000102, 0x00C0) // enable + IRQ, prescaler 1

        // Halt CPU
        gba.cpu.halted = true
        gba.runFrame(skipAudioPlayback = true, skipRender = true)

        // Timer 0 overflow must have raised IRQ_TIMER0 and woken the halted CPU
        assertTrue((gba.memory.ifCache and GbaConstants.IRQ_TIMER0) != 0)
        assertTrue(!gba.cpu.halted)
    }
}
