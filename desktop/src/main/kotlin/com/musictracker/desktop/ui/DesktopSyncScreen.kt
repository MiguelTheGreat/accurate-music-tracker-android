package com.musictracker.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.musictracker.desktop.data.DesktopSyncPeer
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun DesktopSyncScreen(
    controller: DesktopTrackingController,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val syncStatus by controller.syncStatus.collectAsState()
    val dataVersion by controller.database.dataVersion.collectAsState()
    val peers = remember(dataVersion) { controller.database.getSyncPeers() }

    val pairingPayload = remember(syncStatus.localIp, syncStatus.boundPort) {
        controller.currentPairingPayload()
    }
    val qrUri = remember(pairingPayload) { pairingPayload.toQrUri() }
    val pasteableCode = remember(pairingPayload) { pairingPayload.toPasteableCode() }

    var copiedFeedback by remember { mutableStateOf(false) }
    var manualCodeInput by remember { mutableStateOf("") }
    var manualHostOverride by remember { mutableStateOf("") }
    var pairingMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "LAN Sync",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.labelPrimary
                    )
                    Text(
                        text = syncStatus.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelTertiary
                    )
                }

                Button(
                    onClick = { controller.syncNow() },
                    enabled = !syncStatus.isSyncing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent
                    )
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (syncStatus.isSyncing) "Syncing…" else "Sync Now")
                }
            }
        }

        item {
            DesktopGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                variant = DesktopGlassVariant.REGULAR
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QrCodeCanvas(
                        content = qrUri,
                        modifier = Modifier
                            .size(196.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Pair with Collecto Android",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Scan this QR code from Collecto on your phone over the same Wi-Fi network, or copy the pairing code below. All sync traffic is end-to-end encrypted on your local network.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (syncStatus.serverRunning) colors.accentGreen else colors.accentAmber)
                            )
                            Text(
                                text = "Local Address: ${syncStatus.localIp}:${syncStatus.boundPort}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = colors.labelPrimary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.standardCardFill)
                                .border(1.dp, colors.standardCardBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = pasteableCode,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colors.labelSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        Toolkit.getDefaultToolkit().systemClipboard
                                            .setContents(StringSelection(pasteableCode), null)
                                        copiedFeedback = true
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (copiedFeedback) "Copied" else "Copy Code")
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.standardCardFill)
                    .border(1.dp, colors.standardCardBorder, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add Device Manually",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                OutlinedTextField(
                    value = manualCodeInput,
                    onValueChange = { manualCodeInput = it },
                    label = { Text("Pairing Code (COLLECTO-CODE1:… or COLLECTO-SYNC1:…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualHostOverride,
                        onValueChange = { manualHostOverride = it },
                        label = { Text("Optional Manual IP:Port (e.g. 192.168.1.42:8765)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val res = controller.pairFromInput(
                                rawCode = manualCodeInput,
                                manualHostPort = manualHostOverride.takeIf { it.isNotBlank() }
                            )
                            res.onSuccess { peer ->
                                pairingMessage = "Paired with ${peer.deviceName} (${peer.host}:${peer.port})"
                                manualCodeInput = ""
                                manualHostOverride = ""
                            }.onFailure { err ->
                                pairingMessage = "Pairing failed: ${err.message}"
                            }
                        },
                        enabled = manualCodeInput.isNotBlank()
                    ) {
                        Text("Pair Device")
                    }
                }
                if (pairingMessage != null) {
                    Text(
                        text = pairingMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                }
            }
        }

        item {
            Text(
                text = "Paired Devices (${peers.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
        }

        if (peers.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.standardCardFill)
                        .border(1.dp, colors.standardCardBorder, RoundedCornerShape(16.dp))
                        .padding(22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No paired devices yet. Scan the QR code above on Collecto Android to start syncing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelSecondary
                    )
                }
            }
        } else {
            items(peers, key = { it.deviceId }) { peer ->
                PairedPeerRow(
                    peer = peer,
                    onRemove = { controller.removePeer(peer.deviceId) }
                )
            }
        }
    }
}

@Composable
private fun QrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier
) {
    val matrix: BitMatrix? = remember(content) {
        runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull()
    }

    Canvas(modifier = modifier) {
        val m = matrix ?: return@Canvas
        val cols = m.width
        val rows = m.height
        if (cols <= 0 || rows <= 0) return@Canvas
        val cellW = size.width / cols
        val cellH = size.height / rows
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                if (m[x, y]) {
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(x * cellW, y * cellH),
                        size = Size(cellW + 0.5f, cellH + 0.5f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PairedPeerRow(
    peer: DesktopSyncPeer,
    onRemove: () -> Unit
) {
    val colors = DesktopTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.standardCardFill)
            .border(1.dp, colors.standardCardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Devices,
            contentDescription = null,
            tint = colors.accent
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = peer.deviceName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
            val endpoint = "${peer.manualHostOverride ?: peer.host}:${peer.manualPortOverride ?: peer.port}"
            Text(
                text = "$endpoint • Last synced: ${formatShortTimestamp(peer.lastSyncedAtEpoch)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.labelSecondary
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = "Remove device",
                tint = colors.accentRed
            )
        }
    }
}
