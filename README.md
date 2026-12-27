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

- **Linux in one tap.** Choose Alpine, Debian, Ubuntu or Fedora. Vessel downloads the official image, checks it, sets it up and logs you in.
- **Your own systems.** Boot ARM64 ISOs, raw and qcow2 disk images through UEFI, or start a kernel directly. You choose the boot order.
- **Phone storage.** Let a machine read your Downloads folder or all your files.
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

## Phone storage

Turn it on in the machine's settings and allow access to files when Android asks. Machines that Vessel sets up show the files in `/mnt/android`. In other systems, or in Alpine machines made with version 0.1.0, run this as root:

```sh
mkdir -p /mnt/android && mount -t virtiofs -o ro android /mnt/android
```

The files are opened read-only. An administrator inside the machine can change that, so share your files only with systems you trust.

## Limits

- **ARM64 only.** x86 systems do not run.
- **Installers must work in a text console.** Android does not give apps a display for their machines, so graphical installers and live desktops cannot be seen. Install a server or text edition, then add a desktop and a VNC server. Debian 13 netinst with XFCE and TigerVNC is tested.
- **Windows does not run.** It needs ACPI and a display, and Android offers neither to these machines.
- **No hardware clock.** The systems Vessel sets up are taken care of. In others install a time service, such as `systemd-timesyncd` in Debian.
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
