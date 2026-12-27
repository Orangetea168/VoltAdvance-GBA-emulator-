package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.gba.data.RomLibraryItem
import com.example.ui.theme.AtomicIndigoLight
import com.example.ui.theme.ChalkText
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.LocalConsolePalette
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.PowerEmerald
import com.example.ui.theme.TacticalAmber
import kotlin.math.abs

@Composable
fun LibraryScreen(
    roms: List<RomLibraryItem>,
    selectedThemeId: String,
    onSelectTheme: (String) -> Unit,
    onImportRomClick: () -> Unit,
    onLaunchRom: (RomLibraryItem) -> Unit,
    onDeleteRom: (RomLibraryItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current
    val importedRoms = roms.filter { !it.isBuiltIn }
    val homebrewRoms = roms.filter { it.isBuiltIn }
    var showColorDialog by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.shellTop,
                        palette.shellMid,
                        palette.shellBottom
                    )
                )
            )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            val columns = if (maxWidth >= 680.dp) 2 else 1

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 960.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero Hardware Header
                item(span = { GridItemSpan(columns) }) {
                    VoltAdvanceHeader(
                        onImportRomClick = onImportRomClick,
                        onOpenColorPicker = { showColorDialog = true }
                    )
                }

                // Imported User Cartridges Section
                item(span = { GridItemSpan(columns) }) {
                    SectionHeading(
                        title = stringResource(R.string.section_my_cartridges),
                        count = importedRoms.size,
                        accent = palette.accent
                    )
                }

                if (importedRoms.isEmpty()) {
                    item(span = { GridItemSpan(columns) }) {
                        EmptyCartridgeSlotCard(onImportRomClick = onImportRomClick)
                    }
                } else {
                    items(importedRoms, key = { it.id }) { rom ->
                        CartridgeCard(
                            item = rom,
                            onPlay = { onLaunchRom(rom) },
                            onDelete = { onDeleteRom(rom) }
                        )
                    }
                }

                // Built-in Homebrew ROMs Section
                item(span = { GridItemSpan(columns) }) {
                    Spacer(modifier = Modifier.height(6.dp))
                    SectionHeading(
                        title = stringResource(R.string.section_homebrew),
                        count = homebrewRoms.size,
                        accent = PowerEmerald
                    )
                }

                items(homebrewRoms, key = { it.id }) { rom ->
                    CartridgeCard(
                        item = rom,
                        onPlay = { onLaunchRom(rom) },
                        onDelete = null
                    )
                }

                item(span = { GridItemSpan(columns) }) {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showColorDialog) {
        ConsoleColorPickerDialog(
            selectedThemeId = selectedThemeId,
            onSelectTheme = onSelectTheme,
            onDismiss = { showColorDialog = false }
        )
    }
}

@Composable
private fun VoltAdvanceHeader(
    onImportRomClick: () -> Unit,
    onOpenColorPicker: () -> Unit
) {
    val palette = LocalConsolePalette.current

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            palette.primaryContainer.copy(alpha = 0.85f),
                            palette.surface,
                            palette.shellTop
                        )
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(PowerEmerald)
                        )
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.primaryLight
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onOpenColorPicker,
                            modifier = Modifier.testTag("library_color_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = stringResource(R.string.action_theme_picker),
                                tint = palette.primaryLight
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = palette.primaryContainer,
                            border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Memory,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "ARM7TDMI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ChalkText
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.displaySmall,
                        color = ChalkText
                    )
                    Text(
                        text = stringResource(R.string.import_rom_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedSlate
                    )
                }

                Button(
                    onClick = onImportRomClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = ChalkText
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_rom_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = stringResource(R.string.cd_import_rom),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.import_rom),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, count: Int, accent: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = ChalkText
            )
        }
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelMedium,
            color = MutedSlate
        )
    }
}

@Composable
private fun EmptyCartridgeSlotCard(onImportRomClick: () -> Unit) {
    val palette = LocalConsolePalette.current

    Surface(
        onClick = onImportRomClick,
        shape = RoundedCornerShape(20.dp),
        color = palette.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("empty_import_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.primaryContainer,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.empty_imported_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText
                )
                Text(
                    text = stringResource(R.string.empty_imported_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlate
                )
            }
        }
    }
}

@Composable
private fun CartridgeCard(
    item: RomLibraryItem,
    onPlay: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val palette = LocalConsolePalette.current
    val accent = cartridgeAccentColor(item.header.gameCode + item.id)

    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cartridge_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SculptedCartridgeBadge(
                gameCode = item.header.gameCode,
                accentColor = accent,
                modifier = Modifier.size(width = 64.dp, height = 56.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (item.isBuiltIn) PowerEmerald.copy(alpha = 0.16f) else palette.accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (item.isBuiltIn) stringResource(R.string.badge_homebrew)
                            else stringResource(R.string.badge_user_rom),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.isBuiltIn) PowerEmerald else palette.accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = item.header.saveType.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = ChalkText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.primary,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            tint = ChalkText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_rom_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MutedSlate,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SculptedCartridgeBadge(
    gameCode: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Outer cartridge plastic shell
            drawRoundRect(
                color = Color(0xFF23273D),
                topLeft = Offset(0f, h * 0.08f),
                size = Size(w, h * 0.92f),
                cornerRadius = CornerRadius(10.dp.toPx())
            )
            // Top grip lip
            drawRoundRect(
                color = Color(0xFF2E3350),
                topLeft = Offset(w * 0.1f, 0f),
                size = Size(w * 0.8f, h * 0.22f),
                cornerRadius = CornerRadius(6.dp.toPx())
            )
            // Label artwork inset
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(accentColor, accentColor.copy(alpha = 0.55f))
                ),
                topLeft = Offset(w * 0.11f, h * 0.27f),
                size = Size(w * 0.78f, h * 0.58f),
                cornerRadius = CornerRadius(5.dp.toPx())
            )
            // Side ridges
            for (i in 0..2) {
                val y = h * (0.34f + i * 0.12f)
                drawLine(
                    color = Color(0xFF131522),
                    start = Offset(w * 0.03f, y),
                    end = Offset(w * 0.08f, y),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = Color(0xFF131522),
                    start = Offset(w * 0.92f, y),
                    end = Offset(w * 0.97f, y),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.SportsEsports,
                contentDescription = null,
                tint = Color(0xFF0A0B11).copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = gameCode,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color(0xFF0A0B11)
            )
        }
    }
}

private fun cartridgeAccentColor(seed: String): Color {
    val palette = listOf(
        AtomicIndigoLight,
        CyberCyan,
        PowerEmerald,
        TacticalAmber,
        CoralAlert
    )
    return palette[abs(seed.hashCode()) % palette.size]
}
