/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.content.Intent
import androidx.localbroadcastmanager.content.LocalBroadcastManager

/*
 * Which network the home screen, the widget and the notification use for calls
 * (Wi-Fi / hotspot, or Bluetooth), and whether the app is online (listening for calls).
 * Incoming calls are accepted on both networks while online.
 */
object CallMode {
    const val WIFI = "wifi"
    const val BLUETOOTH = "bluetooth"
    const val CHANGED = "call_mode_changed"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("hotspot_prefs", Context.MODE_PRIVATE)

    fun get(context: Context): String = prefs(context).getString("mode", WIFI) ?: WIFI

    fun isBluetooth(context: Context) = get(context) == BLUETOOTH

    fun set(context: Context, mode: String) {
        prefs(context).edit().putString("mode", mode).apply()
        if (mode == BLUETOOTH) {
            BtCalls.startServer(context)
        }
        notifyChanged(context)
    }

    fun isOnline(context: Context): Boolean = prefs(context).getBoolean("online", true)

    fun setOnline(context: Context, online: Boolean) {
        prefs(context).edit().putBoolean("online", online).apply()
    }

    // tell the screen, the notification and the widget
    fun notifyChanged(context: Context) {
        val app = context.applicationContext
        LocalBroadcastManager.getInstance(app).sendBroadcast(Intent(CHANGED))
        MainService.refreshNotification()
        QuickWidgetProvider.updateAll(app)
    }
}
