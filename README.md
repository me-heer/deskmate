<img src="design/icon-rounded.svg" width="112" alt="">

# Deskmate

Deskmate locks distracting apps on your phone while the phone is near your laptop.

[<img src="docs/images/deskmate-video.webp" width="270" alt="A person sits at a desk and Instagram is locked on their phone. They step away and it opens.">](https://github.com/me-heer/deskmate/blob/main/docs/deskmate-video.mp4)

[Watch the video with sound (39 seconds)](https://github.com/me-heer/deskmate/blob/main/docs/deskmate-video.mp4)

<p><img src="docs/images/near.png" width="24%" alt="Near screen"><img src="docs/images/away.png" width="24%" alt="Away screen"><img src="docs/images/locked.png" width="24%" alt="Locked app screen"><img src="docs/images/distance.png" width="24%" alt="Distance screen"></p>

## How it works

1. **Install two apps:** Deskmate on your laptop and Deskmate on your phone. There is no extra device to buy.
2. **Keep Bluetooth on** on both. The laptop app uses your laptop's own Bluetooth to send out a small signal.
3. **At your desk,** the signal is strong, so your phone locks the apps you chose.
4. **Walk away,** the signal gets weak, and your apps open again.

You don't need to pair your phone with your laptop. Once the laptop app is running, your phone finds it by itself.

## Install

| System | Download | Steps |
| --- | --- | --- |
| Android 14 or later | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/deskmate.apk) | [Steps](docs/install.md#android) |
| iPhone, iOS 17 or later, paid Apple Developer membership | [<kbd>Build steps</kbd>](ios/README.md) | [Steps](docs/install.md#iphone) |
| Mac, macOS 14 or later | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-mac.zip) | [Steps](docs/install.md#mac) |
| Windows 10 or 11 | [<kbd>Download</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-windows.exe) | [Steps](docs/install.md#windows) |
| Linux with BlueZ | [<kbd>.deb</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.deb)<br>[<kbd>AppImage</kbd>](https://github.com/me-heer/deskmate/releases/latest/download/Deskmate-linux.AppImage) | [Steps](docs/install.md#linux) |

## Set it up

1. Open Deskmate on your computer. It starts at login by itself and keeps running when you close the window.
2. Open Deskmate on your phone. Tap **Allow Bluetooth**, then allow the permission that locks apps: on Android, **Open Accessibility** and the battery question; on iPhone, **Allow Screen Time**.
3. At your desk, pick apps and your laptop. On iPhone, use Apple's picker, then tap **This is my desk** for your laptop. On Android, tap **This is my desk** for your laptop, then **Apps**, pick apps, and tap **Done**.

<p><img src="docs/images/mac-on.png" width="30%" align="top" alt="Deskmate window on Mac"> &nbsp; <img src="docs/images/linux-on.png" width="30%" align="top" alt="Deskmate window on Linux"></p>

Mac and Linux. The Windows app has the same window.

There is no server, no account, and no tracking. The Android app has no internet permission at all.

## Let your AI agent do it

Copy this prompt to an AI agent that can use your computer and has your phone connected by USB. It will read the setup guide and set up Deskmate with you.

```text
Read https://github.com/me-heer/deskmate/blob/main/docs/ai-setup.md and follow it to set up Deskmate on my computer and phone.
```

[How it works](docs/how-it-works.md#how-it-works) · [Limits](docs/how-it-works.md#limits) · [Privacy](docs/how-it-works.md#privacy) · [Updates](docs/how-it-works.md#updates) · [Build](docs/how-it-works.md#build) · [License](docs/how-it-works.md#license)
