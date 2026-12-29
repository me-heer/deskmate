# Set up Deskmate with an AI agent

Use this guide on the user's computer with the phone connected by USB. Install the computer app, install the phone app, then finish setup.

## Rules

- Download Deskmate only from `github.com/me-heer/deskmate` and its release links in this guide. Do not use other download sites.
- Tell the user what each permission is for and get a yes before turning on Accessibility, granting permissions, or bypassing a system warning.
- Never uninstall Deskmate to fix an install error without asking first. Uninstalling deletes the user's settings and linked laptops.
- Turn off USB debugging on an Android phone when you are done.
- Stop and ask the user if a requirement is missing or a system prompt needs their choice.

## 1. Install the computer app

Detect the system first. On macOS or Linux, run `uname -s`. On Windows, check `[System.Environment]::OSVersion.Platform` in PowerShell. Follow only the section for that system.

### macOS

Download and install the app:

```sh
dir=$(mktemp -d)
base="https://github.com/me-heer/deskmate/releases/latest/download"
curl -fL -o "$dir/Deskmate-mac.zip" "$base/Deskmate-mac.zip"
mkdir -p "$dir/app"
ditto -x -k "$dir/Deskmate-mac.zip" "$dir/app"
pkill -x Deskmate 2>/dev/null || true
sleep 1
rm -rf /Applications/Deskmate.app
mv "$dir/app/Deskmate.app" /Applications/
```

The app is not notarized. A file downloaded with `curl` normally has no quarantine flag, so macOS may not warn. If macOS blocks it, tell the user the app comes from the Deskmate GitHub release and is not signed with a paid certificate. Get a yes before bypassing the warning. After a yes, the user can open **System Settings**, **Privacy & Security**, click **Open Anyway**, enter their password if asked, then click **Open**. Or run:

```sh
xattr -dr com.apple.quarantine /Applications/Deskmate.app
```

Start it:

```sh
open /Applications/Deskmate.app
```

macOS asks to let Deskmate use Bluetooth. Tell the user Bluetooth is needed to broadcast a signal so the phone knows how close it is. Ask them to click **Allow**, then check that the process runs:

```sh
pgrep -x Deskmate
```

Ask the user whether the window says **On**. If it says **Waiting**, read the message in the window and fix or report it. The first launch turns on **Open at login** by itself.

### Windows

Download and install in PowerShell:

```powershell
$base = "https://github.com/me-heer/deskmate/releases/latest/download"
$file = Join-Path $env:TEMP "Deskmate-windows.exe"
curl.exe -fL -o $file "$base/Deskmate-windows.exe"
Start-Process -FilePath $file -Wait
```

If Windows shows the SmartScreen warning, tell the user the installer is not signed with a paid certificate. Get a yes before bypassing the warning. After a yes, the user clicks **More info**, then **Run anyway**. Alternatively, after the yes, run `Unblock-File -Path $file` before `Start-Process`.

Start Deskmate from the Start menu if the installer does not start it. If the app is in the default folder, this also works:

```powershell
Start-Process "$env:LOCALAPPDATA\Deskmate\Deskmate.exe"
```

Check that it runs:

```powershell
Get-Process | Where-Object { $_.ProcessName -ieq "Deskmate" }
```

Ask the user whether the window says **On**. If it says **Waiting**, read the message in the window and fix or report it.

### Linux

If `apt-get` and `dpkg` exist, use the `.deb`. Otherwise use the AppImage.

```sh
dir=$(mktemp -d)
base="https://github.com/me-heer/deskmate/releases/latest/download"
if command -v apt-get >/dev/null && command -v dpkg >/dev/null; then
  curl -fL -o "$dir/Deskmate-linux.deb" "$base/Deskmate-linux.deb"
  sudo apt-get install -y "$dir/Deskmate-linux.deb"
  deskmate >/dev/null 2>&1 &
else
  mkdir -p "$HOME/Applications"
  curl -fL -o "$HOME/Applications/Deskmate-linux.AppImage" \
    "$base/Deskmate-linux.AppImage"
  chmod +x "$HOME/Applications/Deskmate-linux.AppImage"
  "$HOME/Applications/Deskmate-linux.AppImage" >/dev/null 2>&1 &
fi
```

If `sudo` asks for a password, ask the user to enter it. If no app menu entry starts, run `deskmate` for the `.deb` or `"$HOME/Applications/Deskmate-linux.AppImage"` for the AppImage.

Check that it runs:

```sh
pgrep -x deskmate
```

Ask the user whether the window says **On**. If it says **Waiting**, read the message in the window. BlueZ must be running and the Bluetooth adapter must be able to broadcast. Fix or report what the message says.

## 2. Install the phone app

Ask the user whether the phone is Android or iPhone. Follow only that section.

### Android

Get `adb`. Check it first:

```sh
adb version
```

If `adb` is missing, install Android SDK Platform-Tools with the system package manager. On macOS, `brew install --cask android-platform-tools`. On Debian or Ubuntu, `sudo apt-get install -y adb`. On Windows, use `winget install Google.PlatformTools` or Android Studio's SDK Manager. Check `adb version` again.

Ask the user to turn on USB debugging. Menu names and paths vary by phone maker. If a step is not where it says, use the search in **Settings** to find **Build number**, then **Developer options**.

1. Open **Settings**, **About phone**, and tap **Build number** seven times.
2. Open **Settings**, **System**, **Developer options**, and turn on **USB debugging**.
3. Connect the phone by USB. Tap **Allow** on the **Allow USB debugging?** prompt.

Check that `adb devices -l` lists the phone as `device`, not `unauthorized`. If there is more than one device, add `-s <serial>` to every `adb` command.

Download the APK from the release link and install it over any existing copy:

```sh
dir=$(mktemp -d)
base="https://github.com/me-heer/deskmate/releases/latest/download"
curl -fL -o "$dir/deskmate.apk" "$base/deskmate.apk"
adb install -r "$dir/deskmate.apk"
```

On Windows PowerShell, use `curl.exe -fL -o "$env:TEMP\deskmate.apk" "https://github.com/me-heer/deskmate/releases/latest/download/deskmate.apk"` and `adb install -r "$env:TEMP\deskmate.apk"`.

If the install fails, do not uninstall Deskmate without asking the user. Uninstalling deletes their settings and linked laptops. Show the error and ask how to proceed.

Start Deskmate:

```sh
adb shell am start -n in.mihirj.deskmate/.MainActivity
```

Finish setup on the phone:

1. **Bluetooth:** Tell the user this permission lets Deskmate hear the computer's Bluetooth signal. Get a yes. The user taps **Allow Bluetooth**, then **Allow** for Nearby devices. Alternatively, after the yes, run:

   ```sh
   adb shell pm grant in.mihirj.deskmate android.permission.BLUETOOTH_SCAN
   adb shell pm grant in.mihirj.deskmate android.permission.BLUETOOTH_CONNECT
   ```

2. **Accessibility:** Tell the user this lets Deskmate see which app is open so it can cover the apps they chose. It cannot read the screen. Get a yes before turning it on.

   The user can tap **Open Accessibility**, turn on **Deskmate**, and approve **Restricted setting** if Android asks. In that case, open **App info** for Deskmate, tap the three-dot menu at the top, tap **Allow restricted settings**, then return to Accessibility and turn on **Deskmate**.

   On macOS or Linux, you can use `adb`. On Windows, do not use this shell code in PowerShell; let the user turn on **Deskmate** in the phone's Accessibility settings instead.

   To turn it on with `adb`, read the current value first and keep every existing service. Never overwrite other services:

   ```sh
   SERVICE=in.mihirj.deskmate/in.mihirj.deskmate.Guard
   CURRENT=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
   if [ -z "$CURRENT" ] || [ "$CURRENT" = "null" ]; then
     NEW="$SERVICE"
   else
     case ":$CURRENT:" in
       *":$SERVICE:"*) NEW="$CURRENT" ;;
       *) NEW="$CURRENT:$SERVICE" ;;
     esac
   fi
   adb shell settings put secure enabled_accessibility_services "$NEW"
   adb shell settings put secure accessibility_enabled 1
   ```

3. **Battery:** Android asks to let Deskmate run without battery optimization. Tell the user this helps Android keep the lock service running. Get a yes before allowing it. A refusal does not block setup. If the question does not appear, skip it.

4. **Laptop:** Keep the computer app running. Wait for the laptop name to appear in Deskmate and tap **This is my desk**. A single nearby paired laptop links without asking. If no computer app is running, the user can tap **Use a paired laptop** and pick their laptop.

5. **Apps:** Common social apps are already picked. The user can tap **Apps**, pick apps in **Which apps?**, and tap **Done**. After the first 24 hours, this list can only be changed away from the desk.

6. **Notifications:** Android may ask to send notifications. Tell the user Deskmate uses one notification only if Android turns off the Accessibility service. Get a yes before granting it. After a yes, you can run `adb shell pm grant in.mihirj.deskmate android.permission.POST_NOTIFICATIONS`, or the user can tap **Allow**.

When setup is done, tell the user to turn off **USB debugging** in **Settings**, **System**, **Developer options**, then unplug the cable.

### iPhone

Stop now if any of these is missing:

- The computer is not a Mac.
- Xcode is missing or older than Xcode 26. Check `xcodebuild -version`. Also check `xcode-select -p` points inside Xcode, not Command Line Tools.
- The user does not confirm a paid Apple Developer Program membership. Ask the user to confirm and give their 10-character Team ID.

Check `security find-identity -v -p codesigning` for an Apple Development identity. If none is listed, ask the user to sign in to their paid account in Xcode and stop.

Ask the user to connect and unlock the iPhone, trust the Mac, and turn on **Developer Mode** under **Settings**, **Privacy & Security**. Then list the device:

```sh
xcrun devicectl list devices
```

Use the connected iPhone's device identifier as `UDID`. Ask the user for their Team ID and a bundle ID of their own, for example `com.yourname.deskmate`. Set them in `TEAM_ID` and `BUNDLE_ID`. Download the project and create its local signing file:

```sh
dir=$(mktemp -d)
TEAM_ID=YOUR_TEAM_ID
BUNDLE_ID=com.yourname.deskmate
git clone --depth 1 https://github.com/me-heer/deskmate.git "$dir/deskmate"
cat > "$dir/deskmate/ios/Config/Local.xcconfig" <<EOF
DEVELOPMENT_TEAM = $TEAM_ID
DESKMATE_ID = $BUNDLE_ID
EOF
```

Build the app:

```sh
xcodebuild -project "$dir/deskmate/ios/Deskmate.xcodeproj" \
  -scheme Deskmate -configuration Debug \
  -destination "platform=iOS,id=$UDID" \
  -derivedDataPath "$dir/build" \
  -allowProvisioningUpdates -allowProvisioningDeviceRegistration build
```

The built app is at `$dir/build/Build/Products/Debug-iphoneos/Deskmate.app`. Install it:

```sh
xcrun devicectl device install app --device "$UDID" \
  "$dir/build/Build/Products/Debug-iphoneos/Deskmate.app"
```

Launch it with the bundle ID chosen above:

```sh
xcrun devicectl device process launch --device "$UDID" "$BUNDLE_ID"
```

If signing fails because the account is not paid or not signed in, stop and report the error.

### Finish setup on the iPhone

1. Tell the user Bluetooth lets Deskmate hear the computer's signal. Get a yes before they tap **Allow Bluetooth**.
2. Tell the user Screen Time lets Deskmate cover the apps they choose and cannot see what they do in them. Get a yes before they tap **Allow Screen Time**.
3. The user picks apps in Apple's picker and taps **Done**.
4. Keep the computer app running. The user chooses their laptop and taps **This is my desk**.

The app stops opening when its profile expires, after at most a year. Run the same build and install commands again to renew it.

## Check with the user

Ask the user to do this check:

1. Sit at the desk with the computer app running. Open a chosen app on the phone. Deskmate should show **Locked** over the app.
2. Walk away from the desk with the phone. Deskmate should show **Away** and let go of the app. On Android, the app opens by itself after about 1.2 seconds. On iPhone, the cover goes away and the user opens the app.

If the lock does not start or let go, open Deskmate and check the **Reach** screen and the signal numbers.
