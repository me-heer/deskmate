#!/bin/sh
# Builds dist/Deskmate.app for Apple silicon and Intel, and dist/Deskmate-<version>.zip to download.
# Needs only the command line tools.
#
# It signs with your Apple Development identity when there is one, so macOS remembers the Bluetooth
# permission across rebuilds. Set SIGN_AS to use another, such as a Developer ID for a release.
set -eu

ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
APP="$ROOT/dist/Deskmate.app"
cd "$ROOT"

rm -rf dist
mkdir -p "$APP/Contents/MacOS"

# Building both at once with `swift build --arch` needs Xcode, so build one after the other.
for ARCH in arm64 x86_64; do
	swift build -c release --triple "$ARCH-apple-macosx14.0" --scratch-path ".build/$ARCH"
done
lipo -create .build/arm64/release/Deskmate .build/x86_64/release/Deskmate -output "$APP/Contents/MacOS/Deskmate"

cp Resources/Info.plist "$APP/Contents/"
mkdir -p "$APP/Contents/Resources/Fonts"
cp Resources/AppIcon.icns "$APP/Contents/Resources/"
cp Resources/qr.png "$APP/Contents/Resources/"
cp Resources/MenuOn.png Resources/MenuOn@2x.png Resources/MenuOn@3x.png "$APP/Contents/Resources/"
cp Resources/MenuOff.png Resources/MenuOff@2x.png Resources/MenuOff@3x.png "$APP/Contents/Resources/"
cp Resources/Fonts/FunnelDisplay.ttf Resources/Fonts/OFL.txt "$APP/Contents/Resources/Fonts/"

IDENTITY=${SIGN_AS:-$(security find-identity -v -p codesigning | awk -F'"' '/Apple Development/ { print $2; exit }')}
codesign --force --options runtime --sign "${IDENTITY:--}" "$APP"

VERSION=$(plutil -extract CFBundleShortVersionString raw Resources/Info.plist)
ditto -c -k --keepParent "$APP" "dist/Deskmate-$VERSION.zip"
echo "Built $APP and dist/Deskmate-$VERSION.zip"
