/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/*
 * Buttons of the widget and of the notification: switch the mode and go online or offline.
 */
class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_MODE_WIFI -> CallMode.set(context, CallMode.WIFI)
            ACTION_MODE_BLUETOOTH -> CallMode.set(context, CallMode.BLUETOOTH)
            ACTION_TOGGLE_ONLINE -> {
                if (CallMode.isOnline(context)) {
                    goOffline(context)
                } else {
                    goOnline(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_MODE_WIFI = "d.d.meshenger.hotspot.MODE_WIFI"
        const val ACTION_MODE_BLUETOOTH = "d.d.meshenger.hotspot.MODE_BLUETOOTH"
        const val ACTION_TOGGLE_ONLINE = "d.d.meshenger.hotspot.TOGGLE_ONLINE"

        private const val OFFLINE_CHANNEL = "hotspot_offline"
        private const val OFFLINE_NOTIFICATION_ID = 4202

        fun pending(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, ControlReceiver::class.java)
            intent.action = action
            return PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun goOnline(context: Context) {
            val app = context.applicationContext
            CallMode.setOnline(app, true)
            cancelOfflineNotification(app)
            MainService.start(app)
            CallMode.notifyChanged(app)
        }

        fun goOffline(context: Context) {
            val app = context.applicationContext
            CallMode.setOnline(app, false)
            BtCalls.stopServer()
            MainService.stop(app)
            showOfflineNotification(app)
            CallMode.notifyChanged(app)
        }

        // A small notification that stays after going offline, so you can come back online from it.
        fun showOfflineNotification(context: Context) {
            try {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    manager.createNotificationChannel(
                        NotificationChannel(OFFLINE_CHANNEL, context.getString(R.string.offline), NotificationManager.IMPORTANCE_LOW)
                    )
                }
                val open = PendingIntent.getActivity(
                    context, 0, Intent(context, StartActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(context, OFFLINE_CHANNEL)
                    .setSmallIcon(R.drawable.ic_logo)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(context.getString(R.string.offline_notification_text))
                    .setSilent(true)
                    .setAutoCancel(false)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(open)
                    .addAction(0, context.getString(R.string.go_online), pending(context, ACTION_TOGGLE_ONLINE, 3))
                    .build()
                manager.notify(OFFLINE_NOTIFICATION_ID, notification)
            } catch (e: Exception) {
                Log.w(this, "showOfflineNotification() $e")
            }
        }

        fun cancelOfflineNotification(context: Context) {
            try {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .cancel(OFFLINE_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }
    }
}
