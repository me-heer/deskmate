# How Deskmate works

## How it works

You install two apps: one on your laptop and one on your phone. There is no extra device to buy.

1. Open both apps and turn Bluetooth on for both. The laptop app uses your laptop's own Bluetooth to
   send a small signal.
2. The phone reads how strong the signal is, which gives a rough distance, and decides by itself
   whether to lock. A strong signal means you are at your desk, so your chosen apps lock.
3. Walk away. The signal gets weak, and the apps open again.

You don't need to pair the phone with the laptop. Once the laptop app is running, the phone finds the
laptop by its signal. [docs/protocol.md](protocol.md) has the details.

On Android, a single nearby laptop that is already paired with the phone is linked without asking.
This saves one tap. Any other laptop takes one tap, so a colleague's laptop is not linked by accident.
Without the laptop app, an Android phone can use a paired laptop by choosing **Use a paired laptop**
during setup, but it only knows whether the laptop is in Bluetooth range. That can include the next
room. An iPhone needs the laptop app.

- The app list can only be changed away from the desk. For the first 24 hours after the first laptop
  is linked in setup, it can be changed anywhere; after that it is read-only while locked. If you
  update from an older version, there is no first day.
- Common social apps that are installed are already picked. On iPhone, Apple's picker asks you to pick
  them once. On Android, an accessibility service covers locked apps. It learns which app is open and
  cannot read your screen. On iPhone, Screen Time covers them.
- On Android, when a locked app is open, a cover shows its icon and a button to close it or open it.
  When the lock lets go while that cover is showing, the app opens by itself after about 1.2 seconds.
  The button stays. On iPhone, Screen Time covers the app with **Locked**; when the lock lets go, the
  cover goes away and you open the app.
- There is no server, no account, and no tracking. The Android app has no internet permission at all.
- It is a nudge for yourself, not a parental control. Uninstalling the app, turning off its permission,
  or quitting the computer app gets past it.

## The exact rules

- The phone locks when the median signal over the last 5 seconds is at or above the reach you chose.
  It opens when the median over 9 seconds is 6 dB weaker. Single readings jump around by that much
  while nothing moves. While walking and for 5 seconds after, and for the first 10 seconds after it
  starts listening, it also checks shorter windows with at least 4 readings: it locks on a 1.2-second
  median at least 4 dB above the reach, or a 3-second median at the reach. It opens on a 2.5-second
  median at least 6 dB below the leaving edge, or a 6-second median below it. While moving and
  scanning low-latency, 4 seconds of silence also opens apps. After the first laptop is linked, the
  phone measures your desk by itself for 10 seconds.
- The Distance screen can also measure the whole room over 30 seconds. Each second it takes a median
  over the last 3 seconds, needs at least 15 of the 30 samples, and sets the reach to the weaker of
  the weakest median and the strongest median minus 6 dB, between -90 and -51 dBm. Home then shows
  "In the room" until the ring is dragged or the desk is measured again.

## Limits

- **iPhone:** If you swipe Deskmate away in the app switcher, locked apps stay locked until you open
  Deskmate again. If you turn Bluetooth off, nothing changes, because silence proves nothing. From
  iOS 26 on, iOS may not restart Deskmate by itself after Bluetooth comes back, so open it once.
  After a restart, Deskmate starts working when you unlock the iPhone for the first time. Turning off
  Screen Time access for Deskmate, or deleting it, opens all apps. The app stops opening when its
  profile expires, after at most a year. Run it from Xcode again.
- **Android:** If Android turns off the accessibility service, Home says Off and offers a button to
  open Accessibility. Force stop in Android's settings stops Deskmate until you open it and turn it
  on again under Accessibility, because no app can restart itself after that. A phone may refuse the
  Accessibility switch for an APK installed by hand. The app shows where to allow restricted
  settings. There is no permanent notification. A check about every 15 minutes, which
  survives a restart, posts one notification while the service is off. It never posts twice for the
  same stop, and the notification disappears when the service runs again. Android may ask once
  during setup to leave Deskmate out of battery optimization. A refusal does not block setup.
- **Not heard:** When Deskmate is open and the phone cannot hear a linked laptop for 8 seconds,
  Home says so. If a paired laptop still answers a Bluetooth connection, Home names it and says
  Deskmate is not answering there, so nothing locks. Unpaired laptops, and an iPhone when the
  connection has faded, can only say the laptop is not heard.

## Privacy

While Deskmate is on, the computer broadcasts a Bluetooth address that does not change. Anyone
nearby can read it and could recognize that computer again. The computer's name is also readable.

## Updates

Install a newer version over the old one. Your settings and linked laptops stay. Android can also
update automatically with Obtainium; see [Android install](install.md#android). See [Install](install.md)
for the update steps on each system.

## Build

- **Android** (`android/`): Kotlin, Jetpack Compose. Run `cd android && gradle assembleDebug` (JDK 21, Android SDK 36, Gradle 9.6 or later).
- **iPhone** (`ios/`): SwiftUI, Screen Time. See [ios/README.md](../ios/README.md).
- **Mac** (`mac/`): SwiftUI menu bar app. See [mac/README.md](../mac/README.md).
- **Windows and Linux** (`desktop/`): Tauri. See [desktop/README.md](../desktop/README.md).
- **Design** (`design/`): Icon and Funnel Display font. See [docs/design.md](design.md).

Bug reports about the wrong moment to lock or open are most useful with the signal numbers from the
Distance screen.

## License

[MIT](../LICENSE). Funnel Display is under the [SIL Open Font License](../design/fonts/FunnelDisplay-OFL.txt).
