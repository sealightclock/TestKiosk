package com.example.jonathan.testkiosk

import com.example.jonathan.testkiosk.kiosk.KioskPinAuthenticator
import com.example.jonathan.testkiosk.kiosk.PinStorage
import com.example.jonathan.testkiosk.kiosk.PinVerificationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In-memory [PinStorage] fake used to test [KioskPinAuthenticator] deterministically on the JVM.
 */
private class FakePinStorage : PinStorage {
    var hash: String? = null
    var salt: String? = null
    private var storedFailedAttempts: Int = 0
    private var storedLockoutUntil: Long = 0L

    override fun getPinHash(): String? = hash
    override fun getPinSalt(): String? = salt
    override fun savePin(saltHex: String, hashHex: String) {
        salt = saltHex
        hash = hashHex
    }

    override fun getFailedAttempts(): Int = storedFailedAttempts
    override fun setFailedAttempts(count: Int) {
        storedFailedAttempts = count
    }

    override fun getLockoutUntilMillis(): Long = storedLockoutUntil
    override fun setLockoutUntilMillis(timestampMillis: Long) {
        storedLockoutUntil = timestampMillis
    }
}

/**
 * Unit tests for [KioskPinAuthenticator] covering default initialization, salted hashing,
 * PIN updates, and brute-force lockout behavior.
 */
class KioskPinManagerTest {

    @Test
    fun initializesDefaultPinAndVerifiesSuccessfully() {
        val storage = FakePinStorage()
        val auth = KioskPinAuthenticator(storage)

        assertEquals(
            PinVerificationResult.Success,
            auth.verifyPin(KioskPinAuthenticator.DEFAULT_ADMIN_PIN, nowMillis = 1_000L)
        )
        // Stored hash must never equal the plaintext PIN.
        assertNotEquals(KioskPinAuthenticator.DEFAULT_ADMIN_PIN, storage.hash)
    }

    @Test
    fun enforcesLockoutAfterMaxFailedAttemptsAndRecoversAfterCooldown() {
        val storage = FakePinStorage()
        val auth = KioskPinAuthenticator(
            storage = storage,
            maxFailedAttempts = 3,
            lockoutDurationMillis = 30_000L
        )

        assertEquals(
            PinVerificationResult.Invalid(remainingAttempts = 2),
            auth.verifyPin("0000", nowMillis = 10_000L)
        )
        assertEquals(
            PinVerificationResult.Invalid(remainingAttempts = 1),
            auth.verifyPin("1111", nowMillis = 11_000L)
        )
        assertEquals(
            PinVerificationResult.LockedOut(remainingSeconds = 30L),
            auth.verifyPin("9999", nowMillis = 12_000L)
        )

        // Even the correct PIN is rejected while lockout is active.
        val lockedResult = auth.verifyPin(KioskPinAuthenticator.DEFAULT_ADMIN_PIN, nowMillis = 22_000L)
        assertEquals(PinVerificationResult.LockedOut(remainingSeconds = 20L), lockedResult)

        // Once the 30-second cooldown elapses, the correct PIN succeeds.
        assertEquals(
            PinVerificationResult.Success,
            auth.verifyPin(KioskPinAuthenticator.DEFAULT_ADMIN_PIN, nowMillis = 42_000L)
        )
    }

    @Test
    fun updatesPinWithValidationAndInvalidatesOldPin() {
        val storage = FakePinStorage()
        val auth = KioskPinAuthenticator(storage)

        assertFalse(auth.updatePin("123")) // Too short
        assertFalse(auth.updatePin("123456789")) // Too long
        assertFalse(auth.updatePin("12ab")) // Non-numeric
        assertTrue(auth.updatePin("741852"))

        assertTrue(
            auth.verifyPin(KioskPinAuthenticator.DEFAULT_ADMIN_PIN, nowMillis = 1_000L)
                is PinVerificationResult.Invalid
        )
        assertEquals(
            PinVerificationResult.Success,
            auth.verifyPin("741852", nowMillis = 2_000L)
        )
    }
}
