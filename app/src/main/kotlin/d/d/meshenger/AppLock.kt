/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.os.SystemClock
import androidx.biometric.BiometricManager
import java.security.MessageDigest
import java.security.SecureRandom

/*
 * App lock: a 4-digit PIN and optionally fingerprint (or face) to open the app.
 * Calls are never blocked: an incoming call opens its call screen without asking for the PIN.
 * The PIN is stored only as a salted SHA-256 hash.
 */
object AppLock {
    // shortest time away that counts as leaving (screen rotation must not lock the app)
    private const val MIN_AWAY_MS = 1_500L
    private const val MAX_ATTEMPTS = 5
    private const val LOCKOUT_MS = 30_000L

    @Volatile
    var unlocked = false
        private set

    @Volatile
    private var backgroundedAt = 0L

    @Volatile
    var lockShowing = false

    @Volatile
    private var externalUntil = 0L

    private var failedAttempts = 0
    private var lockedUntil = 0L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("hotspot_prefs", Context.MODE_PRIVATE)

    private fun hash(salt: String, pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
        return Utils.byteArrayToHexString(digest)
    }

    // 0 = lock as soon as the app is left
    fun delaySeconds(context: Context): Int = prefs(context).getInt("lock_delay_s", 0)

    fun setDelaySeconds(context: Context, seconds: Int) {
        prefs(context).edit().putInt("lock_delay_s", seconds).apply()
    }

    // Call before opening a system screen (photo picker, Bluetooth settings, share sheet),
    // so coming back from it does not ask for the PIN.
    fun allowExternal() {
        externalUntil = SystemClock.elapsedRealtime() + 120_000L
    }

    fun hasPin(context: Context) = prefs(context).getString("lock_pin_hash", null) != null

    fun isEnabled(context: Context) = prefs(context).getBoolean("lock_enabled", false) && hasPin(context)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("lock_enabled", enabled).apply()
        if (!enabled) {
            prefs(context).edit().putBoolean("lock_biometric", false).apply()
        }
    }

    fun biometricEnabled(context: Context) = prefs(context).getBoolean("lock_biometric", false)

    fun setBiometric(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("lock_biometric", enabled).apply()
    }

    fun biometricAvailable(context: Context): Boolean {
        return try {
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) {
            false
        }
    }

    fun setPin(context: Context, pin: String) {
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        val salt = Utils.byteArrayToHexString(saltBytes)
        prefs(context).edit()
            .putString("lock_pin_salt", salt)
            .putString("lock_pin_hash", hash(salt, pin))
            .apply()
    }

    // true if the PIN is right; counts wrong tries
    fun checkPin(context: Context, pin: String): Boolean {
        val salt = prefs(context).getString("lock_pin_salt", null) ?: return false
        val expected = prefs(context).getString("lock_pin_hash", null) ?: return false
        val ok = hash(salt, pin) == expected
        if (ok) {
            failedAttempts = 0
        } else {
            failedAttempts++
            if (failedAttempts >= MAX_ATTEMPTS) {
                failedAttempts = 0
                lockedUntil = SystemClock.elapsedRealtime() + LOCKOUT_MS
            }
        }
        return ok
    }

    // seconds to wait after too many wrong PINs, 0 if allowed
    fun lockoutSeconds(): Int {
        val left = lockedUntil - SystemClock.elapsedRealtime()
        return if (left > 0) ((left + 999) / 1000).toInt() else 0
    }

    fun unlock() {
        unlocked = true
        backgroundedAt = 0L
        failedAttempts = 0
    }

    fun lockNow() {
        unlocked = false
    }

    fun onAppBackgrounded() {
        backgroundedAt = SystemClock.elapsedRealtime()
    }

    fun needsUnlock(context: Context): Boolean {
        if (!isEnabled(context)) {
            return false
        }
        if (!unlocked) {
            return true
        }
        val now = SystemClock.elapsedRealtime()
        if (externalUntil > now) {
            externalUntil = 0L
            backgroundedAt = 0L
            return false
        }
        val limit = maxOf(delaySeconds(context) * 1000L, MIN_AWAY_MS)
        if (backgroundedAt != 0L && now - backgroundedAt > limit) {
            unlocked = false
            return true
        }
        return false
    }
}
