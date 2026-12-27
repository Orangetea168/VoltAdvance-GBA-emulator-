package com.example

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.gba.data.EmulatorSettings
import com.example.ui.EmulatorScreen
import com.example.ui.LibraryScreen
import com.example.ui.theme.ChalkText
import com.example.ui.theme.ConsolePalettes
import com.example.ui.theme.LocalConsolePalette
import com.example.ui.theme.VoltAdvanceTheme
import com.example.viewmodel.EmulatorViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: EmulatorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val selectedPalette = ConsolePalettes.byId(settings.consoleThemeId)

            VoltAdvanceTheme(palette = selectedPalette) {
                val palette = LocalConsolePalette.current
                val library by viewModel.library.collectAsStateWithLifecycle()
                val activeRom by viewModel.activeRom.collectAsStateWithLifecycle()
                val currentFrame by viewModel.currentFrame.collectAsStateWithLifecycle()
                val frameTick by viewModel.frameTick.collectAsStateWithLifecycle()
                val fps by viewModel.fps.collectAsStateWithLifecycle()
                val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
                val isFastForward by viewModel.isFastForward.collectAsStateWithLifecycle()
                val saveSlots by viewModel.saveSlots.collectAsStateWithLifecycle()
                val debugState by viewModel.debugState.collectAsStateWithLifecycle()
                val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

                val snackbarHostState = remember { SnackbarHostState() }
                var immersiveFullScreen by remember { mutableStateOf(false) }

                LaunchedEffect(activeRom, settings.orientationMode) {
                    val targetOrientation = if (activeRom == null) {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    } else {
                        when (settings.orientationMode) {
                            EmulatorSettings.ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            EmulatorSettings.ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }
                    if (requestedOrientation != targetOrientation) {
                        requestedOrientation = targetOrientation
                    }
                    if (activeRom == null) {
                        immersiveFullScreen = false
                    }
                }

                LaunchedEffect(immersiveFullScreen) {
                    applyImmersiveSystemBars(immersiveFullScreen)
                }

                LaunchedEffect(snackbarMessage) {
                    val msg = snackbarMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    viewModel.clearSnackbar()
                }

                // Zero-permission Storage Access Framework picker for .gba / .zip ROMs
                val romPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.importRom(uri)
                    }
                }

                // Zero-permission SAF export/import for cartridge .sav battery files
                val savExportLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/octet-stream")
                ) { uri ->
                    if (uri != null) {
                        viewModel.exportBatterySave(uri)
                    }
                }

                val savImportLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.importBatterySave(uri)
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Crossfade(
                        targetState = activeRom,
                        label = "console_navigation"
                    ) { rom ->
                        if (rom == null) {
                            LibraryScreen(
                                roms = library,
                                selectedThemeId = settings.consoleThemeId,
                                onSelectTheme = { viewModel.setConsoleTheme(it) },
                                onImportRomClick = {
                                    romPickerLauncher.launch(arrayOf("*/*"))
                                },
                                onLaunchRom = { viewModel.launchRom(it) },
                                onDeleteRom = { viewModel.deleteRom(it) }
                            )
                        } else {
                            EmulatorScreen(
                                rom = rom,
                                frameBitmap = currentFrame,
                                frameTick = frameTick,
                                fps = fps,
                                isPaused = isPaused,
                                isFastForward = isFastForward,
                                settings = settings,
                                saveSlots = saveSlots,
                                debugState = debugState,
                                onVirtualKeyMaskChanged = { viewModel.setVirtualKeyMask(it) },
                                onHardwareKeyChanged = { bit, down -> viewModel.setHardwareKey(bit, down) },
                                onTogglePause = { viewModel.togglePause() },
                                onToggleFastForward = { viewModel.toggleFastForward() },
                                onToggleAudio = { viewModel.toggleAudio() },
                                onSaveSlot = { viewModel.saveToSlot(it) },
                                onLoadSlot = { viewModel.loadFromSlot(it) },
                                onRefreshSaveSlots = { viewModel.refreshSaveSlots() },
                                onConsoleThemeChange = { viewModel.setConsoleTheme(it) },
                                onControlOpacityChange = { viewModel.setControlOpacity(it) },
                                onLcdGridChange = { viewModel.setLcdGrid(it) },
                                onSmoothScalingChange = { viewModel.setSmoothScaling(it) },
                                onHapticsChange = { viewModel.setHaptics(it) },
                                onAudioChange = { viewModel.toggleAudio() },
                                onSpeedChange = { viewModel.setFastForwardMultiplier(it) },
                                onExportSav = {
                                    val safeName = rom.displayTitle.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                    savExportLauncher.launch("${safeName}.sav")
                                },
                                onImportSav = {
                                    savImportLauncher.launch(arrayOf("*/*"))
                                },
                                onSoftReset = { viewModel.softReset() },
                                onToggleRotate = { isLand -> viewModel.toggleRotateScreen(isLand) },
                                onOrientationModeChange = { mode -> viewModel.setOrientationMode(mode) },
                                onFullScreenLandscapeChange = { enabled -> viewModel.setFullScreenLandscape(enabled) },
                                onImmersiveFullScreenChanged = { active -> immersiveFullScreen = active },
                                onModalPausedChanged = { paused -> viewModel.setModalPaused(paused) },
                                onSaveSlot1AndExit = {
                                    immersiveFullScreen = false
                                    viewModel.saveSlot1AndExit()
                                },
                                onExitToLibrary = {
                                    immersiveFullScreen = false
                                    viewModel.exitToLibrary()
                                }
                            )
                        }
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(16.dp)
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = palette.surfaceVariant,
                            contentColor = ChalkText,
                            actionColor = palette.primary
                        )
                    }
                }
            }
        }
    }

    private fun applyImmersiveSystemBars(hideBars: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onPause() {
        super.onPause()
        viewModel.onAppBackgrounded()
    }
}
