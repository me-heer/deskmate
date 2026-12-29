# Deskmate for Mac

A menu bar app that tells phones how near this Mac is. macOS 14 or later, Apple silicon or Intel.

## Install

Download [Deskmate-mac.zip](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-mac.zip) and unzip it. Move `Deskmate.app` to Applications. Open it once, then open System Settings, Privacy & Security, click Open Anyway, and click Open. Click Allow when macOS asks to use Bluetooth. You do not need a developer account to use the app. It is not notarized, so macOS warns the first time.

For step-by-step instructions, see [docs/install.md](../docs/install.md#mac).

## Build

```sh
./mac/Scripts/build-app.sh
cp -R mac/dist/Deskmate.app /Applications/
open /Applications/Deskmate.app
```

Building needs only the command line tools (`xcode-select --install`). Click **Allow** when macOS asks
about Bluetooth.

The script also writes `mac/dist/Deskmate-<version>.zip` to share. macOS blocks a downloaded app that
Apple has not notarized until its user clicks **Open Anyway** under System Settings, Privacy & Security.
To avoid that, sign with a Developer ID and notarize the zip:

```sh
SIGN_AS="Developer ID Application: Your Name (ABCDE12345)" ./mac/Scripts/build-app.sh
```

`Broadcaster.swift` implements `docs/protocol.md`. The names in that protocol are in
`apple/Sources/DeskmateKit/Beacon.swift`, which the iPhone app uses too.
