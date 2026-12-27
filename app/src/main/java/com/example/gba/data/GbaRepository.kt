package com.example.gba.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.gba.core.GbaConstants
import com.example.gba.core.GbaRomHeader
import com.example.gba.homebrew.BuiltInHomebrewRoms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

private val Context.emulatorDataStore: DataStore<Preferences> by preferencesDataStore(name = "volt_advance_prefs")

data class RomLibraryItem(
    val id: String,
    val displayTitle: String,
    val subtitle: String,
    val header: GbaRomHeader,
    val isBuiltIn: Boolean,
    val fileName: String,
    val lastPlayedMs: Long
)

data class SaveSlotInfo(
    val slot: Int,
    val exists: Boolean,
    val timestampMs: Long,
    val thumbnail: Bitmap?
)

data class EmulatorSettings(
    val lcdGridEnabled: Boolean = true,
    val smoothScaling: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val audioEnabled: Boolean = true,
    val fastForwardMultiplier: Int = 2,
    val orientationMode: Int = ORIENTATION_AUTO,
    val fullScreenLandscape: Boolean = true,
    val consoleThemeId: String = "atomic_indigo",
    val controlOpacity: Float = 0.72f
) {
    companion object {
        const val ORIENTATION_AUTO = 0
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
    }
}

class GbaRepository(private val context: Context) {
    private val romsDir = File(context.filesDir, "roms").apply { mkdirs() }
    private val savesDir = File(context.filesDir, "saves").apply { mkdirs() }
    private val statesDir = File(context.filesDir, "states").apply { mkdirs() }
    private val catalogFile = File(romsDir, "library.json")

    val settingsFlow: Flow<EmulatorSettings> = context.emulatorDataStore.data.map { prefs ->
        EmulatorSettings(
            lcdGridEnabled = prefs[KEY_LCD_GRID] ?: true,
            smoothScaling = prefs[KEY_SMOOTH_SCALING] ?: false,
            hapticsEnabled = prefs[KEY_HAPTICS] ?: true,
            audioEnabled = prefs[KEY_AUDIO] ?: true,
            fastForwardMultiplier = prefs[KEY_FF_MULT] ?: 2,
            orientationMode = prefs[KEY_ORIENTATION_MODE] ?: EmulatorSettings.ORIENTATION_AUTO,
            fullScreenLandscape = prefs[KEY_FULLSCREEN_LANDSCAPE] ?: true,
            consoleThemeId = prefs[KEY_CONSOLE_THEME] ?: "atomic_indigo",
            controlOpacity = (prefs[KEY_CONTROL_OPACITY] ?: 0.72f).coerceIn(0.25f, 1.0f)
        )
    }

    suspend fun updateLcdGrid(enabled: Boolean) {
        context.emulatorDataStore.edit { it[KEY_LCD_GRID] = enabled }
    }

    suspend fun updateSmoothScaling(enabled: Boolean) {
        context.emulatorDataStore.edit { it[KEY_SMOOTH_SCALING] = enabled }
    }

    suspend fun updateHaptics(enabled: Boolean) {
        context.emulatorDataStore.edit { it[KEY_HAPTICS] = enabled }
    }

    suspend fun updateAudio(enabled: Boolean) {
        context.emulatorDataStore.edit { it[KEY_AUDIO] = enabled }
    }

    suspend fun updateFastForwardMultiplier(mult: Int) {
        context.emulatorDataStore.edit { it[KEY_FF_MULT] = mult.coerceIn(2, 3) }
    }

    suspend fun updateOrientationMode(mode: Int) {
        context.emulatorDataStore.edit { it[KEY_ORIENTATION_MODE] = mode.coerceIn(0, 2) }
    }

    suspend fun updateFullScreenLandscape(enabled: Boolean) {
        context.emulatorDataStore.edit { it[KEY_FULLSCREEN_LANDSCAPE] = enabled }
    }

    suspend fun updateConsoleTheme(themeId: String) {
        context.emulatorDataStore.edit { it[KEY_CONSOLE_THEME] = themeId }
    }

    suspend fun updateControlOpacity(opacity: Float) {
        context.emulatorDataStore.edit { it[KEY_CONTROL_OPACITY] = opacity.coerceIn(0.25f, 1.0f) }
    }

    suspend fun getLibrary(): List<RomLibraryItem> = withContext(Dispatchers.IO) {
        val items = ArrayList<RomLibraryItem>()

        // Load imported user ROMs from JSON catalog
        val catalog = readCatalogJson()
        val lastPlayedMap = HashMap<String, Long>()
        for (i in 0 until catalog.length()) {
            val obj = catalog.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val isBuiltIn = obj.optBoolean("isBuiltIn", false)
            val lastPlayed = obj.optLong("lastPlayedMs", 0L)
            lastPlayedMap[id] = lastPlayed

            if (!isBuiltIn) {
                val fileName = obj.optString("fileName")
                val file = File(romsDir, fileName)
                if (file.exists() && file.length() >= 192) {
                    val romBytes = file.readBytes()
                    val header = GbaRomHeader.parse(romBytes, obj.optString("displayTitle", fileName))
                    items.add(
                        RomLibraryItem(
                            id = id,
                            displayTitle = obj.optString("displayTitle", header.title),
                            subtitle = "${header.gameCode} • ${header.formattedSize} • ${header.saveType.displayName}",
                            header = header,
                            isBuiltIn = false,
                            fileName = fileName,
                            lastPlayedMs = lastPlayed
                        )
                    )
                }
            }
        }

        // Always include built-in homebrew ROMs
        for (hb in BuiltInHomebrewRoms.allRoms) {
            val header = GbaRomHeader.parse(hb.romBytes, hb.displayTitle)
            items.add(
                RomLibraryItem(
                    id = hb.id,
                    displayTitle = hb.displayTitle,
                    subtitle = hb.subtitle,
                    header = header,
                    isBuiltIn = true,
                    fileName = "${hb.id}.gba",
                    lastPlayedMs = lastPlayedMap[hb.id] ?: 0L
                )
            )
        }

        items.sortedWith(
            compareBy<RomLibraryItem> { it.isBuiltIn }
                .thenByDescending { it.lastPlayedMs }
                .thenBy { it.displayTitle }
        )
    }

    suspend fun importRomFromUri(uri: Uri): Result<RomLibraryItem> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(uri) ?: "Cartridge.gba"
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Could not read selected file")

            val (romBytes, resolvedName) = extractGbaFromZipOrRaw(rawBytes, displayName)

            if (romBytes.size < 192) {
                error("Invalid .gba ROM file")
            }
            if (romBytes.size > MAX_ROM_SIZE_BYTES) {
                error("ROM exceeds maximum 32 MB GBA cartridge size")
            }

            val header = GbaRomHeader.parse(romBytes, resolvedName)
            val romId = "rom_${header.romId}"
            val fileName = "$romId.gba"
            val destFile = File(romsDir, fileName)
            destFile.writeBytes(romBytes)

            val cleanTitle = resolvedName
                .substringAfterLast('/')
                .removeSuffix(".gba")
                .removeSuffix(".GBA")
                .removeSuffix(".zip")
                .removeSuffix(".ZIP")
                .ifBlank { header.title }

            val now = System.currentTimeMillis()
            upsertCatalogEntry(
                id = romId,
                displayTitle = cleanTitle,
                fileName = fileName,
                isBuiltIn = false,
                lastPlayedMs = now
            )

            RomLibraryItem(
                id = romId,
                displayTitle = cleanTitle,
                subtitle = "${header.gameCode} • ${header.formattedSize} • ${header.saveType.displayName}",
                header = header,
                isBuiltIn = false,
                fileName = fileName,
                lastPlayedMs = now
            )
        }
    }

    suspend fun loadRomBytes(item: RomLibraryItem): ByteArray = withContext(Dispatchers.IO) {
        if (item.isBuiltIn) {
            BuiltInHomebrewRoms.allRoms.first { it.id == item.id }.romBytes
        } else {
            File(romsDir, item.fileName).readBytes()
        }
    }

    suspend fun markLastPlayed(item: RomLibraryItem) = withContext(Dispatchers.IO) {
        upsertCatalogEntry(
            id = item.id,
            displayTitle = item.displayTitle,
            fileName = item.fileName,
            isBuiltIn = item.isBuiltIn,
            lastPlayedMs = System.currentTimeMillis()
        )
    }

    suspend fun deleteImportedRom(item: RomLibraryItem) = withContext(Dispatchers.IO) {
        if (item.isBuiltIn) return@withContext
        File(romsDir, item.fileName).delete()
        val arr = readCatalogJson()
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != item.id) next.put(o)
        }
        catalogFile.writeText(next.toString())
    }

    suspend fun loadBatterySave(romId: String): ByteArray? = withContext(Dispatchers.IO) {
        val f = File(savesDir, "$romId.sav")
        if (f.exists()) f.readBytes() else null
    }

    suspend fun saveBatterySave(romId: String, data: ByteArray) = withContext(Dispatchers.IO) {
        File(savesDir, "$romId.sav").writeBytes(data)
    }

    suspend fun exportBatterySaveToUri(data: ByteArray, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(data)
                out.flush()
            } ?: error("Could not open destination for .sav export")
        }
    }

    suspend fun importBatterySaveFromUri(romId: String, uri: Uri): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Could not read .sav file")
            if (bytes.isEmpty() || bytes.size > 256 * 1024) {
                error("Invalid .sav file size")
            }
            File(savesDir, "$romId.sav").writeBytes(bytes)
            bytes
        }
    }

    suspend fun getSaveSlots(romId: String): List<SaveSlotInfo> = withContext(Dispatchers.IO) {
        (1..4).map { slot ->
            val stateFile = File(statesDir, "${romId}_slot${slot}.ss")
            val thumbFile = File(statesDir, "${romId}_slot${slot}.png")
            val exists = stateFile.exists()
            val thumb = if (exists && thumbFile.exists()) {
                BitmapFactory.decodeFile(thumbFile.absolutePath)
            } else null
            SaveSlotInfo(
                slot = slot,
                exists = exists,
                timestampMs = if (exists) stateFile.lastModified() else 0L,
                thumbnail = thumb
            )
        }
    }

    suspend fun writeSaveState(
        romId: String,
        slot: Int,
        stateBytes: ByteArray,
        framebuffer: IntArray
    ) = withContext(Dispatchers.IO) {
        val stateFile = File(statesDir, "${romId}_slot${slot}.ss")
        stateFile.writeBytes(stateBytes)

        val thumbFile = File(statesDir, "${romId}_slot${slot}.png")
        val bmp = Bitmap.createBitmap(
            framebuffer,
            GbaConstants.SCREEN_WIDTH,
            GbaConstants.SCREEN_HEIGHT,
            Bitmap.Config.ARGB_8888
        )
        FileOutputStream(thumbFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
        }
        bmp.recycle()
    }

    suspend fun readSaveState(romId: String, slot: Int): ByteArray? = withContext(Dispatchers.IO) {
        val stateFile = File(statesDir, "${romId}_slot${slot}.ss")
        if (stateFile.exists()) stateFile.readBytes() else null
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            uri.lastPathSegment
        }
    }

    private fun readCatalogJson(): JSONArray {
        return try {
            if (catalogFile.exists()) JSONArray(catalogFile.readText()) else JSONArray()
        } catch (_: Throwable) {
            JSONArray()
        }
    }

    private fun upsertCatalogEntry(
        id: String,
        displayTitle: String,
        fileName: String,
        isBuiltIn: Boolean,
        lastPlayedMs: Long
    ) {
        val arr = readCatalogJson()
        val next = JSONArray()
        var found = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) {
                o.put("displayTitle", displayTitle)
                o.put("fileName", fileName)
                o.put("isBuiltIn", isBuiltIn)
                o.put("lastPlayedMs", lastPlayedMs)
                found = true
            }
            next.put(o)
        }
        if (!found) {
            next.put(
                JSONObject().apply {
                    put("id", id)
                    put("displayTitle", displayTitle)
                    put("fileName", fileName)
                    put("isBuiltIn", isBuiltIn)
                    put("lastPlayedMs", lastPlayedMs)
                }
            )
        }
        catalogFile.writeText(next.toString())
    }

    companion object {
        const val MAX_ROM_SIZE_BYTES = 32 * 1024 * 1024
        private val KEY_LCD_GRID = booleanPreferencesKey("lcd_grid")
        private val KEY_SMOOTH_SCALING = booleanPreferencesKey("smooth_scaling")
        private val KEY_HAPTICS = booleanPreferencesKey("haptics")
        private val KEY_AUDIO = booleanPreferencesKey("audio")
        private val KEY_FF_MULT = intPreferencesKey("ff_mult")
        private val KEY_ORIENTATION_MODE = intPreferencesKey("orientation_mode")
        private val KEY_FULLSCREEN_LANDSCAPE = booleanPreferencesKey("fullscreen_landscape")
        private val KEY_CONSOLE_THEME = stringPreferencesKey("console_theme")
        private val KEY_CONTROL_OPACITY = floatPreferencesKey("control_opacity")

        fun extractGbaFromZipOrRaw(rawBytes: ByteArray, fileName: String): Pair<ByteArray, String> {
            val isZip = rawBytes.size >= 4 &&
                rawBytes[0] == 0x50.toByte() &&
                rawBytes[1] == 0x4B.toByte() &&
                rawBytes[2] == 0x03.toByte() &&
                rawBytes[3] == 0x04.toByte()

            if (!isZip) return rawBytes to fileName

            ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".gba", ignoreCase = true)) {
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_ROM_SIZE_BYTES) {
                                error("Extracted .gba ROM exceeds 32 MB limit")
                            }
                            out.write(buf, 0, n)
                        }
                        return out.toByteArray() to entry.name
                    }
                    entry = zis.nextEntry
                }
            }
            error("No .gba file found inside ZIP archive")
        }
    }
}
