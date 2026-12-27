package com.example.gba.core

class GbaPpu(private val mem: GbaMemory) {
    val framebuffer = IntArray(GbaConstants.SCREEN_WIDTH * GbaConstants.SCREEN_HEIGHT)

    // Internal affine background reference points (28-bit signed fixed point 20.8)
    var bg2RefX: Int = 0
    var bg2RefY: Int = 0
    var bg3RefX: Int = 0
    var bg3RefY: Int = 0

    // Pre-allocated scanline compositing buffers (zero per-frame allocations)
    private val topColor = IntArray(W)
    private val topPrio = IntArray(W)
    private val topLayer = IntArray(W)
    private val topSemiTrans = BooleanArray(W)
    private val secColor = IntArray(W)
    private val secPrio = IntArray(W)
    private val secLayer = IntArray(W)

    private val objColor = IntArray(W)
    private val objPrio = IntArray(W)
    private val objSemiTrans = BooleanArray(W)
    private val objWindow = BooleanArray(W)
    private val winMask = IntArray(W)
    private var anySemiTrans = false

    private val rgb555Lut = IntArray(32768) { c ->
        val r5 = c and 0x1F
        val g5 = (c ushr 5) and 0x1F
        val b5 = (c ushr 10) and 0x1F
        val r8 = (r5 shl 3) or (r5 ushr 2)
        val g8 = (g5 shl 3) or (g5 ushr 2)
        val b8 = (b5 shl 3) or (b5 ushr 2)
        (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
    }

    fun reset() {
        framebuffer.fill(0xFF0E0F14.toInt())
        bg2RefX = 0
        bg2RefY = 0
        bg3RefX = 0
        bg3RefY = 0
    }

    fun latchAffineRef(bg: Int, isY: Boolean) {
        if (bg == 2) {
            if (isY) bg2RefY = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG2Y_L))
            else bg2RefX = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG2X_L))
        } else if (bg == 3) {
            if (isY) bg3RefY = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG3Y_L))
            else bg3RefX = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG3X_L))
        }
    }

    fun latchAllAffineRefs() {
        bg2RefX = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG2X_L))
        bg2RefY = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG2Y_L))
        bg3RefX = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG3X_L))
        bg3RefY = signExtend28(mem.readIo32Raw(GbaConstants.REG_BG3Y_L))
    }

    fun renderScanline(y: Int) {
        if (y !in 0 until H) return
        val dispcnt = mem.readIo16Raw(GbaConstants.REG_DISPCNT)
        val rowOffset = y * W

        // Forced blank
        if ((dispcnt and 0x0080) != 0) {
            framebuffer.fill(0xFFFFFFFF.toInt(), rowOffset, rowOffset + W)
            return
        }

        val mode = dispcnt and 7
        val backdrop15 = readPram16(0) and 0x7FFF

        // Initialize scanline compositing arrays with backdrop
        for (x in 0 until W) {
            topColor[x] = backdrop15
            topPrio[x] = 5
            topLayer[x] = LAYER_BD
            topSemiTrans[x] = false
            secColor[x] = backdrop15
            secPrio[x] = 6
            secLayer[x] = LAYER_BD
            winMask[x] = 0x3F
        }

        // Render OBJ layer (and OBJ window mask) into scratch arrays first if enabled
        val win0On = (dispcnt and (1 shl 13)) != 0
        val win1On = (dispcnt and (1 shl 14)) != 0
        val winObjOn = (dispcnt and (1 shl 15)) != 0
        val objEnabled = (dispcnt and (1 shl 12)) != 0
        anySemiTrans = false
        if (objEnabled || winObjOn) {
            renderSpritesScanline(y, dispcnt, mode, winObjOn)
        }

        // Compute window mask if WIN0, WIN1, or WINOBJ active (priority: WIN0 > WIN1 > WINOBJ > WINOUT)
        if (win0On || win1On || winObjOn) {
            computeWindows(y, win0On, win1On, winObjOn)
        }

        // Render active backgrounds by mode
        when (mode) {
            0 -> {
                for (bg in 0..3) {
                    if ((dispcnt and (1 shl (8 + bg))) != 0) renderTextBg(bg, y)
                }
            }
            1 -> {
                if ((dispcnt and (1 shl 8)) != 0) renderTextBg(0, y)
                if ((dispcnt and (1 shl 9)) != 0) renderTextBg(1, y)
                if ((dispcnt and (1 shl 10)) != 0) renderAffineBg(2)
            }
            2 -> {
                if ((dispcnt and (1 shl 10)) != 0) renderAffineBg(2)
                if ((dispcnt and (1 shl 11)) != 0) renderAffineBg(3)
            }
            3 -> {
                if ((dispcnt and (1 shl 10)) != 0) renderMode3(y)
            }
            4 -> {
                if ((dispcnt and (1 shl 10)) != 0) renderMode4(y, (dispcnt and 0x10) != 0)
            }
            5 -> {
                if ((dispcnt and (1 shl 10)) != 0) renderMode5(y, (dispcnt and 0x10) != 0)
            }
        }

        // Merge sprites into priority stack
        if (objEnabled) {
            for (x in 0 until W) {
                if ((winMask[x] and (1 shl LAYER_OBJ)) == 0) continue
                val c = objColor[x]
                if (c >= 0) {
                    pushPixel(x, c, objPrio[x], LAYER_OBJ, objSemiTrans[x])
                }
            }
        }

        // Apply blending / color effects and write ARGB8888 output
        val bldcnt = mem.readIo16Raw(GbaConstants.REG_BLDCNT)
        val bldMode = (bldcnt ushr 6) and 3
        if (bldMode == 0 && !anySemiTrans) {
            for (x in 0 until W) {
                framebuffer[rowOffset + x] = rgb555Lut[topColor[x] and 0x7FFF]
            }
        } else {
            val bldAlpha = mem.readIo16Raw(GbaConstants.REG_BLDALPHA)
            val eva = minOf(16, bldAlpha and 0x1F)
            val evb = minOf(16, (bldAlpha ushr 8) and 0x1F)
            val evy = minOf(16, mem.readIo16Raw(GbaConstants.REG_BLDY) and 0x1F)

            for (x in 0 until W) {
                var final15 = topColor[x]
                val tLayer = topLayer[x]
                val sLayer = secLayer[x]
                val isSecondTarget = (bldcnt and (1 shl (8 + sLayer))) != 0

                if (topSemiTrans[x] && isSecondTarget) {
                    final15 = blendAlpha(final15, secColor[x], eva, evb)
                } else if ((winMask[x] and 0x20) != 0 && (bldcnt and (1 shl tLayer)) != 0) {
                    when (bldMode) {
                        1 -> if (isSecondTarget) final15 = blendAlpha(final15, secColor[x], eva, evb)
                        2 -> final15 = blendBrighten(final15, evy)
                        3 -> final15 = blendDarken(final15, evy)
                    }
                }
                framebuffer[rowOffset + x] = rgb555Lut[final15 and 0x7FFF]
            }
        }

        // Increment affine internal reference points for next scanline
        advanceScanlineAffineRefs(mode)
    }

    fun advanceScanlineAffineRefs(mode: Int = mem.readIo16Raw(GbaConstants.REG_DISPCNT) and 7) {
        if (mode == 1 || mode == 2) {
            bg2RefX += mem.readIo16Raw(GbaConstants.REG_BG2PB).toShort().toInt()
            bg2RefY += mem.readIo16Raw(GbaConstants.REG_BG2PD).toShort().toInt()
            if (mode == 2) {
                bg3RefX += mem.readIo16Raw(GbaConstants.REG_BG3PB).toShort().toInt()
                bg3RefY += mem.readIo16Raw(GbaConstants.REG_BG3PD).toShort().toInt()
            }
        }
    }

    private fun computeWindows(y: Int, win0On: Boolean, win1On: Boolean, winObjOn: Boolean) {
        val winin = mem.readIo16Raw(GbaConstants.REG_WININ)
        val winout = mem.readIo16Raw(GbaConstants.REG_WINOUT)
        val outMask = winout and 0x3F
        winMask.fill(outMask)

        if (winObjOn) {
            val objMask = (winout ushr 8) and 0x3F
            for (x in 0 until W) {
                if (objWindow[x]) winMask[x] = objMask
            }
        }
        if (win1On) {
            val w1h = mem.readIo16Raw(GbaConstants.REG_WIN1H)
            val w1v = mem.readIo16Raw(GbaConstants.REG_WIN1V)
            val top = (w1v ushr 8) and 0xFF
            val bottom = w1v and 0xFF
            if (inWindowRange(y, top, bottom)) {
                val left = (w1h ushr 8) and 0xFF
                val right = w1h and 0xFF
                val m = (winin ushr 8) and 0x3F
                for (x in 0 until W) {
                    if (inWindowRange(x, left, right)) winMask[x] = m
                }
            }
        }
        if (win0On) {
            val w0h = mem.readIo16Raw(GbaConstants.REG_WIN0H)
            val w0v = mem.readIo16Raw(GbaConstants.REG_WIN0V)
            val top = (w0v ushr 8) and 0xFF
            val bottom = w0v and 0xFF
            if (inWindowRange(y, top, bottom)) {
                val left = (w0h ushr 8) and 0xFF
                val right = w0h and 0xFF
                val m = winin and 0x3F
                for (x in 0 until W) {
                    if (inWindowRange(x, left, right)) winMask[x] = m
                }
            }
        }
    }

    private fun inWindowRange(pos: Int, start: Int, end: Int): Boolean {
        return if (start <= end) pos in start until end else (pos >= start || pos < end)
    }

    private fun renderTextBg(bg: Int, y: Int) {
        val bgcnt = mem.readIo16Raw(GbaConstants.REG_BG0CNT + bg * 2)
        val prio = bgcnt and 3
        val charBase = ((bgcnt ushr 2) and 3) * 0x4000
        val is8bpp = (bgcnt and 0x80) != 0
        val screenBase = ((bgcnt ushr 8) and 0x1F) * 0x800
        val screenSize = (bgcnt ushr 14) and 3

        val hofs = mem.readIo16Raw(GbaConstants.REG_BG0HOFS + bg * 4) and 0x1FF
        val vofs = mem.readIo16Raw(GbaConstants.REG_BG0VOFS + bg * 4) and 0x1FF

        val widthMask = if ((screenSize and 1) != 0) 511 else 255
        val heightMask = if ((screenSize and 2) != 0) 511 else 255

        val py = (y + vofs) and heightMask
        val tileY = (py ushr 3) and 31
        val fineY = py and 7
        val blockY = py ushr 8
        val vram = mem.vram
        val layerBit = 1 shl bg

        for (x in 0 until W) {
            if ((winMask[x] and layerBit) == 0) continue
            val px = (x + hofs) and widthMask
            val tileX = (px ushr 3) and 31
            val fineX = px and 7
            val blockX = px ushr 8

            val screenBlock = when (screenSize) {
                0 -> 0
                1 -> blockX
                2 -> blockY
                else -> blockX + blockY * 2
            }
            val mapAddr = (screenBase + screenBlock * 0x800 + (tileY * 32 + tileX) * 2) and 0xFFFE
            val entry = (vram[mapAddr].toInt() and 0xFF) or ((vram[mapAddr + 1].toInt() and 0xFF) shl 8)

            val tileNum = entry and 0x3FF
            val tx = if ((entry and 0x400) != 0) 7 - fineX else fineX
            val ty = if ((entry and 0x800) != 0) 7 - fineY else fineY

            val colorIdx: Int
            val palIdx: Int
            if (is8bpp) {
                val tileAddr = charBase + tileNum * 64 + ty * 8 + tx
                if (tileAddr >= 0x10000) continue
                colorIdx = vram[tileAddr].toInt() and 0xFF
                palIdx = colorIdx
            } else {
                val tileAddr = charBase + tileNum * 32 + ty * 4 + (tx ushr 1)
                if (tileAddr >= 0x10000) continue
                val b = vram[tileAddr].toInt() and 0xFF
                colorIdx = if ((tx and 1) == 0) b and 0xF else (b ushr 4) and 0xF
                val palBank = (entry ushr 12) and 0xF
                palIdx = (palBank shl 4) or colorIdx
            }

            if (colorIdx != 0) {
                val c15 = readPram16(palIdx * 2) and 0x7FFF
                pushPixel(x, c15, prio, bg, false)
            }
        }
    }

    private fun renderAffineBg(bg: Int) {
        val bgcnt = mem.readIo16Raw(GbaConstants.REG_BG0CNT + bg * 2)
        val prio = bgcnt and 3
        val charBase = ((bgcnt ushr 2) and 3) * 0x4000
        val screenBase = ((bgcnt ushr 8) and 0x1F) * 0x800
        val wrap = (bgcnt and 0x2000) != 0
        val sizePx = 128 shl ((bgcnt ushr 14) and 3)
        val tilesPerRow = sizePx ushr 3

        val pa = mem.readIo16Raw(if (bg == 2) GbaConstants.REG_BG2PA else GbaConstants.REG_BG3PA).toShort().toInt()
        val pc = mem.readIo16Raw(if (bg == 2) GbaConstants.REG_BG2PC else GbaConstants.REG_BG3PC).toShort().toInt()
        var curX = if (bg == 2) bg2RefX else bg3RefX
        var curY = if (bg == 2) bg2RefY else bg3RefY
        val vram = mem.vram
        val layerBit = 1 shl bg

        for (x in 0 until W) {
            var texX = curX shr 8
            var texY = curY shr 8
            curX += pa
            curY += pc

            if ((winMask[x] and layerBit) == 0) continue

            if (wrap) {
                texX = texX and (sizePx - 1)
                texY = texY and (sizePx - 1)
            } else if (texX < 0 || texX >= sizePx || texY < 0 || texY >= sizePx) {
                continue
            }

            val tileNum = vram[(screenBase + (texY ushr 3) * tilesPerRow + (texX ushr 3)) and 0xFFFF].toInt() and 0xFF
            val tileAddr = charBase + tileNum * 64 + (texY and 7) * 8 + (texX and 7)
            if (tileAddr >= 0x10000) continue
            val colorIdx = vram[tileAddr].toInt() and 0xFF
            if (colorIdx != 0) {
                val c15 = readPram16(colorIdx * 2) and 0x7FFF
                pushPixel(x, c15, prio, bg, false)
            }
        }
    }

    private fun renderMode3(y: Int) {
        val prio = mem.readIo16Raw(GbaConstants.REG_BG2CNT) and 3
        val vram = mem.vram
        var addr = y * W * 2
        for (x in 0 until W) {
            if ((winMask[x] and (1 shl 2)) != 0) {
                val c15 = ((vram[addr].toInt() and 0xFF) or ((vram[addr + 1].toInt() and 0xFF) shl 8)) and 0x7FFF
                pushPixel(x, c15, prio, 2, false)
            }
            addr += 2
        }
    }

    private fun renderMode4(y: Int, frame1: Boolean) {
        val prio = mem.readIo16Raw(GbaConstants.REG_BG2CNT) and 3
        val base = (if (frame1) 0xA000 else 0) + y * W
        val vram = mem.vram
        for (x in 0 until W) {
            if ((winMask[x] and (1 shl 2)) == 0) continue
            val idx = vram[base + x].toInt() and 0xFF
            if (idx != 0) {
                val c15 = readPram16(idx * 2) and 0x7FFF
                pushPixel(x, c15, prio, 2, false)
            }
        }
    }

    private fun renderMode5(y: Int, frame1: Boolean) {
        if (y >= 128) return
        val prio = mem.readIo16Raw(GbaConstants.REG_BG2CNT) and 3
        val base = (if (frame1) 0xA000 else 0) + y * 160 * 2
        val vram = mem.vram
        for (x in 0 until 160) {
            if ((winMask[x] and (1 shl 2)) == 0) continue
            val addr = base + x * 2
            val c15 = ((vram[addr].toInt() and 0xFF) or ((vram[addr + 1].toInt() and 0xFF) shl 8)) and 0x7FFF
            pushPixel(x, c15, prio, 2, false)
        }
    }

    private fun renderSpritesScanline(y: Int, dispcnt: Int, mode: Int, winObjOn: Boolean) {
        objColor.fill(-1)
        objPrio.fill(5)
        objSemiTrans.fill(false)
        if (winObjOn) objWindow.fill(false)

        val mapping1D = (dispcnt and 0x40) != 0
        val oam = mem.oam
        val vram = mem.vram

        // Iterate back-to-front so lower OAM index wins on equal priority
        for (i in 127 downTo 0) {
            val base = i * 8
            val attr0 = (oam[base].toInt() and 0xFF) or ((oam[base + 1].toInt() and 0xFF) shl 8)
            val objMode = (attr0 ushr 8) and 3
            if (objMode == 2) continue // Hidden / disabled

            val gfxMode = (attr0 ushr 10) and 3
            val isObjWindow = gfxMode == 2
            if (gfxMode == 3) continue // Prohibited
            if (isObjWindow && !winObjOn) continue

            val attr1 = (oam[base + 2].toInt() and 0xFF) or ((oam[base + 3].toInt() and 0xFF) shl 8)
            val attr2 = (oam[base + 4].toInt() and 0xFF) or ((oam[base + 5].toInt() and 0xFF) shl 8)

            val shape = (attr0 ushr 14) and 3
            val size = (attr1 ushr 14) and 3
            if (shape == 3) continue

            val spriteW = SPRITE_WIDTHS[shape * 4 + size]
            val spriteH = SPRITE_HEIGHTS[shape * 4 + size]
            val isAffine = (objMode and 1) != 0
            val doubleSize = objMode == 3
            val boxW = if (doubleSize) spriteW * 2 else spriteW
            val boxH = if (doubleSize) spriteH * 2 else spriteH

            val localY = (y - (attr0 and 0xFF)) and 0xFF
            if (localY >= boxH) continue

            var sx = attr1 and 0x1FF
            if (sx >= 256) sx -= 512
            if (sx >= W || sx + boxW <= 0) continue

            val is8bpp = (attr0 and 0x2000) != 0
            val tileBase = attr2 and 0x3FF
            val prio = (attr2 ushr 10) and 3
            val palBank = (attr2 ushr 12) and 0xF
            val semiTrans = gfxMode == 1

            var pa = 0x100; var pb = 0; var pc = 0; var pd = 0x100
            if (isAffine) {
                val pIdx = (attr1 ushr 9) and 0x1F
                val pBase = pIdx * 32
                pa = readOam16(pBase + 6).toShort().toInt()
                pb = readOam16(pBase + 14).toShort().toInt()
                pc = readOam16(pBase + 22).toShort().toInt()
                pd = readOam16(pBase + 30).toShort().toInt()
            }

            val hFlip = !isAffine && ((attr1 and 0x1000) != 0)
            val vFlip = !isAffine && ((attr1 and 0x2000) != 0)

            val halfBoxW = boxW ushr 1
            val halfBoxH = boxH ushr 1
            val halfW = spriteW ushr 1
            val halfH = spriteH ushr 1
            val tilesPerRow = spriteW ushr 3

            val lxStart = if (sx < 0) -sx else 0
            val lxEnd = minOf(boxW, W - sx)
            for (lx in lxStart until lxEnd) {
                val screenX = sx + lx
                if (!isObjWindow && prio > objPrio[screenX]) continue

                val tx: Int
                val ty: Int
                if (isAffine) {
                    val dx = lx - halfBoxW
                    val dy = localY - halfBoxH
                    tx = ((pa * dx + pb * dy) shr 8) + halfW
                    ty = ((pc * dx + pd * dy) shr 8) + halfH
                    if (tx < 0 || tx >= spriteW || ty < 0 || ty >= spriteH) continue
                } else {
                    tx = if (hFlip) spriteW - 1 - lx else lx
                    ty = if (vFlip) spriteH - 1 - localY else localY
                }

                val subTileX = tx ushr 3
                val subTileY = ty ushr 3
                val fineX = tx and 7
                val fineY = ty and 7

                val tileNum = (if (mapping1D) {
                    if (is8bpp) (tileBase and 0x3FE) + (subTileY * tilesPerRow + subTileX) * 2
                    else tileBase + subTileY * tilesPerRow + subTileX
                } else {
                    if (is8bpp) (tileBase and 0x3FE) + subTileY * 32 + subTileX * 2
                    else tileBase + subTileY * 32 + subTileX
                }) and 0x3FF

                // Bitmap modes (3-5) reserve lower 16KB of OBJ VRAM; tiles < 512 are invisible
                if (mode >= 3 && tileNum < 512) continue

                val colorIdx: Int
                val palOffset: Int
                if (is8bpp) {
                    val addr = 0x10000 + ((tileNum * 32 + fineY * 8 + fineX) and 0x7FFF)
                    colorIdx = vram[addr].toInt() and 0xFF
                    palOffset = 0x200 + colorIdx * 2
                } else {
                    val addr = 0x10000 + ((tileNum * 32 + fineY * 4 + (fineX ushr 1)) and 0x7FFF)
                    val b = vram[addr].toInt() and 0xFF
                    colorIdx = if ((fineX and 1) == 0) b and 0xF else (b ushr 4) and 0xF
                    palOffset = 0x200 + ((palBank shl 4) or colorIdx) * 2
                }

                if (colorIdx != 0) {
                    if (isObjWindow) {
                        objWindow[screenX] = true
                    } else {
                        objColor[screenX] = readPram16(palOffset) and 0x7FFF
                        objPrio[screenX] = prio
                        objSemiTrans[screenX] = semiTrans
                        if (semiTrans) anySemiTrans = true
                    }
                }
            }
        }
    }

    private fun pushPixel(x: Int, color15: Int, prio: Int, layer: Int, semiTrans: Boolean) {
        val curTopPrio = topPrio[x]
        val newRank = LAYER_RANK[layer]
        val beatsTop = prio < curTopPrio || (prio == curTopPrio && newRank < LAYER_RANK[topLayer[x]])
        if (beatsTop) {
            secColor[x] = topColor[x]
            secPrio[x] = curTopPrio
            secLayer[x] = topLayer[x]
            topColor[x] = color15
            topPrio[x] = prio
            topLayer[x] = layer
            topSemiTrans[x] = semiTrans
        } else {
            val curSecPrio = secPrio[x]
            if (prio < curSecPrio || (prio == curSecPrio && newRank < LAYER_RANK[secLayer[x]])) {
                secColor[x] = color15
                secPrio[x] = prio
                secLayer[x] = layer
            }
        }
    }

    private fun blendAlpha(c1: Int, c2: Int, eva: Int, evb: Int): Int {
        val r = minOf(31, (((c1 and 0x1F) * eva) + ((c2 and 0x1F) * evb)) ushr 4)
        val g = minOf(31, ((((c1 ushr 5) and 0x1F) * eva) + (((c2 ushr 5) and 0x1F) * evb)) ushr 4)
        val b = minOf(31, ((((c1 ushr 10) and 0x1F) * eva) + (((c2 ushr 10) and 0x1F) * evb)) ushr 4)
        return r or (g shl 5) or (b shl 10)
    }

    private fun blendBrighten(c: Int, evy: Int): Int {
        val r = (c and 0x1F) + (((31 - (c and 0x1F)) * evy) ushr 4)
        val g = ((c ushr 5) and 0x1F) + (((31 - ((c ushr 5) and 0x1F)) * evy) ushr 4)
        val b = ((c ushr 10) and 0x1F) + (((31 - ((c ushr 10) and 0x1F)) * evy) ushr 4)
        return (r and 0x1F) or ((g and 0x1F) shl 5) or ((b and 0x1F) shl 10)
    }

    private fun blendDarken(c: Int, evy: Int): Int {
        val r = (c and 0x1F) - (((c and 0x1F) * evy) ushr 4)
        val g = ((c ushr 5) and 0x1F) - ((((c ushr 5) and 0x1F) * evy) ushr 4)
        val b = ((c ushr 10) and 0x1F) - ((((c ushr 10) and 0x1F) * evy) ushr 4)
        return (r and 0x1F) or ((g and 0x1F) shl 5) or ((b and 0x1F) shl 10)
    }

    private fun readPram16(offset: Int): Int {
        val o = offset and 0x3FE
        return (mem.pram[o].toInt() and 0xFF) or ((mem.pram[o + 1].toInt() and 0xFF) shl 8)
    }

    private fun readOam16(offset: Int): Int {
        val o = offset and 0x3FE
        return (mem.oam[o].toInt() and 0xFF) or ((mem.oam[o + 1].toInt() and 0xFF) shl 8)
    }

    private fun signExtend28(v: Int): Int = (v shl 4) shr 4

    companion object {
        private const val W = GbaConstants.SCREEN_WIDTH
        private const val H = GbaConstants.SCREEN_HEIGHT
        private const val LAYER_OBJ = 4
        private const val LAYER_BD = 5

        // Tie-breaker order on equal priority: OBJ (0) > BG0 (1) > BG1 (2) > BG2 (3) > BG3 (4) > BD (5)
        private val LAYER_RANK = intArrayOf(1, 2, 3, 4, 0, 5)

        private val SPRITE_WIDTHS = intArrayOf(
            8, 16, 32, 64,   // Square
            16, 32, 32, 64,  // Horizontal
            8, 8, 16, 32     // Vertical
        )
        private val SPRITE_HEIGHTS = intArrayOf(
            8, 16, 32, 64,   // Square
            8, 8, 16, 32,    // Horizontal
            16, 32, 32, 64   // Vertical
        )
    }
}
