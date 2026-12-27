package com.example.gba.core

import java.util.Calendar

/**
 * Emulates GBA Cartridge EEPROM (512-byte 6-bit addr & 8KB 14-bit addr)
 * serial bit-stream protocol accessed via DMA3 at 0x0Dxxxxxx.
 */
class GbaEeprom(private val saveData: () -> ByteArray, private val onDirty: () -> Unit) {
    private var addrBits: Int = 6 // Auto-switches to 14-bit on 17/81-bit DMA transfers
    private var state: Int = STATE_IDLE
    private var bitBuffer: Long = 0L
    private var bitsReceived: Int = 0
    private var currentAddr: Int = 0
    private var readBitsRemaining: Int = 0
    private var readShiftReg: Long = 0L

    fun reset() {
        state = STATE_IDLE
        bitBuffer = 0L
        bitsReceived = 0
        currentAddr = 0
        readBitsRemaining = 0
        readShiftReg = 0L
    }

    fun configureAddressWidthFromDmaCount(count: Int) {
        if (count == 17 || count == 81) {
            addrBits = 14
        } else if (count == 9 || count == 73) {
            addrBits = 6
        }
    }

    fun writeBit(bit: Int) {
        val b = bit and 1
        when (state) {
            STATE_IDLE -> {
                bitBuffer = b.toLong()
                bitsReceived = 1
                state = STATE_CMD
            }
            STATE_CMD -> {
                bitBuffer = (bitBuffer shl 1) or b.toLong()
                bitsReceived++
                if (bitsReceived == 2) {
                    val cmd = bitBuffer.toInt() and 3
                    bitBuffer = 0L
                    bitsReceived = 0
                    state = when (cmd) {
                        2 -> STATE_WRITE_ADDR
                        3 -> STATE_READ_ADDR
                        else -> STATE_IDLE
                    }
                }
            }
            STATE_READ_ADDR -> {
                bitBuffer = (bitBuffer shl 1) or b.toLong()
                bitsReceived++
                if (bitsReceived == addrBits) {
                    currentAddr = bitBuffer.toInt() and 0x3FF
                    bitsReceived = 0
                    bitBuffer = 0L
                    state = STATE_READ_TRAILER
                }
            }
            STATE_READ_TRAILER -> {
                // Prepare 64-bit block for reading (preceded by 4 dummy 0 bits)
                val data = saveData()
                val base = (currentAddr * 8) and (data.size - 1)
                var word = 0L
                for (i in 0 until 8) {
                    if (base + i < data.size) {
                        word = (word shl 8) or (data[base + i].toLong() and 0xFFL)
                    }
                }
                readShiftReg = word
                readBitsRemaining = 68 // 4 dummy bits + 64 data bits
                state = STATE_IDLE
            }
            STATE_WRITE_ADDR -> {
                bitBuffer = (bitBuffer shl 1) or b.toLong()
                bitsReceived++
                if (bitsReceived == addrBits) {
                    currentAddr = bitBuffer.toInt() and 0x3FF
                    bitsReceived = 0
                    bitBuffer = 0L
                    state = STATE_WRITE_DATA
                }
            }
            STATE_WRITE_DATA -> {
                bitBuffer = (bitBuffer shl 1) or b.toLong()
                bitsReceived++
                if (bitsReceived == 64) {
                    val data = saveData()
                    val base = (currentAddr * 8) and (data.size - 1)
                    for (i in 0 until 8) {
                        if (base + i < data.size) {
                            val shift = (7 - i) * 8
                            data[base + i] = ((bitBuffer ushr shift) and 0xFFL).toByte()
                        }
                    }
                    onDirty()
                    bitsReceived = 0
                    bitBuffer = 0L
                    state = STATE_WRITE_TRAILER
                }
            }
            STATE_WRITE_TRAILER -> {
                state = STATE_IDLE
            }
        }
    }

    fun readBit(): Int {
        if (readBitsRemaining <= 0) return 1 // Ready
        readBitsRemaining--
        if (readBitsRemaining >= 64) return 0 // 4 leading dummy bits
        return ((readShiftReg ushr readBitsRemaining) and 1L).toInt()
    }

    companion object {
        private const val STATE_IDLE = 0
        private const val STATE_CMD = 1
        private const val STATE_READ_ADDR = 2
        private const val STATE_READ_TRAILER = 3
        private const val STATE_WRITE_ADDR = 4
        private const val STATE_WRITE_DATA = 5
        private const val STATE_WRITE_TRAILER = 6
    }
}

/**
 * Emulates the Seiko S-3511A Cartridge Real-Time Clock (RTC) mapped to GPIO
 * addresses 0x080000C4 (Data), 0x080000C6 (Direction), 0x080000C8 (Control).
 */
class GbaRtc {
    private var gpioData: Int = 0
    private var gpioDirection: Int = 0
    private var gpioControl: Int = 0

    private var prevSck: Int = 1
    private var csActive: Boolean = false
    private var cmdBits: Int = 0
    private var cmdByte: Int = 0
    private var inCmdPhase: Boolean = true
    private var readMode: Boolean = false
    private var dataBytes = ByteArray(7)
    private var dataLen: Int = 0
    private var bitIdx: Int = 0
    private var statusReg: Int = 0x40 // 24-hour mode enabled

    fun reset() {
        gpioData = 0
        gpioDirection = 0
        gpioControl = 0
        prevSck = 1
        csActive = false
        cmdBits = 0
        cmdByte = 0
        inCmdPhase = true
        readMode = false
        dataLen = 0
        bitIdx = 0
        statusReg = 0x40
    }

    fun isReadable(): Boolean = (gpioControl and 1) != 0

    fun readRegister16(addr: Int): Int = when (addr and 0xFFFFFFFE.toInt()) {
        0x080000C4 -> gpioData and 0xF
        0x080000C6 -> gpioDirection and 0xF
        0x080000C8 -> gpioControl and 1
        else -> 0
    }

    fun writeRegister16(addr: Int, value: Int) {
        when (addr and 0xFFFFFFFE.toInt()) {
            0x080000C4 -> writeDataPin(value and 0xF)
            0x080000C6 -> gpioDirection = value and 0xF
            0x080000C8 -> gpioControl = value and 1
        }
    }

    private fun writeDataPin(value: Int) {
        val sck = value and 1
        val sio = (value ushr 1) and 1
        val cs = (value ushr 2) and 1

        if (cs == 0) {
            csActive = false
            inCmdPhase = true
            cmdBits = 0
            cmdByte = 0
            bitIdx = 0
            gpioData = value and 0xF
            prevSck = sck
            return
        }

        if (!csActive) {
            csActive = true
            inCmdPhase = true
            cmdBits = 0
            cmdByte = 0
            bitIdx = 0
        }

        // Rising edge of SCK clocks data in/out
        if (prevSck == 0 && sck == 1) {
            if (inCmdPhase) {
                cmdByte = (cmdByte shl 1) or sio
                cmdBits++
                if (cmdBits == 8) {
                    handleCommand(cmdByte)
                }
            } else if (readMode) {
                val bytePos = bitIdx ushr 3
                val bitPos = bitIdx and 7
                val outBit = if (bytePos < dataLen) ((dataBytes[bytePos].toInt() ushr bitPos) and 1) else 0
                gpioData = (value and 0xD) or (outBit shl 1)
                bitIdx++
                prevSck = sck
                return
            } else {
                val bytePos = bitIdx ushr 3
                val bitPos = bitIdx and 7
                if (bytePos < dataLen) {
                    if (sio != 0) {
                        dataBytes[bytePos] = (dataBytes[bytePos].toInt() or (1 shl bitPos)).toByte()
                    } else {
                        dataBytes[bytePos] = (dataBytes[bytePos].toInt() and (1 shl bitPos).inv()).toByte()
                    }
                }
                bitIdx++
                if (bitIdx >= dataLen * 8) {
                    commitWriteCommand()
                }
            }
        }

        gpioData = value and 0xF
        prevSck = sck
    }

    private fun handleCommand(raw: Int) {
        // S-3511A commands have 0x6 in high nibble (or bit-reversed 0x6 in low nibble)
        val cmd = if ((raw and 0xF0) == 0x60) raw else reverseByte(raw)
        readMode = (cmd and 1) != 0
        val reg = (cmd ushr 1) and 7
        bitIdx = 0
        inCmdPhase = false

        when (reg) {
            0 -> { // Reset
                statusReg = 0x40
                dataLen = 0
                inCmdPhase = true
            }
            1 -> { // Status register (1 byte)
                dataLen = 1
                dataBytes[0] = statusReg.toByte()
            }
            2 -> { // Date + Time (7 bytes BCD: YY, MM, DD, DOW, HH, MM, SS)
                dataLen = 7
                fillCurrentDateTime(includeDate = true)
            }
            3 -> { // Time only (3 bytes BCD: HH, MM, SS)
                dataLen = 3
                fillCurrentDateTime(includeDate = false)
            }
            else -> {
                dataLen = 0
                inCmdPhase = true
            }
        }
    }

    private fun commitWriteCommand() {
        if (dataLen == 1) {
            statusReg = dataBytes[0].toInt() and 0xFE
        }
        inCmdPhase = true
    }

    private fun fillCurrentDateTime(includeDate: Boolean) {
        val cal = Calendar.getInstance()
        val year = (cal.get(Calendar.YEAR) % 100).coerceIn(0, 99)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val dow = (cal.get(Calendar.DAY_OF_WEEK) - 1) and 7
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        if (includeDate) {
            dataBytes[0] = toBcd(year)
            dataBytes[1] = toBcd(month)
            dataBytes[2] = toBcd(day)
            dataBytes[3] = toBcd(dow)
            dataBytes[4] = toBcd(hour)
            dataBytes[5] = toBcd(minute)
            dataBytes[6] = toBcd(second)
        } else {
            dataBytes[0] = toBcd(hour)
            dataBytes[1] = toBcd(minute)
            dataBytes[2] = toBcd(second)
        }
    }

    private fun toBcd(v: Int): Byte = (((v / 10) shl 4) or (v % 10)).toByte()

    private fun reverseByte(b: Int): Int {
        var x = b and 0xFF
        var r = 0
        for (i in 0 until 8) {
            r = (r shl 1) or (x and 1)
            x = x ushr 1
        }
        return r
    }
}
