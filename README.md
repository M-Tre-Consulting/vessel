<p align="center"><img src="docs/icon.png" width="112" alt=""></p>
<h1 align="center">Vessel</h1>
<p align="center">Real virtual machines on your Android phone. Full speed, no root.</p>

Vessel runs Linux and other ARM64 systems next to Android, using the phone's own hypervisor (the Android Virtualization Framework). A small Linux with a terminal is ready in about a minute, and a full desktop is one tap further.

<p align="center">
  <img src="docs/home.png" width="24%" alt="Home screen with machines">
  <img src="docs/terminal.png" width="24%" alt="Terminal of a running machine">
  <img src="docs/desktop.png" width="24%" alt="XFCE desktop inside Vessel">
  <img src="docs/controls.png" width="24%" alt="Controls of a running machine">
</p>

## What it does

- **Alpine Linux in one tap.** Vessel downloads it, installs it and logs you in.
- **Your own systems.** Boot ARM64 ISOs and raw disk images through UEFI, or start a kernel directly.
- **A desktop.** Install XFCE from the Screen tab, or connect to a VNC server in any machine. Tap, drag, scroll, zoom, or use it as a trackpad.
- **Connections.** SSH, remote desktop, VNC, web or any other port, on the phone only or open to your Wi-Fi.
- **Keeps running.** A switch in the app and in the notification keeps the phone awake for your machines.
- **A log of each start**, to see why a machine did not come up.

## What you need

- A phone with Android 16 or later that supports non-protected virtual machines. Tested on a Pixel 10 Pro with Android 17.
- [Shizuku](https://shizuku.rikka.app/) or a computer with ADB, once, to give Vessel two permissions.

## Install

1. Download the APK from [Releases](https://github.com/M-Tre-Consulting/vessel/releases/latest) and open it.
2. Follow the setup. With ADB instead of Shizuku, run:

```sh
adb shell pm grant it.mtreconsulting.vessel android.permission.USE_CUSTOM_VIRTUAL_MACHINE
adb shell pm grant it.mtreconsulting.vessel android.permission.MANAGE_VIRTUAL_MACHINE
```

## Limits

- **ARM64 only.** x86 systems do not run.
- **Installers must work in a text console.** Android does not give apps a display for their machines, so graphical installers and live desktops cannot be seen. Install a server or text edition, then add a desktop and a VNC server. Debian 13 netinst with XFCE and TigerVNC is tested.
- **Windows does not run.** It needs ACPI and a display, and Android offers neither to these machines.
- **No hardware clock.** Alpine is taken care of. In other systems install a time service, such as `systemd-timesyncd` in Debian.
- **GPU acceleration is experimental.** Vulkan programs can use the phone's GPU through Mesa's gfxstream driver, which Debian 13 includes. Pictures can show streaks.
- Vessel uses a hidden Android API. A system update can break it.

## Build

You need JDK 21 and the Android SDK with platform 36.

```sh
./gradlew :app:assembleDebug
```

Pushing a tag such as `v0.2.0` builds, signs and publishes a release.

## License

Vessel is source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE.md). You may use, study, change and share it for noncommercial purposes. Commercial use needs written permission from [M-Tre Consulting](https://mtre-consulting.it). See [third-party parts](THIRD_PARTY.md) for the libraries and fonts it includes.

Vessel is not affiliated with Google, Alpine Linux, Shizuku or Microsoft.

© 2026 M-Tre Consulting
