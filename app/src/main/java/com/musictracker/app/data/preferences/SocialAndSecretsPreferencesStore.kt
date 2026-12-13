package com.musictracker.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Lightweight Preferences DataStore backing social sharing identity (`@handle`, privacy toggle,
 * preferred card template) and unlisted discovered Easter eggs.
 */
class SocialAndSecretsPreferencesStore(
    private val dataStore: DataStore<Preferences>
) {
    val displayHandle: Flow<String> = dataStore.data
        .map { prefs -> prefs[KEY_DISPLAY_HANDLE].orEmpty() }
        .distinctUntilChanged()

    val hideExactStatsOnShare: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[KEY_HIDE_EXACT_STATS] ?: false }
        .distinctUntilChanged()

    val preferredShareTemplate: Flow<String> = dataStore.data
        .map { prefs -> prefs[KEY_PREFERRED_SHARE_TEMPLATE] ?: "RISOGRAPH" }
        .distinctUntilChanged()

    val unlockedSecrets: Flow<Set<String>> = dataStore.data
        .map { prefs -> prefs[KEY_UNLOCKED_SECRETS] ?: emptySet() }
        .distinctUntilChanged()

    val seenSecretToastIds: Flow<Set<String>> = dataStore.data
        .map { prefs -> prefs[KEY_SEEN_SECRET_TOASTS] ?: emptySet() }
        .distinctUntilChanged()

    suspend fun setDisplayHandle(handle: String) {
        val sanitized = handle.trim().take(28)
        dataStore.edit { prefs ->
            prefs[KEY_DISPLAY_HANDLE] = sanitized
        }
    }

    suspend fun setHideExactStatsOnShare(hide: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HIDE_EXACT_STATS] = hide
        }
    }

    suspend fun setPreferredShareTemplate(templateName: String) {
        dataStore.edit { prefs ->
            prefs[KEY_PREFERRED_SHARE_TEMPLATE] = templateName
        }
    }

    suspend fun unlockSecret(secretId: String) {
        if (secretId.isBlank()) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_UNLOCKED_SECRETS] ?: emptySet()
            if (secretId !in current) {
                prefs[KEY_UNLOCKED_SECRETS] = current + secretId
            }
        }
    }

    suspend fun markSecretToastSeen(secretId: String) {
        if (secretId.isBlank()) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_SEEN_SECRET_TOASTS] ?: emptySet()
            if (secretId !in current) {
                prefs[KEY_SEEN_SECRET_TOASTS] = current + secretId
            }
        }
    }

    companion object {
        private val KEY_DISPLAY_HANDLE = stringPreferencesKey("social_display_handle")
        private val KEY_HIDE_EXACT_STATS = booleanPreferencesKey("social_hide_exact_stats")
        private val KEY_PREFERRED_SHARE_TEMPLATE = stringPreferencesKey("social_preferred_share_template")
        private val KEY_UNLOCKED_SECRETS = stringSetPreferencesKey("collecto_unlocked_secrets")
        private val KEY_SEEN_SECRET_TOASTS = stringSetPreferencesKey("collecto_seen_secret_toasts")
    }
}
