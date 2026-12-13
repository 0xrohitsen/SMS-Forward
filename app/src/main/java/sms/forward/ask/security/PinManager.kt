package sms.forward.ask.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import org.json.JSONObject
import sms.forward.ask.domain.PinAttemptState
import sms.forward.ask.domain.PinCooldownPolicy
import sms.forward.ask.storage.AtomicFileHelper
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Invalid(val failedAttempts: Int, val cooldownRemainingMs: Long) : PinVerifyResult
    data class LockedOut(val cooldownRemainingMs: Long, val failedAttempts: Int) : PinVerifyResult
    data object NotConfigured : PinVerifyResult
}

class PinManager(
    private val context: Context,
    private val crypto: KeystoreCrypto
) {
    companion object {
        private const val VERIFIER_FILE = "pin_verifier.enc"
        private const val STATE_FILE = "pin_state.enc"
        private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_KEY_BITS = 256
        private const val SALT_BYTES = 16
        const val PIN_LENGTH = 6
    }

    private val lock = Any()
    private val secureRandom = SecureRandom()

    private fun verifierFile(): File = File(context.filesDir, VERIFIER_FILE)
    private fun stateFile(): File = File(context.filesDir, STATE_FILE)

    fun isValidPinFormat(pin: CharArray): Boolean {
        return pin.size == PIN_LENGTH && pin.all { it in '0'..'9' }
    }

    fun hasPin(): Boolean = synchronized(lock) {
        verifierFile().exists()
    }

    fun createPin(pin: CharArray) {
        require(isValidPinFormat(pin)) { "PIN must be exactly 6 digits" }
        synchronized(lock) {
            saveNewVerifier(pin)
            saveAttemptState(
                PinCooldownPolicy.resetOnSuccess(
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    currentBootCount = readBootCount()
                )
            )
        }
    }

    fun currentLockoutState(): PinAttemptState = synchronized(lock) {
        val loaded = loadAttemptState()
        val refreshed = PinCooldownPolicy.refreshState(
            state = loaded,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            currentBootCount = readBootCount()
        )
        if (refreshed != loaded) {
            saveAttemptState(refreshed)
        }
        refreshed
    }

    fun verifyPin(pin: CharArray): PinVerifyResult = synchronized(lock) {
        try {
            if (!verifierFile().exists()) return PinVerifyResult.NotConfigured

            val nowElapsed = SystemClock.elapsedRealtime()
            val bootCount = readBootCount()
            val current = PinCooldownPolicy.refreshState(loadAttemptState(), nowElapsed, bootCount)
            if (current.cooldownRemainingMs > 0L) {
                saveAttemptState(current)
                return PinVerifyResult.LockedOut(current.cooldownRemainingMs, current.failedAttempts)
            }

            if (!isValidPinFormat(pin)) {
                val failed = PinCooldownPolicy.recordFailure(current, nowElapsed, bootCount)
                saveAttemptState(failed)
                return PinVerifyResult.Invalid(failed.failedAttempts, failed.cooldownRemainingMs)
            }

            val verifierJson = JSONObject(
                String(crypto.decrypt(verifierFile().readBytes()), StandardCharsets.UTF_8)
            )
            val salt = Base64.decode(verifierJson.getString("salt"), Base64.NO_WRAP)
            val iterations = verifierJson.getInt("iterations")
            val storedMac = Base64.decode(verifierJson.getString("mac"), Base64.NO_WRAP)

            val candidateDigest = derivePbkdf2(pin, salt, iterations)
            val candidateMac = try {
                crypto.computeHmac(buildMacInput(salt, iterations, candidateDigest))
            } finally {
                Arrays.fill(candidateDigest, 0.toByte())
            }

            val matched = MessageDigest.isEqual(storedMac, candidateMac)
            Arrays.fill(candidateMac, 0.toByte())

            return if (matched) {
                saveAttemptState(PinCooldownPolicy.resetOnSuccess(nowElapsed, bootCount))
                PinVerifyResult.Success
            } else {
                val failed = PinCooldownPolicy.recordFailure(current, nowElapsed, bootCount)
                saveAttemptState(failed)
                PinVerifyResult.Invalid(failed.failedAttempts, failed.cooldownRemainingMs)
            }
        } finally {
            Arrays.fill(pin, '\u0000')
        }
    }

    fun changePin(currentPin: CharArray, newPin: CharArray): PinVerifyResult {
        require(isValidPinFormat(newPin)) { "New PIN must be exactly 6 digits" }
        return synchronized(lock) {
            try {
                val result = verifyPin(currentPin)
                if (result is PinVerifyResult.Success) {
                    saveNewVerifier(newPin)
                }
                result
            } finally {
                Arrays.fill(newPin, '\u0000')
            }
        }
    }

    fun clearAll() = synchronized(lock) {
        runCatching { verifierFile().delete() }
        runCatching { stateFile().delete() }
        runCatching { File(context.filesDir, "$VERIFIER_FILE.tmp").delete() }
        runCatching { File(context.filesDir, "$STATE_FILE.tmp").delete() }
    }

    private fun saveNewVerifier(pin: CharArray) {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val digest = derivePbkdf2(pin, salt, PBKDF2_ITERATIONS)
        try {
            val mac = crypto.computeHmac(buildMacInput(salt, PBKDF2_ITERATIONS, digest))
            val json = JSONObject().apply {
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iterations", PBKDF2_ITERATIONS)
                put("mac", Base64.encodeToString(mac, Base64.NO_WRAP))
            }
            val encrypted = crypto.encrypt(json.toString().toByteArray(StandardCharsets.UTF_8))
            AtomicFileHelper.writeAtomic(verifierFile(), encrypted)
            Arrays.fill(mac, 0.toByte())
        } finally {
            Arrays.fill(digest, 0.toByte())
            Arrays.fill(pin, '\u0000')
        }
    }

    private fun derivePbkdf2(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, PBKDF2_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGO).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun buildMacInput(salt: ByteArray, iterations: Int, digest: ByteArray): ByteArray {
        return ByteBuffer.allocate(salt.size + 4 + digest.size)
            .put(salt)
            .putInt(iterations)
            .put(digest)
            .array()
    }

    private fun loadAttemptState(): PinAttemptState {
        val file = stateFile()
        if (!file.exists()) return PinAttemptState()
        return runCatching {
            val json = JSONObject(
                String(crypto.decrypt(file.readBytes()), StandardCharsets.UTF_8)
            )
            PinAttemptState(
                failedAttempts = json.optInt("failedAttempts", 0),
                cooldownRemainingMs = json.optLong("cooldownRemainingMs", 0L),
                lastElapsedMs = json.optLong("lastElapsedMs", 0L),
                lastBootCount = json.optInt("lastBootCount", -1)
            )
        }.getOrElse {
            // Conservative fallback if state tampered/corrupted
            PinAttemptState(
                failedAttempts = 5,
                cooldownRemainingMs = 30_000L,
                lastElapsedMs = SystemClock.elapsedRealtime(),
                lastBootCount = readBootCount()
            )
        }
    }

    private fun saveAttemptState(state: PinAttemptState) {
        val json = JSONObject().apply {
            put("failedAttempts", state.failedAttempts)
            put("cooldownRemainingMs", state.cooldownRemainingMs)
            put("lastElapsedMs", state.lastElapsedMs)
            put("lastBootCount", state.lastBootCount)
        }
        val encrypted = crypto.encrypt(json.toString().toByteArray(StandardCharsets.UTF_8))
        AtomicFileHelper.writeAtomic(stateFile(), encrypted)
    }

    private fun readBootCount(): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }
}
