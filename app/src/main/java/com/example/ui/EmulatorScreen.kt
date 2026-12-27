package com.example.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.gba.core.GbaConstants
import com.example.gba.core.HardwareDebugState
import com.example.gba.data.EmulatorSettings
import com.example.gba.data.RomLibraryItem
import com.example.gba.data.SaveSlotInfo
import com.example.ui.theme.BezelBlack
import com.example.ui.theme.ChalkText
import com.example.ui.theme.LocalConsolePalette
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.PowerEmerald
import com.example.ui.theme.TacticalAmber

@Composable
fun EmulatorScreen(
    rom: RomLibraryItem,
    frameBitmap: Bitmap,
    frameTick: Long,
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    settings: EmulatorSettings,
    saveSlots: List<SaveSlotInfo>,
    debugState: HardwareDebugState,
    onVirtualKeyMaskChanged: (Int) -> Unit,
    onHardwareKeyChanged: (Int, Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onToggleFastForward: () -> Unit,
    onToggleAudio: () -> Unit,
    onSaveSlot: (Int) -> Unit,
    onLoadSlot: (Int) -> Unit,
    onRefreshSaveSlots: () -> Unit,
    onConsoleThemeChange: (String) -> Unit,
    onControlOpacityChange: (Float) -> Unit,
    onLcdGridChange: (Boolean) -> Unit,
    onSmoothScalingChange: (Boolean) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onAudioChange: (Boolean) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onExportSav: () -> Unit,
    onImportSav: () -> Unit,
    onSoftReset: () -> Unit,
    onToggleRotate: (currentlyLandscape: Boolean) -> Unit,
    onOrientationModeChange: (Int) -> Unit,
    onFullScreenLandscapeChange: (Boolean) -> Unit,
    onImmersiveFullScreenChanged: (Boolean) -> Unit,
    onModalPausedChanged: (Boolean) -> Unit,
    onSaveSlot1AndExit: () -> Unit,
    onExitToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current

    var showSaveSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showInspector by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    // Hidden by default in landscape so gameplay stays completely unobstructed
    var showLandscapeMenu by remember { mutableStateOf(false) }
    var showFullScreenControls by remember { mutableStateOf(true) }

    // Intercept system Back so it never knocks the user out of a running game
    BackHandler {
        when {
            showInspector -> showInspector = false
            showSettingsSheet -> showSettingsSheet = false
            showSaveSheet -> showSaveSheet = false
            showExitDialog -> showExitDialog = false
            showLandscapeMenu -> showLandscapeMenu = false
            else -> showExitDialog = true
        }
    }

    // Automatically pause emulation + audio while any modal sheet or confirmation dialog is open
    val anyModalOpen = showSaveSheet || showSettingsSheet || showInspector || showExitDialog
    LaunchedEffect(anyModalOpen) {
        onModalPausedChanged(anyModalOpen)
    }

    // Combine independent virtual control zones cleanly without dropping simultaneous holds
    var dpadMask by remember { mutableIntStateOf(0) }
    var abMask by remember { mutableIntStateOf(0) }
    var shoulderMask by remember { mutableIntStateOf(0) }
    var centerMask by remember { mutableIntStateOf(0) }

    fun pushCombinedMask() {
        onVirtualKeyMaskChanged(dpadMask or abMask or shoulderMask or centerMask)
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Throwable) {}
    }

    DisposableEffect(Unit) {
        onDispose {
            onModalPausedChanged(false)
            onImmersiveFullScreenChanged(false)
        }
    }

    val requestExitConfirmation: () -> Unit = {
        showLandscapeMenu = false
        showExitDialog = true
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val gbaBit = mapHardwareKeyToGbaBit(keyEvent.key)
                if (gbaBit != 0) {
                    val down = keyEvent.type == KeyEventType.KeyDown
                    if (keyEvent.type == KeyEventType.KeyDown || keyEvent.type == KeyEventType.KeyUp) {
                        onHardwareKeyChanged(gbaBit, down)
                        true
                    } else false
                } else false
            }
    ) {
        val isLandscape = maxWidth > maxHeight
        val isFullScreenLandscape = isLandscape && settings.fullScreenLandscape

        LaunchedEffect(isLandscape) {
            if (isLandscape) {
                showLandscapeMenu = false
            }
        }

        LaunchedEffect(isFullScreenLandscape) {
            onImmersiveFullScreenChanged(isFullScreenLandscape)
        }

        val onShoulderL: (Boolean) -> Unit = { p ->
            shoulderMask = if (p) shoulderMask or GbaConstants.KEY_L else shoulderMask and GbaConstants.KEY_L.inv()
            pushCombinedMask()
        }
        val onShoulderR: (Boolean) -> Unit = { p ->
            shoulderMask = if (p) shoulderMask or GbaConstants.KEY_R else shoulderMask and GbaConstants.KEY_R.inv()
            pushCombinedMask()
        }
        val onSelect: (Boolean) -> Unit = { p ->
            centerMask = if (p) centerMask or GbaConstants.KEY_SELECT else centerMask and GbaConstants.KEY_SELECT.inv()
            pushCombinedMask()
        }
        val onStart: (Boolean) -> Unit = { p ->
            centerMask = if (p) centerMask or GbaConstants.KEY_START else centerMask and GbaConstants.KEY_START.inv()
            pushCombinedMask()
        }

        if (isFullScreenLandscape) {
            FullScreenLandscapeLayout(
                frameBitmap = frameBitmap,
                frameTick = frameTick,
                fps = fps,
                isPaused = isPaused,
                isFastForward = isFastForward,
                settings = settings,
                showHud = showLandscapeMenu,
                showControls = showFullScreenControls,
                onToggleHud = { showLandscapeMenu = !showLandscapeMenu },
                onToggleControls = { showFullScreenControls = !showFullScreenControls },
                onDpadMask = { dpadMask = it; pushCombinedMask() },
                onAbMask = { abMask = it; pushCombinedMask() },
                onShoulderL = onShoulderL,
                onShoulderR = onShoulderR,
                onSelect = onSelect,
                onStart = onStart,
                onBack = requestExitConfirmation,
                onToggleRotate = {
                    showLandscapeMenu = false
                    onToggleRotate(true)
                },
                onToggleFastForward = onToggleFastForward,
                onOpenSaveStates = {
                    showLandscapeMenu = false
                    onRefreshSaveSlots()
                    showSaveSheet = true
                },
                onToggleAudio = onToggleAudio,
                onTogglePause = onTogglePause,
                onOpenSettings = {
                    showLandscapeMenu = false
                    showSettingsSheet = true
                }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(palette.shellTop, palette.shellMid, palette.shellBottom)
                        )
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                if (isLandscape) {
                    LandscapeConsoleLayout(
                        rom = rom,
                        frameBitmap = frameBitmap,
                        frameTick = frameTick,
                        fps = fps,
                        isPaused = isPaused,
                        isFastForward = isFastForward,
                        settings = settings,
                        showMenu = showLandscapeMenu,
                        onToggleMenu = { showLandscapeMenu = !showLandscapeMenu },
                        onDpadMask = { dpadMask = it; pushCombinedMask() },
                        onAbMask = { abMask = it; pushCombinedMask() },
                        onShoulderL = onShoulderL,
                        onShoulderR = onShoulderR,
                        onSelect = onSelect,
                        onStart = onStart,
                        onBack = requestExitConfirmation,
                        onToggleRotate = {
                            showLandscapeMenu = false
                            onToggleRotate(true)
                        },
                        onToggleFastForward = onToggleFastForward,
                        onOpenSaveStates = {
                            showLandscapeMenu = false
                            onRefreshSaveSlots()
                            showSaveSheet = true
                        },
                        onToggleAudio = onToggleAudio,
                        onTogglePause = onTogglePause,
                        onOpenSettings = {
                            showLandscapeMenu = false
                            showSettingsSheet = true
                        }
                    )
                } else {
                    PortraitConsoleLayout(
                        rom = rom,
                        frameBitmap = frameBitmap,
                        frameTick = frameTick,
                        fps = fps,
                        isPaused = isPaused,
                        isFastForward = isFastForward,
                        settings = settings,
                        onDpadMask = { dpadMask = it; pushCombinedMask() },
                        onAbMask = { abMask = it; pushCombinedMask() },
                        onShoulderL = onShoulderL,
                        onShoulderR = onShoulderR,
                        onSelect = onSelect,
                        onStart = onStart,
                        onBack = requestExitConfirmation,
                        onToggleRotate = { onToggleRotate(false) },
                        onToggleFastForward = onToggleFastForward,
                        onOpenSaveStates = {
                            onRefreshSaveSlots()
                            showSaveSheet = true
                        },
                        onToggleAudio = onToggleAudio,
                        onTogglePause = onTogglePause,
                        onOpenSettings = { showSettingsSheet = true }
                    )
                }
            }
        }
    }

    if (showSaveSheet) {
        SaveStatesSheet(
            slots = saveSlots,
            onSaveSlot = { slot ->
                onSaveSlot(slot)
                showSaveSheet = false
            },
            onLoadSlot = { slot ->
                onLoadSlot(slot)
                showSaveSheet = false
            },
            onDismiss = { showSaveSheet = false }
        )
    }

    if (showSettingsSheet) {
        ConsoleSettingsSheet(
            settings = settings,
            onConsoleThemeChange = onConsoleThemeChange,
            onControlOpacityChange = onControlOpacityChange,
            onOrientationModeChange = onOrientationModeChange,
            onFullScreenLandscapeChange = onFullScreenLandscapeChange,
            onLcdGridChange = onLcdGridChange,
            onSmoothScalingChange = onSmoothScalingChange,
            onHapticsChange = onHapticsChange,
            onAudioChange = onAudioChange,
            onSpeedChange = onSpeedChange,
            onExportSav = onExportSav,
            onImportSav = onImportSav,
            onSoftReset = onSoftReset,
            onOpenInspector = { showInspector = true },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showInspector) {
        HardwareInspectorDialog(
            debugState = debugState,
            onDismiss = { showInspector = false }
        )
    }

    if (showExitDialog) {
        ExitGameConfirmDialog(
            romTitle = rom.displayTitle,
            onResume = { showExitDialog = false },
            onSaveSlot1AndExit = {
                showExitDialog = false
                onSaveSlot1AndExit()
            },
            onExitWithoutSaving = {
                showExitDialog = false
                onExitToLibrary()
            }
        )
    }
}

@Composable
private fun PortraitConsoleLayout(
    rom: RomLibraryItem,
    frameBitmap: Bitmap,
    frameTick: Long,
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    settings: EmulatorSettings,
    onDpadMask: (Int) -> Unit,
    onAbMask: (Int) -> Unit,
    onShoulderL: (Boolean) -> Unit,
    onShoulderR: (Boolean) -> Unit,
    onSelect: (Boolean) -> Unit,
    onStart: (Boolean) -> Unit,
    onBack: () -> Unit,
    onToggleRotate: () -> Unit,
    onToggleFastForward: () -> Unit,
    onOpenSaveStates: () -> Unit,
    onToggleAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        ConsoleTopBar(
            isPaused = isPaused,
            isFastForward = isFastForward,
            audioEnabled = settings.audioEnabled,
            onBack = onBack,
            onToggleRotate = onToggleRotate,
            onToggleFastForward = onToggleFastForward,
            onOpenSaveStates = onOpenSaveStates,
            onToggleAudio = onToggleAudio,
            onTogglePause = onTogglePause,
            onOpenSettings = onOpenSettings
        )

        GbaDisplayBezel(
            romTitle = rom.displayTitle,
            frameBitmap = frameBitmap,
            frameTick = frameTick,
            fps = fps,
            isPaused = isPaused,
            isFastForward = isFastForward,
            speedMult = settings.fastForwardMultiplier,
            lcdGridEnabled = settings.lcdGridEnabled,
            smoothScaling = settings.smoothScaling,
            modifier = Modifier.fillMaxWidth()
        )

        // Tactile Handheld Controller Deck
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // L / R Shoulder Bumpers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ShoulderBumper(
                    label = "L",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_l),
                    testTagName = "virtual_btn_l",
                    onPressedChanged = onShoulderL,
                    modifier = Modifier.width(108.dp)
                )
                ShoulderBumper(
                    label = "R",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_r),
                    testTagName = "virtual_btn_r",
                    onPressedChanged = onShoulderR,
                    modifier = Modifier.width(108.dp)
                )
            }

            // Main D-Pad & A/B Deck
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DpadControl(
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_dpad),
                    onMaskChanged = onDpadMask,
                    size = 152.dp
                )
                ActionButtonsCluster(
                    hapticsEnabled = settings.hapticsEnabled,
                    descA = stringResource(R.string.cd_button_a),
                    descB = stringResource(R.string.cd_button_b),
                    onMaskChanged = onAbMask
                )
            }

            // SELECT / START center pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CenterPillButton(
                    label = "SELECT",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_select),
                    testTagName = "virtual_btn_select",
                    onPressedChanged = onSelect
                )
                CenterPillButton(
                    label = "START",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_start),
                    testTagName = "virtual_btn_start",
                    onPressedChanged = onStart
                )
            }
        }
    }
}

@Composable
private fun LandscapeConsoleLayout(
    rom: RomLibraryItem,
    frameBitmap: Bitmap,
    frameTick: Long,
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    settings: EmulatorSettings,
    showMenu: Boolean,
    onToggleMenu: () -> Unit,
    onDpadMask: (Int) -> Unit,
    onAbMask: (Int) -> Unit,
    onShoulderL: (Boolean) -> Unit,
    onShoulderR: (Boolean) -> Unit,
    onSelect: (Boolean) -> Unit,
    onStart: (Boolean) -> Unit,
    onBack: () -> Unit,
    onToggleRotate: () -> Unit,
    onToggleFastForward: () -> Unit,
    onOpenSaveStates: () -> Unit,
    onToggleAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left Side Deck
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ShoulderBumper(
                    label = "L",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_l),
                    testTagName = "virtual_btn_l",
                    onPressedChanged = onShoulderL,
                    modifier = Modifier.width(96.dp)
                )
                DpadControl(
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_dpad),
                    onMaskChanged = onDpadMask,
                    size = 136.dp
                )
                CenterPillButton(
                    label = "SELECT",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_select),
                    testTagName = "virtual_btn_select",
                    onPressedChanged = onSelect
                )
            }

            // Center 3:2 GBA Screen
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                GbaDisplayBezel(
                    romTitle = rom.displayTitle,
                    frameBitmap = frameBitmap,
                    frameTick = frameTick,
                    fps = fps,
                    isPaused = isPaused,
                    isFastForward = isFastForward,
                    speedMult = settings.fastForwardMultiplier,
                    lcdGridEnabled = settings.lcdGridEnabled,
                    smoothScaling = settings.smoothScaling,
                    modifier = Modifier.fillMaxHeight(0.96f)
                )
            }

            // Right Side Deck
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ShoulderBumper(
                    label = "R",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_r),
                    testTagName = "virtual_btn_r",
                    onPressedChanged = onShoulderR,
                    modifier = Modifier.width(96.dp)
                )
                ActionButtonsCluster(
                    hapticsEnabled = settings.hapticsEnabled,
                    descA = stringResource(R.string.cd_button_a),
                    descB = stringResource(R.string.cd_button_b),
                    onMaskChanged = onAbMask,
                    clusterWidth = 140.dp,
                    clusterHeight = 116.dp
                )
                CenterPillButton(
                    label = "START",
                    hapticsEnabled = settings.hapticsEnabled,
                    contentDesc = stringResource(R.string.cd_button_start),
                    testTagName = "virtual_btn_start",
                    onPressedChanged = onStart
                )
            }
        }

        // Floating landscape HUD pill — hidden by default for unobstructed play
        LandscapeFloatingHud(
            fps = fps,
            isPaused = isPaused,
            isFastForward = isFastForward,
            settings = settings,
            showHud = showMenu,
            showControlsToggle = false,
            showControls = true,
            onToggleHud = onToggleMenu,
            onToggleControls = {},
            onBack = onBack,
            onToggleRotate = onToggleRotate,
            onToggleFastForward = onToggleFastForward,
            onOpenSaveStates = onOpenSaveStates,
            onToggleAudio = onToggleAudio,
            onTogglePause = onTogglePause,
            onOpenSettings = onOpenSettings,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 2.dp)
        )
    }
}

@Composable
private fun FullScreenLandscapeLayout(
    frameBitmap: Bitmap,
    frameTick: Long,
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    settings: EmulatorSettings,
    showHud: Boolean,
    showControls: Boolean,
    onToggleHud: () -> Unit,
    onToggleControls: () -> Unit,
    onDpadMask: (Int) -> Unit,
    onAbMask: (Int) -> Unit,
    onShoulderL: (Boolean) -> Unit,
    onShoulderR: (Boolean) -> Unit,
    onSelect: (Boolean) -> Unit,
    onStart: (Boolean) -> Unit,
    onBack: () -> Unit,
    onToggleRotate: () -> Unit,
    onToggleFastForward: () -> Unit,
    onOpenSaveStates: () -> Unit,
    onToggleAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Edge-to-edge full-height 3:2 GBA LCD centered on pure black
        GbaScreenCanvas(
            frameBitmap = frameBitmap,
            frameTick = frameTick,
            isPaused = isPaused,
            lcdGridEnabled = settings.lcdGridEnabled,
            smoothScaling = settings.smoothScaling,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxHeight()
                .aspectRatio(1.5f)
        )

        // Translucent ergonomic overlay controls anchored to safe cutout edges
        if (showControls) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .alpha(settings.controlOpacity.coerceIn(0.25f, 1.0f))
            ) {
                // Left Control Cluster: L Bumper, D-Pad, SELECT
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start
                ) {
                    ShoulderBumper(
                        label = "L",
                        hapticsEnabled = settings.hapticsEnabled,
                        contentDesc = stringResource(R.string.cd_button_l),
                        testTagName = "virtual_btn_l",
                        onPressedChanged = onShoulderL,
                        modifier = Modifier.width(104.dp)
                    )
                    DpadControl(
                        hapticsEnabled = settings.hapticsEnabled,
                        contentDesc = stringResource(R.string.cd_dpad),
                        onMaskChanged = onDpadMask,
                        size = 146.dp
                    )
                    CenterPillButton(
                        label = "SELECT",
                        hapticsEnabled = settings.hapticsEnabled,
                        contentDesc = stringResource(R.string.cd_button_select),
                        testTagName = "virtual_btn_select",
                        onPressedChanged = onSelect
                    )
                }

                // Right Control Cluster: R Bumper, A/B, START
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    ShoulderBumper(
                        label = "R",
                        hapticsEnabled = settings.hapticsEnabled,
                        contentDesc = stringResource(R.string.cd_button_r),
                        testTagName = "virtual_btn_r",
                        onPressedChanged = onShoulderR,
                        modifier = Modifier.width(104.dp)
                    )
                    ActionButtonsCluster(
                        hapticsEnabled = settings.hapticsEnabled,
                        descA = stringResource(R.string.cd_button_a),
                        descB = stringResource(R.string.cd_button_b),
                        onMaskChanged = onAbMask,
                        clusterWidth = 148.dp,
                        clusterHeight = 122.dp
                    )
                    CenterPillButton(
                        label = "START",
                        hapticsEnabled = settings.hapticsEnabled,
                        contentDesc = stringResource(R.string.cd_button_start),
                        testTagName = "virtual_btn_start",
                        onPressedChanged = onStart
                    )
                }
            }
        }

        // Collapsible floating top-center landscape HUD pill (hidden by default)
        LandscapeFloatingHud(
            fps = fps,
            isPaused = isPaused,
            isFastForward = isFastForward,
            settings = settings,
            showHud = showHud,
            showControlsToggle = true,
            showControls = showControls,
            onToggleHud = onToggleHud,
            onToggleControls = onToggleControls,
            onBack = onBack,
            onToggleRotate = onToggleRotate,
            onToggleFastForward = onToggleFastForward,
            onOpenSaveStates = onOpenSaveStates,
            onToggleAudio = onToggleAudio,
            onTogglePause = onTogglePause,
            onOpenSettings = onOpenSettings,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .displayCutoutPadding()
                .padding(top = 4.dp)
        )
    }
}

@Composable
private fun LandscapeFloatingHud(
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    settings: EmulatorSettings,
    showHud: Boolean,
    showControlsToggle: Boolean,
    showControls: Boolean,
    onToggleHud: () -> Unit,
    onToggleControls: () -> Unit,
    onBack: () -> Unit,
    onToggleRotate: () -> Unit,
    onToggleFastForward: () -> Unit,
    onOpenSaveStates: () -> Unit,
    onToggleAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current

    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.surface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, palette.border.copy(alpha = 0.9f)),
                shadowElevation = 6.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("back_to_library_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back_library),
                            tint = ChalkText
                        )
                    }
                    IconButton(
                        onClick = onToggleRotate,
                        modifier = Modifier.testTag("rotate_screen_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ScreenRotation,
                            contentDescription = stringResource(R.string.action_rotate_screen),
                            tint = palette.accent
                        )
                    }
                    if (showControlsToggle) {
                        IconButton(
                            onClick = onToggleControls,
                            modifier = Modifier.testTag("toggle_controls_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SportsEsports,
                                contentDescription = stringResource(R.string.action_toggle_controls),
                                tint = if (showControls) ChalkText else MutedSlate
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleFastForward,
                        modifier = Modifier.testTag("fast_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FastForward,
                            contentDescription = stringResource(R.string.action_fast_forward),
                            tint = if (isFastForward) TacticalAmber else MutedSlate
                        )
                    }
                    IconButton(
                        onClick = onOpenSaveStates,
                        modifier = Modifier.testTag("save_states_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bookmarks,
                            contentDescription = stringResource(R.string.action_save_states),
                            tint = palette.accent
                        )
                    }
                    IconButton(
                        onClick = onToggleAudio,
                        modifier = Modifier.testTag("audio_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (settings.audioEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = stringResource(R.string.action_audio_toggle),
                            tint = if (settings.audioEnabled) ChalkText else MutedSlate
                        )
                    }
                    IconButton(
                        onClick = onTogglePause,
                        modifier = Modifier.testTag("pause_resume_button")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = stringResource(R.string.action_pause_resume),
                            tint = if (isPaused) PowerEmerald else ChalkText
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("console_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.action_console_menu),
                            tint = palette.primaryLight
                        )
                    }
                    Text(
                        text = if (isFastForward) "${settings.fastForwardMultiplier}× ${fps}" else "$fps",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFastForward) TacticalAmber else PowerEmerald,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    IconButton(
                        onClick = onToggleHud,
                        modifier = Modifier.testTag("collapse_hud_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ExpandLess,
                            contentDescription = stringResource(R.string.action_toggle_hud),
                            tint = MutedSlate
                        )
                    }
                }
            }
        }

        // Ultra-subtle collapsed top-edge handle (preserves 48.dp touch target)
        if (!showHud) {
            IconButton(
                onClick = onToggleHud,
                modifier = Modifier.testTag("expand_hud_button")
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surface.copy(alpha = 0.36f),
                    border = BorderStroke(1.dp, palette.border.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.ExpandMore,
                        contentDescription = stringResource(R.string.action_toggle_hud),
                        tint = ChalkText.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp).size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsoleTopBar(
    isPaused: Boolean,
    isFastForward: Boolean,
    audioEnabled: Boolean,
    onBack: () -> Unit,
    onToggleRotate: () -> Unit,
    onToggleFastForward: () -> Unit,
    onOpenSaveStates: () -> Unit,
    onToggleAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalConsolePalette.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("back_to_library_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.action_back_library),
                tint = ChalkText
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleRotate,
                modifier = Modifier.testTag("rotate_screen_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ScreenRotation,
                    contentDescription = stringResource(R.string.action_rotate_screen),
                    tint = palette.accent
                )
            }

            IconButton(
                onClick = onToggleFastForward,
                modifier = Modifier.testTag("fast_forward_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.FastForward,
                    contentDescription = stringResource(R.string.action_fast_forward),
                    tint = if (isFastForward) TacticalAmber else MutedSlate
                )
            }

            IconButton(
                onClick = onOpenSaveStates,
                modifier = Modifier.testTag("save_states_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Bookmarks,
                    contentDescription = stringResource(R.string.action_save_states),
                    tint = palette.accent
                )
            }

            IconButton(
                onClick = onToggleAudio,
                modifier = Modifier.testTag("audio_toggle_button")
            ) {
                Icon(
                    imageVector = if (audioEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = stringResource(R.string.action_audio_toggle),
                    tint = if (audioEnabled) ChalkText else MutedSlate
                )
            }

            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.testTag("pause_resume_button")
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = stringResource(R.string.action_pause_resume),
                    tint = if (isPaused) PowerEmerald else ChalkText
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("console_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = stringResource(R.string.action_console_menu),
                    tint = palette.primaryLight
                )
            }
        }
    }
}

@Composable
private fun GbaScreenCanvas(
    frameBitmap: Bitmap,
    frameTick: Long,
    isPaused: Boolean,
    lcdGridEnabled: Boolean,
    smoothScaling: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current
    val screenDesc = stringResource(R.string.cd_gba_screen)
    val filterQuality = if (smoothScaling) FilterQuality.Low else FilterQuality.None
    val imageBitmap = remember(frameBitmap) { frameBitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .background(Color.Black)
            .testTag("gba_lcd_screen")
            .semantics { contentDescription = screenDesc },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = frameTick
            if (tick >= 0L) {
                drawImage(
                    image = imageBitmap,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = filterQuality
                )
            }

            if (lcdGridEnabled) {
                val stepY = size.height / GbaConstants.SCREEN_HEIGHT
                val lineColor = Color.Black.copy(alpha = 0.16f)
                if (stepY >= 2f) {
                    var y = stepY
                    while (y < size.height) {
                        drawLine(
                            color = lineColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                        y += stepY
                    }
                }
            }
        }

        if (isPaused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.primary)
                ) {
                    Text(
                        text = stringResource(R.string.paused_banner),
                        style = MaterialTheme.typography.labelLarge,
                        color = ChalkText,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GbaDisplayBezel(
    romTitle: String,
    frameBitmap: Bitmap,
    frameTick: Long,
    fps: Int,
    isPaused: Boolean,
    isFastForward: Boolean,
    speedMult: Int,
    lcdGridEnabled: Boolean,
    smoothScaling: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = BezelBlack,
        border = BorderStroke(1.5.dp, palette.border),
        shadowElevation = 10.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 3:2 (240x160) Emulated LCD
            GbaScreenCanvas(
                frameBitmap = frameBitmap,
                frameTick = frameTick,
                isPaused = isPaused,
                lcdGridEnabled = lcdGridEnabled,
                smoothScaling = smoothScaling,
                modifier = Modifier
                    .aspectRatio(1.5f)
                    .clip(RoundedCornerShape(10.dp))
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Bezel status bar: Power LED, Cartridge Title, FPS / Fast-Forward badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isPaused -> TacticalAmber
                                    isFastForward -> palette.accent
                                    else -> PowerEmerald
                                }
                            )
                    )
                    Text(
                        text = romTitle.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = if (isFastForward) "${speedMult}× • ${fps} FPS" else "$fps FPS",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFastForward) TacticalAmber else PowerEmerald
                )
            }
        }
    }
}

private fun mapHardwareKeyToGbaBit(key: Key): Int = when (key) {
    Key.DirectionUp, Key.W -> GbaConstants.KEY_UP
    Key.DirectionDown, Key.S -> GbaConstants.KEY_DOWN
    Key.DirectionLeft, Key.A -> GbaConstants.KEY_LEFT
    Key.DirectionRight, Key.D -> GbaConstants.KEY_RIGHT
    Key.Z, Key.K, Key.ButtonA -> GbaConstants.KEY_A
    Key.X, Key.J, Key.ButtonB -> GbaConstants.KEY_B
    Key.Q, Key.ButtonL1 -> GbaConstants.KEY_L
    Key.E, Key.ButtonR1 -> GbaConstants.KEY_R
    Key.Enter, Key.ButtonStart -> GbaConstants.KEY_START
    Key.Backspace, Key.ShiftRight, Key.ButtonSelect -> GbaConstants.KEY_SELECT
    else -> 0
}
