package com.example.jonathan.testkiosk.kiosk

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Outcome of an administrator PIN verification attempt.
 */
sealed interface PinVerificationResult {
    data object Success : PinVerificationResult
    data class Invalid(val remainingAttempts: Int) : PinVerificationResult
    data class LockedOut(val remainingSeconds: Long) : PinVerificationResult
}

/**
 * Storage abstraction for [KioskPinAuthenticator] so PIN hashing and brute-force lockout logic
 * can be verified cleanly in JVM unit tests without Android framework dependencies.
 */
interface PinStorage {
    fun getPinHash(): String?
    fun getPinSalt(): String?
    fun savePin(saltHex: String, hashHex: String)
    fun getFailedAttempts(): Int
    fun setFailedAttempts(count: Int)
    fun getLockoutUntilMillis(): Long
    fun setLockoutUntilMillis(timestampMillis: Long)
}

/**
 * SharedPreferences-backed implementation of [PinStorage] used at runtime on Android devices.
 */
class SharedPrefsPinStorage(context: Context) : PinStorage {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getPinHash(): String? = prefs.getString(KEY_PIN_HASH, null)
    override fun getPinSalt(): String? = prefs.getString(KEY_PIN_SALT, null)

    override fun savePin(saltHex: String, hashHex: String) {
        prefs.edit {
            putString(KEY_PIN_SALT, saltHex)
            putString(KEY_PIN_HASH, hashHex)
        }
    }

    override fun getFailedAttempts(): Int = prefs.getInt(KEY_FAILED_ATTEMPTS, 0)

    override fun setFailedAttempts(count: Int) {
        prefs.edit { putInt(KEY_FAILED_ATTEMPTS, count) }
    }

    override fun getLockoutUntilMillis(): Long = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)

    override fun setLockoutUntilMillis(timestampMillis: Long) {
        prefs.edit { putLong(KEY_LOCKOUT_UNTIL, timestampMillis) }
    }

    companion object {
        private const val PREFS_NAME = "kiosk_admin_security"
        private const val KEY_PIN_HASH = "admin_pin_hash"
        private const val KEY_PIN_SALT = "admin_pin_salt"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until_ms"
    }
}

/**
 * Manages internal administrator PIN authentication using salted SHA-256 hashing and
 * brute-force lockout protection.
 *
 * On first use, initializes the stored hash from [DEFAULT_ADMIN_PIN] so staff can immediately
 * test and change the PIN from the Internal Admin Panel.
 */
class KioskPinAuthenticator(
    private val storage: PinStorage,
    private val maxFailedAttempts: Int = DEFAULT_MAX_FAILED_ATTEMPTS,
    private val lockoutDurationMillis: Long = DEFAULT_LOCKOUT_DURATION_MILLIS
) {

    init {
        if (storage.getPinHash() == null || storage.getPinSalt() == null) {
            updatePin(DEFAULT_ADMIN_PIN)
        }
    }

    /**
     * Verifies [enteredPin] at [nowMillis]. Enforces a temporary lockout cooldown after
     * [maxFailedAttempts] consecutive invalid entries to prevent brute-force guessing.
     */
    fun verifyPin(enteredPin: String, nowMillis: Long): PinVerificationResult {
        val lockoutUntil = storage.getLockoutUntilMillis()
        if (nowMillis < lockoutUntil) {
            val remainingSeconds = ((lockoutUntil - nowMillis) + 999L) / 1000L
            return PinVerificationResult.LockedOut(remainingSeconds)
        }

        val salt = storage.getPinSalt().orEmpty()
        val expectedHash = storage.getPinHash().orEmpty()
        val candidateHash = hashPin(enteredPin, salt)

        // Constant-time comparison avoids timing side-channels when checking PIN hashes.
        val matches = MessageDigest.isEqual(
            expectedHash.toByteArray(Charsets.UTF_8),
            candidateHash.toByteArray(Charsets.UTF_8)
        )

        if (matches) {
            storage.setFailedAttempts(0)
            storage.setLockoutUntilMillis(0L)
            return PinVerificationResult.Success
        }

        val failures = storage.getFailedAttempts() + 1
        if (failures >= maxFailedAttempts) {
            storage.setFailedAttempts(0)
            storage.setLockoutUntilMillis(nowMillis + lockoutDurationMillis)
            val lockoutSeconds = (lockoutDurationMillis + 999L) / 1000L
            return PinVerificationResult.LockedOut(lockoutSeconds)
        }

        storage.setFailedAttempts(failures)
        return PinVerificationResult.Invalid(remainingAttempts = maxFailedAttempts - failures)
    }

    /**
     * Replaces the stored administrator PIN with [newPin] after validating that it consists of
     * 4 to 8 numeric digits. Returns `true` if the PIN was updated.
     */
    fun updatePin(newPin: String): Boolean {
        if (!isValidPinFormat(newPin)) return false

        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = saltBytes.joinToString(separator = "") { "%02x".format(it) }
        val hashHex = hashPin(newPin, saltHex)
        storage.savePin(saltHex = saltHex, hashHex = hashHex)
        storage.setFailedAttempts(0)
        storage.setLockoutUntilMillis(0L)
        return true
    }

    /** Checks whether [pin] meets the required 4–8 numeric digit format. */
    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }
    }

    private fun hashPin(pin: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$saltHex:$pin".toByteArray(Charsets.UTF_8))
        return bytes.joinToString(separator = "") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_ADMIN_PIN = "2580"
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 8
        const val DEFAULT_MAX_FAILED_ATTEMPTS = 5
        const val DEFAULT_LOCKOUT_DURATION_MILLIS = 30_000L
    }
}
