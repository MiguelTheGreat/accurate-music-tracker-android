package com.musictracker.app.ui.screens.settings

import androidx.compose.runtime.Immutable
import com.musictracker.app.data.importer.ImportFormat
import com.musictracker.app.data.preferences.ThemeMode

@Immutable
data class AllowlistAppItem(
    val packageName: String,
    val appName: String,
    val isAllowed: Boolean,
    val isDefaultMusicApp: Boolean
)

enum class ExportFormat {
    JSON,
    SQLITE
}

@Immutable
sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class InProgress(val format: ExportFormat) : ExportUiState
    data class Success(val format: ExportFormat, val message: String) : ExportUiState
    data class Error(val format: ExportFormat, val message: String) : ExportUiState
}

@Immutable
sealed interface ImportUiState {
    data object Idle : ImportUiState
    data class InProgress(val format: ImportFormat) : ImportUiState
    data class Success(val format: ImportFormat, val message: String) : ImportUiState
    data class Error(val format: ImportFormat, val message: String) : ImportUiState
}

@Immutable
data class SettingsUiState(
    val isNotificationAccessGranted: Boolean = false,
    val isListenerConnected: Boolean = true,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val isXiaomiHyperOsDevice: Boolean = false,
    val searchQuery: String = "",
    val filteredApps: List<AllowlistAppItem> = emptyList(),
    val isLoadingApps: Boolean = true,
    val exportState: ExportUiState = ExportUiState.Idle,
    val importState: ImportUiState = ImportUiState.Idle,
    val reduceTransparencyEnabled: Boolean = false,
    val onlineArtworkEnabled: Boolean = true,
    val isCleaningLibrary: Boolean = false,
    val libraryCleanupFeedback: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val weeklyDigestEnabled: Boolean = false,
    val weeklyDigestPermissionDenied: Boolean = false,
    val disconnectAlertsEnabled: Boolean = true,
    val isRefreshingArtworkCache: Boolean = false,
    val artworkCacheFeedback: String? = null
) {
    val isExporting: Boolean
        get() = exportState is ExportUiState.InProgress

    val isImporting: Boolean
        get() = importState is ImportUiState.InProgress
}
