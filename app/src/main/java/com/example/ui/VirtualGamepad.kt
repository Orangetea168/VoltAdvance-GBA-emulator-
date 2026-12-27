package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.gba.core.GbaConstants
import com.example.ui.theme.ChalkText
import com.example.ui.theme.LocalConsolePalette
import com.example.ui.theme.MutedSlate
import kotlin.math.hypot

/**
 * Multi-touch 8-way sculpted D-Pad supporting smooth thumb sliding and diagonals.
 */
@Composable
fun DpadControl(
    hapticsEnabled: Boolean,
    contentDesc: String,
    onMaskChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp
) {
    val palette = LocalConsolePalette.current
    val haptics = LocalHapticFeedback.current
    var activeMask by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .size(size)
            .testTag("virtual_dpad")
            .semantics { contentDescription = contentDesc }
            .pointerInput(hapticsEnabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val w = this.size.width.toFloat().coerceAtLeast(1f)
                        val h = this.size.height.toFloat().coerceAtLeast(1f)
                        val cx = w / 2f
                        val cy = h / 2f
                        val deadZone = minOf(w, h) * 0.13f

                        var mask = 0
                        for (change in event.changes) {
                            if (change.pressed) {
                                val dx = change.position.x - cx
                                val dy = change.position.y - cy
                                if (hypot(dx, dy) >= deadZone) {
                                    // Allow diagonal thresholds cleanly
                                    if (dx < -deadZone * 0.9f) mask = mask or GbaConstants.KEY_LEFT
                                    if (dx > deadZone * 0.9f) mask = mask or GbaConstants.KEY_RIGHT
                                    if (dy < -deadZone * 0.9f) mask = mask or GbaConstants.KEY_UP
                                    if (dy > deadZone * 0.9f) mask = mask or GbaConstants.KEY_DOWN
                                }
                            }
                        }

                        if (mask != activeMask) {
                            if (hapticsEnabled && (mask and activeMask.inv()) != 0) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            activeMask = mask
                            onMaskChanged(mask)
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val arm = w * 0.34f
            val pad = (w - arm) / 2f
            val r = CornerRadius(10.dp.toPx())

            // Recessed circular well behind D-Pad
            drawCircle(
                color = palette.dpadWell,
                radius = w * 0.49f,
                center = Offset(w / 2f, h / 2f)
            )
            drawCircle(
                color = palette.border.copy(alpha = 0.72f),
                radius = w * 0.49f,
                center = Offset(w / 2f, h / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
            )

            // Cross silhouette (Horizontal + Vertical bars)
            val baseColor = palette.dpadBase
            drawRoundRect(
                color = baseColor,
                topLeft = Offset(w * 0.06f, pad),
                size = Size(w * 0.88f, arm),
                cornerRadius = r
            )
            drawRoundRect(
                color = baseColor,
                topLeft = Offset(pad, h * 0.06f),
                size = Size(arm, h * 0.88f),
                cornerRadius = r
            )

            // Active directional glow highlights
            val glowColor = palette.dpadGlow.copy(alpha = 0.85f)
            if ((activeMask and GbaConstants.KEY_UP) != 0) {
                drawRoundRect(glowColor, Offset(pad + 3f, h * 0.08f), Size(arm - 6f, pad), r)
            }
            if ((activeMask and GbaConstants.KEY_DOWN) != 0) {
                drawRoundRect(glowColor, Offset(pad + 3f, pad + arm), Size(arm - 6f, h * 0.92f - (pad + arm)), r)
            }
            if ((activeMask and GbaConstants.KEY_LEFT) != 0) {
                drawRoundRect(glowColor, Offset(w * 0.08f, pad + 3f), Size(pad, arm - 6f), r)
            }
            if ((activeMask and GbaConstants.KEY_RIGHT) != 0) {
                drawRoundRect(glowColor, Offset(pad + arm, pad + 3f), Size(w * 0.92f - (pad + arm), arm - 6f), r)
            }

            // Center tactile dimple
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.dpadWell, palette.dpadBase),
                    center = Offset(w / 2f, h / 2f),
                    radius = arm * 0.38f
                ),
                radius = arm * 0.34f,
                center = Offset(w / 2f, h / 2f)
            )

            // Direction chevrons
            val arrowColor = ChalkText.copy(alpha = 0.55f)
            val cx = w / 2f
            val cy = h / 2f
            val tri = w * 0.06f
            // Up triangle
            drawPath(
                Path().apply {
                    moveTo(cx, h * 0.14f)
                    lineTo(cx - tri, h * 0.22f)
                    lineTo(cx + tri, h * 0.22f)
                    close()
                },
                color = if ((activeMask and GbaConstants.KEY_UP) != 0) Color.White else arrowColor
            )
            // Down triangle
            drawPath(
                Path().apply {
                    moveTo(cx, h * 0.86f)
                    lineTo(cx - tri, h * 0.78f)
                    lineTo(cx + tri, h * 0.78f)
                    close()
                },
                color = if ((activeMask and GbaConstants.KEY_DOWN) != 0) Color.White else arrowColor
            )
            // Left triangle
            drawPath(
                Path().apply {
                    moveTo(w * 0.14f, cy)
                    lineTo(w * 0.22f, cy - tri)
                    lineTo(w * 0.22f, cy + tri)
                    close()
                },
                color = if ((activeMask and GbaConstants.KEY_LEFT) != 0) Color.White else arrowColor
            )
            // Right triangle
            drawPath(
                Path().apply {
                    moveTo(w * 0.86f, cy)
                    lineTo(w * 0.78f, cy - tri)
                    lineTo(w * 0.78f, cy + tri)
                    close()
                },
                color = if ((activeMask and GbaConstants.KEY_RIGHT) != 0) Color.White else arrowColor
            )
        }
    }
}

/**
 * Multi-touch angled B + A action cluster supporting simultaneous press and thumb rolling.
 */
@Composable
fun ActionButtonsCluster(
    hapticsEnabled: Boolean,
    descA: String,
    descB: String,
    onMaskChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    clusterWidth: Dp = 152.dp,
    clusterHeight: Dp = 128.dp
) {
    val palette = LocalConsolePalette.current
    val haptics = LocalHapticFeedback.current
    var activeMask by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .width(clusterWidth)
            .height(clusterHeight)
            .testTag("virtual_ab_cluster")
            .semantics { contentDescription = "$descB and $descA" }
            .pointerInput(hapticsEnabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val w = this.size.width.toFloat().coerceAtLeast(1f)
                        val h = this.size.height.toFloat().coerceAtLeast(1f)
                        val bCenter = Offset(w * 0.27f, h * 0.66f)
                        val aCenter = Offset(w * 0.73f, h * 0.34f)
                        val hitRadius = minOf(w, h) * 0.36f

                        var mask = 0
                        for (change in event.changes) {
                            if (change.pressed) {
                                val pos = change.position
                                if (hypot(pos.x - bCenter.x, pos.y - bCenter.y) <= hitRadius) {
                                    mask = mask or GbaConstants.KEY_B
                                }
                                if (hypot(pos.x - aCenter.x, pos.y - aCenter.y) <= hitRadius) {
                                    mask = mask or GbaConstants.KEY_A
                                }
                            }
                        }

                        if (mask != activeMask) {
                            if (hapticsEnabled && (mask and activeMask.inv()) != 0) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            activeMask = mask
                            onMaskChanged(mask)
                        }
                    }
                }
            }
    ) {
        val bPressed = (activeMask and GbaConstants.KEY_B) != 0
        val aPressed = (activeMask and GbaConstants.KEY_A) != 0

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val radius = minOf(w, h) * 0.255f
            val bCenter = Offset(w * 0.27f, h * 0.66f)
            val aCenter = Offset(w * 0.73f, h * 0.34f)

            // Angled bezel cradle connecting B & A
            drawLine(
                color = palette.dpadWell,
                start = bCenter,
                end = aCenter,
                strokeWidth = radius * 2.3f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )

            // B Button
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (bPressed) listOf(palette.accent, palette.primary)
                    else listOf(palette.buttonBTop, palette.buttonBBottom),
                    center = bCenter,
                    radius = radius
                ),
                radius = radius,
                center = bCenter
            )
            drawCircle(
                color = if (bPressed) palette.accent else palette.primaryLight.copy(alpha = 0.45f),
                radius = radius,
                center = bCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )

            // A Button
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (aPressed) listOf(palette.primaryLight, palette.primary)
                    else listOf(palette.buttonATop, palette.buttonABottom),
                    center = aCenter,
                    radius = radius
                ),
                radius = radius,
                center = aCenter
            )
            drawCircle(
                color = if (aPressed) Color.White else palette.primaryLight.copy(alpha = 0.7f),
                radius = radius,
                center = aCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
        }

        // Clean centered labels positioned over circles
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(width = clusterWidth * 0.54f, height = clusterHeight * 0.68f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "B",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (bPressed) Color(0xFF0A0B11) else ChalkText
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(width = clusterWidth * 0.54f, height = clusterHeight * 0.68f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = ChalkText
                )
            }
        }
    }
}

@Composable
fun ShoulderBumper(
    label: String,
    hapticsEnabled: Boolean,
    contentDesc: String,
    testTagName: String,
    onPressedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (pressed) palette.primary else palette.surfaceVariant,
        border = BorderStroke(1.dp, if (pressed) palette.primaryLight else palette.border),
        modifier = modifier
            .height(48.dp)
            .testTag(testTagName)
            .semantics { contentDescription = contentDesc }
            .pointerInput(hapticsEnabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val isDown = event.changes.any { it.pressed }
                        if (isDown != pressed) {
                            if (isDown && hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            pressed = isDown
                            onPressedChanged(isDown)
                        }
                    }
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (pressed) ChalkText else MutedSlate
            )
        }
    }
}

@Composable
fun CenterPillButton(
    label: String,
    hapticsEnabled: Boolean,
    contentDesc: String,
    testTagName: String,
    onPressedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalConsolePalette.current
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .height(48.dp)
            .testTag(testTagName)
            .semantics { contentDescription = contentDesc }
            .pointerInput(hapticsEnabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val isDown = event.changes.any { it.pressed }
                        if (isDown != pressed) {
                            if (isDown && hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            pressed = isDown
                            onPressedChanged(isDown)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(76.dp)
                .height(26.dp)
                .background(
                    color = if (pressed) palette.primary else palette.pillColor,
                    shape = RoundedCornerShape(999.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (pressed) ChalkText else MutedSlate
            )
        }
    }
}
