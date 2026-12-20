package com.example.data.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vaultlock_security_prefs"
)

enum class RemoveOriginalsMode { ASK, ALWAYS, NEVER }

data class VaultSecurityPrefs(
    val isPinConfigured: Boolean = false,
    val pinHashBase64: String = "",
    val pinSaltBase64: String = "",
    val pinLength: Int = 4,
    val pinIterations: Int = DEFAULT_ITERATIONS,
    val recoveryHashBase64: String = "",
    val recoverySaltBase64: String = "",
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
    val biometricEnabled: Boolean = false,
    val autoLockDelayMs: Long = 0L,
    val blockScreenshots: Boolean = true,
    val gridColumns: Int = 3,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val lastBackgroundEpochMs: Long = 0L,
    val removeOriginalsMode: RemoveOriginalsMode = RemoveOriginalsMode.ASK
) {
    companion object {
        const val DEFAULT_ITERATIONS = 120_000
    }
}

class VaultPreferences(private val context: Context) {

    private object Keys {
        val PIN_CONFIGURED = booleanPreferencesKey("pin_configured")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_LENGTH = intPreferencesKey("pin_length")
        val PIN_ITERATIONS = intPreferencesKey("pin_iterations")
        val RECOVERY_HASH = stringPreferencesKey("recovery_hash")
        val RECOVERY_SALT = stringPreferencesKey("recovery_salt")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val LOCKOUT_UNTIL = longPreferencesKey("lockout_until_ms")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_DELAY_MS = longPreferencesKey("auto_lock_delay_ms")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAST_BACKGROUND_MS = longPreferencesKey("last_background_ms")
        val REMOVE_ORIGINALS_MODE = stringPreferencesKey("remove_originals_mode")
    }

    val prefsFlow: Flow<VaultSecurityPrefs> = context.vaultDataStore.data.map { prefs ->
        VaultSecurityPrefs(
            isPinConfigured = prefs[Keys.PIN_CONFIGURED] ?: false,
            pinHashBase64 = prefs[Keys.PIN_HASH] ?: "",
            pinSaltBase64 = prefs[Keys.PIN_SALT] ?: "",
            pinLength = prefs[Keys.PIN_LENGTH] ?: 4,
            pinIterations = prefs[Keys.PIN_ITERATIONS] ?: VaultSecurityPrefs.DEFAULT_ITERATIONS,
            recoveryHashBase64 = prefs[Keys.RECOVERY_HASH] ?: "",
            recoverySaltBase64 = prefs[Keys.RECOVERY_SALT] ?: "",
            failedAttempts = prefs[Keys.FAILED_ATTEMPTS] ?: 0,
            lockoutUntilEpochMs = prefs[Keys.LOCKOUT_UNTIL] ?: 0L,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            autoLockDelayMs = prefs[Keys.AUTO_LOCK_DELAY_MS] ?: 0L,
            blockScreenshots = prefs[Keys.BLOCK_SCREENSHOTS] ?: true,
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 3).coerceIn(2, 4),
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name)
            }.getOrDefault(ThemeMode.DARK),
            lastBackgroundEpochMs = prefs[Keys.LAST_BACKGROUND_MS] ?: 0L,
            removeOriginalsMode = runCatching {
                RemoveOriginalsMode.valueOf(
                    prefs[Keys.REMOVE_ORIGINALS_MODE] ?: RemoveOriginalsMode.ASK.name
                )
            }.getOrDefault(RemoveOriginalsMode.ASK)
        )
    }

    suspend fun getSnapshot(): VaultSecurityPrefs = prefsFlow.first()

    suspend fun savePinCredentials(
        hashBase64: String,
        saltBase64: String,
        pinLength: Int,
        iterations: Int
    ) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.PIN_CONFIGURED] = true
            prefs[Keys.PIN_HASH] = hashBase64
            prefs[Keys.PIN_SALT] = saltBase64
            prefs[Keys.PIN_LENGTH] = pinLength
            prefs[Keys.PIN_ITERATIONS] = iterations
            prefs[Keys.FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun saveRecoveryCredentials(hashBase64: String, saltBase64: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.RECOVERY_HASH] = hashBase64
            prefs[Keys.RECOVERY_SALT] = saltBase64
        }
    }

    suspend fun recordFailedAttempt(failedCount: Int, lockoutUntilMs: Long) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.FAILED_ATTEMPTS] = failedCount
            prefs[Keys.LOCKOUT_UNTIL] = lockoutUntilMs
        }
    }

    suspend fun resetFailedAttempts() {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ENABLED] = enabled
        }
    }

    suspend fun setAutoLockDelayMs(delayMs: Long) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_DELAY_MS] = delayMs
        }
    }

    suspend fun setBlockScreenshots(enabled: Boolean) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.BLOCK_SCREENSHOTS] = enabled
        }
    }

    suspend fun setGridColumns(columns: Int) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.GRID_COLUMNS] = columns.coerceIn(2, 4)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setLastBackgroundEpochMs(epochMs: Long) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKGROUND_MS] = epochMs
        }
    }

    suspend fun setRemoveOriginalsMode(mode: RemoveOriginalsMode) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.REMOVE_ORIGINALS_MODE] = mode.name
        }
    }
}
