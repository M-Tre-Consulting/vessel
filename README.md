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
- **Ready for a job.** A new machine can prepare itself for Podman, web development, a small web server, or your own reusable custom setup presets.
- **Snapshots and backups.** Go back to an earlier state with named snapshots, duplicate a machine, or export it to one file and import it on another phone.
- **Phone storage & file transfer.** Let a machine read your Downloads folder or all your files, or send and receive individual files directly over vsock (including from Android's Share menu).
- **A desktop.** Install XFCE from the Screen tab, or connect to a VNC server in any machine with two-way clipboard sync. Tap, drag, scroll, zoom, or use it as a trackpad. Machines that Vessel sets up also play sound.
- **Several terminals**, scrollback search, color themes, customizable extra keys, and live processor, memory and disk use (with low-disk warnings) in machines that Vessel sets up.
- **Connections & SSH keys.** SSH, remote desktop, VNC, web or any other port, on the phone only or open to your Wi-Fi — plus built-in SSH key import or Ed25519 generation for passwordless login.
- **Quick start.** Home screen shortcuts, a Quick Settings tile, and machines that start with the phone.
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

## A desktop in your own systems

Machines that Vessel set up need only **Install desktop** in the Screen tab. In a system you installed from an ISO, the Screen tab shows the steps for Debian, Ubuntu, Fedora and Arch and can put each command in the terminal for you:

1. Install XFCE and TigerVNC.
2. Choose a VNC password.
3. Start the server as a service of your user, now and after every restart.
4. Connect to port 5900 with that password.

VNC does not encrypt the connection. Do not open its port to a network you don't trust.

## Snapshots and backups

Shut the machine down and open **Snapshots and backup**.

- A **snapshot** keeps the disks as they are now, inside Vessel. It takes as much space as the machine uses.
- An **export** is one compressed `.vessel` file with the settings and disks, but without snapshots. Import it from **New machine**. An imported machine has no access to phone storage or the local network until you allow it again.

Uninstalling Vessel deletes all machines and snapshots, so export what you want to keep.

You can enlarge a disk in the machine's settings. Systems that Vessel set up use the new space at the next start. In others, enlarge the partition yourself.

## Phone storage

Turn it on in the machine's settings and allow access to files when Android asks. Machines that Vessel sets up show the files in `/mnt/android`. In other systems, or in Alpine machines made with version 0.1.0, run this as root:

```sh
mkdir -p /mnt/android && mount -t virtiofs -o ro android /mnt/android
```

The files are opened read-only. An administrator inside the machine can change that, so share your files only with systems you trust.

## Limits

- **ARM64 only.** x86 systems do not run.
- **Installers must work in a text console.** Android does not give apps a display for their machines, so graphical installers and live desktops cannot be seen. Install a server or text edition, then add a desktop as described above. Debian 13 netinst with XFCE and TigerVNC is tested.
- **Windows does not run.** It needs ACPI and a display, and Android offers neither to these machines.
- **No hardware clock.** The systems Vessel sets up are taken care of. In others install a time service, such as `systemd-timesyncd` in Debian.
- **GPU acceleration is experimental.** Vulkan programs can use the phone's GPU through Mesa's gfxstream driver, which Debian 13 includes. Pictures can show streaks.
- Vessel uses a hidden Android API. A system update can break it.

## What comes next

See the [roadmap](ROADMAP.md) for planned features, open questions and how to help.

## Inside the machines

Vessel puts a few programs in the machines it sets up and updates them at every start: `vesseld` for terminals, usage and sound, and the scripts `vessel-desktop`, `vessel-ssh` and `vessel-setup podman|web|server`, which you can also run yourself. They answer only to the phone. Their source is in [`app/src/main/cpp`](app/src/main/cpp) and [`app/src/main/assets/guest`](app/src/main/assets/guest).

## Build

You need JDK 21 and the Android SDK with platform 36, NDK 28.2.13676358 and CMake 3.22.1.

```sh
./gradlew :app:assembleDebug
```

Pushing a tag such as `v0.2.0` builds, signs and publishes a release.

## License

Vessel is source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE.md). You may use, study, change and share it for noncommercial purposes. Commercial use needs written permission from [M-Tre Consulting](https://mtre-consulting.it). See [third-party parts](THIRD_PARTY.md) for the libraries and fonts it includes.

Vessel is not affiliated with Google, Alpine Linux, Shizuku or Microsoft.

© 2026 M-Tre Consulting
