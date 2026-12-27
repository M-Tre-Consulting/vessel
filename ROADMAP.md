# Roadmap

What we would like to do with Vessel, in rough order. It is a direction, not a promise: there are no dates, and the order can change with what people report. Ideas and votes are welcome in [Issues](https://github.com/M-Tre-Consulting/vessel/issues).

## First: make what is there solid

Versions 0.2.0 and later were tested on a PC and in the Android emulator, but not yet on a phone. This comes before new features.

- [ ] Test every feature on a real phone: machines from older versions, terminals, live usage, sound, phone storage, snapshots, and export and import
- [ ] Test systems installed from an ISO, including the VNC steps on Debian, Ubuntu, Fedora and Arch
- [ ] Try more phones, and keep a list of the ones that work
- [ ] New screenshots from the current version
- [ ] Measure battery use and heat with a machine running for hours

## Next

- [ ] **Clipboard:** copy and paste between Android and the desktop
- [ ] **Send files to a machine** from Android's share menu, and get files back
- [ ] **Keyboard and mouse:** shortcuts, right click and scrolling with real devices
- [ ] **External screen:** the machine's desktop on a monitor, with the phone as a trackpad
- [ ] **Terminal:** search, colour themes and a customizable row of extra keys
- [ ] **Scheduled backups** to a folder you choose, keeping the last few
- [ ] **SSH keys:** create or import a key and use it in new machines

## Later

- [ ] **More systems** in one tap, such as Arch Linux ARM and openSUSE
- [ ] **Your own setups:** save a list of packages and commands, use it for new machines and share it as a file
- [ ] **Machines that talk to each other** on a private network
- [ ] **Usage history**, and a warning when a disk is almost full
- [ ] **Automation:** start and stop machines from apps such as Tasker, only with your permission
- [ ] **Smaller snapshots** that store only what changed
- [ ] **Accessibility:** a full check with TalkBack, large text and switch access
- [ ] **More languages**

## Needs research

These may turn out to be impossible or not worth their cost.

- **Reliable GPU acceleration.** It works for some Vulkan programs, but pictures can show streaks.
- **Writing to phone storage.** Useful, but a mistake inside a machine could delete your files. It would need a separate folder and clear limits.
- **Pause and resume** a machine with its memory. It depends on what Android allows.
- **USB devices** inside a machine.

## Not planned

- **Windows.** It needs ACPI and a display, and Android offers neither to these machines.
- **x86 systems.** They would need emulation, which is too slow to be useful here.
- **Features that need root.** Vessel is meant to work on an unmodified phone.

## How to help

Tell us which phone and Android version you use, what worked and what did not. If a machine does not start, attach its log, after checking that it contains nothing private.
