package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.gba.core.HardwareDebugState
import com.example.gba.data.EmulatorSettings
import com.example.gba.data.SaveSlotInfo
import com.example.ui.theme.BezelBlack
import com.example.ui.theme.ChalkText
import com.example.ui.theme.ConsolePalettes
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.LocalConsolePalette
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.PowerEmerald
import com.example.ui.theme.TacticalAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveStatesSheet(
    slots: List<SaveSlotInfo>,
    onSaveSlot: (Int) -> Unit,
    onLoadSlot: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalConsolePalette.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = ChalkText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.save_states_title),
                style = MaterialTheme.typography.titleLarge,
                color = ChalkText
            )

            for (slotInfo in slots) {
                SaveSlotRow(
                    slotInfo = slotInfo,
                    onSave = { onSaveSlot(slotInfo.slot) },
                    onLoad = { onLoadSlot(slotInfo.slot) }
                )
            }
        }
    }
}

@Composable
private fun SaveSlotRow(
    slotInfo: SaveSlotInfo,
    onSave: () -> Unit,
    onLoad: () -> Unit
) {
    val palette = LocalConsolePalette.current
    val timeText = if (slotInfo.exists && slotInfo.timestampMs > 0L) {
        SimpleDateFormat("MMM d • HH:mm", Locale.getDefault()).format(Date(slotInfo.timestampMs))
    } else {
        stringResource(R.string.slot_empty)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceVariant,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 78.dp, height = 52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BezelBlack),
                contentAlignment = Alignment.Center
            ) {
                if (slotInfo.thumbnail != null) {
                    Image(
                        bitmap = slotInfo.thumbnail.asImageBitmap(),
                        contentDescription = stringResource(R.string.slot_label, slotInfo.slot),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.VideogameAsset,
                        contentDescription = null,
                        tint = MutedSlate.copy(alpha = 0.45f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.slot_label, slotInfo.slot),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (slotInfo.exists) PowerEmerald else MutedSlate
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSave,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = ChalkText
                    ),
                    modifier = Modifier.testTag("save_slot_${slotInfo.slot}")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = onLoad,
                    enabled = slotInfo.exists,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (slotInfo.exists) palette.accent else palette.border),
                    modifier = Modifier.testTag("load_slot_${slotInfo.slot}")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_load), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun ConsoleColorPickerRow(
    selectedThemeId: String,
    onSelectTheme: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ConsolePalettes.all.forEach { themePalette ->
            val isSelected = themePalette.id == selectedThemeId
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.RadioButton) { onSelectTheme(themePalette.id) }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("color_swatch_${themePalette.id}")
                    .semantics { contentDescription = themePalette.label }
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(themePalette.primaryLight, themePalette.swatch, themePalette.primaryContainer)
                            )
                        )
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) ChalkText else themePalette.border,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color(0xFF0A0B11),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = themePalette.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) ChalkText else MutedSlate
                )
            }
        }
    }
}

@Composable
fun ConsoleColorPickerDialog(
    selectedThemeId: String,
    onSelectTheme: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalConsolePalette.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = ChalkText,
        textContentColor = ChalkText,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Palette, contentDescription = null, tint = palette.primaryLight)
                Text(
                    text = stringResource(R.string.setting_console_color),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            ConsoleColorPickerRow(
                selectedThemeId = selectedThemeId,
                onSelectTheme = onSelectTheme
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = palette.primaryLight)
            }
        }
    )
}

@Composable
fun ExitGameConfirmDialog(
    romTitle: String,
    onResume: () -> Unit,
    onSaveSlot1AndExit: () -> Unit,
    onExitWithoutSaving: () -> Unit
) {
    val palette = LocalConsolePalette.current

    AlertDialog(
        onDismissRequest = onResume,
        containerColor = palette.surface,
        titleContentColor = ChalkText,
        textContentColor = ChalkText,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.ExitToApp, contentDescription = null, tint = palette.primaryLight)
                Text(
                    text = stringResource(R.string.exit_game_title),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.exit_game_message, romTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlate
                )

                Button(
                    onClick = onResume,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = ChalkText
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exit_resume_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.exit_game_resume), style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = onSaveSlot1AndExit,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exit_save_and_quit_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.exit_game_save_and_quit), color = ChalkText)
                }

                TextButton(
                    onClick = onExitWithoutSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exit_quit_button")
                ) {
                    Text(stringResource(R.string.exit_game_quit), color = CoralAlert)
                }
            }
        },
        confirmButton = {}
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsoleSettingsSheet(
    settings: EmulatorSettings,
    onConsoleThemeChange: (String) -> Unit,
    onControlOpacityChange: (Float) -> Unit,
    onOrientationModeChange: (Int) -> Unit,
    onFullScreenLandscapeChange: (Boolean) -> Unit,
    onLcdGridChange: (Boolean) -> Unit,
    onSmoothScalingChange: (Boolean) -> Unit,
    onHapticsChange: (Boolean) -> Unit,
    onAudioChange: (Boolean) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onExportSav: () -> Unit,
    onImportSav: () -> Unit,
    onSoftReset: () -> Unit,
    onOpenInspector: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalConsolePalette.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = ChalkText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.console_settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = ChalkText
            )

            // Console Color Theme Swatches
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.setting_console_color),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText
                )
                ConsoleColorPickerRow(
                    selectedThemeId = settings.consoleThemeId,
                    onSelectTheme = onConsoleThemeChange
                )
            }

            HorizontalDivider(color = palette.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.setting_orientation),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        EmulatorSettings.ORIENTATION_AUTO to R.string.orientation_auto,
                        EmulatorSettings.ORIENTATION_PORTRAIT to R.string.orientation_portrait,
                        EmulatorSettings.ORIENTATION_LANDSCAPE to R.string.orientation_landscape
                    ).forEach { (mode, labelRes) ->
                        FilterChip(
                            selected = settings.orientationMode == mode,
                            onClick = { onOrientationModeChange(mode) },
                            label = { Text(stringResource(labelRes)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.primary,
                                selectedLabelColor = ChalkText
                            ),
                            modifier = Modifier.testTag("orientation_chip_$mode")
                        )
                    }
                }
            }

            SettingSwitchRow(
                title = stringResource(R.string.setting_fullscreen_landscape),
                subtitle = stringResource(R.string.setting_fullscreen_landscape_desc),
                checked = settings.fullScreenLandscape,
                onCheckedChange = onFullScreenLandscapeChange
            )

            // Full-Screen Control Opacity Slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.setting_control_opacity),
                        style = MaterialTheme.typography.titleMedium,
                        color = ChalkText
                    )
                    Text(
                        text = "${(settings.controlOpacity * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.primaryLight
                    )
                }
                Slider(
                    value = settings.controlOpacity,
                    onValueChange = onControlOpacityChange,
                    valueRange = 0.25f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.primaryLight,
                        activeTrackColor = palette.primary,
                        inactiveTrackColor = palette.border
                    ),
                    modifier = Modifier.testTag("control_opacity_slider")
                )
            }

            SettingSwitchRow(
                title = stringResource(R.string.setting_lcd_grid),
                subtitle = stringResource(R.string.setting_lcd_grid_desc),
                checked = settings.lcdGridEnabled,
                onCheckedChange = onLcdGridChange
            )

            SettingSwitchRow(
                title = stringResource(R.string.setting_smooth_scaling),
                subtitle = stringResource(R.string.setting_smooth_scaling_desc),
                checked = settings.smoothScaling,
                onCheckedChange = onSmoothScalingChange
            )

            SettingSwitchRow(
                title = stringResource(R.string.setting_haptics),
                subtitle = stringResource(R.string.setting_haptics_desc),
                checked = settings.hapticsEnabled,
                onCheckedChange = onHapticsChange
            )

            SettingSwitchRow(
                title = stringResource(R.string.setting_audio),
                subtitle = stringResource(R.string.setting_audio_desc),
                checked = settings.audioEnabled,
                onCheckedChange = onAudioChange
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.setting_speed),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3).forEach { mult ->
                        FilterChip(
                            selected = settings.fastForwardMultiplier == mult,
                            onClick = { onSpeedChange(mult) },
                            label = { Text("${mult}×") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.primary,
                                selectedLabelColor = ChalkText
                            )
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onExportSav()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_sav_button")
                ) {
                    Icon(Icons.Filled.Upload, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_export_sav), color = ChalkText)
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportSav()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, PowerEmerald.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_sav_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, tint = PowerEmerald, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_import_sav), color = ChalkText)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onSoftReset()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TacticalAmber.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("soft_reset_button")
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = TacticalAmber)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_reset_console), color = ChalkText)
                }

                Button(
                    onClick = {
                        onDismiss()
                        onOpenInspector()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryContainer),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hardware_inspector_button")
                ) {
                    Icon(Icons.Filled.Memory, contentDescription = null, tint = palette.accent)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_hardware_inspector), color = ChalkText)
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalConsolePalette.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = ChalkText)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MutedSlate)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ChalkText,
                checkedTrackColor = palette.primary
            )
        )
    }
}

@Composable
fun HardwareInspectorDialog(
    debugState: HardwareDebugState,
    onDismiss: () -> Unit
) {
    val palette = LocalConsolePalette.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = ChalkText,
        textContentColor = ChalkText,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Memory, contentDescription = null, tint = palette.accent)
                Text(stringResource(R.string.inspector_title), style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InspectorRow("ISA STATE", if (debugState.isThumb) "THUMB (16-bit)" else "ARM (32-bit)", palette.accent)
                InspectorRow("PC (R15)", "0x%08X".format(debugState.pc), PowerEmerald)
                InspectorRow("SP (R13)", "0x%08X".format(debugState.sp), ChalkText)
                InspectorRow("LR (R14)", "0x%08X".format(debugState.lr), ChalkText)
                InspectorRow("CPSR", "0x%08X".format(debugState.cpsr), palette.primaryLight)
                HorizontalDivider(color = palette.border)
                InspectorRow("PPU MODE", "Mode ${debugState.videoMode} (DISPCNT 0x%04X)".format(debugState.dispcnt), TacticalAmber)
                InspectorRow("IRQ", "IE 0x%04X  IF 0x%04X  IME %d".format(debugState.ie, debugState.ifReg, debugState.ime), ChalkText)
                InspectorRow("TIMING", "${debugState.fps} FPS  •  Frame #${debugState.frameCount}", PowerEmerald)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = palette.primaryLight)
            }
        }
    )
}

@Composable
private fun InspectorRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MutedSlate)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = valueColor)
    }
}
