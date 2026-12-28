<img src="design/icon-rounded.svg" width="112" alt="">

# Deskmate

Deskmate locks distracting apps on your phone while the phone is near your laptop. Step away and
they let go.

<p>
  <img src="docs/images/near.png" width="180" alt="Near screen">
  <img src="docs/images/away.png" width="180" alt="Away screen">
  <img src="docs/images/locked.png" width="180" alt="Locked app screen">
  <img src="docs/images/distance.png" width="180" alt="Distance screen">
</p>

## Install

Downloads are on the [releases page](https://github.com/me-heer/deskmate/releases/latest).

**The iPhone app needs a paid Apple Developer membership and a Mac with Xcode 26 or later to install.**
Apple does not offer Family Controls, which locks apps, to free accounts.

Open the computer app, then open the phone app and allow what it asks for. The computer app starts at
login by itself. The phone finds the computer without pairing.

| System | Needs | Get it |
| --- | --- | --- |
| Android | Android 14 | `deskmate.apk` |
| iPhone | iOS 17 | [Build and install from Xcode](ios/README.md) |
| Mac | macOS 14, Apple silicon or Intel | `Deskmate-mac.zip` |
| Windows | Windows 10 or 11, with a Bluetooth LE adapter | `.exe` installer |
| Linux | BlueZ, with a Bluetooth LE adapter | `.deb` or `.AppImage` |

- **iPhone:** The computer needs Deskmate 3 or later too. iOS hides Bluetooth addresses from apps, so
  the iPhone recognizes a computer only by the signal Deskmate sends. The app stops opening when its
  profile expires, after at most a year. Run it from Xcode again. Giving the app to others through
  TestFlight or the App Store needs Apple's approval of the Family Controls entitlement, for the app
  and for its extension.
- **Mac and Windows:** The downloads are not signed with a paid certificate, so the system warns you
  the first time. On a Mac, open the app once, then choose **Open Anyway** in System Settings, Privacy
  & Security. Click **Allow** when macOS asks about Bluetooth.
- **Computers:** The app needs a Bluetooth adapter that can act as a Bluetooth LE peripheral. It tells
  you when it cannot.
- **Android:** The app also works without the computer app through a paired laptop. It then only knows
  whether the laptop is in Bluetooth range, which can include the next room.

## How it works

The computer app broadcasts a Bluetooth signal. The phone measures how strong it is, which gives a
rough distance, and decides by itself whether to lock. [docs/protocol.md](docs/protocol.md) has the
details.

- The phone locks when the median signal over the last 5 seconds is at or above the reach you chose.
  It opens when the median over 9 seconds is 6 dB weaker. Single readings jump around by that much
  while nothing moves. After the first laptop is linked, the phone measures your desk by itself for
  10 seconds.
- Common social apps that are installed are already picked. On iPhone, Apple's picker asks you to pick
  them once. On Android, an accessibility service covers locked apps. It learns which app is open and
  cannot read your screen. On iPhone, Screen Time covers them.
- When a locked app is open, a cover shows its icon and a button to close it or open it. When the lock
  lets go while that cover is showing, the app opens by itself after about 1.2 seconds. The button
  stays.
- There is no server, no account, and no tracking. The Android app has no internet permission at all.
- It is a nudge for yourself, not a parental control. Uninstalling the app, turning off its permission,
  or quitting the computer app gets past it.

## Limits

- **iPhone:** If you swipe Deskmate away in the app switcher, locked apps stay locked until you open
  Deskmate again. If you turn Bluetooth off, nothing changes, because silence proves nothing. From
  iOS 26 on, iOS may not restart Deskmate by itself after Bluetooth comes back, so open it once.
  After a restart, Deskmate starts working when you unlock the iPhone for the first time. Turning off
  Screen Time access for Deskmate, or deleting it, opens all apps.
- **Android:** If Android turns off the accessibility service, Home says Off and offers a button to
  open Accessibility. Force stop in Android's settings stops Deskmate until you open it and turn it
  on again under Accessibility, because no app can restart itself after that. A phone may refuse the
  Accessibility switch for an APK installed by hand. The app shows where to allow restricted
  settings. There is no permanent notification. A check about every 15 minutes, which
  survives a restart, posts one notification while the service is off. It never posts twice for the
  same stop, and the notification disappears when the service runs again. Android may ask once
  during setup to leave Deskmate out of battery optimization. A refusal does not block setup.

## Privacy

While Deskmate is on, the computer broadcasts a Bluetooth address that does not change. Anyone
nearby can read it and could recognize that computer again. The computer's name is also readable.

## Build

| Folder | What | How |
| --- | --- | --- |
| `android/` | Kotlin, Jetpack Compose | `cd android && gradle assembleDebug` (JDK 21, Android SDK 36, Gradle 9.6 or later) |
| `ios/` | SwiftUI, Screen Time | [ios/README.md](ios/README.md) |
| `mac/` | SwiftUI menu bar app | [mac/README.md](mac/README.md) |
| `desktop/` | Tauri, for Windows and Linux | [desktop/README.md](desktop/README.md) |
| `design/` | Icon and Funnel Display font | [docs/design.md](docs/design.md) |

Bug reports about the wrong moment to lock or open are most useful with the signal numbers from the
Distance screen.

## License

[MIT](LICENSE). Funnel Display is under the [SIL Open Font License](design/fonts/FunnelDisplay-OFL.txt).
