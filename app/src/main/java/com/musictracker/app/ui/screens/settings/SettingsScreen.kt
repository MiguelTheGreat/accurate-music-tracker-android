package com.musictracker.app.ui.screens.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictracker.app.data.importer.ImportFormat
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.tracking.SystemPermissionHelper
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassBanner
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassSegmentedControl
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidGlassSwitch
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.navigation.TestTags
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val ExportTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    systemPermissionHelper: SystemPermissionHelper,
    onOpenAppearanceStudio: () -> Unit = {},
    incomingSyncPayload: String? = null,
    onConsumeIncomingSyncPayload: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resumeScope = androidx.compose.runtime.rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumeScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            viewModel.refreshSystemStatus()
            if (systemPermissionHelper.isNotificationAccessGranted()) {
                com.musictracker.app.tracking.MusicNotificationListenerService.ensureConnectedOrSync(context)
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onToggleWeeklyDigest(true)
        } else {
            viewModel.onWeeklyDigestPermissionDenied()
        }
    }

    val disconnectAlertPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onToggleDisconnectAlerts(true)
        } else {
            viewModel.onToggleDisconnectAlerts(false)
            viewModel.onWeeklyDigestPermissionDenied()
        }
    }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportJson { context.contentResolver.openOutputStream(uri) }
        }
    }

    val sqliteExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.exportSqliteBackup { context.contentResolver.openOutputStream(uri) }
        }
    }

    var pendingImportFormatName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var pendingDeepLinkSyncPayload by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var showImportFormatSheet by remember { mutableStateOf(false) }
    var showDesktopSyncSheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val desktopSyncManager = remember(context) {
        (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
            ?.appContainer
            ?.desktopSyncManager
    }

    androidx.compose.runtime.LaunchedEffect(incomingSyncPayload, desktopSyncManager) {
        val payload = incomingSyncPayload?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        // Security (S-1): Never auto-pair or upload listening history from a BROWSABLE deep link.
        // Open DesktopSyncSheet with an explicit confirmation prompt showing deviceName & host:port.
        pendingDeepLinkSyncPayload = payload
        showDesktopSyncSheet = true
        onConsumeIncomingSyncPayload()
    }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val format = pendingImportFormatName?.let { name ->
            runCatching { ImportFormat.valueOf(name) }.getOrNull()
        }
        pendingImportFormatName = null
        if (uri != null && format != null) {
            viewModel.importData(format) { context.contentResolver.openInputStream(uri) }
        }
    }

    SettingsScreenContent(
        uiState = uiState,
        onOpenNotificationAccess = {
            systemPermissionHelper.openNotificationListenerSettings(context)
        },
        onReconnectListener = {
            com.musictracker.app.tracking.MusicNotificationListenerService.forceRebind(context)
        },
        onOpenXiaomiAutostart = {
            systemPermissionHelper.openXiaomiAutostartSettings(context)
        },
        onOpenAppearanceStudio = onOpenAppearanceStudio,
        onOpenDesktopSync = { showDesktopSyncSheet = true },
        onBatteryOptimizationClick = {
            if (uiState.isIgnoringBatteryOptimizations) {
                systemPermissionHelper.openBatteryOptimizationSettings(context)
            } else {
                systemPermissionHelper.requestBatteryOptimizationExemption(context)
            }
        },
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onToggleAppAllowed = viewModel::onToggleAppAllowed,
        onExportJsonClick = {
            val timestamp = ExportTimestampFormatter.format(
                Instant.now().atZone(ZoneId.systemDefault())
            )
            try {
                jsonExportLauncher.launch("collecto-export-$timestamp.json")
            } catch (_: ActivityNotFoundException) {
                viewModel.reportExportError(
                    ExportFormat.JSON,
                    "No file manager available to save export"
                )
            }
        },
        onExportSqliteClick = {
            val timestamp = ExportTimestampFormatter.format(
                Instant.now().atZone(ZoneId.systemDefault())
            )
            try {
                sqliteExportLauncher.launch("collecto-backup-$timestamp.db")
            } catch (_: ActivityNotFoundException) {
                viewModel.reportExportError(
                    ExportFormat.SQLITE,
                    "No file manager available to save export"
                )
            }
        },
        onDismissExportFeedback = viewModel::clearExportFeedback,
        onImportClick = { showImportFormatSheet = true },
        onDismissImportFeedback = viewModel::clearImportFeedback,
        onToggleReduceTransparency = viewModel::onToggleReduceTransparency,
        onToggleOnlineArtwork = viewModel::onToggleOnlineArtwork,
        onCleanLibraryClick = viewModel::cleanAndRenormalizeLibrary,
        onSelectThemeMode = viewModel::onSelectThemeMode,
        onToggleWeeklyDigest = { enabled ->
            if (!enabled) {
                viewModel.onToggleWeeklyDigest(false)
            } else if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.onToggleWeeklyDigest(true)
            }
        },
        onDismissWeeklyDigestPermissionBanner = viewModel::dismissWeeklyDigestPermissionBanner,
        onToggleDisconnectAlerts = { enabled ->
            if (!enabled) {
                viewModel.onToggleDisconnectAlerts(false)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                disconnectAlertPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.onToggleDisconnectAlerts(true)
            }
        },
        onRefreshArtworkCache = {
            viewModel.refreshArtworkCache(
                onBeforeClear = {
                    @OptIn(coil.annotation.ExperimentalCoilApi::class)
                    runCatching {
                        val loader = coil.Coil.imageLoader(context)
                        loader.memoryCache?.clear()
                        loader.diskCache?.clear()
                    }
                }
            )
        },
        modifier = modifier
    )

    if (showImportFormatSheet) {
        ImportFormatSheet(
            onDismiss = { showImportFormatSheet = false },
            onSelectFormat = { format ->
                showImportFormatSheet = false
                pendingImportFormatName = format.name
                val mimeTypes = when (format) {
                    ImportFormat.LASTFM_CSV -> arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")
                    ImportFormat.COLLECTO_JSON,
                    ImportFormat.LASTFM_JSON,
                    ImportFormat.SPOTIFY_EXTENDED_JSON -> arrayOf("application/json", "text/plain", "*/*")
                }
                try {
                    importDocumentLauncher.launch(mimeTypes)
                } catch (_: ActivityNotFoundException) {
                    pendingImportFormatName = null
                    viewModel.reportImportError(
                        format,
                        "No file manager available to open import file"
                    )
                }
            }
        )
    }

    if ((showDesktopSyncSheet || pendingDeepLinkSyncPayload != null) && desktopSyncManager != null) {
        DesktopSyncSheet(
            syncManager = desktopSyncManager,
            pendingPairingPayload = pendingDeepLinkSyncPayload,
            onConsumePendingPairingPayload = { pendingDeepLinkSyncPayload = null },
            onDismiss = {
                pendingDeepLinkSyncPayload = null
                showDesktopSyncSheet = false
            }
        )
    }
}

@Composable
fun SettingsScreenContent(
    uiState: SettingsUiState,
    onOpenNotificationAccess: () -> Unit,
    onBatteryOptimizationClick: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleAppAllowed: (packageName: String, allowed: Boolean) -> Unit,
    onExportJsonClick: () -> Unit,
    onReconnectListener: () -> Unit = {},
    onOpenXiaomiAutostart: () -> Unit = {},
    onOpenAppearanceStudio: () -> Unit = {},
    onExportSqliteClick: () -> Unit,
    onDismissExportFeedback: () -> Unit,
    onToggleReduceTransparency: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onToggleOnlineArtwork: (Boolean) -> Unit = {},
    onCleanLibraryClick: () -> Unit = {},
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    onImportClick: () -> Unit = {},
    onDismissImportFeedback: () -> Unit = {},
    onToggleWeeklyDigest: (Boolean) -> Unit = {},
    onDismissWeeklyDigestPermissionBanner: () -> Unit = {},
    onToggleDisconnectAlerts: (Boolean) -> Unit = {},
    onRefreshArtworkCache: () -> Unit = {},
    onOpenDesktopSync: () -> Unit = {}
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = statusBarTop + 16.dp,
            bottom = navBarBottom + 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "settings_header") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.labelPrimary
            )
        }

        if (uiState.weeklyDigestPermissionDenied) {
            item(key = "settings_weekly_digest_permission_banner") {
                LiquidGlassBanner(
                    title = "Notifications Disabled",
                    subtitle = "Enable notifications for Collecto in system settings to receive Disconnect Alerts and your Sunday Weekly Digest.",
                    onDismiss = onDismissWeeklyDigestPermissionBanner,
                    dismissContentDescription = "Dismiss notification permission banner",
                    modifier = Modifier.testTag("settings_weekly_digest_permission_banner")
                )
            }
        }

        // Export Feedback Banner (floating Regular glass when Success or Error)
        val exportState = uiState.exportState
        if (exportState is ExportUiState.Success || exportState is ExportUiState.Error) {
            item(key = "settings_export_feedback") {
                val isError = exportState is ExportUiState.Error
                val title = if (isError) "Export Failed" else "Export Complete"
                val message = when (exportState) {
                    is ExportUiState.Success -> exportState.message
                    is ExportUiState.Error -> exportState.message
                    else -> ""
                }
                LiquidGlassBanner(
                    title = title,
                    subtitle = message,
                    onDismiss = onDismissExportFeedback,
                    dismissContentDescription = "Dismiss export feedback",
                    isError = isError,
                    modifier = Modifier.testTag(TestTags.SETTINGS_EXPORT_FEEDBACK)
                )
            }
        }

        // Import Feedback Banner (floating Regular glass when Success or Error)
        val importState = uiState.importState
        if (importState is ImportUiState.Success || importState is ImportUiState.Error) {
            item(key = "settings_import_feedback") {
                val isError = importState is ImportUiState.Error
                val title = if (isError) "Import Failed" else "Import Complete"
                val message = when (importState) {
                    is ImportUiState.Success -> importState.message
                    is ImportUiState.Error -> importState.message
                    else -> ""
                }
                LiquidGlassBanner(
                    title = title,
                    subtitle = message,
                    onDismiss = onDismissImportFeedback,
                    dismissContentDescription = "Dismiss import feedback",
                    isError = isError,
                    modifier = Modifier.testTag("settings_import_feedback")
                )
            }
        }

        // Section 1: Appearance (top of Settings so users see Appearance Studio immediately)
        item(key = "settings_appearance_section") {
            SettingsSectionTitle(text = "Appearance")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Theme Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Follow your system theme or force Light, Dark, or AMOLED Black.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    LiquidGlassSegmentedControl(
                        options = listOf(
                            ThemeMode.SYSTEM,
                            ThemeMode.LIGHT,
                            ThemeMode.DARK,
                            ThemeMode.AMOLED
                        ),
                        selectedOption = uiState.themeMode,
                        onOptionSelected = onSelectThemeMode,
                        labelProvider = { mode ->
                            when (mode) {
                                ThemeMode.SYSTEM -> "System"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                                ThemeMode.AMOLED -> "AMOLED"
                            }
                        },
                        testTagProvider = TestTags::settingsThemeMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.SETTINGS_THEME_CONTROL)
                    )

                    HorizontalDivider(
                        color = colors.standardCardBorder,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Appearance Studio",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.labelPrimary
                            )
                            Text(
                                text = "Customize accent colors, Artwork Aura, card surfaces, typography, and Home layout.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.labelSecondary
                            )
                        }
                        LiquidGlassButton(
                            onClick = onOpenAppearanceStudio,
                            variant = LiquidGlassVariant.Prominent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_appearance_studio_btn")
                        ) {
                            Text(
                                text = "Open Appearance Studio",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onProminent
                            )
                        }
                    }
                }
            }
        }

        item(key = "settings_widgets") {
            WidgetSettingsCard()
        }

        // Section 2: Tracking Permissions
        item(key = "settings_permissions_section") {
            SettingsSectionTitle(text = "Tracking Permissions")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                val isTrackingLive = uiState.isNotificationAccessGranted && uiState.isListenerConnected
                PermissionRow(
                    title = "Notification Access",
                    description = "Reads active Android media sessions locally without root or Accessibility Services.",
                    statusText = when {
                        !uiState.isNotificationAccessGranted -> "Not Granted"
                        uiState.isListenerConnected -> "Active"
                        else -> "Disconnected (Tap Reconnect)"
                    },
                    statusPositive = isTrackingLive,
                    statusTestTag = TestTags.SETTINGS_NOTIF_STATUS,
                    buttonLabel = when {
                        !uiState.isNotificationAccessGranted -> "Grant Access"
                        uiState.isListenerConnected -> "Manage"
                        else -> "Reconnect"
                    },
                    buttonTestTag = TestTags.SETTINGS_NOTIF_BTN,
                    onButtonClick = if (uiState.isNotificationAccessGranted && !uiState.isListenerConnected) {
                        onReconnectListener
                    } else {
                        onOpenNotificationAccess
                    }
                )

                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                PermissionRow(
                    title = "Battery Optimization",
                    description = if (!uiState.isIgnoringBatteryOptimizations) {
                        "Set Battery to Unrestricted so your phone's Sleeping Apps / background cleaner doesn't pause tracking after idle days."
                    } else {
                        "Allow unrestricted background execution so the session listener stays alive."
                    },
                    statusText = if (uiState.isIgnoringBatteryOptimizations) {
                        "Unrestricted"
                    } else {
                        "Optimized (May Interrupt Tracking)"
                    },
                    statusPositive = uiState.isIgnoringBatteryOptimizations,
                    statusTestTag = TestTags.SETTINGS_BATTERY_STATUS,
                    buttonLabel = if (uiState.isIgnoringBatteryOptimizations) "Manage" else "Exempt App",
                    buttonTestTag = TestTags.SETTINGS_BATTERY_BTN,
                    onButtonClick = onBatteryOptimizationClick
                )

                if (uiState.isXiaomiHyperOsDevice) {
                    HorizontalDivider(
                        color = colors.standardCardBorder,
                        modifier = Modifier.padding(vertical = 14.dp)
                    )

                    PermissionRow(
                        title = "HyperOS / MIUI Background",
                        description = "Enable Background autostart and set Battery to No restrictions so HyperOS doesn't stop tracking.",
                        statusText = "Recommended on Xiaomi / Poco / Redmi",
                        statusPositive = true,
                        statusTestTag = "settings_hyperos_status",
                        buttonLabel = "Open Autostart",
                        buttonTestTag = "settings_hyperos_btn",
                        onButtonClick = onOpenXiaomiAutostart
                    )
                }
            }
        }

        // Section: Sync with PC
        item(key = "settings_desktop_sync_section") {
            SettingsSectionTitle(text = "Sync with PC")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pair with Collecto on your PC over local Wi-Fi to merge listening history and view live PC playback.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                    LiquidGlassButton(
                        onClick = onOpenDesktopSync,
                        variant = LiquidGlassVariant.Regular,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_desktop_sync_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Computer,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Sync with PC",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Section 2: Data Ownership & SAF Export
        item(key = "settings_data_section") {
            SettingsSectionTitle(text = "Data Ownership")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Text(
                    text = "Export your entire local listening history anytime using Android's Storage Access Framework.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.labelSecondary
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isJsonExporting = exportState is ExportUiState.InProgress &&
                        exportState.format == ExportFormat.JSON
                    val isSqliteExporting = exportState is ExportUiState.InProgress &&
                        exportState.format == ExportFormat.SQLITE

                    LiquidGlassButton(
                        onClick = onExportJsonClick,
                        enabled = !uiState.isExporting,
                        variant = LiquidGlassVariant.Prominent,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TestTags.SETTINGS_EXPORT_JSON_BTN)
                    ) {
                        if (isJsonExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.onProminent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Export JSON",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    LiquidGlassButton(
                        onClick = onExportSqliteClick,
                        enabled = !uiState.isExporting,
                        variant = LiquidGlassVariant.Regular,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TestTags.SETTINGS_EXPORT_SQLITE_BTN)
                    ) {
                        if (isSqliteExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.labelPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "SQLite Backup",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                LiquidGlassButton(
                    onClick = onImportClick,
                    enabled = !uiState.isImporting && !uiState.isExporting && !uiState.isCleaningLibrary,
                    variant = LiquidGlassVariant.Regular,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_import_btn")
                ) {
                    if (uiState.isImporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.labelPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = if (uiState.isImporting) {
                            "Importing History..."
                        } else {
                            "Import & Restore"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                Text(
                    text = "Remove recorded streaming ads and merge duplicate tracks or artists using preserved raw metadata.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                LiquidGlassButton(
                    onClick = onCleanLibraryClick,
                    enabled = !uiState.isCleaningLibrary && !uiState.isExporting,
                    variant = LiquidGlassVariant.Regular,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SETTINGS_CLEAN_LIBRARY_BTN)
                ) {
                    if (uiState.isCleaningLibrary) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.labelPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = if (uiState.isCleaningLibrary) {
                            "Cleaning Library..."
                        } else {
                            "Clean & Re-normalize Library"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                uiState.libraryCleanupFeedback?.let { feedback ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = feedback,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accentGreen,
                        modifier = Modifier.testTag(TestTags.SETTINGS_CLEAN_LIBRARY_FEEDBACK)
                    )
                }
            }
        }

        // Section 4: Accessibility
        item(key = "settings_accessibility_section") {
            SettingsSectionTitle(text = "Accessibility")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Reduce Transparency",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Use higher-opacity frosted chrome with blur disabled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    LiquidGlassSwitch(
                        checked = uiState.reduceTransparencyEnabled,
                        onCheckedChange = onToggleReduceTransparency,
                        modifier = Modifier.testTag(TestTags.SETTINGS_REDUCE_TRANSPARENCY_SWITCH)
                    )
                }

                if (accessibility.highContrast || accessibility.reduceMotion) {
                    HorizontalDivider(
                        color = colors.standardCardBorder,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    val activeModes = buildList {
                        if (accessibility.highContrast) add("High Contrast")
                        if (accessibility.reduceMotion) add("Reduced Motion")
                    }.joinToString(" · ")
                    Text(
                        text = "System modes active: $activeModes",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary
                    )
                }
            }
        }

        // Section 4: Artwork & Artist Photos
        item(key = "settings_artwork_section") {
            SettingsSectionTitle(text = "Artwork & Photos")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Online Artwork & Artist Photos",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Fetch artist photos and missing album art online, then cache locally for offline use.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    LiquidGlassSwitch(
                        checked = uiState.onlineArtworkEnabled,
                        onCheckedChange = onToggleOnlineArtwork,
                        modifier = Modifier.testTag("settings_online_artwork_switch")
                    )
                }

                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Refresh Artwork Cache",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = uiState.artworkCacheFeedback
                                ?: "Clear saved covers and re-fetch clean artwork if any tracks show wrong or missing images.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.artworkCacheFeedback != null) colors.accentBlue else colors.labelSecondary
                        )
                    }
                    LiquidGlassButton(
                        onClick = onRefreshArtworkCache,
                        enabled = !uiState.isRefreshingArtworkCache,
                        modifier = Modifier.testTag("settings_refresh_artwork_cache_btn")
                    ) {
                        Text(
                            text = if (uiState.isRefreshingArtworkCache) "Clearing…" else "Refresh",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.labelPrimary
                        )
                    }
                }
            }
        }

        // Section 5: Notifications
        item(key = "settings_notifications_section") {
            SettingsSectionTitle(text = "Notifications")
            Spacer(modifier = Modifier.height(8.dp))
            StandardMaterialCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Weekly Digest",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Get a Sunday summary of your week's listening time and #1 artist.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    LiquidGlassSwitch(
                        checked = uiState.weeklyDigestEnabled,
                        onCheckedChange = onToggleWeeklyDigest,
                        modifier = Modifier.testTag("settings_weekly_digest_switch")
                    )
                }

                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(vertical = 14.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Disconnect Alerts",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Notify you if your phone pauses background tracking or turns off Notification Access.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    LiquidGlassSwitch(
                        checked = uiState.disconnectAlertsEnabled,
                        onCheckedChange = onToggleDisconnectAlerts,
                        modifier = Modifier.testTag("settings_disconnect_alerts_switch")
                    )
                }
            }
        }

        // Section 6: App Allowlist Manager
        item(key = "settings_allowlist_header") {
            SettingsSectionTitle(text = "App Allowlist")
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 0.8.dp,
                        color = colors.standardCardBorder,
                        shape = LiquidGlassShapes.Capsule
                    )
                    .testTag(TestTags.SETTINGS_ALLOWLIST_SEARCH),
                placeholder = {
                    Text(
                        text = "Search installed apps",
                        color = colors.labelTertiary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.labelSecondary
                    )
                },
                singleLine = true,
                shape = LiquidGlassShapes.Capsule,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.standardCardFill,
                    unfocusedContainerColor = colors.standardCardFill,
                    focusedBorderColor = colors.accentBlue,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = colors.labelPrimary,
                    unfocusedTextColor = colors.labelPrimary
                )
            )
        }

        if (uiState.isLoadingApps) {
            item(key = "settings_allowlist_loading") {
                StandardMaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Loading installed apps...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelSecondary
                        )
                    }
                }
            }
        } else if (uiState.filteredApps.isEmpty()) {
            item(key = "settings_allowlist_empty") {
                StandardMaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (uiState.searchQuery.isBlank()) {
                            "No launchable apps found."
                        } else {
                            "No matching apps for \"${uiState.searchQuery}\""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelSecondary
                    )
                }
            }
        } else {
            items(
                items = uiState.filteredApps,
                key = { it.packageName }
            ) { app ->
                AllowlistAppRow(
                    app = app,
                    onToggle = { allowed -> onToggleAppAllowed(app.packageName, allowed) }
                )
            }
        }

        item(key = "settings_version_footer") {
            SettingsVersionFooter()
        }
    }
}

@Composable
private fun SettingsVersionFooter() {
    val colors = LiquidGlassTheme.colors
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var tapCount by remember { mutableStateOf(0) }
    var showLinerNotes by remember { mutableStateOf(false) }
    var lifetimeMs by remember { mutableStateOf(0L) }
    var lifetimePlays by remember { mutableStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                tapCount += 1
                if (tapCount >= 7) {
                    tapCount = 0
                    val container = (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)?.appContainer
                    scope.launch {
                        container?.socialAndSecretsPreferencesStore?.unlockSecret(
                            com.musictracker.app.domain.model.SecretTrophyType.LINER_NOTES_ARCHIVIST.name
                        )
                        val summary = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val flow = container?.listeningRepository?.observeSummary(0L)
                                    ?: kotlinx.coroutines.flow.flowOf(com.musictracker.app.domain.model.ListeningSummary())
                                flow.first()
                            }.getOrNull()
                        }
                        lifetimeMs = summary?.totalListenedMs ?: 0L
                        lifetimePlays = summary?.playCount ?: 0
                        showLinerNotes = true
                    }
                }
            }
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Collecto 6.1.0",
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelTertiary
        )
    }

    if (showLinerNotes) {
        com.musictracker.app.ui.eastereggs.LinerNotesSheet(
            totalListenedMs = lifetimeMs,
            totalPlays = lifetimePlays,
            onDismiss = { showLinerNotes = false }
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    statusText: String,
    statusPositive: Boolean,
    statusTestTag: String,
    buttonLabel: String,
    buttonTestTag: String,
    onButtonClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val statusColor = if (statusPositive) colors.accentGreen else colors.accentAmber

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.labelPrimary
            )
            Box(
                modifier = Modifier
                    .testTag(statusTestTag)
                    .semantics(mergeDescendants = true) {}
                    .clip(LiquidGlassShapes.Capsule)
                    .background(statusColor.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    maxLines = 1
                )
            }
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelSecondary
        )
        LiquidGlassButton(
            onClick = onButtonClick,
            variant = if (statusPositive) LiquidGlassVariant.Regular else LiquidGlassVariant.Prominent,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.testTag(buttonTestTag)
        ) {
            Text(
                text = buttonLabel,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun AllowlistAppRow(
    app: AllowlistAppItem,
    onToggle: (Boolean) -> Unit
) {
    val colors = LiquidGlassTheme.colors

    StandardMaterialCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = LiquidGlassMetrics.MinRowHeight - 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (app.isDefaultMusicApp) {
                        Box(
                            modifier = Modifier
                                .clip(LiquidGlassShapes.Capsule)
                                .background(colors.accentBlue.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Music App",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentBlue
                            )
                        }
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            LiquidGlassSwitch(
                checked = app.isAllowed,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag(TestTags.settingsAllowlistSwitch(app.packageName))
            )
        }
    }
}

@Composable
private fun SettingsSectionTitle(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = LiquidGlassTheme.colors.labelPrimary,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportFormatSheet(
    onDismiss: () -> Unit,
    onSelectFormat: (ImportFormat) -> Unit
) {
    val colors = LiquidGlassTheme.colors

    com.musictracker.app.ui.components.glass.LiquidWaterModal(
        onDismiss = onDismiss,
        originPolicy = com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy.NAVBAR
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Import & Restore History",
                style = MaterialTheme.typography.titleLarge,
                color = colors.labelPrimary
            )
            Text(
                text = "Choose a format to merge into your local Collecto library. Duplicate listens within 5 seconds are automatically skipped.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.labelSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))

            ImportFormatOption(
                title = "Collecto JSON Backup",
                subtitle = "Restore tracks & listens exported from Collecto",
                variant = LiquidGlassVariant.Prominent,
                onClick = { onSelectFormat(ImportFormat.COLLECTO_JSON) }
            )
            ImportFormatOption(
                title = "Spotify Extended History (JSON)",
                subtitle = "Streaming_History_Audio_*.json / endsong_*.json",
                variant = LiquidGlassVariant.Regular,
                onClick = { onSelectFormat(ImportFormat.SPOTIFY_EXTENDED_JSON) }
            )
            ImportFormatOption(
                title = "Last.fm Scrobbles (CSV)",
                subtitle = "Standard Last.fm CSV export (artist, album, track, date)",
                variant = LiquidGlassVariant.Regular,
                onClick = { onSelectFormat(ImportFormat.LASTFM_CSV) }
            )
            ImportFormatOption(
                title = "Last.fm Scrobbles (JSON)",
                subtitle = "Last.fm API recenttracks or JSON array export",
                variant = LiquidGlassVariant.Regular,
                onClick = { onSelectFormat(ImportFormat.LASTFM_JSON) }
            )
        }
    }
}

@Composable
private fun ImportFormatOption(
    title: String,
    subtitle: String,
    variant: LiquidGlassVariant,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val titleColor = if (variant == LiquidGlassVariant.Prominent) colors.onProminent else colors.labelPrimary
    val subtitleColor = if (variant == LiquidGlassVariant.Prominent) {
        colors.onProminent.copy(alpha = 0.8f)
    } else {
        colors.labelSecondary
    }

    LiquidGlassButton(
        onClick = onClick,
        variant = variant,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
