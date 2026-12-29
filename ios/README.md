# Deskmate for iPhone

Locks the apps you choose while the iPhone is near a computer that runs Deskmate, and opens them when
you leave. iOS 17 or later.

**The computer needs Deskmate 3 or later too.** iOS hides Bluetooth addresses from apps, so an iPhone recognizes a
computer only by the signal Deskmate sends from it.

## Install it on your iPhone

There is no download. Apple allows Family Controls, which locks apps, only in the paid Apple Developer
Program, and must approve sharing the app through TestFlight or the App Store, for the app and for its
extension.

You need a Mac with Xcode 26 or later and a paid Apple Developer Program membership. Apple does not
offer Family Controls to free accounts. For the short steps, see [docs/install.md](../docs/install.md#iphone).

1. Create `ios/Config/Local.xcconfig` with your team and a bundle ID of your own. Your team ID is under
   Membership details on developer.apple.com.

   ```
   DEVELOPMENT_TEAM = ABCDE12345
   DESKMATE_ID = com.example.deskmate
   ```

2. Connect the iPhone and turn on Developer Mode under Settings, Privacy & Security.
3. Open `ios/Deskmate.xcodeproj`, choose your iPhone at the top, and press Run. Xcode registers the
   app and its extension, and creates the profiles.
4. Open Deskmate on your computer, then follow the setup on the iPhone.

The app stops opening when its profile expires, after at most a year. Run it from Xcode again.

Giving the app to others through TestFlight or the App Store takes Apple's approval of the
[Family Controls entitlement](https://developer.apple.com/contact/request/family-controls-distribution),
for the app and for its extension.

## Develop

`Deskmate.xcodeproj` needs no other tools. Folders in it follow the disk, so new files appear by
themselves.

```sh
cd ios
xcodebuild test -scheme Deskmate -destination 'platform=iOS Simulator,name=iPhone 17'
```

The simulator has no Bluetooth, so `SimulatedRadio` pretends you sit next to a MacBook Pro for 20
seconds, walk away for 30, and so on. It does not cover locked apps either. Screen Time access works
there once Face ID is on:

```sh
xcrun simctl spawn booted notifyutil -s com.apple.BiometricKit.enrollmentChanged 1 -p com.apple.BiometricKit.enrollmentChanged
xcrun simctl spawn booted notifyutil -p com.apple.BiometricKit_Sim.pearl.match  # Your face, when iOS asks.
```

| File | Does |
| --- | --- |
| `Desk.swift` | Holds the state, and locks and opens the apps |
| `Proximity.swift` | Decides whether you are at your desk. The same rules as `Proximity.kt` |
| `Radio.swift` | Connects to the computer and reads its signal strength |
| `Settings.swift` | What the phone remembers |
| `../DeskmateShield/` | The screen iOS shows over a locked app |

## When it cannot react

- **You swipe Deskmate away in the app switcher.** iOS then wakes it for nothing. Locked apps stay
  locked until you open Deskmate again.
- **You turn Bluetooth off.** Nothing changes, because silence then proves nothing. From iOS 26 on, iOS
  may also not restart Deskmate by itself after Bluetooth comes back, so open it once.
- **You restart the iPhone.** Deskmate starts working after you unlock it for the first time.
- **You turn off Screen Time access for Deskmate, or delete it.** All apps open.
