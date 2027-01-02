# RootBox

[![Latest Release](https://img.shields.io/github/v/release/Sylvie727/rootbox?label=release)](https://github.com/Sylvie727/rootbox/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(tested%20on%2017)-3DDC84.svg)](https://github.com/Sylvie727/rootbox/releases/latest)
[![Offline-First](https://img.shields.io/badge/network-zero%20INTERNET%20perm-success.svg)](#privacy--safety)

An all-in-one, offline-first, **100% FOSS/FLOSS** rooted Android toolbox built with Kotlin, Jetpack Compose, and Material 3 — because you should have full access to your own device. Zero trackers, zero ads, zero proprietary SDKs, zero internet permission, and permanently signed so updates install cleanly in place.

## Screenshots

<p align="center">
  <table>
    <tr>
      <td align="center"><img src="docs/screenshots/01-home.png" alt="Home dashboard with Magisk 31.1 on GrapheneOS Pixel 7" width="210" /><br /><sub><b>Home</b> — Root diagnostics & vitals</sub></td>
      <td align="center"><img src="docs/screenshots/02-monitor-hardware.png" alt="Monitor hardware tab with CPU usage, governor, and per-core clocks" width="210" /><br /><sub><b>Monitor</b> — CPU, governor & clocks</sub></td>
      <td align="center"><img src="docs/screenshots/03-monitor-logs.png" alt="Monitor logcat and dmesg viewer" width="210" /><br /><sub><b>Monitor</b> — Logcat & dmesg</sub></td>
      <td align="center"><img src="docs/screenshots/04-files-explorer.png" alt="Root File Explorer" width="210" /><br /><sub><b>Files</b> — Root File Explorer</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="docs/screenshots/05-custom-fonts.png" alt="Custom Fonts tab with TypeRoot merged and Specimen preview" width="210" /><br /><sub><b>Custom</b> — Fonts (TypeRoot merged)</sub></td>
      <td align="center"><img src="docs/screenshots/06-tweaks-scripts.png" alt="Tools Tweaks Scripts tab" width="210" /><br /><sub><b>Tweaks</b> — Script Runner</sub></td>
      <td align="center"><img src="docs/screenshots/07-tweaks-hidden-spoof.png" alt="Tools Tweaks Hidden and Spoof tab with Danger filtering and Force Rotate" width="210" /><br /><sub><b>Tweaks</b> — Hidden & Spoof</sub></td>
      <td align="center"><img src="docs/screenshots/08-tweaks-tables-flags.png" alt="Tools Tweaks Tables and Flags editor" width="210" /><br /><sub><b>Tweaks</b> — Tables & Flags</sub></td>
    </tr>
  </table>
</p>

*Captured on a rooted Google Pixel 7 running GrapheneOS (Android 17 / SDK 37) with Magisk 31.1 and ColorBlendr off.*

## Works with any root method

RootBox automatically probes common `su` paths and mount-namespace modes (`-mm`, `-M`, `-c sh`, and interactive stdin) using a fast persistent `su` shell, and adapts its UI to whatever capabilities your device exposes:

- **Magisk** (including Alpha / Kitsune Mask)
- **KernelSU**, **KernelSU Next**, **SukiSU**, **RKSU**
- **APatch**
- **SuperSU**
- **LineageOS / built-in `su`**, userdebug builds, or any **custom `su` binary path** (configurable in *Su Settings*)

If root access is missing or denied, a dedicated **Access Denied** screen explains how to grant root permission and restart the app.

## Features

Organized into five focused tabs in a lightweight, R8-minified APK (~1.6 MB):

### Home
- Live root & environment diagnostics (`uid=0`, SELinux, module daemon, `resetprop`, BusyBox, mount master) and custom/OEM ROM detection (including GrapheneOS `hardened_malloc` status).
- CPU, interactive thermal sensor rotator (**Temp** card cycles through all valid sensors via tap or `‹ 1/N ›`), RAM, storage, and battery vitals plus quick jump shortcuts to Files, Fonts, Boot Anim, Apps, and Modules.
- Quick toggles for SELinux, ADB over Wi-Fi (port 5555), animation speed presets, a safe cleanup preview, and a confirmed Power Menu (Soft Reboot, Reboot, Recovery, Bootloader, Fastbootd, Power Off).

### Monitor
- Live CPU %, per-core clocks & governor switcher, thermal zones sorted hottest first (filtering out non-temperature pseudo-zones like `battery_cycle` and `usbc_therm_adc`), battery health/voltage/temperature, and RAM/ZRAM/storage usage bars.
- Filterable `logcat` (`main` / `system` / `crash`) and kernel `dmesg` viewer with copy, clear, and file export.

### Files *(Root File Explorer)*
- Full root filesystem browser with hidden dotfiles toggle, breadcrumbs, quick bookmarks, search, and sorting.
- Copy/cut/paste clipboard bar, create file/folder, rename, and delete with critical-path safety guards.
- Inline text editor, `chmod` octal + checkbox dialog, `chown`, SELinux/readlink/SHA-256 properties, remount RO/RW toggle, and Storage Access Framework (SAF) import/export.
- One-tap import of `.ttf`/`.otf` fonts or `bootanimation.zip` / `.gif` / `.mp4` media straight into **Custom**.

### Custom *(TypeRoot merged in)*
- **Fonts** (`typeroot_font`): Systemless font changer with `.ttf`/`.otf` OpenType validation, live Specimen & Phone UI previews, Quick & Advanced slot modes, OEM font detection, backup/restore, and flashable ZIP export.
- **Boot Anim** (`rootbox_bootanim`): Supports both standard `bootanimation.zip` (strict `desc.txt` normalization and automatic uncompressed `STORED` repacking) and **pure offline GIF / MP4** (`.webm`/`.mov`/`.mkv`) conversion with custom canvas size (720p/1080p/Source), FPS, Fit/Crop Fill, Loop/Play Once, PNG/JPG frame format, and duration cap.
  - **Pixel / GrapheneOS & Magisk hardening (v2.1.2):** Detects `ro.boot.theme` and `ro.product.bootanim.file`, overlays all matching targets (including `bootanimation-dark.zip` and `bootanimation.zip`) via zero-overhead hard links, and includes a bootloop-safe `post-fs-data.sh` early bind-mount (resolving symlinks and matching stock SELinux contexts without double-mounting). A single-shot stale-FD check in `post-fs-data.sh` and detached `service.sh` restarts `bootanim` at most once per boot if it opened the stock inode before mounting (guarded by `/dev/.rootbox_bootanim_restarted`, `sys.boot_completed`, and `service.bootanim.exit`).
  - Includes thumbnail preview, flashable ZIP export, restore stock, and an expandable **Show boot diagnostics** viewer with one-tap copy.
- **Display**: Font scale, DPI, resolution, animation speed, forced rotation, and dark mode controls.

### Tools
- **Tweaks — Script Runner & Hidden Settings** *(with Danger Level sorting)*:
  - Built-in safe starter scripts, ad-hoc root command runner, custom `.sh` script editor, SAF import/export, confirmation toggles, monospace output, and run history.
  - Explicit **Safe / Caution / Danger** badges with filter chips and **Safe → Danger**, **Danger → Safe**, or **Category** sorting.
  - **Force Rotate** (`0°`/`90°`/`180°`/`270°`, `wm fixed-to-user-rotation`, Android 12+ `wm set-ignore-orientation-request`), **Battery Spoof** (`cmd battery` / `dumpsys battery` with **Reset Real**), **Thermal Status Override** (`cmd thermalservice`, Android 10+ with warnings and reset), **Doze** (`deviceidle`), Private DNS, captive portal mode, status bar `icon_blacklist`, hidden OS window/refresh-rate switches, and searchable `settings` (`global`/`system`/`secure`), `device_config`, and `getprop`/`resetprop` tables.
- **Apps *(App Freezer / Debloater)***: Filter `All`, `User`, `System`, `Frozen`, and `Uninstalled`; sort **Safe → Danger**, **Danger → Safe**, or **A–Z**; protected OS package warnings; reversible Freeze/Unfreeze, Force Stop, Clear Cache, Uninstall for user 0, Restore, and JSON backup/restore.
- **Modules & Hosts**: Universal module manager (`magisk`, `ksud`, `apd`) to list, enable, disable, queue removal, and flash module ZIPs, plus a systemless `/etc/hosts` overlay manager (`rootbox_hosts`) with rule add/delete, import/export, and default backup restore.
- **Safety Center**: Device-specific ROM, Android, device, and root-method badges; a persistent local journal of tracked reversible RootBox tweaks with one-tap restore; and a 30-second auto-rollback for risky tracked changes unless you tap **Keep working** (pending timers resume on the next launch). One-shot Doze actions and custom scripts are not journaled. Magisk grants are listed read-only from its `policies` table; when another manager has no verified listing interface, RootBox opens that installed manager instead. Cleanup previews show exact RootBox staging leftovers, start unselected, and require choosing files before removal; general Android/app caches are not swept.

## Install & Updates

- **Latest Release:** [RootBox Releases](https://github.com/Sylvie727/rootbox/releases/latest)
- **Direct APK (v2.1.6):** [RootBox-v2.1.6.apk](https://github.com/Sylvie727/rootbox/releases/download/v2.1.6/RootBox-v2.1.6.apk) *(Android 8.0+, API 26 min / 35 target, tested on Android 17)*
- **Track updates with Obtainium:** [Add RootBox to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.rootbox.app%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FSylvie727%2Frootbox%22%2C%22author%22%3A%22Sylvie727%22%2C%22name%22%3A%22RootBox%22%7D)
- **Universal Installer (Updates tab):** Paste `https://github.com/Sylvie727/rootbox` (or `https://github.com/Sylvie727/rootbox/releases`) into Universal Installer's **Updates** tab to check for and install future releases.

### Permanent Release Signing

Starting with **v2.1.1**, official RootBox releases are signed with a permanent RSA-4096 release key so future updates install cleanly **in place** without uninstalling. *(If upgrading from v2.1.0 or earlier, uninstall that debug-signed build once first.)*

- **Certificate DN:** `CN=RootBox, O=RootBox, L=Internet, C=US`
- **APK Signature Scheme v2 SHA-256 fingerprint:**
  `F1:94:89:56:74:9E:53:E3:BC:75:B1:CC:CD:01:1A:0A:A4:10:7A:2A:9D:A6:F9:62:47:BB:71:E4:74:6F:3B:CA`

### Building from source

Forks and local builds work out of the box without any signing secrets — Gradle falls back to a debug keystore when release signing environment variables are not configured. Run JVM unit tests and build with:

```bash
gradle testDebugUnitTest assembleRelease
```

## Privacy & Safety

- **Zero network permission** (`INTERNET` is not requested in `AndroidManifest.xml`).
- **Zero broad storage permission** — uses Android's Storage Access Framework (SAF) for scripts, fonts, boot animations, hosts files, module ZIPs, logs, and backups.
- **`android:allowBackup="false"`** and pure open-source dependencies (Kotlin, AndroidX, Jetpack Compose, Material Icons Extended, `kotlinx-coroutines`, and JUnit).
- Always keep a recovery path or root-manager safe-mode shortcut when experimenting with systemless modules or `DANGER`-tagged settings. Use **Reset Real** after testing battery or thermal spoofs. On v2.1.2, if upgrading a boot animation from v2.1.1, re-apply it once in **Custom → Boot Anim** so the new `post-fs-data.sh` and `service.sh` hooks are written, then reboot.

## License

Released under the [MIT License](LICENSE).
