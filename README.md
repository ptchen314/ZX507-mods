# ZX507-mods

**English** | [繁體中文](README.zh-TW.md)

Android 13 for the Sony NW-ZX507 (NW-ZX500 series), with Sony's audio path kept, plus modes
the stock player never had: **USB DAC**, a **Bluetooth receiver** (with optional LDAC),
**Auto DSEE** for every app, an optional **Low gain** volume curve, and **ZX507 Home**, a light
home screen in the look of W.music.

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" width="170" alt="ZX507 Home: six entries, the volume, and the mini player"><br>ZX507 Home</td>
    <td align="center"><img src="docs/screenshots/quick-settings.png" width="170" alt="Quick Settings with the USB DAC, BT receiver and Auto DSEE tiles"><br>Quick Settings</td>
    <td align="center"><img src="docs/screenshots/usb-dac-on.png" width="170" alt="The USB DAC page with the DAC on, waiting for the computer to play"><br>USB DAC, on</td>
    <td align="center"><img src="docs/screenshots/bt-receiver.png" width="170" alt="The Bluetooth receiver page waiting for a phone"><br>Bluetooth receiver</td>
  </tr>
</table>

What each one shows, plus the app search, the USB DAC page while off, and the Android version
page: [`docs/screenshots.md`](docs/screenshots.md).

ZX507-mods is a modified version of [RedHatOnTop/walkman-zx507](https://github.com/RedHatOnTop/walkman-zx507)
(GPL-3.0-or-later), built on its commit `2db7296` with the full upstream history kept. What
was changed, and why, is in the commit history and in [`devlog/2026-11-28.md`](devlog/2026-11-28.md)
and [`devlog/2026-11-29.md`](devlog/2026-11-29.md).

Like upstream, **this repository ships no system image.** It is a build kit. Sony's apps,
libraries, boot animation and ramdisk come from the firmware each owner downloads from Sony,
are patched on that owner's computer, and are never published here. Every step that patches
a Sony file checks its hash first and stops on any other.

> **Beta.** Built for and tested on one NW-ZX507 (firmware 4.06.00, series `0000`). Unlocking
> the bootloader **wipes the player**. There is no warranty (GPL sections 15 and 16). Known
> issues: [`docs/install.md`](docs/install.md#known-issues).

## What this fork adds

| Feature | What it does | Where |
|---|---|---|
| **USB DAC** | A computer plays through the Walkman: a UAC2 sound card, 44.1 to 384 kHz, 24-bit, out of whichever jack has a plug (4.4 mm first). The Walkman's keys set the level; W.music pauses while it runs. | `kernel/patches/0005-*`, `usbdac/`, `gsi-init/zx507-usbdac.rc` |
| **Bluetooth receiver** | A phone streams to the Walkman (A2DP sink, AVRCP controller). The receiver page shows the phone, codec, rate and track; while it waits, the Walkman is visible for pairing. The side keys control the phone. | `gsi-init/zx507-btreceiver.rc`, `gsi-overlays/btreceiver/` |
| **LDAC for the receiver** (optional) | LDAC decoding with Sony's decoder from a ZX300/WM1 firmware **you supply**. The Opus sink is left out: with it, a phone switches to Opus at the start of every stream and never stays on LDAC. | `ldac/`, `scripts/ldac-gsi.sh`, [`docs/ldac-receiver.md`](docs/ldac-receiver.md) |
| **Low gain** (optional) | Walkman One's quieter ZX300 volume curve, from tables **you supply**; never louder than stock at any step. | `tuning/`, `scripts/lowgain-gsi.sh`, `scripts/dac-table.py`, [`docs/low-gain.md`](docs/low-gain.md) |
| **Auto DSEE** | DSEE Ultimate for every app at 44.1/48 kHz; integer PCM above 48 kHz goes direct at its own rate. | `gsi-init/zx507-audio.rc`, the audio-policy patch in `scripts/compat-gsi.sh` |
| **ZX507 Modes** | One system app with the Quick Settings tiles and the full-screen USB DAC and receiver pages. | `apps/modes/`, `scripts/modes-gsi.sh` |
| **ZX507 Home** | The default home: W.music's library layout and mini player, app search, pinned apps. Under 1% janky frames, against 12.4% for Launcher3 ([devlog 2026-11-29](devlog/2026-11-29.md)). W.music's icons are read from the installed W.music at run time; no copy of them is in this repository, though they show in the screenshots. | `apps/modes/src/.../HomeActivity.java`, `WMusic.java` |
| **W.music on Android 13** | W.music's Bluetooth codec check threw on Android 13 and stopped its playback service with Bluetooth headphones; patched at build time. | `scripts/WmusicCodecFix.java` |
| **Windows install** | Flash an install set from Windows: checks every file, shows the plan, `-KeepData` to update without a wipe. Also a script that fixes the bootloader's USB driver when the Walkman shows the SONY logo but `fastboot devices` is empty. | `scripts/flash-install.ps1`, `scripts/fastboot-driver.ps1` |

From upstream, unchanged in purpose:

| | |
|---|---|
| Kernel | Sony's 4.14 GPL source with patches (`kernel/patches/`): the binder feature Android 13's keystore needs, a build fix for the SELinux host tools, the Himax touch firmware wait, exFAT for cards (and here, UAC2). Built with the stock release string, so Sony's vendor modules still load. |
| Audio | Sony's audio HAL and DSP stay on the vendor partition. W.music and its native libraries come from the firmware, on a shim that gives them the Android 9 `AudioTrack` they were built against (`audio-shim/`). |
| System | TrebleDroid ci-20230905 arm64 A/B vanilla, debloated, with Sony's apps, a black and champagne-gold theme, legacy Korean (CP949) tags read correctly (`tag-charset/`), and microG. |
| Install | `scripts/make-install.sh` goes from the owner's files to `system.img`, `boot.img`, `vbmeta.img` and an `install.json`; `scripts/make-restore.sh` makes the set that goes back to Sony's firmware. |

## Status

Tested on one unit, 2026-11-29/30: the USB DAC from a Windows computer, the Bluetooth receiver
from two Android phones (LDAC included, and pairing from the receiver page), Auto DSEE, and
ZX507 Home. Not yet tested: Bluetooth audio to headphones, battery life against stock, and Low
gain. The checklists used are [`docs/test-2026-11-28.md`](docs/test-2026-11-28.md) and
[`docs/test-2026-11-29.md`](docs/test-2026-11-29.md).

## Build and install

All the steps, and what a build host needs, are in [`docs/install.md`](docs/install.md). In
short:

1. **Host**: x86_64 Linux (WSL2 works) with about 20 GB free, plus the tools listed in the
   guide. `scripts/fetch-tools.sh` downloads the GSI and host tools, each pinned by sha256.
2. **Your firmware and key**: Sony's `.UPG` for the ZX500 series (`scripts/fetch-firmware.sh`)
   and `icx_nvp.cfg` from your own player (`scripts/capture-device.sh`). Keep the key private.
3. **Kernel**: download `Image-zx507-4.14.78-mods-1` from the release
   [`kernel-4.14.78-zx507-mods-1`](https://github.com/ptchen314/ZX507-mods/releases/tag/kernel-4.14.78-zx507-mods-1)
   (patches 0001 to 0005, with its complete source), or build it yourself from Sony's GPL
   source ([`docs/install.md`](docs/install.md#2-the-kernel)). Upstream's
   `kernel-4.14.78-zx507-1` lacks patch 0005, so the USB DAC does not work with it.
4. **Images**:

   ```
   RELEASE=1 [KEEP_SU=1] [LDAC_DECODER=<libldacBTBC.so>] [LOW_GAIN_TABLES=<dir>] \
       scripts/make-install.sh <file.UPG> <icx_nvp.cfg> <gsi.img.xz> <kernel-Image> \
       <stock-dir> <out-dir>
   ```

   An image built with `LDAC_DECODER=` or `LOW_GAIN_TABLES=` holds what you gave it: **keep
   it to yourself**.
5. **Flash** from Windows with platform-tools **r35.0.2** (37.x fails on `system_b`): copy
   `scripts/flash-install.ps1` into `<out-dir>` and run
   `powershell -ExecutionPolicy Bypass -File flash-install.ps1 -Unlock` the first time (this
   wipes the player), or `-KeepData` to move from one build of this kit to the next.
   Android 13 goes to slot **b**; Sony's firmware stays on slot a.

[Walkman Manager](https://github.com/RedHatOnTop/walkman-manager) installs the upstream kit
with a guide for every step; the additions here are built by hand as above. Going back to
stock: [`docs/install.md`](docs/install.md#back-to-stock).

## Layout

| Path | Contents |
|---|---|
| `scripts/make-install.sh`, `make-restore.sh` | Entry points: install, and back to stock. |
| `scripts/build-image.sh`, `scripts/*-gsi.sh` | The system image, one step per script. |
| `scripts/unpack-stock.sh`, `decrypt-upg.sh`, `extract-partition.py` | Sony's `.UPG`: decrypt, verify, extract. |
| `scripts/flash-install.ps1`, `fastboot-driver.ps1` | Installing from Windows. |
| `kernel/` | Kernel build from Sony's GPL source, its patches, release packing, boot image repack. |
| `apps/modes/` | ZX507 Modes: tiles, mode pages, ZX507 Home. |
| `apps/setup/`, `apps/volumedial/`, `apps/a55ui/` | Upstream's first-run setup, volume dial, and an experiment running the NW-A55's own UI as an app. |
| `usbdac/` | The USB DAC bridge and its start/stop script. |
| `ldac/` | The LDAC adapter for Android 13's sink and the 32-bit helper that runs the decoder you supply. |
| `tuning/` | The Low gain loader and its host test. |
| `audio-shim/`, `tag-charset/`, `compat-scale/`, `microg/` | Other code that goes into the image. |
| `gsi-init/`, `gsi-overlays/`, `gsi-etc/`, `gsi-debug/` | Init scripts, resource overlays, the debug build's wrapper. |
| `kit/`, `firmware/`, `gsi/` | Hashes the kit checks its inputs against. |
| `docs/` | Install guide, feature notes, screenshots, test checklists, analysis. |
| `devlog/` | What was tried, what worked and what failed, by date. |

Documents: [install](docs/install.md) · [screenshots](docs/screenshots.md) · [LDAC receiver](docs/ldac-receiver.md) ·
[Low gain](docs/low-gain.md) · [WM1ZM2 port](docs/wm1zm2-port.md) ·
[Sony apps on Android 13](docs/sony-apps-on-a13.md) · [firmware inventory](docs/firmware-inventory.md) ·
[static analysis](docs/static-analysis.md) · [feasibility](docs/android-upgrade-feasibility.md).

## References and credits

This project stands on the work of others. Nothing below is redistributed here unless it says
so; the scripts download each item from its source, pinned by hash, or ask the owner for it.

| Project | Used for | Licence |
|---|---|---|
| [RedHatOnTop/walkman-zx507](https://github.com/RedHatOnTop/walkman-zx507) | The base of this kit; its `prebuilt-2` release is what `scripts/fetch-tools.sh` downloads | GPL-3.0-or-later |
| [RedHatOnTop/walkman-manager](https://github.com/RedHatOnTop/walkman-manager) | The graphical installer for the upstream kit | see the project |
| [TrebleDroid](https://github.com/TrebleDroid/treble_experimentations) | The Android 13 GSI, `ci-20230905` arm64 A/B vanilla | AOSP licences |
| [Android Open Source Project](https://source.android.com/) | Android 13; `avbtool`; `libldac` (the encoder in the LDAC test); the aarch64-linux-android-4.9 GCC for the kernel | Apache-2.0, GPL-2.0 |
| [remove/ZX500-USB-DAC](https://github.com/remove/ZX500-USB-DAC) | The UAC2 gadget (kernel patch 0005) and the USB DAC bridge, adapted in `usbdac/` | GPL-2.0 |
| [tinyalsa](https://github.com/tinyalsa/tinyalsa) | ALSA access in the bridge, linked statically, pinned commit | BSD-3-Clause |
| [microG](https://github.com/microg/GmsCore) | Google services replacement, v0.3.17 with its companion | Apache-2.0 |
| [Aurora Store](https://f-droid.org/packages/com.aurora.store/) (F-Droid) | App store in the image | GPL-3.0 |
| [Firefox for Android](https://archive.mozilla.org/pub/fenix/releases/) | Browser in the image | MPL-2.0 |
| [smali/dexlib2](https://github.com/JesusFreke/smali) 2.5.2, Guava | Patching DEX code at build time | BSD-3-Clause, Apache-2.0 |
| [Debian](https://www.debian.org/) `busybox-static`, `qemu-user` | The debug build's shell tools; running arm64 code on the build host (odex, tests) | GPL-2.0 |
| [Eclipse Temurin](https://adoptium.net/) JDK 11 | The `apps/a55ui` toolchain | GPL-2.0 with Classpath Exception |
| Android SDK, NDK r27c, platform-tools r35.0.2 | Building the apps and native code; flashing | Android SDK License |
| Sony: NW-ZX500 firmware, [GPL source](https://prodgpl.blob.core.windows.net/download/Audio/20211022/gpl_source.tgz), W.music, Sound adjustment, LDAC decoder | Supplied by each owner, patched locally, **never in this repository** | Sony's |
| Walkman One (ZX300) | Origin of the Low gain tables; supplied by the owner, **not in this repository** | its author's |

## Licensing

ZX507-mods is licensed like upstream: our code and documentation are under the **GNU General
Public License v3.0 or later** ([`LICENSE`](LICENSE)). Per section 5 of the GPL: this is a
modified version of walkman-zx507, changed from 2026-11-28 on; the changes are the commits
after `2db7296`.

- The kernel patches in `kernel/patches/` change the Linux kernel and are **GPL-2.0** like it
  (the exFAT driver in 0004 is GPL-2.0-or-later). A published kernel `Image` must come with
  its complete corresponding source (`kernel/release.sh`), as the release
  `kernel-4.14.78-zx507-mods-1` does.
- `usbdac/` (the bridge, its tinyalsa patch, and `zx507-usbdac.sh`, adapted from it) and
  kernel patch 0005 come from remove/ZX500-USB-DAC and are **GPL-2.0** like that project. The
  bridge links tinyalsa (BSD-3-Clause) statically.
- `ldac/` is **Apache-2.0**, like the AOSP Bluetooth stack that loads its adapter and the
  AOSP LDAC encoder its test uses. Its helper loads Sony's decoder at run time; the decoder is
  not here.

Sony's firmware, apps, libraries, icons and images are Sony's. They are not covered by any
licence here, are not in this repository, and nothing built from them may be passed on. Three
of W.music's icons can be seen in the ZX507 Home screenshots; they are Sony's too. Each owner
brings their own firmware file and the key from their own player.

Sony, Walkman, W.music, LDAC and DSEE are trademarks of Sony Group Corporation. This project
is not affiliated with or endorsed by Sony.
