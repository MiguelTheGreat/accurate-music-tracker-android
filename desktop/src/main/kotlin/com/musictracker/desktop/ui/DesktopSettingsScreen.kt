package com.musictracker.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musictracker.desktop.data.DesktopThemeMode
import com.musictracker.desktop.tracking.BrowserMediaGuard
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
fun DesktopSettingsScreen(
    controller: DesktopTrackingController,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val prefs by controller.preferencesStore.preferences.collectAsState()
    var newAppInput by remember { mutableStateOf("") }
    var dataStatus by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.labelPrimary
            )
        }

        // 1. Tracking Sources & Browser Opt-in
        item {
            SettingsCard(title = "Tracking Sources") {
                SettingToggleRow(
                    title = "Track music in web browsers (opt-in)",
                    subtitle = "Allows Chrome, Edge, Firefox, Brave, and other browsers with strict artist & title filtering to ignore videos and podcasts.",
                    checked = prefs.browserTrackingEnabled,
                    onCheckedChange = { enabled ->
                        controller.preferencesStore.update { it.copy(browserTrackingEnabled = enabled) }
                    }
                )

                Text(
                    text = "Custom Allowlisted Apps",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                Text(
                    text = "Dedicated players (Spotify, Apple Music, TIDAL, foobar2000, MusicBee, VLC, AIMP, iTunes, Qobuz, Deezer) and installed music web apps are tracked automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelTertiary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newAppInput,
                        onValueChange = { newAppInput = it },
                        label = { Text("Add Windows App ID (AUMID or exe name)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    val canAdd = newAppInput.isNotBlank()
                    DesktopGlassSurface(
                        modifier = Modifier.clickable(enabled = canAdd) {
                            val trimmed = newAppInput.trim()
                            if (trimmed.isNotEmpty()) {
                                controller.preferencesStore.update { it.copy(allowedApps = it.allowedApps + trimmed) }
                                newAppInput = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        tintColor = if (canAdd) colors.accent else null
                    ) {
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (canAdd) colors.labelPrimary else colors.labelTertiary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }

                if (prefs.allowedApps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (app in prefs.allowedApps.sorted()) {
                            DesktopGlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${BrowserMediaGuard.friendlyAppName(app)} ($app)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.labelPrimary
                                    )
                                    IconButton(
                                        onClick = {
                                            controller.preferencesStore.update {
                                                it.copy(allowedApps = it.allowedApps - app)
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove app",
                                            tint = colors.labelSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Windows Startup, Tray & Mini-Widget
        item {
            SettingsCard(title = "Windows & Tray") {
                SettingToggleRow(
                    title = "Start Collecto on Windows sign-in",
                    subtitle = "Launches silently in the system tray when Windows starts.",
                    checked = prefs.startOnWindowsBoot,
                    onCheckedChange = { enabled ->
                        WindowsStartupHelper.setStartOnBoot(enabled)
                        controller.preferencesStore.update { it.copy(startOnWindowsBoot = enabled) }
                    }
                )
                SettingToggleRow(
                    title = "Minimize to system tray on close",
                    subtitle = "Keep tracking in the background when you close the main window.",
                    checked = prefs.minimizeToTray,
                    onCheckedChange = { enabled ->
                        controller.preferencesStore.update { it.copy(minimizeToTray = enabled) }
                    }
                )
                SettingToggleRow(
                    title = "Always-on-top Mini-Widget",
                    subtitle = "Show a compact floating Now Tracking bar on your desktop.",
                    checked = prefs.miniWidgetEnabled,
                    onCheckedChange = { enabled ->
                        controller.preferencesStore.update { it.copy(miniWidgetEnabled = enabled) }
                    }
                )
            }
        }

        // 3. Appearance: Theme + 6 Accent Swatches
        item {
            SettingsCard(title = "Appearance") {
                Text(
                    text = "Theme",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf(
                        DesktopThemeMode.SYSTEM to "System",
                        DesktopThemeMode.LIGHT to "Light",
                        DesktopThemeMode.DARK to "Dark",
                        DesktopThemeMode.AMOLED to "AMOLED"
                    )
                    for ((mode, label) in modes) {
                        val selected = prefs.themeMode == mode
                        DesktopGlassSurface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    controller.preferencesStore.update { it.copy(themeMode = mode) }
                                },
                            shape = RoundedCornerShape(10.dp),
                            tintColor = if (selected) colors.accent else null
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.accent else colors.labelSecondary
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Accent Color",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (swatch in DesktopAccentSwatches) {
                        val selected = prefs.accentHex == swatch.hex
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(swatch.hex))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) colors.labelPrimary else colors.standardCardBorder,
                                    shape = CircleShape
                                )
                                .clickable {
                                    controller.preferencesStore.update { it.copy(accentHex = swatch.hex) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = swatch.name,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Data Export, Import & Cleaner
        item {
            SettingsCard(title = "Library & Data") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DesktopGlassSurface(
                        modifier = Modifier.clickable {
                            val file = pickFile(save = true, title = "Export Collecto JSON", defaultName = "collecto-export.json")
                            if (file != null) {
                                val count = runCatching { controller.database.exportToJson(file) }
                                dataStatus = count.fold(
                                    onSuccess = { "Exported $it listen event(s) to ${file.name}" },
                                    onFailure = { "Export failed: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Export JSON",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }

                    DesktopGlassSurface(
                        modifier = Modifier.clickable {
                            val file = pickFile(save = true, title = "Export Collecto CSV", defaultName = "collecto-export.csv")
                            if (file != null) {
                                val count = runCatching { controller.database.exportToCsv(file) }
                                dataStatus = count.fold(
                                    onSuccess = { "Exported $it listen event(s) to ${file.name}" },
                                    onFailure = { "Export failed: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Export CSV",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }

                    DesktopGlassSurface(
                        modifier = Modifier.clickable {
                            val file = pickFile(save = false, title = "Import Collecto JSON", defaultName = null)
                            if (file != null) {
                                val res = runCatching {
                                    controller.database.importFromJson(file, prefs.deviceId)
                                }
                                dataStatus = res.fold(
                                    onSuccess = { "Imported $it listen event(s) from ${file.name}" },
                                    onFailure = { "Import failed: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Import JSON",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }

                    DesktopGlassSurface(
                        modifier = Modifier.clickable {
                            val result = controller.database.cleanInvalidOrDuplicateEvents()
                            dataStatus = if (result.hasChanges) {
                                "Cleaned ${result.removedAdEvents} invalid/duplicate event(s) and ${result.removedAdTracks} track(s)."
                            } else {
                                "Library is already clean — no invalid or duplicate records found."
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        tintColor = colors.accent
                    ) {
                        Text(
                            text = "Clean Library",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }

                if (dataStatus != null) {
                    Text(
                        text = dataStatus!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = DesktopTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.labelPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.labelTertiary
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun pickFile(save: Boolean, title: String, defaultName: String?): File? {
    return runCatching {
        val dialog = FileDialog(null as Frame?, title, if (save) FileDialog.SAVE else FileDialog.LOAD)
        if (defaultName != null) {
            dialog.file = defaultName
        }
        dialog.isVisible = true
        val dir = dialog.directory
        val file = dialog.file
        if (dir != null && file != null) File(dir, file) else null
    }.getOrNull()
}
