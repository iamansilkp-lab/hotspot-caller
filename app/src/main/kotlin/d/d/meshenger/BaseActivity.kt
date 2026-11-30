/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/*
 * Base class for every Activity
*/
open class BaseActivity : AppCompatActivity() {
    private var currentTheme = R.style.AppTheme_SkyBlue

    fun setDefaultNightMode(nightMode: String) {
        defaultNightMode = when (nightMode) {
            "on" -> AppCompatDelegate.MODE_NIGHT_YES
            "off" -> AppCompatDelegate.MODE_NIGHT_NO
            "auto" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                } else {
                    AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY
                }
            else -> {
                Log.e(this, "Unknown night mode setting: $nightMode")
                return
            }
        }
    }

    fun setDefaultThemeName(themeName: String) {
        defaultThemeName = when (themeName) {
            "fire_red" -> R.style.AppTheme_FireRed
            "grass_green" -> R.style.AppTheme_GrassGreen
            "sky_blue" -> R.style.AppTheme_SkyBlue
            "night_grey" -> R.style.AppTheme_NightGrey
            else -> {
                Log.e(this, "Unknown theme name: $themeName")
                R.style.AppTheme_SkyBlue
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (currentTheme != defaultThemeName) {
            currentTheme = defaultThemeName
            recreate()
        }
    }

    // set theme and night mode
    override fun onCreate(savedInstanceState: Bundle?) {
        if (currentTheme != defaultThemeName) {
            currentTheme = defaultThemeName
            setTheme(defaultThemeName)
        }

        if (defaultNightMode != AppCompatDelegate.getDefaultNightMode()) {
            Log.d(this, "Change night mode to $defaultNightMode")
            AppCompatDelegate.setDefaultNightMode(defaultNightMode)
        }

        super.onCreate(savedInstanceState)

        // hide the content in the recent apps list while the app lock is on
        if (requiresLock && AppLock.isEnabled(this)) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Screens that show contacts and settings ask for the PIN. Call screens do not.
    protected open val requiresLock: Boolean
        get() = true

    override fun onStart() {
        super.onStart()
        startedCount++
        if (requiresLock && !AppLock.lockShowing && AppLock.needsUnlock(this)) {
            AppLock.lockShowing = true
            startActivity(Intent(this, LockActivity::class.java))
        }
    }

    override fun onStop() {
        super.onStop()
        startedCount--
        if (startedCount <= 0) {
            startedCount = 0
            AppLock.onAppBackgrounded()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // the app was closed (back button or swiped away): lock it right away
        if (requiresLock && isFinishing && !isChangingConfigurations && startedCount == 0) {
            AppLock.lockNow()
        }
    }

    companion object {
        private var startedCount = 0

        private var defaultNightMode = AppCompatDelegate.getDefaultNightMode()
        private var defaultThemeName = R.style.AppTheme_SkyBlue

        fun isNightmodeEnabled(context: Context): Boolean {
            val mode = context.resources?.configuration?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK)
            return (mode == Configuration.UI_MODE_NIGHT_YES)
        }
    }
}
