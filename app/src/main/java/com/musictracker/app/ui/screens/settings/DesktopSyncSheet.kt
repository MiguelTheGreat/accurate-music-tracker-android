package com.musictracker.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictracker.app.data.db.SyncPeerEntity
import com.musictracker.app.data.sync.AndroidDesktopSyncManager
import com.musictracker.app.data.sync.toPeerConfig
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SyncTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopSyncSheet(
    syncManager: AndroidDesktopSyncManager,
    onDismiss: () -> Unit
) {
    val uiState by syncManager.uiState.collectAsStateWithLifecycle()
    val colors = LiquidGlassTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var pairingInput by remember { mutableStateOf("") }
    var manualEndpointInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null
    ) {
        LiquidGlassSheet(isExpanded = true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Sync with PC",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Pair over local Wi-Fi to merge PC and phone listening history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    SheetCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close PC sync sheet",
                        onClick = onDismiss
                    )
                }

                uiState.errorMessage?.let { error ->
                    SyncFeedbackCard(
                        message = error,
                        accentColor = colors.accentRed,
                        onDismiss = syncManager::clearMessages
                    )
                }

                uiState.statusMessage?.let { status ->
                    SyncFeedbackCard(
                        message = status,
                        accentColor = colors.accentGreen,
                        onDismiss = syncManager::clearMessages
                    )
                }

                StandardMaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Pair a PC",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Paste a COLLECTO-SYNC1: URI or COLLECTO-CODE1: pairing code from Collecto PC.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )

                        OutlinedTextField(
                            value = pairingInput,
                            onValueChange = { pairingInput = it },
                            placeholder = {
                                Text(
                                    text = "COLLECTO-CODE1:... or COLLECTO-SYNC1:...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = false,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accentBlue,
                                unfocusedBorderColor = colors.standardCardBorder,
                                focusedTextColor = colors.labelPrimary,
                                unfocusedTextColor = colors.labelPrimary,
                                cursorColor = colors.accentBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("desktop_sync_pairing_input")
                        )

                        OutlinedTextField(
                            value = manualEndpointInput,
                            onValueChange = { manualEndpointInput = it },
                            label = {
                                Text(
                                    text = "Manual IP:port (optional)",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "192.168.1.42:8765",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelTertiary
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accentBlue,
                                unfocusedBorderColor = colors.standardCardBorder,
                                focusedTextColor = colors.labelPrimary,
                                unfocusedTextColor = colors.labelPrimary,
                                cursorColor = colors.accentBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("desktop_sync_manual_endpoint_input")
                        )

                        SheetCapsuleButton(
                            label = "Pair PC",
                            icon = Icons.Rounded.Link,
                            prominent = true,
                            enabled = pairingInput.isNotBlank() && !uiState.isSyncing,
                            onClick = {
                                val raw = pairingInput
                                val manual = manualEndpointInput
                                scope.launch {
                                    val result = syncManager.pairFromInput(raw, manual)
                                    if (result.isSuccess) {
                                        pairingInput = ""
                                        manualEndpointInput = ""
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("desktop_sync_pair_btn")
                        )
                    }
                }

                if (uiState.pairedPeers.isNotEmpty()) {
                    Text(
                        text = "Paired PCs",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.labelPrimary
                    )

                    uiState.pairedPeers.forEach { peer ->
                        PairedPeerCard(
                            peer = peer,
                            isSyncing = uiState.isSyncing,
                            onSyncNow = {
                                scope.launch { syncManager.syncPeer(peer.deviceId) }
                            },
                            onToggleAutoSync = { enabled ->
                                scope.launch { syncManager.setAutoSyncOnWifi(peer.deviceId, enabled) }
                            },
                            onSaveManualEndpoint = { endpoint ->
                                scope.launch { syncManager.updateManualEndpoint(peer.deviceId, endpoint) }
                            },
                            onUnpair = {
                                scope.launch { syncManager.unpairPeer(peer.deviceId) }
                            }
                        )
                    }
                } else {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Text(
                            text = "No PCs paired yet. Open Collecto on your PC and copy its pairing code to get started.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedPeerCard(
    peer: SyncPeerEntity,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onSaveManualEndpoint: (String?) -> Unit,
    onUnpair: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val config = peer.toPeerConfig()
    val effectiveAddress = "${config.effectiveHost}:${config.effectivePort}"
    val lastSyncedLabel = remember(peer.lastSyncedAtEpoch) {
        if (peer.lastSyncedAtEpoch <= 0L) {
            "Never synced"
        } else {
            val formatted = SyncTimeFormatter.format(
                Instant.ofEpochMilli(peer.lastSyncedAtEpoch).atZone(ZoneId.systemDefault())
            )
            "Last synced $formatted"
        }
    }

    var editingEndpoint by remember(peer.deviceId) { mutableStateOf(false) }
    var endpointDraft by remember(peer.deviceId, peer.manualHostOverride, peer.manualPortOverride) {
        mutableStateOf(
            if (!peer.manualHostOverride.isNullOrBlank() && peer.manualPortOverride != null) {
                "${peer.manualHostOverride}:${peer.manualPortOverride}"
            } else {
                ""
            }
        )
    }

    StandardMaterialCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .syncColorTintedGlass(colors.accentBlue, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Computer,
                        contentDescription = null,
                        tint = colors.accentBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = peer.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$effectiveAddress • $lastSyncedLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                SheetCircleIconButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = "Edit IP:port for ${peer.deviceName}",
                    onClick = { editingEndpoint = !editingEndpoint }
                )

                SheetCircleIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "Unpair ${peer.deviceName}",
                    tint = colors.accentRed,
                    onClick = onUnpair
                )
            }

            if (editingEndpoint) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = endpointDraft,
                        onValueChange = { endpointDraft = it },
                        placeholder = {
                            Text(
                                text = "IP:port (leave blank to clear)",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.labelTertiary
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentBlue,
                            unfocusedBorderColor = colors.standardCardBorder,
                            focusedTextColor = colors.labelPrimary,
                            unfocusedTextColor = colors.labelPrimary,
                            cursorColor = colors.accentBlue
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    SheetCapsuleButton(
                        label = "Save",
                        icon = null,
                        prominent = false,
                        enabled = !isSyncing,
                        onClick = {
                            onSaveManualEndpoint(endpointDraft.trim().takeIf { it.isNotEmpty() })
                            editingEndpoint = false
                        }
                    )
                }
            }

            HorizontalDivider(color = colors.standardCardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Auto-Sync on Wi-Fi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelPrimary
                    )
                    Text(
                        text = "Automatically merge listens when on the same network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                }
                Switch(
                    checked = peer.autoSyncOnWifi,
                    onCheckedChange = onToggleAutoSync,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onProminent,
                        checkedTrackColor = colors.accentBlue
                    )
                )
            }

            SheetCapsuleButton(
                label = if (isSyncing) "Syncing..." else "Sync Now",
                icon = if (isSyncing) null else Icons.Rounded.Sync,
                prominent = true,
                enabled = !isSyncing,
                loading = isSyncing,
                onClick = onSyncNow,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SyncFeedbackCard(
    message: String,
    accentColor: Color,
    onDismiss: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .syncColorTintedGlass(accentColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelPrimary,
            modifier = Modifier.weight(1f)
        )
        SheetCircleIconButton(
            icon = Icons.Rounded.Close,
            contentDescription = "Dismiss message",
            onClick = onDismiss
        )
    }
}

/**
 * Capsule button for use inside [LiquidGlassSheet]: 22% Color-Tinted Glass for prominent CTAs
 * and Lifted Nested Glass for secondary actions.
 */
@Composable
private fun SheetCapsuleButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    prominent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false
) {
    val colors = LiquidGlassTheme.colors
    val contentAlpha = if (enabled) 1f else 0.45f
    val contentColor = when {
        prominent -> (if (colors.isDark) Color.White else colors.accentBlue).copy(alpha = contentAlpha)
        else -> colors.labelPrimary.copy(alpha = contentAlpha)
    }
    val surfaceModifier = when {
        prominent -> Modifier.syncColorTintedGlass(
            tintColor = colors.accentBlue.copy(alpha = if (enabled) 1f else 0.45f),
            shape = CircleShape
        )
        else -> Modifier.syncLiftedNestedGlass(CircleShape)
    }

    Row(
        modifier = modifier
            .then(surfaceModifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
private fun Modifier.syncColorTintedGlass(
    tintColor: Color,
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        1.dp
    }

    if (accessibility.reduceTransparency) {
        val solidRim = if (accessibility.highContrast) tintColor else tintColor.copy(alpha = 0.55f)
        return this
            .clip(shape)
            .background(colors.standardCardElevatedFill)
            .background(tintColor.copy(alpha = if (colors.isDark) 0.24f else 0.16f))
            .border(width = borderWidth, color = solidRim, shape = shape)
    }

    val frostedBase = if (colors.isDark) Color(0x57141720) else Color(0x7AFFFFFF)
    val diagonalTint = remember(tintColor) {
        Brush.linearGradient(
            colors = listOf(
                tintColor.copy(alpha = 0.22f),
                tintColor.copy(alpha = 0.10f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
    val topSheen = remember(colors.isDark) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.22f),
                0.45f to Color.Transparent
            )
        )
    }
    val fresnelRim = remember(tintColor, colors.isDark, accessibility.highContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(tintColor, tintColor))
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = if (colors.isDark) 0.42f else 0.68f),
                    0.35f to tintColor.copy(alpha = if (colors.isDark) 0.52f else 0.46f),
                    0.72f to tintColor.copy(alpha = if (colors.isDark) 0.20f else 0.18f),
                    1.0f to tintColor.copy(alpha = if (colors.isDark) 0.42f else 0.36f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(frostedBase)
        .background(diagonalTint)
        .background(topSheen)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

@Composable
private fun Modifier.syncLiftedNestedGlass(
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        1.dp
    }

    if (accessibility.reduceTransparency) {
        val solidBorder = if (accessibility.highContrast) {
            colors.standardCardBorderHighContrast
        } else {
            colors.standardCardBorder
        }
        return this
            .clip(shape)
            .background(colors.standardCardElevatedFill)
            .border(width = borderWidth, color = solidBorder, shape = shape)
    }

    val liftedBase = if (colors.isDark) Color(0x40181C27) else Color(0x66FFFFFF)
    val liftOverlay = Color.White.copy(alpha = if (colors.isDark) 0.12f else 0.20f)
    val topSheen = remember(colors.isDark) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.26f),
                0.45f to Color.Transparent
            )
        )
    }
    val fresnelRim = remember(colors.isDark, accessibility.highContrast, colors.standardCardBorderHighContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(colors.standardCardBorderHighContrast, colors.standardCardBorderHighContrast))
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = if (colors.isDark) 0.32f else 0.72f),
                    0.45f to Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.26f),
                    1.0f to Color.White.copy(alpha = if (colors.isDark) 0.22f else 0.44f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(liftedBase)
        .background(liftOverlay)
        .background(topSheen)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}
