/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person

/*
 * Shows the call screen over the lock screen (like a normal phone call) via a full-screen
 * notification, or as a heads-up notification when the phone is in use.
 * The ringtone and vibration are played by CallActivity.
 */
object IncomingCallNotifier {
    private const val CHANNEL_ID = "hotspot_incoming_call"
    private const val NOTIFICATION_ID = 4201

    fun show(context: Context, contact: Contact) {
        val intent = Intent(context, CallActivity::class.java)
        intent.action = "ACTION_INCOMING_CALL"
        intent.putExtra("EXTRA_CONTACT", contact)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        post(context, contact.name, ContactAvatar.bitmap(context, contact.publicKey, contact.name, 128), intent)
    }

    // Bluetooth call: the avatar key is the device address
    fun showIntent(context: Context, name: String, avatarKey: ByteArray, intent: Intent) {
        post(context, name, ContactAvatar.bitmap(context, avatarKey, name, 128), intent)
    }

    private fun post(context: Context, title: String, avatar: android.graphics.Bitmap, intent: Intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.incoming_call_channel),
                    NotificationManager.IMPORTANCE_HIGH
                )
                channel.setSound(null, null)
                channel.enableVibration(false)
                channel.lockscreenVisibility = androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC
                context.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(channel)
            }

            val pending = PendingIntent.getActivity(
                context, NOTIFICATION_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val caller = Person.Builder().setName(title).build()
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_call_accept)
                .setContentTitle(title)
                .setContentText(context.getString(R.string.call_incoming))
                .setLargeIcon(avatar)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(true)
                .setTimeoutAfter(60_000)
                .setContentIntent(pending)
                .setFullScreenIntent(pending, true)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, pending, pending))
            }

            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        } catch (e: SecurityException) {
            Log.w(this, "show() notifications not allowed: $e")
        } catch (e: Exception) {
            Log.e(this, "show() $e")
        }
    }

    fun cancel(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
            Log.e(this, "cancel() $e")
        }
    }
}
