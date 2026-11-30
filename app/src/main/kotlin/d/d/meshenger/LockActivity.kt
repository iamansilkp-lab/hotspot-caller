/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/*
 * PIN pad (4 digits) with optional fingerprint. Used to unlock the app, to choose a new PIN
 * and to confirm the old PIN before the lock is turned off.
 */
class LockActivity : BaseActivity() {
    override val requiresLock: Boolean
        get() = false

    companion object {
        const val EXTRA_MODE = "EXTRA_LOCK_MODE"
        const val MODE_UNLOCK = 0
        const val MODE_SETUP = 1
        const val MODE_VERIFY = 2
        private const val PIN_LENGTH = 4
    }

    private var mode = MODE_UNLOCK
    private val entered = StringBuilder()
    private var firstPin: String? = null

    private lateinit var title: TextView
    private lateinit var dots: TextView
    private lateinit var error: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lock)

        mode = intent.getIntExtra(EXTRA_MODE, MODE_UNLOCK)
        title = findViewById(R.id.lockTitle)
        dots = findViewById(R.id.lockDots)
        error = findViewById(R.id.lockError)

        buildKeypad()
        updateTitle()
        updateDots()

        val cancel = findViewById<TextView>(R.id.lockCancel)
        if (mode != MODE_UNLOCK) {
            cancel.visibility = View.VISIBLE
            cancel.setOnClickListener { finish() }
        }

        val fingerprint = findViewById<TextView>(R.id.lockFingerprint)
        if (mode != MODE_SETUP && AppLock.biometricEnabled(this) && AppLock.biometricAvailable(this)) {
            fingerprint.visibility = View.VISIBLE
            fingerprint.setOnClickListener { showBiometric() }
            handler.postDelayed({ showBiometric() }, 300)
        }
    }

    private fun buildKeypad() {
        val keypad = findViewById<LinearLayout>(R.id.lockKeypad)
        val density = resources.displayMetrics.density
        val size = (74 * density).toInt()
        val gap = (10 * density).toInt()
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("", "0", "⌫")
        )

        for (row in rows) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (key in row) {
                val button = TextView(this)
                val params = LinearLayout.LayoutParams(size, size)
                params.setMargins(gap, gap / 2, gap, gap / 2)
                button.layoutParams = params
                button.gravity = Gravity.CENTER
                button.text = key
                button.setTextColor(0xFFFFFFFF.toInt())
                button.textSize = if (key == "⌫") 24f else 32f
                button.typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
                if (key.isEmpty()) {
                    button.visibility = View.INVISIBLE
                } else {
                    button.setBackgroundResource(R.drawable.keypad_btn)
                    button.contentDescription = if (key == "⌫") "Delete" else key
                    button.setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onKey(key)
                    }
                }
                line.addView(button)
            }
            keypad.addView(line)
        }
    }

    private fun updateTitle() {
        title.setText(
            when (mode) {
                MODE_SETUP -> if (firstPin == null) R.string.lock_title_new else R.string.lock_title_repeat
                MODE_VERIFY -> R.string.lock_title_verify
                else -> R.string.lock_title_enter
            }
        )
    }

    private fun updateDots() {
        val filled = entered.length
        dots.text = (0 until PIN_LENGTH).joinToString(" ") { if (it < filled) "●" else "○" }
    }

    private fun onKey(key: String) {
        val wait = AppLock.lockoutSeconds()
        if (wait > 0) {
            error.text = getString(R.string.lock_wait, wait)
            return
        }

        if (key == "⌫") {
            if (entered.isNotEmpty()) {
                entered.deleteCharAt(entered.length - 1)
            }
            error.text = ""
        } else if (entered.length < PIN_LENGTH) {
            entered.append(key)
            error.text = ""
        }
        updateDots()

        if (entered.length == PIN_LENGTH) {
            // let the last dot show before reacting
            handler.postDelayed({ onPinComplete(entered.toString()) }, 120)
        }
    }

    private fun onPinComplete(pin: String) {
        when (mode) {
            MODE_SETUP -> {
                val first = firstPin
                if (first == null) {
                    firstPin = pin
                    clearEntry()
                    updateTitle()
                } else if (first == pin) {
                    AppLock.setPin(this, pin)
                    setResult(RESULT_OK)
                    finish()
                } else {
                    firstPin = null
                    clearEntry()
                    updateTitle()
                    error.setText(R.string.lock_mismatch)
                }
            }
            else -> {
                if (AppLock.checkPin(this, pin)) {
                    success()
                } else {
                    clearEntry()
                    val wait = AppLock.lockoutSeconds()
                    error.text = if (wait > 0) getString(R.string.lock_wait, wait) else getString(R.string.lock_wrong)
                    dots.animate().translationX(18f).setDuration(60).withEndAction {
                        dots.animate().translationX(-18f).setDuration(60).withEndAction {
                            dots.animate().translationX(0f).setDuration(60).start()
                        }.start()
                    }.start()
                }
            }
        }
    }

    private fun clearEntry() {
        entered.setLength(0)
        updateDots()
    }

    private fun success() {
        if (mode == MODE_UNLOCK) {
            AppLock.unlock()
        }
        setResult(RESULT_OK)
        finish()
    }

    private fun showBiometric() {
        if (!AppLock.biometricAvailable(this)) {
            return
        }
        val prompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    success()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.lock_biometric_title))
            .setSubtitle(getString(R.string.lock_biometric_subtitle))
            .setNegativeButtonText(getString(R.string.lock_use_pin))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()
        try {
            prompt.authenticate(info)
        } catch (e: Exception) {
            Log.w(this, "biometric: $e")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (mode == MODE_UNLOCK) {
            // do not open the app behind the lock screen
            moveTaskToBack(true)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (mode == MODE_UNLOCK) {
            AppLock.lockShowing = false
        }
        super.onDestroy()
    }
}
