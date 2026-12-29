# Install Deskmate

Pick the section for your phone and for your computer. The computer app and the phone app work together.

## Android

**You need:** Android 14 or later, and a phone with Bluetooth. You can use the computer app or, without it, a paired laptop. Without the computer app, Android only knows whether the paired laptop is in Bluetooth range, which can include the next room.

**Download:** [deskmate.apk](https://github.com/me-heer/deskmate/releases/latest/download/deskmate.apk)

**Steps:**

1. Tap the download link on your phone to download `deskmate.apk`.
2. Open **Downloads** and tap `deskmate.apk`. If Android blocks the install, open **Settings**, **Apps**, **Special app access**, **Install unknown apps**, choose your browser, and turn on **Allow from this source**.
3. Open Deskmate. Tap **Allow Bluetooth**, then **Allow** in the Android prompt for Nearby devices.
4. Tap **Open Accessibility** and turn on **Deskmate**. If Android says **Restricted setting**, go back to Deskmate and tap **Open App info**. In App info, tap the three-dot menu (⋮) at the top, tap **Allow restricted settings**, then return to Accessibility and turn on **Deskmate**.
5. If Android asks to let Deskmate run without battery optimization, tap **Allow**. You can skip it, and setup still continues.
6. Wait for your laptop to appear. Tap **This is my desk**. If it is the only paired laptop nearby, Deskmate links it without asking. If no computer app is running, tap **Use a paired laptop** and pick your laptop.
7. On Home, tap **Apps**, choose apps in **Which apps?**, and tap **Done**. Common social apps are already picked.
8. Android may ask to send notifications. Deskmate uses one notification only if Android turns off its Accessibility service. Allow or deny it.

**How to tell it works:** Sit at your desk with the computer app running and open Deskmate. It says **Near**. Open one of your chosen apps. It shows **Locked** and **Step away from your desk and Instagram lets go.** Walk away with the phone. Deskmate says **Away**, and the app opens by itself after about 1.2 seconds. The first time Home opens after setup, it says **All set. You can close Deskmate now.**

**How to update:** Install a newer `deskmate.apk` over the old app. Your settings and linked laptops stay. To get new versions automatically, add `https://github.com/me-heer/deskmate` in [Obtainium](https://github.com/ImranR98/Obtainium) and install Deskmate from there once. Android asks you to confirm that install. Later ones can install without asking.

**How to remove:** Open **Settings**, **Apps**, **Deskmate**, then tap **Uninstall**. You can also touch and hold the app icon and tap **Uninstall**. This removes the app's settings, linked laptops, and Accessibility service.

## iPhone

**You need:** An iPhone on iOS 17 or later. The computer needs Deskmate 3 or later too. iOS hides Bluetooth addresses from apps, so an iPhone recognizes a computer only by the signal Deskmate sends. You also need a Mac with Xcode 26 or later and a paid Apple Developer Program membership.

**There is no download for iPhone.** Apple allows Family Controls, which locks apps, only in the paid Apple Developer Program. Apple must approve sharing the app through TestFlight or the App Store, for the app and for its extension. You can build and install the app on your own iPhone with Xcode.

**Steps:**

1. Download or clone the project from [github.com/me-heer/deskmate](https://github.com/me-heer/deskmate).
2. In `ios/Config/`, create `Local.xcconfig` with your team and a bundle ID of your own. Your Team ID is under Membership details on developer.apple.com.

   ```
   DEVELOPMENT_TEAM = ABCDE12345
   DESKMATE_ID = com.example.deskmate
   ```

3. Connect your iPhone. Turn on Developer Mode under Settings, Privacy & Security. Trust the Mac if asked.
4. Open `ios/Deskmate.xcodeproj` in Xcode. Choose your iPhone at the top and click **Run**. Xcode registers the app and its extension and creates the profiles.
5. Open Deskmate on your computer. Open Deskmate on the iPhone. Tap **Allow Bluetooth**, tap **Allow Screen Time**, pick apps in Apple's picker, then choose your laptop and tap **This is my desk**.

See [ios/README.md](../ios/README.md) for more.

**How to tell it works:** Sit at your desk with the computer app running and open Deskmate. It says **Near**. Open one of your chosen apps. Screen Time covers it with **Locked**, **Step away from your desk and Instagram lets go.**, and the button **Close Instagram**. Walk away with the phone. Deskmate says **Away**. The cover goes away, and you open the app.

**How to update:** Run the app from Xcode again with the same bundle ID. Your settings stay. The app stops opening when its profile expires, after at most a year. Run it from Xcode again.

**How to remove:** Touch and hold Deskmate on the Home Screen, tap **Remove App**, then tap **Delete App**. This deletes the app and its settings.

## Mac

**You need:** A Mac with macOS 14 or later, Apple silicon or Intel. You do not need a developer account to use the app. The app is not notarized, so macOS warns you the first time.

**Download:** [Deskmate-mac.zip](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-mac.zip)

**Steps:**

1. Download `Deskmate-mac.zip` and unzip it.
2. Move `Deskmate.app` to **Applications**.
3. Open `Deskmate.app` once. macOS blocks it because it is not notarized.
4. Open **System Settings**, **Privacy & Security**, click **Open Anyway**, enter your Mac password if asked, then click **Open**.
5. When macOS asks **Allow “Deskmate” to use Bluetooth?**, click **Allow**.

<img src="images/mac-first-launch.png" width="320" alt="macOS asks to allow Deskmate to use Bluetooth">

The first launch turns on **Open at login** by itself. Closing the window keeps Deskmate running. It starts at login without a window.

**How to tell it works:** The window says **On** and **Your phone locks its apps near this computer. You can close this window.** A phone with Deskmate finds the Mac without pairing.

**How to update:** Click **Quit Deskmate**. Download the new zip, unzip it, move `Deskmate.app` to **Applications**, and replace the old app. macOS may ask for **Open Anyway**, your password, and Bluetooth again, because the app is not signed with a paid certificate. Your settings stay.

**How to remove:**

1. Open Deskmate and turn off **Open at login**.
2. Click **Quit Deskmate**.
3. Drag `Deskmate.app` from **Applications** to the Trash.

## Windows

**You need:** Windows 10 or 11 and a Bluetooth adapter that can act as a Bluetooth LE peripheral. The app says when it cannot.

**Download:** [Deskmate-windows.exe](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-windows.exe)

**Steps:**

1. Download `Deskmate-windows.exe` and run it.
2. If Windows shows the SmartScreen warning, click **More info**, then **Run anyway**. The installer is not signed with a paid certificate.
3. Follow the installer prompts. Start Deskmate when it finishes.

**How to tell it works:** The window says **On** and **Your phone locks its apps near this computer. You can close this window.** It uses the same window as Mac and Linux. A phone with Deskmate finds the computer without pairing.

**How to update:** Download the new `Deskmate-windows.exe` and run it over the old install. Your settings stay.

**How to remove:** Open **Settings**, **Apps**, **Installed apps**, choose **Deskmate**, and click **Uninstall**. On Windows 10, use **Settings**, **Apps**, **Apps & features**.

## Linux

**You need:** Linux with BlueZ running and a Bluetooth adapter that can act as a Bluetooth LE peripheral. The app says when it cannot. Use the `.deb` on Debian or Ubuntu. Use the AppImage on other Linux systems.

**Download:** [Deskmate-linux.deb](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.deb) or [Deskmate-linux.AppImage](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.AppImage)

**Steps:**

1. For the `.deb`, download `Deskmate-linux.deb` and install it:

   ```sh
   sudo apt install ./Deskmate-linux.deb
   ```

2. For the AppImage, download `Deskmate-linux.AppImage`, make it executable, and run it:

   ```sh
   chmod +x Deskmate-linux.AppImage
   ./Deskmate-linux.AppImage
   ```

3. Start Deskmate from your app menu if it is not open. BlueZ must be running.

**How to tell it works:** The window says **On** and **Your phone locks its apps near this computer. You can close this window.** A phone with Deskmate finds the computer without pairing. Closing the window keeps Deskmate running.

**How to update:** Install the new `.deb` with the same command, or replace the old AppImage with the new one. Your settings stay.

**How to remove:** Remove the package with `sudo apt remove deskmate`, or delete the AppImage file.
