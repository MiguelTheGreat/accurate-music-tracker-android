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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.musictracker.app.sync.SyncPairingPayload
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SyncTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm")

internal fun isPrivateLanOrTailscaleHost(host: String): Boolean {
    val trimmed = host.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed.any {
            it == '/' || it == '?' || it == '#' || it == '@' || it == '\\' ||
                it.isWhitespace() || it.isISOControl()
        }
    ) {
        return false
    }

    val hasOpeningBracket = trimmed.startsWith("[")
    val hasClosingBracket = trimmed.endsWith("]")
    if (hasOpeningBracket != hasClosingBracket) return false
    val unwrapped = if (hasOpeningBracket) {
        trimmed.substring(1, trimmed.length - 1).lowercase(Locale.ROOT)
    } else {
        trimmed.lowercase(Locale.ROOT)
    }
    if (unwrapped.isEmpty()) return false

    if (unwrapped.contains(':')) {
        val ipv6 = if (unwrapped.startsWith("fe80:") && unwrapped.contains('%')) {
            val zoneIndex = unwrapped.indexOf('%')
            if (zoneIndex == unwrapped.lastIndex) return false
            unwrapped.substring(0, zoneIndex)
        } else {
            unwrapped
        }
        if (ipv6 == "::1") return true
        if (ipv6.count { it == ':' } < 2) return false
        if (!ipv6.all { it in '0'..'9' || it in 'a'..'f' || it == ':' }) return false
        val firstHextet = ipv6.substringBefore(':')
        if (firstHextet.length != 4) return false
        val firstGroup = firstHextet.toIntOrNull(16) ?: return false
        // IPv6 link-local (fe80::/10) or unique local (fc00::/7)
        return firstGroup in 0xfe80..0xfebf || firstGroup in 0xfc00..0xfdff
    }

    if (hasOpeningBracket) return false
    if (unwrapped == "localhost") return true

    val privateSuffixes = listOf(".local", ".lan", ".home", ".ts.net")
    val matchedSuffix = privateSuffixes.firstOrNull { unwrapped.endsWith(it) }
    if (matchedSuffix != null) {
        if (unwrapped.length <= matchedSuffix.length) return false
        if (unwrapped.startsWith(".") || unwrapped.endsWith(".") || unwrapped.contains("..")) return false
        val labels = unwrapped.split('.')
        return labels.all { label ->
            label.length in 1..63 &&
                !label.startsWith('-') &&
                !label.endsWith('-') &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        }
    }

    // IPv4 RFC1918, loopback, link-local, and Tailscale CGNAT (100.64.0.0/10)
    val octets = unwrapped.split('.')
    if (octets.size == 4) {
        if (octets.any { it.length !in 1..3 || !it.all { ch -> ch in '0'..'9' } }) return false
        val o0 = octets[0].toIntOrNull() ?: return false
        val o1 = octets[1].toIntOrNull() ?: return false
        val o2 = octets[2].toIntOrNull() ?: return false
        val o3 = octets[3].toIntOrNull() ?: return false
        if (o0 !in 0..255 || o1 !in 0..255 || o2 !in 0..255 || o3 !in 0..255) return false
        return when {
            o0 == 10 -> true
            o0 == 127 -> true
            o0 == 192 && o1 == 168 -> true
            o0 == 172 && o1 in 16..31 -> true
            o0 == 169 && o1 == 254 -> true
            o0 == 100 && o1 in 64..127 -> true
            else -> false
        }
    }
    return false
}

@Composable
fun DesktopSyncSheet(
    syncManager: AndroidDesktopSyncManager,
    onDismiss: () -> Unit,
    pendingPairingPayload: String? = null,
    onConsumePendingPairingPayload: () -> Unit = {}
) {
    val uiState by syncManager.uiState.collectAsStateWithLifecycle()
    val colors = LiquidGlassTheme.colors
    val scope = rememberCoroutineScope()

    var pairingInput by rememberSaveable { mutableStateOf("") }
    var manualEndpointInput by rememberSaveable { mutableStateOf("") }
    val parsedPendingPayload = remember(pendingPairingPayload) {
        pendingPairingPayload?.let { raw ->
            runCatching { SyncPairingPayload.decode(raw) }.getOrNull()
        }
    }

    com.musictracker.app.ui.components.glass.LiquidWaterModal(
        onDismiss = onDismiss,
        originPolicy = com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy.NAVBAR
    ) { requestDismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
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
                    onClick = requestDismiss
                )
            }

            if (pendingPairingPayload != null) {
                PendingDeepLinkPairingCard(
                    parsedPayload = parsedPendingPayload,
                    isBusy = uiState.isSyncing,
                    onConfirm = {
                        val raw = pendingPairingPayload
                        onConsumePendingPairingPayload()
                        scope.launch {
                            syncManager.pairAndSyncFromQr(raw)
                        }
                    },
                    onCancel = onConsumePendingPairingPayload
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
        LiquidGlassMetrics.RimWidthStandard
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
    val fresnelRim = remember(tintColor, accessibility.highContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(tintColor, tintColor))
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to tintColor.copy(alpha = 0.44f),
                    0.30f to tintColor.copy(alpha = 0.08f),
                    0.70f to tintColor.copy(alpha = 0.06f),
                    1.0f to tintColor.copy(alpha = 0.22f)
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
        LiquidGlassMetrics.RimWidthStandard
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
    val fresnelRim = remember(colors.isDark, accessibility.highContrast, colors.standardCardBorderHighContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(colors.standardCardBorderHighContrast, colors.standardCardBorderHighContrast))
        } else if (colors.isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.38f),
                    0.30f to Color.White.copy(alpha = 0.04f),
                    0.70f to Color.White.copy(alpha = 0.04f),
                    1.0f to Color.White.copy(alpha = 0.16f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.72f),
                    0.30f to Color.White.copy(alpha = 0.12f),
                    0.70f to Color.Black.copy(alpha = 0.05f),
                    1.0f to Color.White.copy(alpha = 0.34f)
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
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

@Composable
private fun PendingDeepLinkPairingCard(
    parsedPayload: SyncPairingPayload?,
    isBusy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val isLocalHost = parsedPayload?.let { isPrivateLanOrTailscaleHost(it.host) } ?: false
    val accent = if (parsedPayload == null || !isLocalHost) colors.accentRed else colors.accentBlue

    StandardMaterialCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("desktop_sync_pending_confirm_card"),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Confirm PC pairing",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )

            if (parsedPayload == null) {
                Text(
                    text = "The incoming sync link is invalid or incomplete. Cancel and scan a fresh QR code from Collecto PC.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            } else {
                Text(
                    text = "Pair and sync your listening history with:",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = parsedPayload.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.labelPrimary
                    )
                    Text(
                        text = "${parsedPayload.host}:${parsedPayload.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                }

                if (!isLocalHost) {
                    Text(
                        text = "Warning: This address is not on a private local Wi-Fi or Tailscale network. Only pair if you explicitly trust this host.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.accentRed,
                        modifier = Modifier.testTag("desktop_sync_non_lan_warning")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.standardCardElevatedFill)
                        .border(0.75.dp, colors.standardCardBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onCancel)
                        .testTag("desktop_sync_confirm_cancel"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.labelPrimary
                    )
                }

                if (parsedPayload != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.18f))
                            .border(0.75.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable(enabled = !isBusy, onClick = onConfirm)
                            .testTag("desktop_sync_confirm_pair"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Pair & Sync",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}

