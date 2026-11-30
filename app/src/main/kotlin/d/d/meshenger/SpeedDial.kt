/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/*
 * Speed dial: a home screen shortcut that starts a call to one contact.
 * The shortcut opens StartActivity (which handles the database password and starts the service),
 * which then places the call.
 */
object SpeedDial {
    const val ACTION = "d.d.meshenger.SPEED_DIAL"
    const val EXTRA_KEY = "EXTRA_SPEED_DIAL_KEY"

    private fun shortcutId(contact: Contact) = "dial_" + ContactAvatar.key(contact.publicKey)

    private fun build(context: Context, contact: Contact): ShortcutInfoCompat {
        val intent = Intent(context, StartActivity::class.java)
        intent.action = ACTION
        intent.putExtra(EXTRA_KEY, Utils.byteArrayToHexString(contact.publicKey))
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

        val bitmap = ContactAvatar.bitmap(context, contact.publicKey, contact.name, 192)

        return ShortcutInfoCompat.Builder(context, shortcutId(contact))
            .setShortLabel(contact.name)
            .setLongLabel(context.getString(R.string.speed_dial_call, contact.name))
            .setIcon(IconCompat.createWithBitmap(bitmap))
            .setIntent(intent)
            .build()
    }

    fun isSupported(context: Context): Boolean {
        return ShortcutManagerCompat.isRequestPinShortcutSupported(context)
    }

    // Ask the launcher to put the contact on the home screen (the launcher shows its own confirmation).
    fun pin(context: Context, contact: Contact) {
        if (!isSupported(context)) {
            Toast.makeText(context, R.string.speed_dial_not_supported, Toast.LENGTH_LONG).show()
            return
        }
        try {
            ShortcutManagerCompat.requestPinShortcut(context, build(context, contact), null)
        } catch (e: Exception) {
            Log.e(this, "pin() $e")
            Toast.makeText(context, R.string.speed_dial_not_supported, Toast.LENGTH_LONG).show()
        }
    }

    // Ask after a new contact was added, then run the callback.
    fun offer(activity: Activity, contact: Contact, done: () -> Unit) {
        if (!isSupported(activity)) {
            done()
            return
        }
        AlertDialog.Builder(activity, R.style.AlertDialogTheme)
            .setTitle(R.string.speed_dial_offer_title)
            .setMessage(activity.getString(R.string.speed_dial_offer_message, contact.name))
            .setCancelable(false)
            .setPositiveButton(R.string.speed_dial_offer_yes) { _, _ ->
                pin(activity, contact)
                done()
            }
            .setNegativeButton(R.string.speed_dial_offer_no) { _, _ -> done() }
            .show()
    }

    // Long-pressing the app icon shows the first contacts. Pinned shortcuts get the current name and picture.
    fun refresh(context: Context) {
        try {
            val contacts = Database.getContacts().contactList.toList()
            QuickWidgetProvider.saveSnapshot(context, contacts)
            val shortcuts = contacts.map { build(context, it) }
            val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts.take(minOf(max, 4)))
            ShortcutManagerCompat.updateShortcuts(context, shortcuts)
        } catch (e: Exception) {
            Log.e(this, "refresh() $e")
        }
    }

    fun remove(context: Context, contact: Contact) {
        try {
            val id = shortcutId(contact)
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(id))
            ShortcutManagerCompat.disableShortcuts(
                context, listOf(id), context.getString(R.string.speed_dial_removed)
            )
        } catch (e: Exception) {
            Log.e(this, "remove() $e")
        }
    }

    // Called by StartActivity once the database is loaded.
    fun dial(context: Context, publicKeyHex: String) {
        val publicKey = Utils.hexStringToByteArray(publicKeyHex)
        val contact = if (publicKey != null) {
            Database.getContacts().getContactByPublicKey(publicKey)
        } else {
            null
        }

        if (contact == null) {
            Toast.makeText(context, R.string.speed_dial_contact_missing, Toast.LENGTH_LONG).show()
            return
        }

        if (contact.addresses.isEmpty()) {
            Toast.makeText(context, R.string.contact_has_no_address_warning, Toast.LENGTH_LONG).show()
            return
        }

        MainService.start(context.applicationContext)
        val intent = Intent(context, CallActivity::class.java)
        intent.action = "ACTION_OUTGOING_CALL"
        intent.putExtra("EXTRA_CONTACT", contact)
        context.startActivity(intent)
    }
}
