package com.musictracker.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * Persists user preferences and cooldown state for NotificationListenerService disconnect alerts.
 */
class TrackingHealthPreferencesStore(
    private val dataStore: DataStore<Preferences>
) {
    private val safeData: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val disconnectAlertsEnabled: Flow<Boolean> = safeData
        .map { prefs -> prefs[KEY_DISCONNECT_ALERTS_ENABLED] ?: true }
        .distinctUntilChanged()

    val hasEverGrantedNotificationAccess: Flow<Boolean> = safeData
        .map { prefs -> prefs[KEY_HAS_EVER_GRANTED_NOTIFICATION_ACCESS] ?: false }
        .distinctUntilChanged()

    val lastDisconnectAlertEpochMs: Flow<Long> = safeData
        .map { prefs -> prefs[KEY_LAST_DISCONNECT_ALERT_EPOCH_MS] ?: 0L }
        .distinctUntilChanged()

    val hasPromptedDisconnectAlertPermission: Flow<Boolean> = safeData
        .map { prefs -> prefs[KEY_HAS_PROMPTED_DISCONNECT_ALERT_PERMISSION] ?: false }
        .distinctUntilChanged()

    suspend fun setDisconnectAlertsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_DISCONNECT_ALERTS_ENABLED] = enabled
        }
    }

    suspend fun markNotificationAccessGranted() {
        val alreadyMarked = hasEverGrantedNotificationAccess.first()
        if (alreadyMarked) return
        dataStore.edit { prefs ->
            prefs[KEY_HAS_EVER_GRANTED_NOTIFICATION_ACCESS] = true
        }
    }

    suspend fun recordDisconnectAlertSent(epochMs: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_DISCONNECT_ALERT_EPOCH_MS] = epochMs
        }
    }

    suspend fun clearDisconnectAlertCooldown() {
        val current = lastDisconnectAlertEpochMs.first()
        if (current == 0L) return
        dataStore.edit { prefs ->
            prefs[KEY_LAST_DISCONNECT_ALERT_EPOCH_MS] = 0L
        }
    }

    suspend fun markDisconnectAlertPermissionPrompted() {
        val alreadyPrompted = hasPromptedDisconnectAlertPermission.first()
        if (alreadyPrompted) return
        dataStore.edit { prefs ->
            prefs[KEY_HAS_PROMPTED_DISCONNECT_ALERT_PERMISSION] = true
        }
    }

    companion object {
        internal val KEY_DISCONNECT_ALERTS_ENABLED =
            booleanPreferencesKey("tracking_disconnect_alerts_enabled")
        internal val KEY_HAS_EVER_GRANTED_NOTIFICATION_ACCESS =
            booleanPreferencesKey("tracking_has_ever_granted_notification_access")
        internal val KEY_LAST_DISCONNECT_ALERT_EPOCH_MS =
            longPreferencesKey("tracking_last_disconnect_alert_epoch_ms")
        internal val KEY_HAS_PROMPTED_DISCONNECT_ALERT_PERMISSION =
            booleanPreferencesKey("tracking_has_prompted_disconnect_alert_permission")
    }
}
