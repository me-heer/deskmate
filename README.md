<img src="design/icon-rounded.svg" width="112" alt="">

# Deskmate

Deskmate locks distracting apps on your phone while the phone is near your laptop.

<p><img src="docs/images/near.png" width="24%" alt="Near screen"><img src="docs/images/away.png" width="24%" alt="Away screen"><img src="docs/images/locked.png" width="24%" alt="Locked app screen"><img src="docs/images/distance.png" width="24%" alt="Distance screen"></p>

## Install

| System | Download | Steps |
| --- | --- | --- |
| Android 14 or later | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/deskmate.apk) | [Steps](docs/install.md#android) |
| iPhone, iOS 17 or later, paid Apple Developer membership | [<kbd>Build steps</kbd>](ios/README.md) | [Steps](docs/install.md#iphone) |
| Mac, macOS 14 or later | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-mac.zip) | [Steps](docs/install.md#mac) |
| Windows 10 or 11 | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-windows.exe) | [Steps](docs/install.md#windows) |
| Linux with BlueZ | [<kbd>.deb</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.deb)<br>[<kbd>AppImage</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.AppImage) | [Steps](docs/install.md#linux) |

## Set it up

1. Open Deskmate on your computer. Allow Bluetooth if it asks. It keeps running when you close the window and starts at login by itself.
2. Open Deskmate on your phone. Tap **Allow Bluetooth**.
3. Allow the permission that locks apps. On Android, tap **Open Accessibility** and turn on Deskmate, then allow the battery question. On iPhone, tap **Allow Screen Time**.
4. Pick your apps and laptop. On iPhone, choose apps in Apple's picker, then choose your laptop and tap **This is my desk**. On Android, choose your laptop and tap **This is my desk**, then tap **Apps**, choose apps, and tap **Done**.

<p><img src="docs/images/mac-on.png" width="30%" align="top" alt="Deskmate window on Mac"> &nbsp; <img src="docs/images/linux-on.png" width="30%" align="top" alt="Deskmate window on Linux"></p>

Mac and Linux. The Windows app has the same window.

There is no server, no account, and no tracking. The Android app has no internet permission at all.

## Let your AI agent do it

Copy this prompt to an AI agent that can use your computer and has your phone connected by USB. It will read the setup guide and set up Deskmate with you.

```text
Read https://github.com/me-heer/deskmate/blob/main/docs/ai-setup.md and follow it to set up Deskmate on my computer and phone.
```

[How it works](docs/how-it-works.md#how-it-works) · [Limits](docs/how-it-works.md#limits) · [Privacy](docs/how-it-works.md#privacy) · [Updates](docs/how-it-works.md#updates) · [Build](docs/how-it-works.md#build) · [License](docs/how-it-works.md#license)
