# Deskmate for Windows and Linux

Broadcasts a Bluetooth LE signal so a phone with Deskmate knows how close it is to this computer.
[docs/protocol.md](../docs/protocol.md) describes the signal. The app is Rust with
[Tauri 2](https://tauri.app), and plain HTML, CSS and JavaScript.

## Install

Download from the latest release:

- Windows: [Deskmate-windows.exe](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-windows.exe)
- Linux: [Deskmate-linux.deb](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.deb) or [Deskmate-linux.AppImage](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.AppImage)

On Windows, if SmartScreen warns you, click **More info**, then **Run anyway**. On Linux, install the `.deb` with `sudo apt install ./Deskmate-linux.deb` or make the AppImage executable and run it.

For step-by-step instructions, see [Windows](../docs/install.md#windows) and [Linux](../docs/install.md#linux).

## What it needs

- A Bluetooth adapter that can be a Bluetooth LE peripheral. The app says so when it can’t.
- Windows 10 or 11, or Linux with BlueZ, which most desktops have.

## Build

Install [Rust](https://rustup.rs) and Node.js, which runs the Tauri command line. On Windows, also
install the Visual Studio Build Tools with “Desktop development with C++”. On Debian or Ubuntu:

```sh
sudo apt install build-essential file libayatana-appindicator3-dev librsvg2-dev \
  libwebkit2gtk-4.1-dev xdg-utils
```

Then, in `desktop/`:

```sh
npx @tauri-apps/cli@2 dev     # run
npx @tauri-apps/cli@2 build   # package into src-tauri/target/release/bundle/
```

Windows gets an installer (`.exe`), Linux a `.deb` and an `.AppImage`. In `desktop/src-tauri/`,
`cargo test` runs the tests.

## Where things are

- `ui/`: the window. `src-tauri/src/ui.rs` documents the commands and the event it uses.
- `src-tauri/src/beacon/`: the broadcast, with one file for each system.
- `src-tauri/src/status.rs`: what the app can say about the broadcast.
- `src-tauri/src/tray.rs`: the tray icon. GNOME has no tray, so the window can do everything.
