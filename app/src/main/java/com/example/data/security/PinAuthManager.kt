package com.example.data.security

import android.content.Context
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class WrongPin(val attemptsRemainingBeforeCooldown: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
}

sealed interface RecoveryVerifyResult {
    data object Success : RecoveryVerifyResult
    data class InvalidCode(val attemptsRemainingBeforeCooldown: Int) : RecoveryVerifyResult
    data class LockedOut(val remainingSeconds: Long) : RecoveryVerifyResult
}

/**
 * Handles salted PBKDF2-HMAC-SHA256 PIN hashing, constant-time verification,
 * brute-force exponential cooldown, recovery codes, and biometric availability checks.
 */
class PinAuthManager(private val preferences: VaultPreferences) {

    private val secureRandom = SecureRandom()

    suspend fun setPin(pin: String): Unit = withContext(Dispatchers.Default) {
        require(pin.length == 4 || pin.length == 6) { "PIN must be 4 or 6 digits" }
        require(pin.all { it.isDigit() }) { "PIN must contain digits only" }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = deriveKey(pin.toCharArray(), salt, VaultSecurityPrefs.DEFAULT_ITERATIONS)
        preferences.savePinCredentials(
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            pinLength = pin.length,
            iterations = VaultSecurityPrefs.DEFAULT_ITERATIONS
        )
    }

    suspend fun verifyPin(pin: String): PinVerifyResult = withContext(Dispatchers.Default) {
        val prefs = preferences.getSnapshot()
        val now = System.currentTimeMillis()
        if (prefs.lockoutUntilEpochMs > now) {
            val remaining = ((prefs.lockoutUntilEpochMs - now) + 999L) / 1000L
            return@withContext PinVerifyResult.LockedOut(remaining)
        }
        if (prefs.pinHashBase64.isEmpty() || prefs.pinSaltBase64.isEmpty()) {
            return@withContext PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_COOLDOWN)
        }

        val salt = Base64.decode(prefs.pinSaltBase64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(prefs.pinHashBase64, Base64.NO_WRAP)
        val actualHash = deriveKey(pin.toCharArray(), salt, prefs.pinIterations)

        if (MessageDigest.isEqual(expectedHash, actualHash)) {
            preferences.resetFailedAttempts()
            return@withContext PinVerifyResult.Success
        }

        val newAttempts = prefs.failedAttempts + 1
        if (newAttempts >= MAX_ATTEMPTS_BEFORE_COOLDOWN) {
            val exponent = (newAttempts - MAX_ATTEMPTS_BEFORE_COOLDOWN).coerceAtMost(4)
            val cooldownMs = BASE_COOLDOWN_MS shl exponent
            val lockoutUntil = now + cooldownMs
            preferences.recordFailedAttempt(newAttempts, lockoutUntil)
            PinVerifyResult.LockedOut((cooldownMs + 999L) / 1000L)
        } else {
            preferences.recordFailedAttempt(newAttempts, 0L)
            PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_COOLDOWN - newAttempts)
        }
    }

    /**
     * Generates a fresh 8-character human-friendly recovery code (excluding ambiguous chars),
     * stores its salted PBKDF2 hash, and returns the formatted code (XXXX-XXXX) to show once.
     */
    suspend fun generateAndSaveRecoveryCode(): String = withContext(Dispatchers.Default) {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val raw = buildString {
            repeat(8) { append(alphabet[secureRandom.nextInt(alphabet.length)]) }
        }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = deriveKey(raw.toCharArray(), salt, VaultSecurityPrefs.DEFAULT_ITERATIONS)
        preferences.saveRecoveryCredentials(
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        )
        "${raw.substring(0, 4)}-${raw.substring(4, 8)}"
    }

    suspend fun verifyRecoveryCode(input: String): RecoveryVerifyResult = withContext(Dispatchers.Default) {
        val prefs = preferences.getSnapshot()
        val now = System.currentTimeMillis()
        if (prefs.lockoutUntilEpochMs > now) {
            val remaining = ((prefs.lockoutUntilEpochMs - now) + 999L) / 1000L
            return@withContext RecoveryVerifyResult.LockedOut(remaining)
        }

        val normalized = input.uppercase().replace("-", "").replace(" ", "").trim()
        val isMatch = if (
            normalized.length == 8 &&
            prefs.recoveryHashBase64.isNotEmpty() &&
            prefs.recoverySaltBase64.isNotEmpty()
        ) {
            val salt = Base64.decode(prefs.recoverySaltBase64, Base64.NO_WRAP)
            val expectedHash = Base64.decode(prefs.recoveryHashBase64, Base64.NO_WRAP)
            val actualHash = deriveKey(
                normalized.toCharArray(),
                salt,
                VaultSecurityPrefs.DEFAULT_ITERATIONS
            )
            MessageDigest.isEqual(expectedHash, actualHash)
        } else {
            false
        }

        if (isMatch) {
            preferences.resetFailedAttempts()
            return@withContext RecoveryVerifyResult.Success
        }

        val newAttempts = prefs.failedAttempts + 1
        if (newAttempts >= MAX_ATTEMPTS_BEFORE_COOLDOWN) {
            val exponent = (newAttempts - MAX_ATTEMPTS_BEFORE_COOLDOWN).coerceAtMost(4)
            val cooldownMs = BASE_COOLDOWN_MS shl exponent
            preferences.recordFailedAttempt(newAttempts, now + cooldownMs)
            RecoveryVerifyResult.LockedOut((cooldownMs + 999L) / 1000L)
        } else {
            preferences.recordFailedAttempt(newAttempts, 0L)
            RecoveryVerifyResult.InvalidCode(MAX_ATTEMPTS_BEFORE_COOLDOWN - newAttempts)
        }
    }

    fun isBiometricAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val res = manager.canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun deriveKey(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    companion object {
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val SALT_BYTES = 16
        private const val KEY_LENGTH_BITS = 256
        const val MAX_ATTEMPTS_BEFORE_COOLDOWN = 5
        private const val BASE_COOLDOWN_MS = 30_000L
    }
}
