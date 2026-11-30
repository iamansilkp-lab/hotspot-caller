# Hotspot Caller

**Free phone calls between two phones with no internet and no SIM: over one phone's hotspot or a shared Wi-Fi, with your Bluetooth headset.**

Hotspot Caller is for the moment you are out walking with a friend, mobile data is gone, and you still want to talk hands-free like on a normal phone call, not push-to-talk like a walkie-talkie. Turn on the hotspot on one phone, join it with the other, and call.

It is a fork of the open-source [Meshenger](https://github.com/meshenger-app/meshenger-android) by the Meshenger contributors, with automatic contact discovery for hotspots and a phone-style call screen.

<img src="docs/hotspot-screenshots/contacts.png" width="220"> <img src="docs/hotspot-screenshots/call.png" width="220"> <img src="docs/hotspot-screenshots/bluetooth-mode.png" width="220"> <img src="docs/hotspot-screenshots/pin-lock.png" width="220"> <img src="docs/hotspot-screenshots/app-lock-settings.png" width="220">

## Download

**[Download the latest APK from Releases](https://github.com/iamansilkp-lab/hotspot-caller/releases/latest)**

On your phone: open the link, tap `HotspotCaller-*.apk`, and allow "Install unknown apps" for your browser when Android asks. The app installs next to the original Meshenger (it has its own app id `d.d.meshenger.hotspot`).

## Features

- **Two ways to connect, chosen with a button on the home screen:**
  - **Wi-Fi / Hotspot:** one phone's hotspot or a shared Wi-Fi (no internet needed).
  - **Bluetooth:** phone to phone over Bluetooth, no Wi-Fi at all. Pair the two phones in Android's Bluetooth settings once, then tap the other phone to call. *New and experimental: see Limitations.*
- **Home screen widget:** pick the mode, go online or offline, and call a contact (or a paired phone) with one tap.
- **App lock:** protect the app with a 4-digit PIN and, if your phone has one, your fingerprint. Menu > App lock. You choose when it locks again (immediately, or after 15 seconds up to 30 minutes). Closing the app locks it right away. Calls still ring normally while the app is locked.
- **Notification controls:** switch mode or go offline/online straight from the notification shade.
- **Live, full-duplex voice calls** like a normal phone call. Works with Bluetooth headsets.
- **No internet, no accounts, no servers.** Calls go directly from phone to phone, encrypted.
- **Works on a hotspot.** Phones on a hotspot get a new IP address every time. The app finds your contacts again automatically, so you scan each other's QR code only once.
- **Black, iPhone-style dark design:** pure black background, dark grey panels, a round keypad, green and red call buttons and new line icons for mute, speaker, video and more.
- **Phone-style call screen:** large contact picture, name, call timer, round mute / speaker / video buttons, red End button, and green Accept / red Decline for incoming calls.
- **Incoming calls open over the lock screen** (full-screen call notification).
- **Contact pictures:** choose a photo for each contact, or get a colored circle with their initial.
- **Speed dial:** put a contact on your home screen and call with one tap. The app offers this right after you scan a QR code. You can also long-press a contact, or long-press the app icon.
- Video calls and everything else Meshenger offers.

## How to use (Bluetooth mode)

1. On both phones, pair them in Android **Settings > Bluetooth** (the home screen has a "Pair new phone" button that opens it).
2. Open Hotspot Caller on both phones and tap **Bluetooth** on the home screen.
3. Tap the other phone in the list to call. Your Bluetooth headsets keep working: the app sends the call audio to the headset.

Bluetooth range is about 10 meters, and the sound is telephone quality.

## How to use (Wi-Fi / Hotspot)

1. Install the app on both phones.
2. On each phone, open the app, then show your QR code (round button) on one phone and scan it with the other. Do this in both directions, so each phone has the other as a contact.
3. Turn on the **hotspot** on one phone and connect the other phone to it. Mobile data can stay off. If Android asks whether to stay connected to a network with no internet, choose **yes**.
4. Open the app on both phones. After a few seconds your friend's dot turns green. Tap them to call.
5. Allow the microphone, notifications and Bluetooth ("Nearby devices") permissions when asked.

## What is different from Meshenger

| | Meshenger | Hotspot Caller |
|---|---|---|
| Contact addresses | Fixed IP from the QR code | Found automatically on the local network (UDP discovery) |
| Wi-Fi without internet | Android may send traffic to mobile data | App traffic is bound to that Wi-Fi |
| Look | Plain Material | Black iPhone-style dark design |
| Call screen | Basic | Phone-style, with pictures and timer |
| Incoming call on lock screen | Depends on overlay permission | Full-screen call notification |
| Speed dial | No | Yes |

How the discovery works, in short: each phone sends a small UDP announcement (port 10003) with a short non-secret fingerprint of its public key to the local network. When a phone hears a contact's fingerprint, it remembers the sender's current IP address and pings it. Calls are still authenticated by the existing public-key handshake, so a forged announcement can at worst make the app try a wrong address. See [HOTSPOT.md](HOTSPOT.md) for the technical details.

## Privacy

- No accounts, no analytics, no advertising, no servers.
- Voice and video go directly between the two phones and are encrypted.
- The app lock PIN is stored only as a salted hash on your phone. The app also hides its content in the recent apps list while the lock is on.
- Contact pictures stay on your phone. They are not sent to anyone.
- The app needs the microphone for calls, the camera for QR codes and video, notifications for incoming calls, and Bluetooth for headsets.

## Limitations

- Both phones need the same app. The original Meshenger does not announce itself, so it cannot be discovered automatically.
- Phones must be on the same local network (the same hotspot or Wi-Fi). It does not call through the internet or across firewalls and NAT.
- Contacts from the original Meshenger do not carry over. Pair again by QR code.
- Contact pictures are not part of the backup file.
- Some phones stop apps in the background to save battery. If calls do not arrive, turn off battery optimization for the app.
- **Bluetooth mode is new.** It has been built and its screens checked, but the audio has not yet been tested between two real phones. Range is about 10 meters. Please report problems.
- This is a debug-signed build, not yet on the Play Store.

## Build from source

You need JDK 17 and the Android SDK (platform 34, build tools 35).

```
./gradlew assembleHotspotDebug
# app/build/outputs/apk/hotspot/debug/app-hotspot-debug.apk
```

## Credits and license

Hotspot Caller is based on **[Meshenger](https://github.com/meshenger-app/meshenger-android)** by the Meshenger contributors, which is released under the GNU General Public License v3.0 or later. The original README is kept in [docs/UPSTREAM_README.md](docs/UPSTREAM_README.md). Meshenger and its logo are not used as the name or icon of this app.

This project is released under the same license: **GPL-3.0-or-later**. See [LICENSE](LICENSE). You may use, modify and share it under those terms, and you must keep the source available when you distribute a version of it.

WebRTC is used for the audio and video transport, and libsodium for the encryption.

## Contributing

Bug reports and pull requests are welcome. When you report a problem with a call, please say which of these happens:

- the contact never turns green,
- the contact turns green but the call does not connect,
- the call connects but there is no sound.

Each of these points to a different cause.
