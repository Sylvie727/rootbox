# RootBox

A universal, offline-first, **100% FOSS/FLOSS** rooted Android toolbox built with Kotlin, Jetpack Compose, and Material 3. Released under the MIT License with zero trackers, zero ads, zero proprietary SDKs, and no internet permission.

## Works with any root method

RootBox automatically probes common `su` paths and mount-namespace modes (`-mm`, `-M`, `-c sh`, and interactive stdin) and adapts its UI to whatever capabilities your device exposes:

- **Magisk** (including Alpha / Kitsune Mask)
- **KernelSU**, **KernelSU Next**, **SukiSU**
- **APatch**
- **SuperSU**
- **LineageOS / built-in `su`**, userdebug builds, or any **custom `su` binary path** (configurable in *Su Settings*)

## What's inside

- **Dashboard & Quick Controls**: Live root diagnostics (`uid=0`, SELinux, module daemon, `resetprop`, BusyBox, mount master), CPU/temp/RAM/storage/battery vitals, SELinux toggle, ADB over Wi-Fi (port 5555), animation speed presets, cache trim / `fstrim`, and confirmed Power Menu (Soft Reboot, Reboot, Recovery, Bootloader, Fastbootd, Power Off).
- **Hardware Monitor & Log Viewer**: Live CPU %, per-core clocks & governor switcher, thermal zones sorted hottest first, battery health/voltage/temperature, RAM/ZRAM/storage bars, and a filterable `logcat` (`main` / `system` / `crash`) + kernel `dmesg` viewer with copy, clear, and file export.
- **Script Runner**: Built-in safe starter scripts, ad-hoc quick root command runner, custom `.sh` script editor, SAF import/export, confirmation toggles, monospace output box, and recent run history.
- **Hidden Android Settings & Spoofers** *(with Danger Level sorting)*:
  - Explicit **Safe / Caution / Danger** badges with filter chips and **Safe → Danger**, **Danger → Safe**, or **Category** sorting.
  - **Force Rotate**: lock `0°` / `90°` / `180°` / `270°`, unlock auto-rotate, `wm fixed-to-user-rotation`, and Android 12+ `wm set-ignore-orientation-request` (forces portrait-locked apps to rotate).
  - **Battery Spoof** (`cmd battery` / `dumpsys battery`): override battery level, temperature (°C), charging status, and power source with one-tap **Reset Real**.
  - **Thermal Status Override** (`cmd thermalservice`, Android 10+): test or override OS thermal status with confirmation warnings on extreme levels and one-tap reset.
  - **Doze (`deviceidle`)**: `force-idle`, `unforce`, `step`, `enable`, `disable`.
  - **Hidden OS Switches & Presets**: force resizable activities, non-resizable multi-window, freeform windows, desktop mode, immersive mode policy, refresh rate min/peak locks, cached app freezer, private DNS mode + hostname, captive portal mode, status bar `icon_blacklist`, hidden API policy, ADB install verifier, overlay displays, font scale, screen timeout, DPI, and resolution overrides with instant reset.
  - **Tables & Flags Explorer**: searchable editor for `settings` (`global` / `system` / `secure`), hidden `device_config` feature flags, and `getprop` (with `resetprop` editing when supported).
- **App Freezer / Debloater**: Filter `All`, `User`, `System`, `Frozen`, and `Uninstalled`; sort **Safe → Danger**, **Danger → Safe**, or **A–Z**; protected OS package warnings; reversible Freeze/Unfreeze, Force Stop, Clear Cache, Uninstall for user 0, Restore, and JSON backup/restore of frozen apps.
- **Universal Module & Hosts Manager**: List, enable, disable, queue removal, and flash module ZIPs via your active manager's CLI (`magisk`, `ksud`, or `apd`). Includes a systemless `/etc/hosts` overlay manager (`rootbox_hosts`) with rule add/delete, import/export, and default backup restore.

## Privacy & Safety

- **Zero network permission** (`INTERNET` is not requested).
- **Zero broad storage permission**: uses Android's Storage Access Framework for importing/exporting scripts, hosts files, module ZIPs, logs, and JSON backups.
- **MIT Licensed FOSS**: built solely with open-source Kotlin, AndroidX, Jetpack Compose, Material Icons Extended, `kotlinx-coroutines`, and JUnit.

## Install

Download `RootBox-v1.0.0.apk` from the latest GitHub Release and install it on Android 8.0–16 (API 26–35). Grant root access when your root manager prompts.

For safety, always keep a recovery path or safe-mode shortcut when experimenting with systemless modules or `DANGER`-tagged settings. Use **Reset Real** after testing battery or thermal spoofs.
