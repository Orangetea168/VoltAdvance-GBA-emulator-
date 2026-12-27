package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.gba.core.GbaConstants
import com.example.gba.core.GbaSystem
import com.example.gba.core.HardwareDebugState
import com.example.gba.data.EmulatorSettings
import com.example.gba.data.GbaRepository
import com.example.gba.data.RomLibraryItem
import com.example.gba.data.SaveSlotInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class EmulatorViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GbaRepository(application)
    private val gbaSystem = GbaSystem()
    private val emuDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VoltAdvance-Core").apply { priority = Thread.MAX_PRIORITY }
    }.asCoroutineDispatcher()

    private val _library = MutableStateFlow<List<RomLibraryItem>>(emptyList())
    val library: StateFlow<List<RomLibraryItem>> = _library.asStateFlow()

    private val _activeRom = MutableStateFlow<RomLibraryItem?>(null)
    val activeRom: StateFlow<RomLibraryItem?> = _activeRom.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _modalPaused = MutableStateFlow(false)

    private val _isFastForward = MutableStateFlow(false)
    val isFastForward: StateFlow<Boolean> = _isFastForward.asStateFlow()

    private val _fps = MutableStateFlow(60)
    val fps: StateFlow<Int> = _fps.asStateFlow()

    private val _debugState = MutableStateFlow(HardwareDebugState())
    val debugState: StateFlow<HardwareDebugState> = _debugState.asStateFlow()

    private val _saveSlots = MutableStateFlow<List<SaveSlotInfo>>(emptyList())
    val saveSlots: StateFlow<List<SaveSlotInfo>> = _saveSlots.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    // Double-buffered 240x160 ARGB_8888 bitmaps for tear-free UI blitting
    private val displayBuffers = arrayOf(
        Bitmap.createBitmap(GbaConstants.SCREEN_WIDTH, GbaConstants.SCREEN_HEIGHT, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(GbaConstants.SCREEN_WIDTH, GbaConstants.SCREEN_HEIGHT, Bitmap.Config.ARGB_8888)
    )
    private var frontBufferIdx = 0

    private val _currentFrame = MutableStateFlow(displayBuffers[0])
    val currentFrame: StateFlow<Bitmap> = _currentFrame.asStateFlow()

    private val _frameTick = MutableStateFlow(0L)
    val frameTick: StateFlow<Long> = _frameTick.asStateFlow()

    val settings: StateFlow<EmulatorSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = EmulatorSettings()
    )

    private val virtualKeyMask = AtomicInteger(0)
    private val hardwareKeyMask = AtomicInteger(0)
    private var emuLoopJob: Job? = null

    init {
        refreshLibrary()
        viewModelScope.launch {
            settings.collect { s ->
                gbaSystem.apu.muted = !s.audioEnabled
            }
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _library.value = repository.getLibrary()
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun importRom(uri: Uri) {
        viewModelScope.launch {
            val result = repository.importRomFromUri(uri)
            result.onSuccess { item ->
                _library.value = repository.getLibrary()
                _snackbarMessage.value = getApplication<Application>().getString(R.string.import_success, item.displayTitle)
            }.onFailure {
                _snackbarMessage.value = getApplication<Application>().getString(R.string.import_error_invalid)
            }
        }
    }

    fun deleteRom(item: RomLibraryItem) {
        viewModelScope.launch {
            repository.deleteImportedRom(item)
            _library.value = repository.getLibrary()
        }
    }

    fun launchRom(item: RomLibraryItem) {
        viewModelScope.launch {
            stopEmulationLoop()
            val romBytes = repository.loadRomBytes(item)
            val existingSave = repository.loadBatterySave(item.id)

            withContext(emuDispatcher) {
                gbaSystem.loadRom(romBytes, item.header.saveType, existingSave)
                gbaSystem.apu.muted = !settings.value.audioEnabled
                gbaSystem.apu.startAudioOutput()
                gbaSystem.apu.setPaused(false)
            }

            virtualKeyMask.set(0)
            hardwareKeyMask.set(0)
            _isPaused.value = false
            _modalPaused.value = false
            _isFastForward.value = false
            _activeRom.value = item
            repository.markLastPlayed(item)
            _library.value = repository.getLibrary()
            _saveSlots.value = repository.getSaveSlots(item.id)

            startEmulationLoop()
        }
    }

    fun exitToLibrary() {
        viewModelScope.launch {
            persistBatterySaveIfDirty()
            stopEmulationLoop()
            withContext(emuDispatcher) {
                gbaSystem.apu.stopAudioOutput()
            }
            _activeRom.value = null
            _isPaused.value = false
            _modalPaused.value = false
            _isFastForward.value = false
        }
    }

    fun saveSlot1AndExit() {
        val rom = _activeRom.value
        if (rom == null) {
            exitToLibrary()
            return
        }
        viewModelScope.launch {
            val (stateBytes, pixelsCopy) = withContext(emuDispatcher) {
                gbaSystem.saveStateToBytes() to gbaSystem.ppu.framebuffer.copyOf()
            }
            repository.writeSaveState(rom.id, 1, stateBytes, pixelsCopy)
            persistBatterySaveIfDirty()
            stopEmulationLoop()
            withContext(emuDispatcher) {
                gbaSystem.apu.stopAudioOutput()
            }
            _activeRom.value = null
            _isPaused.value = false
            _modalPaused.value = false
            _isFastForward.value = false
            _snackbarMessage.value = getApplication<Application>().getString(R.string.state_saved, 1)
        }
    }

    fun onAppBackgrounded() {
        if (_activeRom.value != null) {
            _isPaused.value = true
            syncAudioPauseState()
            viewModelScope.launch { persistBatterySaveIfDirty() }
        }
    }

    fun setModalPaused(paused: Boolean) {
        if (_modalPaused.value == paused) return
        _modalPaused.value = paused
        syncAudioPauseState()
        if (paused) {
            viewModelScope.launch { persistBatterySaveIfDirty() }
        }
    }

    private fun syncAudioPauseState() {
        gbaSystem.apu.setPaused(_isPaused.value || _modalPaused.value)
    }

    fun setVirtualKeyMask(mask: Int) {
        virtualKeyMask.set(mask)
        gbaSystem.setPressedButtons(mask or hardwareKeyMask.get())
    }

    fun setHardwareKey(bit: Int, pressed: Boolean) {
        var prev: Int
        var next: Int
        do {
            prev = hardwareKeyMask.get()
            next = if (pressed) prev or bit else prev and bit.inv()
        } while (!hardwareKeyMask.compareAndSet(prev, next))
        gbaSystem.setPressedButtons(virtualKeyMask.get() or next)
    }

    fun togglePause() {
        val next = !_isPaused.value
        _isPaused.value = next
        syncAudioPauseState()
        if (next) {
            viewModelScope.launch { persistBatterySaveIfDirty() }
        }
    }

    fun toggleFastForward() {
        _isFastForward.value = !_isFastForward.value
    }

    fun toggleAudio() {
        val next = !settings.value.audioEnabled
        viewModelScope.launch { repository.updateAudio(next) }
    }

    fun setLcdGrid(enabled: Boolean) {
        viewModelScope.launch { repository.updateLcdGrid(enabled) }
    }

    fun setSmoothScaling(enabled: Boolean) {
        viewModelScope.launch { repository.updateSmoothScaling(enabled) }
    }

    fun setConsoleTheme(themeId: String) {
        viewModelScope.launch { repository.updateConsoleTheme(themeId) }
    }

    fun setControlOpacity(opacity: Float) {
        viewModelScope.launch { repository.updateControlOpacity(opacity) }
    }

    fun exportBatterySave(uri: Uri) {
        val rom = _activeRom.value ?: return
        viewModelScope.launch {
            val saveBytes = withContext(emuDispatcher) {
                gbaSystem.memory.saveData.copyOf()
            }
            repository.saveBatterySave(rom.id, saveBytes)
            repository.exportBatterySaveToUri(saveBytes, uri)
                .onSuccess {
                    _snackbarMessage.value = getApplication<Application>().getString(R.string.sav_exported)
                }
                .onFailure {
                    _snackbarMessage.value = getApplication<Application>().getString(R.string.sav_transfer_failed)
                }
        }
    }

    fun importBatterySave(uri: Uri) {
        val rom = _activeRom.value ?: return
        viewModelScope.launch {
            repository.importBatterySaveFromUri(rom.id, uri)
                .onSuccess { importedBytes ->
                    val romBytes = repository.loadRomBytes(rom)
                    withContext(emuDispatcher) {
                        gbaSystem.loadRom(romBytes, rom.header.saveType, importedBytes)
                    }
                    _isPaused.value = false
                    syncAudioPauseState()
                    _snackbarMessage.value = getApplication<Application>().getString(R.string.sav_imported)
                }
                .onFailure {
                    _snackbarMessage.value = getApplication<Application>().getString(R.string.sav_transfer_failed)
                }
        }
    }

    fun setHaptics(enabled: Boolean) {
        viewModelScope.launch { repository.updateHaptics(enabled) }
    }

    fun setFastForwardMultiplier(mult: Int) {
        viewModelScope.launch { repository.updateFastForwardMultiplier(mult) }
    }

    fun setOrientationMode(mode: Int) {
        viewModelScope.launch { repository.updateOrientationMode(mode) }
    }

    fun setFullScreenLandscape(enabled: Boolean) {
        viewModelScope.launch { repository.updateFullScreenLandscape(enabled) }
    }

    fun toggleRotateScreen(currentlyLandscape: Boolean) {
        viewModelScope.launch {
            if (currentlyLandscape) {
                repository.updateOrientationMode(EmulatorSettings.ORIENTATION_PORTRAIT)
            } else {
                repository.updateFullScreenLandscape(true)
                repository.updateOrientationMode(EmulatorSettings.ORIENTATION_LANDSCAPE)
            }
        }
    }

    fun softReset() {
        viewModelScope.launch {
            withContext(emuDispatcher) {
                gbaSystem.reset()
            }
            _isPaused.value = false
            syncAudioPauseState()
            _snackbarMessage.value = getApplication<Application>().getString(R.string.console_reset_msg)
        }
    }

    fun refreshSaveSlots() {
        val rom = _activeRom.value ?: return
        viewModelScope.launch {
            _saveSlots.value = repository.getSaveSlots(rom.id)
        }
    }

    fun saveToSlot(slot: Int) {
        val rom = _activeRom.value ?: return
        viewModelScope.launch {
            val (stateBytes, pixelsCopy) = withContext(emuDispatcher) {
                gbaSystem.saveStateToBytes() to gbaSystem.ppu.framebuffer.copyOf()
            }
            repository.writeSaveState(rom.id, slot, stateBytes, pixelsCopy)
            _saveSlots.value = repository.getSaveSlots(rom.id)
            _snackbarMessage.value = getApplication<Application>().getString(R.string.state_saved, slot)
        }
    }

    fun loadFromSlot(slot: Int) {
        val rom = _activeRom.value ?: return
        viewModelScope.launch {
            val bytes = repository.readSaveState(rom.id, slot)
            if (bytes == null) {
                _snackbarMessage.value = getApplication<Application>().getString(R.string.state_load_failed, slot)
                return@launch
            }
            val ok = withContext(emuDispatcher) {
                val loaded = gbaSystem.loadStateFromBytes(bytes)
                if (loaded) {
                    gbaSystem.runFrame(skipAudioPlayback = true)
                    publishFrameBuffer()
                }
                loaded
            }
            if (ok) {
                _snackbarMessage.value = getApplication<Application>().getString(R.string.state_loaded, slot)
            } else {
                _snackbarMessage.value = getApplication<Application>().getString(R.string.state_load_failed, slot)
            }
        }
    }

    private fun startEmulationLoop() {
        emuLoopJob = viewModelScope.launch(emuDispatcher) {
            var fpsFrames = 0
            var fpsTimerStart = System.nanoTime()
            var lastAutoSaveNs = fpsTimerStart
            var nextFrameTargetNs = System.nanoTime()
            val frameDurationNs = 16_742_706L // ~59.7275 Hz GBA native refresh
            val autoSaveIntervalNs = 10_000_000_000L // Periodic 10s dirty battery save flush

            while (isActive) {
                if (_isPaused.value || _modalPaused.value) {
                    delay(32)
                    nextFrameTargetNs = System.nanoTime()
                    continue
                }

                val ff = _isFastForward.value
                val steps = if (ff) settings.value.fastForwardMultiplier else 1

                for (i in 0 until steps) {
                    val isLast = i == steps - 1
                    gbaSystem.runFrame(
                        skipAudioPlayback = ff && !isLast,
                        skipRender = ff && !isLast
                    )
                }

                publishFrameBuffer()

                fpsFrames += steps
                val now = System.nanoTime()
                if (now - fpsTimerStart >= 500_000_000L) {
                    val measuredFps = ((fpsFrames * 1_000_000_000L) / (now - fpsTimerStart)).toInt()
                    _fps.value = measuredFps
                    _debugState.value = gbaSystem.getDebugState(measuredFps)
                    fpsFrames = 0
                    fpsTimerStart = now
                }

                if (now - lastAutoSaveNs >= autoSaveIntervalNs) {
                    lastAutoSaveNs = now
                    val romId = _activeRom.value?.id
                    if (romId != null && gbaSystem.memory.saveDirty) {
                        gbaSystem.memory.saveDirty = false
                        val snapshot = gbaSystem.memory.saveData.copyOf()
                        viewModelScope.launch {
                            repository.saveBatterySave(romId, snapshot)
                        }
                    }
                }

                nextFrameTargetNs += frameDurationNs
                val sleepNs = nextFrameTargetNs - System.nanoTime()
                if (sleepNs > 1_000_000L) {
                    delay(sleepNs / 1_000_000L)
                } else if (sleepNs < -frameDurationNs * 4) {
                    nextFrameTargetNs = System.nanoTime()
                }
            }
        }
    }

    private fun publishFrameBuffer() {
        val backIdx = 1 - frontBufferIdx
        val targetBitmap = displayBuffers[backIdx]
        targetBitmap.setPixels(
            gbaSystem.ppu.framebuffer,
            0,
            GbaConstants.SCREEN_WIDTH,
            0,
            0,
            GbaConstants.SCREEN_WIDTH,
            GbaConstants.SCREEN_HEIGHT
        )
        frontBufferIdx = backIdx
        _currentFrame.value = targetBitmap
        _frameTick.value = _frameTick.value + 1L
    }

    private suspend fun persistBatterySaveIfDirty() {
        val rom = _activeRom.value ?: return
        val dirtyBytes = withContext(emuDispatcher) {
            if (gbaSystem.memory.saveDirty) {
                gbaSystem.memory.saveDirty = false
                gbaSystem.memory.saveData.copyOf()
            } else null
        }
        if (dirtyBytes != null) {
            repository.saveBatterySave(rom.id, dirtyBytes)
        }
    }

    private suspend fun stopEmulationLoop() {
        emuLoopJob?.cancel()
        emuLoopJob?.join()
        emuLoopJob = null
    }

    override fun onCleared() {
        super.onCleared()
        emuLoopJob?.cancel()
        gbaSystem.apu.stopAudioOutput()
        emuDispatcher.close()
    }
}
