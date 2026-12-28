# Deskmate for Mac

A menu bar app that tells phones how near this Mac is. macOS 14 or later, Apple silicon or Intel.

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
