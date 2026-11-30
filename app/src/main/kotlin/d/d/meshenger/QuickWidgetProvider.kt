/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject

/*
 * Home screen widget: choose Wi-Fi or Bluetooth mode, go online or offline,
 * and call a contact (or a paired phone in Bluetooth mode) with one tap.
 */
class QuickWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = build(context)
        for (id in appWidgetIds) {
            manager.updateAppWidget(id, views)
        }
    }

    private class Entry(val name: String, val key: ByteArray, val intent: Intent)

    companion object {
        private const val PREFS = "hotspot_prefs"
        private const val SNAPSHOT = "widget_wifi_contacts"

        fun updateAll(context: Context) {
            try {
                val app = context.applicationContext
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, QuickWidgetProvider::class.java))
                if (ids.isEmpty()) {
                    return
                }
                val views = build(app)
                for (id in ids) {
                    manager.updateAppWidget(id, views)
                }
            } catch (e: Exception) {
                Log.w(this, "updateAll() $e")
            }
        }

        // The widget lists contacts even when the database is not open (for example after a restart).
        fun saveSnapshot(context: Context, contacts: List<Contact>) {
            val array = JSONArray()
            for (contact in contacts.take(6)) {
                val obj = JSONObject()
                obj.put("name", contact.name)
                obj.put("key", Utils.byteArrayToHexString(contact.publicKey))
                array.put(obj)
            }
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(SNAPSHOT, array.toString()).apply()
            updateAll(context)
        }

        private fun wifiEntries(context: Context): List<Entry> {
            val result = mutableListOf<Entry>()
            val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SNAPSHOT, null)
            try {
                val array = JSONArray(json ?: "[]")
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val keyHex = obj.getString("key")
                    val key = Utils.hexStringToByteArray(keyHex) ?: continue
                    val intent = Intent(context, StartActivity::class.java)
                    intent.action = SpeedDial.ACTION
                    intent.putExtra(SpeedDial.EXTRA_KEY, keyHex)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    result.add(Entry(obj.getString("name"), key, intent))
                }
            } catch (e: Exception) {
                Log.w(this, "wifiEntries() $e")
            }
            return result
        }

        private fun bluetoothEntries(context: Context): List<Entry> {
            return BtCalls.pairedPhones(context).map {
                val name = BtCalls.deviceName(it)
                val intent = Intent(context, BtCallActivity::class.java)
                intent.action = BtCalls.ACTION_OUTGOING
                intent.putExtra(BtCalls.EXTRA_ADDRESS, it.address)
                intent.putExtra(BtCalls.EXTRA_NAME, name)
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                Entry(name, it.address.toByteArray(), intent)
            }
        }

        private fun build(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_quick)
            val online = CallMode.isOnline(context)
            val bluetooth = CallMode.isBluetooth(context)

            views.setTextViewText(
                R.id.widgetStatus,
                context.getString(if (bluetooth) R.string.mode_bluetooth else R.string.mode_wifi)
            )

            views.setInt(R.id.widgetModeWifi, "setBackgroundResource",
                if (!bluetooth) R.drawable.widget_btn_selected else R.drawable.widget_btn)
            views.setInt(R.id.widgetModeBt, "setBackgroundResource",
                if (bluetooth) R.drawable.widget_btn_selected else R.drawable.widget_btn)
            views.setInt(R.id.widgetOnline, "setBackgroundResource",
                if (online) R.drawable.widget_btn_online else R.drawable.widget_btn)
            views.setTextViewText(
                R.id.widgetOnline,
                context.getString(if (online) R.string.online else R.string.offline)
            )

            views.setOnClickPendingIntent(R.id.widgetModeWifi,
                ControlReceiver.pending(context, ControlReceiver.ACTION_MODE_WIFI, 1))
            views.setOnClickPendingIntent(R.id.widgetModeBt,
                ControlReceiver.pending(context, ControlReceiver.ACTION_MODE_BLUETOOTH, 2))
            views.setOnClickPendingIntent(R.id.widgetOnline,
                ControlReceiver.pending(context, ControlReceiver.ACTION_TOGGLE_ONLINE, 3))

            // tapping the title opens the app
            views.setOnClickPendingIntent(R.id.widgetTitle, PendingIntent.getActivity(
                context, 4, Intent(context, StartActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ))

            val entries = (if (bluetooth) bluetoothEntries(context) else wifiEntries(context)).take(3)
            val slots = intArrayOf(R.id.widgetSlot0, R.id.widgetSlot1, R.id.widgetSlot2)
            val avatars = intArrayOf(R.id.widgetAvatar0, R.id.widgetAvatar1, R.id.widgetAvatar2)
            val names = intArrayOf(R.id.widgetName0, R.id.widgetName1, R.id.widgetName2)
            val density = context.resources.displayMetrics.density

            for (i in slots.indices) {
                if (i < entries.size) {
                    val e = entries[i]
                    views.setViewVisibility(slots[i], View.VISIBLE)
                    views.setImageViewBitmap(avatars[i],
                        ContactAvatar.bitmap(context, e.key, e.name, (40 * density).toInt()))
                    views.setTextViewText(names[i], e.name)
                    views.setOnClickPendingIntent(slots[i], PendingIntent.getActivity(
                        context, 20 + i + (if (bluetooth) 10 else 0), e.intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    ))
                } else {
                    views.setViewVisibility(slots[i], View.GONE)
                }
            }

            if (entries.isEmpty()) {
                views.setViewVisibility(R.id.widgetEmpty, View.VISIBLE)
                views.setTextViewText(R.id.widgetEmpty,
                    context.getString(if (bluetooth) R.string.widget_no_bt else R.string.widget_no_contacts))
            } else {
                views.setViewVisibility(R.id.widgetEmpty, View.GONE)
            }

            return views
        }
    }
}
