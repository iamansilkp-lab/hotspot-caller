/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.Toolbar
import com.google.android.material.switchmaterial.SwitchMaterial

/*
 * Turn the app lock on or off, change the PIN, and choose fingerprint unlock.
 */
class AppLockSettingsActivity : BaseActivity() {
    private lateinit var lockSwitch: SwitchMaterial
    private lateinit var biometricSwitch: SwitchMaterial
    private lateinit var biometricHint: TextView
    private var updating = false

    // what to do when the PIN screen returns OK
    private var onPinOk: (() -> Unit)? = null

    private val pinScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            onPinOk?.invoke()
        }
        onPinOk = null
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_lock_settings)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        lockSwitch = findViewById(R.id.lockSwitch)
        biometricSwitch = findViewById(R.id.biometricSwitch)
        biometricHint = findViewById(R.id.biometricHint)

        lockSwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) {
                return@setOnCheckedChangeListener
            }
            if (checked) {
                // choose a PIN first
                askPin(LockActivity.MODE_SETUP) {
                    AppLock.setEnabled(this, true)
                    AppLock.unlock()
                    Toast.makeText(this, R.string.lock_pin_saved, Toast.LENGTH_SHORT).show()
                }
            } else {
                // the old PIN is needed to turn the lock off
                askPin(LockActivity.MODE_VERIFY) {
                    AppLock.setEnabled(this, false)
                }
            }
        }

        biometricSwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) {
                return@setOnCheckedChangeListener
            }
            AppLock.setBiometric(this, checked)
        }

        findViewById<Button>(R.id.lockDelayButton).setOnClickListener { showDelayDialog() }

        findViewById<Button>(R.id.changePinButton).setOnClickListener {
            askPin(LockActivity.MODE_VERIFY) {
                askPinLater { askPin(LockActivity.MODE_SETUP) {
                    Toast.makeText(this, R.string.lock_pin_saved, Toast.LENGTH_SHORT).show()
                } }
            }
        }

        findViewById<Button>(R.id.lockNowButton).setOnClickListener {
            if (AppLock.isEnabled(this)) {
                AppLock.lockNow()
                AppLock.lockShowing = true
                startActivity(Intent(this, LockActivity::class.java))
            }
        }

        refresh()
    }

    private fun askPin(mode: Int, then: () -> Unit) {
        onPinOk = then
        pinScreen.launch(Intent(this, LockActivity::class.java).putExtra(LockActivity.EXTRA_MODE, mode))
    }

    // start the next PIN screen after the current one has closed
    private fun askPinLater(action: () -> Unit) {
        window.decorView.post { action() }
    }

    private fun delayLabel(seconds: Int): String {
        return when (seconds) {
            0 -> getString(R.string.lock_delay_now)
            60 -> getString(R.string.lock_delay_one_minute)
            in 1..59 -> getString(R.string.lock_delay_seconds, seconds)
            else -> getString(R.string.lock_delay_minutes, seconds / 60)
        }
    }

    private fun showDelayDialog() {
        val values = intArrayOf(0, 15, 30, 60, 300, 900, 1800)
        val labels = values.map { delayLabel(it) }.toTypedArray()
        val current = values.indexOf(AppLock.delaySeconds(this)).coerceAtLeast(0)
        androidx.appcompat.app.AlertDialog.Builder(this, R.style.AlertDialogTheme)
            .setTitle(R.string.lock_delay_title)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                AppLock.setDelaySeconds(this, values[which])
                dialog.dismiss()
                refresh()
            }
            .show()
    }

    private fun refresh() {
        updating = true
        val enabled = AppLock.isEnabled(this)
        lockSwitch.isChecked = enabled

        val available = AppLock.biometricAvailable(this)
        biometricSwitch.isEnabled = enabled && available
        biometricSwitch.isChecked = enabled && available && AppLock.biometricEnabled(this)
        biometricHint.visibility = if (enabled && !available) View.VISIBLE else View.GONE

        val delayButton = findViewById<Button>(R.id.lockDelayButton)
        delayButton.isEnabled = enabled
        delayButton.text = delayLabel(AppLock.delaySeconds(this))
        findViewById<Button>(R.id.changePinButton).isEnabled = enabled
        findViewById<Button>(R.id.lockNowButton).isEnabled = enabled
        updating = false
    }
}
