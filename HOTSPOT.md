# Hotspot Caller (fork of Meshenger)

A fork of [Meshenger](https://github.com/meshenger-app/meshenger-android) (GPL-3.0-or-later) that keeps calls working when two phones talk over one phone's **hotspot** or any DHCP Wi-Fi, where IP addresses change every time.

Everything else (QR pairing, encryption, WebRTC calls, Bluetooth headset routing) is unchanged from upstream. This fork has its own app id `d.d.meshenger.hotspot` and name "Hotspot Caller", so it installs next to the original.

## What was changed
- `Discovery.kt` (new): every phone announces a short, non-secret ID of its public key over UDP (port 10003) to the subnet broadcast address, the default gateway and the first address of each private subnet. When a contact's ID is heard, its current IP is used for the next call, and the contact is pinged so it turns green. Both sides answer each other, so the phone with the hotspot and the phone that joined it both learn each other's address. Calls stay authenticated by the existing public-key handshake; a forged announcement can only make the app try a wrong address.
- `LocalNetworkBinder.kt` (new): while the connected Wi-Fi has no internet, the app's traffic is bound to that Wi-Fi, so Android does not send local traffic to mobile data (or nowhere).
- `MainService.kt`: starts and stops the two above; holds a Wi-Fi multicast lock so power saving does not drop broadcasts.
- `AndroidManifest.xml`: `CHANGE_WIFI_MULTICAST_STATE` permission.
- `app/build.gradle`: new `hotspot` product flavor. `app/src/hotspot/res/values/strings.xml` sets the app name.

## Call screen and contacts (this version)
- `activity_call.xml`, `CallActivity.kt`: phone-style call screen with large contact picture, name, status and a running call timer, round labelled buttons (mute, speaker, video), red end button; incoming calls show green Accept and red Decline.
- `IncomingCallNotifier.kt`: full-screen call notification, so an incoming call opens the call screen over the lock screen like a normal call.
- `ContactAvatar.kt`: contact pictures (picked from the gallery in Contact details; stored as small JPEG files next to the database) and colored initials when there is none. Pictures are not part of the backup file.
- `SpeedDial.kt`: after scanning a QR code the app offers to put the contact on the home screen; long-press a contact > "Add to home screen" does the same, and the first contacts also appear when long-pressing the app icon. The shortcut opens the app and starts the call.
- Name "Hotspot Caller" and a new icon (`src/hotspot/res`).

## Black dark design (v1.4.0; v1.1.0 to v1.3.0 had a blue glass look)
Black iPhone-style dark look on every screen: `glass_bg.xml` (near-black background; the `glass_*` drawable names are kept from the earlier design), `glass_card.xml`, `glass_pill.xml`, `glass_dialog.xml`, `glass_button.xml`, and theme styles in `values/themes.xml` and `values/styles.xml` (popup menus, dialogs, tabs). The app is dark-only now; the old Night Mode setting no longer changes colors.

## Bluetooth mode, widget and notification controls
- `BtCall.kt`: Bluetooth calls. Paired phones connect over a Bluetooth (RFCOMM) socket; messages CALL / ACCEPT / HANGUP / AUDIO; audio is 16 kHz mono G.711 mu-law (128 kbit/s) with echo cancellation and noise suppression when the phone offers them. Only paired phones may call.
- `BtCallActivity.kt`: call screen for Bluetooth calls. Audio routing (headset, earpiece, speaker) reuses `RTCAudioManager`.
- `CallMode.kt`: the selected mode (Wi-Fi or Bluetooth) and online/offline state. Incoming calls are accepted on both networks while online.
- `QuickWidgetProvider.kt`, `ControlReceiver.kt`, `MainService.kt`: home screen widget, notification actions, and the offline notification.
- Home screen: mode buttons in `ContactListFragment.kt`.

## App lock
`AppLock.kt` (PIN hash, settings, relock after 15 seconds away), `LockActivity.kt` (glass PIN pad, fingerprint via AndroidX Biometric), `AppLockSettingsActivity.kt` (menu > App lock), and `BaseActivity.kt` (asks for the PIN when a screen with contacts or settings opens; call screens are exempt so calls always ring). The PIN is stored as a salted SHA-256 hash; five wrong tries wait 30 seconds.

## Build
Needs JDK 17 and the Android SDK (platform 34, build tools 35).

```
./gradlew assembleHotspotDebug
# app/build/outputs/apk/hotspot/debug/app-hotspot-debug.apk
```

## Using it
1. Install on both phones. Contacts from the original app do not carry over: pair again by QR once.
2. One phone turns on its hotspot, the other joins it. Mobile data can stay off. If Android asks whether to stay connected to a network without internet, say yes.
3. Open the app on both. The contact should turn green within a few seconds. Then call.
4. After the first pairing you do not need to scan again when the IP changes.
