# Vessel Feature Plan

A prioritized plan for adding high-value features to Vessel, aligned with [ROADMAP.md](ROADMAP.md) and designed to fit cleanly into the existing `vesseld` / `VmSession` / Jetpack Compose architecture.

## 1. Two-Way Desktop Clipboard Sync

**Why:** [`RfbClient.kt`](app/src/main/java/it/mtreconsulting/vessel/vm/RfbClient.kt) already implements both directions of VNC clipboard (`onClipboard` for guest -> Android and `clipboard(value)` for Android -> guest), and [`MachineScreen.kt`](app/src/main/java/it/mtreconsulting/vessel/ui/MachineScreen.kt) already wires up guest -> Android. The reverse direction (Android -> guest) is not wired up yet.

**Plan:**
- On VNC connect (and when the app returns to foreground while `DesktopPane` is open), read `context.clipboard()` and push it via `client.clipboard(text)` if non-empty and changed.
- Add a **Send clipboard** / **Paste** action in `Controls` when `desktop == true` (mirroring the terminal Paste action) so users can explicitly push the Android clipboard into the guest desktop at any time.
- Deduplicate against the last string received from `onClipboard` to avoid echo loops.

**Files:** `MachineScreen.kt`, `RfbClient.kt`, `strings.xml` (+ translations).

## 2. Disk Usage Warning & Named Snapshots

**Why:** `vesseld` already reports live root filesystem usage (`Usage.disk` / `Usage.diskTotal`), and snapshots in [`BackupScreen.kt`](app/src/main/java/it/mtreconsulting/vessel/ui/BackupScreen.kt) are currently identified only by timestamp.

**Plan:**
- **Low-disk warning:** When `usage.disk.toFloat() / usage.diskTotal > 0.9f`, show a warning banner in `Controls` (and highlight the disk meter in `error` color) with a one-tap link to **Edit machine** to enlarge the disk.
- **Named snapshots:** Allow an optional label when taking a snapshot (stored in `label.txt` inside the snapshot directory) so users can distinguish snapshots at a glance.

**Files:** `MachineStore.kt`, `BackupScreen.kt`, `MachineScreen.kt`, `Common.kt`, `strings.xml`.

## 3. SSH Key Management & Automatic Injection

**Why:** Managed machines currently set up SSH on demand via `vessel-ssh`. Generating or importing an SSH public key once in Vessel and injecting it automatically makes `ssh` from Termux or another device instant and passwordless.

**Plan:**
- Store an optional user SSH public key (import from file/paste, or generate an Ed25519 keypair and allow copying/exporting the private key) in `Settings` or `filesDir`.
- **Systemd distros (`Distro.kt`):** Include `ssh_authorized_keys` under `users:` in `cloud-init` `user-data` when a key is configured.
- **Alpine (`Alpine.kt` / `Tools.kt`):** Write the key to `/root/.ssh/authorized_keys` (`0600`) during setup/boot, and keep key auth enabled in `vessel-ssh`.
- Add an **SSH key** section in `SettingsScreen.kt` (and optionally a per-machine toggle in `Create.kt`).

**Files:** `Settings.kt`, `SettingsScreen.kt`, `Distro.kt`, `Alpine.kt`, `app/src/main/assets/guest/*/vessel-ssh`, `strings.xml`.

## 4. Send & Receive Files Over `vesseld`

**Why:** VirtioFS phone storage is read-only and requires `MANAGE_EXTERNAL_STORAGE`. A lightweight vsock file-transfer command in `vesseld` lets users send files into a running machine from Android's Share menu or download files back via SAF without needing full-storage permission.

**Plan:**
- Extend [`vesseld.c`](app/src/main/cpp/vesseld.c) with two host-only vsock commands:
  - `put PATH SIZE` — streams bytes into the guest (defaulting to `~/Inbox/<filename>`, owned by the guest user).
  - `get PATH` — streams a file from the guest back to the host.
- Add `sendFile` / `receiveFile` helpers to [`VmSession.kt`](app/src/main/java/it/mtreconsulting/vessel/vm/VmSession.kt).
- Add **Send file** and **Get file** actions to `Controls` in `MachineScreen.kt`, plus an `ACTION_SEND` intent filter in `AndroidManifest.xml` to share files directly into a running managed machine.

**Files:** `vesseld.c`, `VmSession.kt`, `MachineScreen.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `strings.xml`.

## 5. Custom Setup Presets (Reusable & Shareable)

**Why:** Built-in presets (`Podman`, `Web dev`, `Server`) cover common setups, and `ROADMAP.md` calls out letting users save their own package lists and setup commands.

**Plan:**
- Add a `CustomPreset(id, name, script, forwards)` model persisted as JSON in `filesDir/presets.json`.
- Allow creating, editing, deleting, and importing/exporting `.json` presets from Settings or the Create screen.
- In `VmSession.prepare()`, run custom presets by streaming the script into `sh -e` over `openShell` (ending with `@@VESSEL-SETUP-DONE@@`), so retry-on-next-boot works identically to built-in presets.
- Add a **Run preset** action in `Controls` for already-created managed machines.

**Files:** `Machine.kt`, `MachineStore.kt`, `VmSession.kt`, `Create.kt`, `MachineScreen.kt`, `SettingsScreen.kt`, `strings.xml`.

## 6. Terminal Search, Color Themes & Customizable Key Strip

**Why:** Power users spend most of their time in [`TerminalView.kt`](app/src/main/java/it/mtreconsulting/vessel/ui/TerminalView.kt) and [`Keys.kt`](app/src/main/java/it/mtreconsulting/vessel/ui/Keys.kt).

**Plan:**
- **Scrollback search:** Add an inline search bar that searches `emulator.screen.transcriptText`, highlights matches in `TerminalView.onDraw`, and jumps `topRow` between matches.
- **Terminal color themes:** Add a theme selector in `Settings` (*Follow App*, *Pure Black / OLED*, *Solarized*, *Gruvbox*, *Catppuccin*) applied to `TerminalView`.
- **Customizable key strip:** Allow reordering or toggling keys in `KeyStrip` (e.g., adding `Ctrl+C`/`Ctrl+D`/`Ctrl+Z` shortcuts or hiding function keys).

**Files:** `Settings.kt`, `SettingsScreen.kt`, `TerminalView.kt`, `Keys.kt`, `MachineScreen.kt`, `strings.xml`.

## Suggested Order of Execution

1. **Two-Way Desktop Clipboard Sync**
2. **Disk Usage Warning & Named Snapshots**
3. **SSH Key Management & Automatic Injection**
4. **Send & Receive Files Over `vesseld`**
5. **Custom Setup Presets**
6. **Terminal Search, Color Themes & Customizable Key Strip**
