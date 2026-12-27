package com.example.gba.homebrew

import com.example.gba.homebrew.ArmAssembler.Companion.COND_EQ
import com.example.gba.homebrew.ArmAssembler.Companion.COND_GE
import com.example.gba.homebrew.ArmAssembler.Companion.COND_GT
import com.example.gba.homebrew.ArmAssembler.Companion.COND_LE
import com.example.gba.homebrew.ArmAssembler.Companion.COND_LT
import com.example.gba.homebrew.ArmAssembler.Companion.COND_NE
import com.example.gba.homebrew.ArmAssembler.Companion.rgb555

data class BuiltInRomInfo(
    val id: String,
    val displayTitle: String,
    val subtitle: String,
    val romBytes: ByteArray
)

object BuiltInHomebrewRoms {

    val allRoms: List<BuiltInRomInfo> by lazy {
        listOf(
            BuiltInRomInfo(
                id = "homebrew_star_breaker",
                displayTitle = "Starfield Breaker",
                subtitle = "Mode 3 Arcade • D-Pad/L/R Move • A Boost • Start Reset",
                romBytes = buildStarBreakerRom()
            ),
            BuiltInRomInfo(
                id = "homebrew_neon_drift",
                displayTitle = "Neon Drift",
                subtitle = "Mode 0 Tiles + OAM Sprites • D-Pad Fly • A Pulse • B Palette",
                romBytes = buildNeonDriftRom()
            )
        )
    }

    /**
     * Playable Mode 3 (240x160 15-bit bitmap) arcade brick-breaker compiled to
     * real ARM7TDMI machine code. Uses IWRAM for game state, VRAM for rendering,
     * KEYINPUT for D-Pad/L/R/A/Start controls, PSG Channel 1 for SFX, and
     * SWI 0x05 (VBlankIntrWait) for locked 60 FPS timing.
     */
    private fun buildStarBreakerRom(): ByteArray {
        val a = ArmAssembler()

        // IWRAM state layout at 0x03000000:
        // +0x00: paddleX (int)
        // +0x04: ballX (int)
        // +0x08: ballY (int)
        // +0x0C: ballVx (int)
        // +0x10: ballVy (int)
        // +0x14: prevPaddleX (int)
        // +0x18: prevBallX (int)
        // +0x1C: prevBallY (int)
        // +0x20: score (int)
        // +0x40..+0x5F: 32 bricks (byte each: 1=alive, 0=broken; 8 cols x 4 rows)

        val bgColor = rgb555(2, 2, 5)
        val borderColor = rgb555(11, 10, 22)
        val paddleColor = rgb555(12, 28, 31)
        val ballColor = rgb555(31, 29, 14)

        // Setup IO base & enable Mode 3 + BG2 (0x0403) + VBlank IRQ + Sound master
        a.ldrLit(4, 0x04000000) // r4 = IO base
        a.ldrLit(0, 0x0403)
        a.strhImm(0, 4, 0x000)  // DISPCNT = Mode 3 | BG2

        // Enable VBlank IRQ in DISPSTAT (0x0008), IE (0x0001), IME (0x0001)
        a.movImm(0, 0x08)
        a.strhImm(0, 4, 0x004)  // DISPSTAT
        a.ldrLit(1, 0x04000200) // Interrupt IO base
        a.movImm(0, 0x01)
        a.strhImm(0, 1, 0x000)  // IE = VBlank
        a.strhImm(0, 1, 0x008)  // IME = 1

        // Enable Sound Master (SOUNDCNT_X = 0x80, SOUNDCNT_L = 0xFF77, SOUNDCNT_H = 0x0002)
        a.movImm(0, 0x80)
        a.strhImm(0, 4, 0x084)
        a.ldrLit(0, 0xFF77)
        a.strhImm(0, 4, 0x080)
        a.movImm(0, 0x02)
        a.strhImm(0, 4, 0x082)

        a.ldrLit(5, 0x03000000) // r5 = IWRAM state base

        // Initialize / Reset game
        a.label("init_game")
        // Clear full screen to deep space color
        a.movImm(0, 0)
        a.movImm(1, 0)
        a.movImm(2, 240)
        a.movImm(3, 160)
        a.ldrLit(6, bgColor)
        a.bl("fill_rect")

        // Draw top & side playfield frame bars
        a.movImm(0, 0); a.movImm(1, 0); a.movImm(2, 240); a.movImm(3, 6)
        a.ldrLit(6, borderColor)
        a.bl("fill_rect")
        a.movImm(0, 0); a.movImm(1, 6); a.movImm(2, 6); a.movImm(3, 154)
        a.bl("fill_rect")
        a.movImm(0, 234); a.movImm(1, 6); a.movImm(2, 6); a.movImm(3, 154)
        a.bl("fill_rect")

        // Reset paddle, ball, score
        a.movImm(0, 100)
        a.strImm(0, 5, 0x00) // paddleX = 100
        a.strImm(0, 5, 0x14) // prevPaddleX = 100
        a.movImm(0, 118)
        a.strImm(0, 5, 0x04) // ballX = 118
        a.strImm(0, 5, 0x18) // prevBallX = 118
        a.movImm(0, 110)
        a.strImm(0, 5, 0x08) // ballY = 110
        a.strImm(0, 5, 0x1C) // prevBallY = 110
        a.movImm(0, 2)
        a.strImm(0, 5, 0x0C) // ballVx = +2
        a.ldrLit(0, -2)
        a.strImm(0, 5, 0x10) // ballVy = -2
        a.movImm(0, 0)
        a.strImm(0, 5, 0x20) // score = 0

        // Fill all 32 bricks = 1 and draw them
        a.movImm(7, 0)
        a.label("init_brick_loop")
        a.addImm(8, 5, 0x40)
        a.addReg(8, 8, 7)
        a.movImm(0, 1)
        a.strbImm(0, 8, 0)

        // col = r7 & 7, row = r7 >> 3
        a.andImm(9, 7, 7)
        a.movReg(10, 7, shiftType = 1, shiftImm = 3)
        // x = 14 + col * 27
        a.movImm(0, 27)
        a.mul(0, 9, 0)
        a.addImm(0, 0, 14)
        // y = 16 + row * 12
        a.movImm(1, 12)
        a.mul(1, 10, 1)
        a.addImm(1, 1, 16)
        a.movImm(2, 24)
        a.movImm(3, 9)
        // Row color selection
        a.ldrLit(6, rgb555(31, 9, 13))   // row 0 coral
        a.cmpImm(10, 1)
        a.ldrLit(11, rgb555(31, 22, 7))
        a.movReg(6, 11, cond = COND_EQ)  // row 1 amber
        a.cmpImm(10, 2)
        a.ldrLit(11, rgb555(7, 29, 17))
        a.movReg(6, 11, cond = COND_EQ)  // row 2 emerald
        a.cmpImm(10, 3)
        a.ldrLit(11, rgb555(15, 13, 31))
        a.movReg(6, 11, cond = COND_EQ)  // row 3 atomic indigo
        a.bl("fill_rect")

        a.addImm(7, 7, 1)
        a.cmpImm(7, 32)
        a.b("init_brick_loop", COND_LT)

        // ==================== MAIN LOOP ====================
        a.label("main_loop")
        a.swi(0x05) // VBlankIntrWait -> locked 60fps

        // Read KEYINPUT (0x04000130, active-low)
        a.ldrLit(0, 0x04000130)
        a.ldrhImm(7, 0, 0)

        // START (bit 3) -> full game reset
        a.tstImm(7, 0x08)
        a.b("init_game", COND_EQ)

        // Paddle speed: 3 normally, 5 if L/R or A held
        a.movImm(8, 3)
        a.tstImm(7, 0x01) // A
        a.movImm(8, 5, cond = COND_EQ)
        a.tstImm(7, 0x03, rotHalf = 12) // bits 8..9 (R/L = 0x300)
        a.movImm(8, 5, cond = COND_EQ)

        // Load paddleX
        a.ldrImm(9, 5, 0x00)
        a.strImm(9, 5, 0x14) // prevPaddleX = paddleX

        // LEFT (bit 5 = 0x20)
        a.tstImm(7, 0x20)
        a.subReg(9, 9, 8, cond = COND_EQ)
        // RIGHT (bit 4 = 0x10)
        a.tstImm(7, 0x10)
        a.addReg(9, 9, 8, cond = COND_EQ)

        // Clamp paddleX to [8, 192] (paddle width 40 -> right edge 232)
        a.cmpImm(9, 8)
        a.movImm(9, 8, cond = COND_LT)
        a.cmpImm(9, 192)
        a.movImm(9, 192, cond = COND_GT)
        a.strImm(9, 5, 0x00)

        // Erase old paddle
        a.ldrImm(0, 5, 0x14)
        a.movImm(1, 144)
        a.movImm(2, 40)
        a.movImm(3, 6)
        a.ldrLit(6, bgColor)
        a.bl("fill_rect")

        // Draw new paddle
        a.ldrImm(0, 5, 0x00)
        a.movImm(1, 144)
        a.movImm(2, 40)
        a.movImm(3, 6)
        a.ldrLit(6, paddleColor)
        a.bl("fill_rect")

        // Load ball state & save previous
        a.ldrImm(8, 5, 0x04)  // ballX
        a.ldrImm(9, 5, 0x08)  // ballY
        a.ldrImm(10, 5, 0x0C) // ballVx
        a.ldrImm(11, 5, 0x10) // ballVy
        a.strImm(8, 5, 0x18)
        a.strImm(9, 5, 0x1C)

        // Erase old ball (5x5)
        a.movReg(0, 8)
        a.movReg(1, 9)
        a.movImm(2, 5)
        a.movImm(3, 5)
        a.ldrLit(6, bgColor)
        a.bl("fill_rect")

        // Move ball
        a.addReg(8, 8, 10)
        a.addReg(9, 9, 11)

        // Left wall bounce (x <= 7)
        a.cmpImm(8, 7)
        a.b("chk_right_wall", COND_GT)
        a.movImm(8, 7)
        a.rsbImm(10, 10, 0)
        a.ldrLit(0, 0x0680)
        a.bl("play_beep")

        a.label("chk_right_wall")
        // Right wall bounce (x >= 229)
        a.cmpImm(8, 229)
        a.b("chk_top_wall", COND_LT)
        a.movImm(8, 229)
        a.rsbImm(10, 10, 0)
        a.ldrLit(0, 0x0680)
        a.bl("play_beep")

        a.label("chk_top_wall")
        // Top wall bounce (y <= 7)
        a.cmpImm(9, 7)
        a.b("chk_paddle", COND_GT)
        a.movImm(9, 7)
        a.rsbImm(11, 11, 0)
        a.ldrLit(0, 0x06C0)
        a.bl("play_beep")

        a.label("chk_paddle")
        // Check paddle hit: y in [139..146] and ballVy > 0
        a.cmpImm(11, 0)
        a.b("chk_bottom", COND_LE)
        a.cmpImm(9, 139)
        a.b("chk_bottom", COND_LT)
        a.cmpImm(9, 146)
        a.b("chk_bottom", COND_GT)

        // Check x overlaps paddle [paddleX - 4 .. paddleX + 40]
        a.ldrImm(0, 5, 0x00) // paddleX
        a.subImm(1, 0, 4)
        a.cmpReg(8, 1)
        a.b("chk_bottom", COND_LT)
        a.addImm(1, 0, 40)
        a.cmpReg(8, 1)
        a.b("chk_bottom", COND_GT)

        // Bounce off paddle! Adjust Vx based on hit half
        a.movImm(9, 138)
        a.rsbImm(11, 11, 0)
        a.addImm(1, 0, 18) // paddle center
        a.cmpReg(8, 1)
        a.ldrLit(2, -2)
        a.movReg(10, 2, cond = COND_LT)
        a.movImm(10, 2, cond = COND_GE)
        a.ldrLit(0, 0x0720)
        a.bl("play_beep")

        a.label("chk_bottom")
        // Missed ball below screen -> relaunch above paddle
        a.cmpImm(9, 155)
        a.b("chk_bricks", COND_LT)
        a.ldrImm(8, 5, 0x00)
        a.addImm(8, 8, 18)
        a.movImm(9, 128)
        a.ldrLit(11, -2)
        a.ldrLit(0, 0x0480)
        a.bl("play_beep")

        a.label("chk_bricks")
        // Check ball against brick zone (y in [12..66], x in [12..230])
        a.cmpImm(9, 66)
        a.b("save_and_draw_ball", COND_GT)
        a.cmpImm(9, 12)
        a.b("save_and_draw_ball", COND_LT)

        // Scan 32 bricks for hit
        a.movImm(7, 0)
        a.label("brick_hit_loop")
        a.addImm(0, 5, 0x40)
        a.addReg(0, 0, 7)
        a.ldrbImm(1, 0, 0)
        a.cmpImm(1, 0)
        a.b("brick_hit_next", COND_EQ)

        // Compute brick (bx, by)
        a.andImm(2, 7, 7)                    // col
        a.movReg(3, 7, shiftType = 1, shiftImm = 3) // row
        a.movImm(12, 27)
        a.mul(2, 2, 12)
        a.addImm(2, 2, 14)                   // bx
        a.movImm(12, 12)
        a.mul(3, 3, 12)
        a.addImm(3, 3, 16)                   // by

        // Overlap test: ballX+4 >= bx && ballX <= bx+24 && ballY+4 >= by && ballY <= by+9
        a.addImm(12, 8, 4)
        a.cmpReg(12, 2)
        a.b("brick_hit_next", COND_LT)
        a.addImm(12, 2, 24)
        a.cmpReg(8, 12)
        a.b("brick_hit_next", COND_GT)
        a.addImm(12, 9, 4)
        a.cmpReg(12, 3)
        a.b("brick_hit_next", COND_LT)
        a.addImm(12, 3, 9)
        a.cmpReg(9, 12)
        a.b("brick_hit_next", COND_GT)

        // Hit brick! Clear alive flag, erase brick, bounce ballVy, beep!
        a.movImm(1, 0)
        a.strbImm(1, 0, 0)
        a.movReg(0, 2)
        a.movReg(1, 3)
        a.movImm(2, 24)
        a.movImm(3, 9)
        a.ldrLit(6, bgColor)
        a.bl("fill_rect")
        a.rsbImm(11, 11, 0)
        a.ldrLit(0, 0x0770)
        a.bl("play_beep")
        a.ldrImm(0, 5, 0x20)
        a.addImm(0, 0, 1)
        a.strImm(0, 5, 0x20)
        // If all 32 bricks broken, reset stage!
        a.cmpImm(0, 32)
        a.b("init_game", COND_GE)
        a.b("save_and_draw_ball")

        a.label("brick_hit_next")
        a.addImm(7, 7, 1)
        a.cmpImm(7, 32)
        a.b("brick_hit_loop", COND_LT)

        a.label("save_and_draw_ball")
        a.strImm(8, 5, 0x04)
        a.strImm(9, 5, 0x08)
        a.strImm(10, 5, 0x0C)
        a.strImm(11, 5, 0x10)

        a.movReg(0, 8)
        a.movReg(1, 9)
        a.movImm(2, 5)
        a.movImm(3, 5)
        a.ldrLit(6, ballColor)
        a.bl("fill_rect")

        a.b("main_loop")

        // ==================== SUBROUTINE: fill_rect(r0=x, r1=y, r2=w, r3=h, r6=color15) ====================
        a.label("fill_rect")
        a.push(0x41FF) // push r0-r8, lr
        a.ldrLit(7, 0x06000000) // VRAM base
        a.movImm(8, 240)
        a.mul(1, 1, 8)          // y * 240
        a.addReg(1, 1, 0)       // y * 240 + x
        a.addReg(7, 7, 1, shiftType = 0, shiftImm = 1) // VRAM + (y*240+x)*2

        a.label("fill_row_loop")
        a.cmpImm(3, 0)
        a.b("fill_done", COND_LE)
        a.movReg(0, 7)
        a.movReg(1, 2)
        a.label("fill_col_loop")
        a.strhImm(6, 0, 0)
        a.addImm(0, 0, 2)
        a.subImm(1, 1, 1, setFlags = true)
        a.b("fill_col_loop", COND_NE)

        a.addImm(7, 7, 240)
        a.addImm(7, 7, 240) // +480 bytes per scanline
        a.subImm(3, 3, 1)
        a.b("fill_row_loop")

        a.label("fill_done")
        a.pop(0x81FF) // pop r0-r8, pc

        // ==================== SUBROUTINE: play_beep(r0=freqVal) ====================
        a.label("play_beep")
        a.push(0x4006) // push r1, r2, lr
        a.ldrLit(1, 0x04000000)
        a.ldrLit(2, 0xB180) // Vol 11, env down 1, 50% duty
        a.strhImm(2, 1, 0x062) // SOUND1CNT_H
        a.ldrLit(2, 0xC000) // trigger + length
        a.orrReg(0, 0, 2)
        a.strhImm(0, 1, 0x064) // SOUND1CNT_X
        a.pop(0x8006)

        return a.buildGbaRom(title = "STAR BREAKER", gameCode = "STBK")
    }

    /**
     * Interactive Mode 0 (Tiled BG0 + 16x16 OAM Sprites) hardware showcase
     * compiled to real ARM7TDMI machine code.
     */
    private fun buildNeonDriftRom(): ByteArray {
        val a = ArmAssembler()

        // IWRAM state at 0x03000000:
        // +0x00: shipX (int)
        // +0x04: shipY (int)
        // +0x08: scrollX (int)
        // +0x0C: scrollY (int)
        // +0x10: laserX (int)
        // +0x14: laserY (int)
        // +0x18: laserActive (int)
        // +0x1C: paletteIdx (int)
        // +0x20: bWasHeld (int)

        a.ldrLit(4, 0x04000000) // IO
        a.ldrLit(5, 0x03000000) // IWRAM

        // Enable Mode 0 | BG0 (0x0100) | OBJ (0x1000) | 1D OBJ mapping (0x0040) = 0x1140
        a.ldrLit(0, 0x1140)
        a.strhImm(0, 4, 0x000)

        // BG0CNT: charBase=0, screenBase=8 (0x0800), 4bpp, 256x256
        a.ldrLit(0, 0x0800)
        a.strhImm(0, 4, 0x008)

        // VBlank IRQ & Sound setup
        a.movImm(0, 0x08); a.strhImm(0, 4, 0x004)
        a.ldrLit(1, 0x04000200)
        a.movImm(0, 0x01); a.strhImm(0, 1, 0x000); a.strhImm(0, 1, 0x008)
        a.movImm(0, 0x80); a.strhImm(0, 4, 0x084)
        a.ldrLit(0, 0xFF77); a.strhImm(0, 4, 0x080)
        a.movImm(0, 0x02); a.strhImm(0, 4, 0x082)

        // Setup BG Palette (0x05000000) & OBJ Palette (0x05000200)
        a.ldrLit(6, 0x05000000)
        a.ldrLit(0, rgb555(2, 2, 6));   a.strhImm(0, 6, 0)  // BG color 0 backdrop
        a.ldrLit(0, rgb555(6, 6, 15));  a.strhImm(0, 6, 2)  // BG color 1 grid
        a.ldrLit(0, rgb555(16, 14, 31)); a.strhImm(0, 6, 4) // BG color 2 bright star
        a.ldrLit(0, rgb555(7, 29, 19)); a.strhImm(0, 6, 6)  // BG color 3 emerald dot

        a.ldrLit(6, 0x05000200)
        a.ldrLit(0, rgb555(0, 0, 0));   a.strhImm(0, 6, 0)
        a.ldrLit(0, rgb555(13, 29, 31)); a.strhImm(0, 6, 2) // Ship hull cyan
        a.ldrLit(0, rgb555(31, 24, 9)); a.strhImm(0, 6, 4)  // Ship core amber
        a.ldrLit(0, rgb555(31, 9, 18)); a.strhImm(0, 6, 6)  // Thruster/laser neon pink

        // Build 3 BG tiles at 0x06000000 (each 32 bytes = 8 words, 4bpp)
        // Tile 0: subtle cyber grid cell (top & left edge color 1)
        a.ldrLit(6, 0x06000000)
        a.ldrLit(0, 0x11111111); a.strImm(0, 6, 0)
        a.ldrLit(0, 0x00000001)
        for (row in 1..7) a.strImm(0, 6, row * 4)

        // Tile 1: star tile (center color 2)
        a.ldrLit(6, 0x06000020)
        a.movImm(0, 0)
        for (row in 0..7) a.strImm(0, 6, row * 4)
        a.ldrLit(0, 0x00020000); a.strImm(0, 6, 12)
        a.ldrLit(0, 0x00222000); a.strImm(0, 6, 16)
        a.ldrLit(0, 0x00020000); a.strImm(0, 6, 20)

        // Tile 2: emerald beacon tile
        a.ldrLit(6, 0x06000040)
        a.movImm(0, 0)
        for (row in 0..7) a.strImm(0, 6, row * 4)
        a.ldrLit(0, 0x00033000); a.strImm(0, 6, 12)
        a.ldrLit(0, 0x00033000); a.strImm(0, 6, 16)

        // Populate 32x32 BG0 tilemap at 0x06004000 (screenBase=8 -> 8*0x800 = 0x4000)
        a.ldrLit(6, 0x06004000)
        a.movImm(7, 0)
        a.label("map_fill_loop")
        a.movImm(0, 0)
        a.andImm(1, 7, 0x1F)
        a.cmpImm(1, 5)
        a.movImm(0, 1, cond = COND_EQ)
        a.cmpImm(1, 19)
        a.movImm(0, 2, cond = COND_EQ)
        a.strhImm(0, 6, 0)
        a.addImm(6, 6, 2)
        a.addImm(7, 7, 1)
        a.ldrLit(2, 1024)
        a.cmpReg(7, 2)
        a.b("map_fill_loop", COND_LT)

        // Build 16x16 Ship sprite (4 tiles in 1D OBJ VRAM at 0x06010000..0x0601007F)
        a.ldrLit(6, 0x06010000)
        // Tile 0 (top-left of ship)
        a.ldrLit(0, 0x00000000); a.strImm(0, 6, 0)
        a.ldrLit(0, 0x10000000); a.strImm(0, 6, 4)
        a.ldrLit(0, 0x11000000); a.strImm(0, 6, 8)
        a.ldrLit(0, 0x21100000); a.strImm(0, 6, 12)
        a.ldrLit(0, 0x22110000); a.strImm(0, 6, 16)
        a.ldrLit(0, 0x22111000); a.strImm(0, 6, 20)
        a.ldrLit(0, 0x11111100); a.strImm(0, 6, 24)
        a.ldrLit(0, 0x11111110); a.strImm(0, 6, 28)
        // Tile 1 (top-right of ship)
        a.ldrLit(0, 0x00000000); a.strImm(0, 6, 32)
        a.ldrLit(0, 0x00000001); a.strImm(0, 6, 36)
        a.ldrLit(0, 0x00000011); a.strImm(0, 6, 40)
        a.ldrLit(0, 0x00000112); a.strImm(0, 6, 44)
        a.ldrLit(0, 0x00001122); a.strImm(0, 6, 48)
        a.ldrLit(0, 0x00011122); a.strImm(0, 6, 52)
        a.ldrLit(0, 0x00111111); a.strImm(0, 6, 56)
        a.ldrLit(0, 0x01111111); a.strImm(0, 6, 60)
        // Tile 2 (bottom-left)
        a.ldrLit(0, 0x11111111); a.strImm(0, 6, 64)
        a.ldrLit(0, 0x11111110); a.strImm(0, 6, 68)
        a.ldrLit(0, 0x33111000); a.strImm(0, 6, 72)
        a.ldrLit(0, 0x03300000); a.strImm(0, 6, 76)
        a.movImm(0, 0)
        a.strImm(0, 6, 80); a.strImm(0, 6, 84); a.strImm(0, 6, 88); a.strImm(0, 6, 92)
        // Tile 3 (bottom-right)
        a.ldrLit(0, 0x11111111); a.strImm(0, 6, 96)
        a.ldrLit(0, 0x01111111); a.strImm(0, 6, 100)
        a.ldrLit(0, 0x00011133); a.strImm(0, 6, 104)
        a.ldrLit(0, 0x00000330); a.strImm(0, 6, 108)
        a.movImm(0, 0)
        a.strImm(0, 6, 112); a.strImm(0, 6, 116); a.strImm(0, 6, 120); a.strImm(0, 6, 124)

        // Tile 4 (8x8 Laser Bolt sprite at 0x06010080)
        a.ldrLit(6, 0x06010080)
        a.ldrLit(0, 0x00033000)
        for (row in 0..7) a.strImm(0, 6, row * 4)

        // Hide all 128 OAM entries first (attr0 = 0x0200)
        a.ldrLit(6, 0x07000000)
        a.movImm(7, 0)
        a.ldrLit(0, 0x0200)
        a.label("oam_hide_loop")
        a.strhImm(0, 6, 0)
        a.addImm(6, 6, 8)
        a.addImm(7, 7, 1)
        a.cmpImm(7, 128)
        a.b("oam_hide_loop", COND_LT)

        // Initial state
        a.movImm(0, 112); a.strImm(0, 5, 0x00) // shipX
        a.movImm(0, 108); a.strImm(0, 5, 0x04) // shipY
        a.movImm(0, 0)
        a.strImm(0, 5, 0x08) // scrollX
        a.strImm(0, 5, 0x0C) // scrollY
        a.strImm(0, 5, 0x18) // laserActive
        a.strImm(0, 5, 0x1C) // paletteIdx
        a.strImm(0, 5, 0x20) // bWasHeld

        // ==================== MAIN LOOP ====================
        a.label("drift_loop")
        a.swi(0x05) // VBlankIntrWait

        // Continuous starfield scroll
        a.ldrImm(0, 5, 0x0C)
        a.subImm(0, 0, 1)
        a.strImm(0, 5, 0x0C)
        a.strhImm(0, 4, 0x012) // BG0VOFS

        a.ldrImm(0, 5, 0x08)
        a.strhImm(0, 4, 0x010) // BG0HOFS

        // Read keypad (0x04000130)
        a.ldrLit(0, 0x04000130)
        a.ldrhImm(7, 0, 0)
        a.ldrImm(8, 5, 0x00) // shipX
        a.ldrImm(9, 5, 0x04) // shipY

        // D-Pad 8-way ship movement
        a.tstImm(7, 0x20) // LEFT
        a.subImm(8, 8, 2, cond = COND_EQ)
        a.tstImm(7, 0x10) // RIGHT
        a.addImm(8, 8, 2, cond = COND_EQ)
        a.tstImm(7, 0x40) // UP
        a.subImm(9, 9, 2, cond = COND_EQ)
        a.tstImm(7, 0x80) // DOWN
        a.addImm(9, 9, 2, cond = COND_EQ)

        // Subtle horizontal parallax when strafing
        a.tstImm(7, 0x20)
        a.ldrImm(0, 5, 0x08)
        a.subImm(0, 0, 1, cond = COND_EQ)
        a.tstImm(7, 0x10)
        a.addImm(0, 0, 1, cond = COND_EQ)
        a.strImm(0, 5, 0x08)

        // Clamp ship to visible screen
        a.cmpImm(8, 4); a.movImm(8, 4, cond = COND_LT)
        a.cmpImm(8, 220); a.movImm(8, 220, cond = COND_GT)
        a.cmpImm(9, 8); a.movImm(9, 8, cond = COND_LT)
        a.cmpImm(9, 140); a.movImm(9, 140, cond = COND_GT)
        a.strImm(8, 5, 0x00)
        a.strImm(9, 5, 0x04)

        // Write OAM Entry 0 (16x16 Ship: attr0 = y, attr1 = 0x4000 | x, attr2 = 0)
        a.ldrLit(6, 0x07000000)
        a.andImm(0, 9, 0xFF)
        a.strhImm(0, 6, 0)
        a.ldrLit(1, 0x4000) // size=1 (16x16 square)
        a.orrReg(0, 8, 1)
        a.strhImm(0, 6, 2)
        a.movImm(0, 0)
        a.strhImm(0, 6, 4)

        // A button -> fire laser pulse if inactive
        a.tstImm(7, 0x01)
        a.b("update_laser", COND_NE)
        a.ldrImm(0, 5, 0x18)
        a.cmpImm(0, 0)
        a.b("update_laser", COND_NE)

        a.movImm(0, 1); a.strImm(0, 5, 0x18)
        a.addImm(0, 8, 4); a.strImm(0, 5, 0x10)
        a.subImm(0, 9, 6); a.strImm(0, 5, 0x14)
        // PSG laser SFX
        a.ldrLit(0, 0xC180); a.strhImm(0, 4, 0x062)
        a.ldrLit(0, 0xC750); a.strhImm(0, 4, 0x064)

        a.label("update_laser")
        a.ldrImm(0, 5, 0x18)
        a.cmpImm(0, 0)
        a.b("hide_laser", COND_EQ)

        a.ldrImm(1, 5, 0x10) // laserX
        a.ldrImm(2, 5, 0x14) // laserY
        a.subImm(2, 2, 5)
        a.cmpImm(2, 0)
        a.b("kill_laser", COND_LT)

        a.strImm(2, 5, 0x14)
        // OAM Entry 1 (8x8 laser at tile 4)
        a.andImm(0, 2, 0xFF); a.strhImm(0, 6, 8)
        a.strhImm(1, 6, 10)
        a.movImm(0, 4); a.strhImm(0, 6, 12)
        a.b("chk_palette_btn")

        a.label("kill_laser")
        a.movImm(0, 0); a.strImm(0, 5, 0x18)
        a.label("hide_laser")
        a.ldrLit(0, 0x0200); a.strhImm(0, 6, 8)

        // B button -> cycle BG neon palette on press edge
        a.label("chk_palette_btn")
        a.tstImm(7, 0x02)
        a.b("b_released", COND_NE)
        a.ldrImm(0, 5, 0x20)
        a.cmpImm(0, 0)
        a.b("drift_loop", COND_NE)
        a.movImm(0, 1); a.strImm(0, 5, 0x20)

        // Increment paletteIdx (0..2)
        a.ldrImm(1, 5, 0x1C)
        a.addImm(1, 1, 1)
        a.cmpImm(1, 3)
        a.movImm(1, 0, cond = COND_GE)
        a.strImm(1, 5, 0x1C)

        a.ldrLit(6, 0x05000000)
        a.cmpImm(1, 0)
        a.b("pal_mode_1", COND_NE)
        a.ldrLit(0, rgb555(2, 2, 6));  a.strhImm(0, 6, 0)
        a.ldrLit(0, rgb555(6, 6, 15)); a.strhImm(0, 6, 2)
        a.b("drift_loop")

        a.label("pal_mode_1")
        a.cmpImm(1, 1)
        a.b("pal_mode_2", COND_NE)
        a.ldrLit(0, rgb555(5, 1, 5));   a.strhImm(0, 6, 0)
        a.ldrLit(0, rgb555(16, 4, 14)); a.strhImm(0, 6, 2)
        a.b("drift_loop")

        a.label("pal_mode_2")
        a.ldrLit(0, rgb555(1, 5, 4));   a.strhImm(0, 6, 0)
        a.ldrLit(0, rgb555(4, 15, 11)); a.strhImm(0, 6, 2)
        a.b("drift_loop")

        a.label("b_released")
        a.movImm(0, 0); a.strImm(0, 5, 0x20)
        a.b("drift_loop")

        return a.buildGbaRom(title = "NEON DRIFT", gameCode = "NDRF")
    }
}
