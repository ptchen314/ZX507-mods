# Android 13 on your own NW-ZX507: build and install

This repository ships no image. It is a build kit: scripts that turn TrebleDroid's public
Android 13 GSI and **your unit's own** Sony firmware into a system image and a boot image for
that unit. Sony's apps, libraries, boot animation and ramdisk come from your firmware and stay
on your machine; do not pass the results on.

**Beta, not a stable release**: it can have bugs this page does not know of yet, and it
changes between versions ([Known issues](#known-issues)).

Status 2026-10-22: one unit runs the release build (`RELEASE=1`), installed clean from
Walkman Manager on 2026-10-21 right after going back to stock with it; the debug build was in
daily use before that. The first-run setup below is in the kit since 2026-10-22; it ran on that
unit as an app, and not yet as the first boot of a clean install.

## What you need

- An NW-ZX507 on firmware 4.06.00. Built and tested with series `0000` (international). Other
  4.06.00 series should carry the same vendor image and Sony apps but are untested. Every step
  that patches a Sony binary checks its hash first and stops on any other.
- A Linux x86_64 host with ~20 GB free on one filesystem (the steps copy with
  `cp --reflink`; on btrfs or XFS the intermediate images cost almost nothing), `bash`,
  `e2fsprogs` (tested with 1.47), `patchelf`, `python3`, `java` 17 or newer, `curl`, `zip`,
  `unzip`, `xz`, `ar`, `openssl`, and Google's platform-tools, unpacked as `tools/platform-tools/` (the scripts take
  `adb` and `fastboot` from there).
- Agreement to the Android SDK License Agreement (https://developer.android.com/studio/terms):
  `scripts/fetch-tools.sh` downloads Google's build-tools 34 only with
  `ANDROID_SDK_LICENSE=accepted`.
- No NDK and no SDK beyond that: our own libraries and VolumeDial come prebuilt from this
  repository's `prebuilt-1` release, pinned in `kit/prebuilt.sha256`
  (`scripts/build-prebuilt.sh` builds the same bytes from source). `KIT_FROM_SOURCE=1` has the
  steps build them instead, with the NDK r27c (`NDK=`) and the SDK's build-tools 35.0.0 and
  android-35 platform (`ANDROID_SDK=`).
- For now, also those two from the SDK (`ANDROID_SDK=`), plus `gcc-aarch64-linux-gnu` and
  `libc6-dev-arm64-cross`. The USB DAC bridge and the ZX507 Modes app
  (`scripts/modes-gsi.sh`) are not in a prebuilt release yet, so that step builds them. It
  downloads tinyalsa at a pinned commit for the bridge.
- The kernel `Image` from this repository's releases (with its source beside it), or for
  building it yourself an x86_64 Linux host that can compile for ~20 minutes
  (`kernel/build.sh`).
- A backup of everything in internal storage. **Unlocking wipes it.** Take the microSD card
  out while flashing.

## 1. Your firmware

1. On the unit, stock: enable USB debugging, then `scripts/capture-device.sh`. Besides the
   read-only capture it saves `/vendor/usr/data/icx_nvp.cfg` as `secrets/icx_nvp.cfg`: the
   key Sony's firmware files are encrypted with. It is per model; keep it private.
2. `scripts/fetch-firmware.sh` downloads Sony's `.UPG` files and checks their sizes and
   hashes (`firmware/MANIFEST.tsv`).
3. `scripts/decrypt-upg.sh firmware/NW-ZX500_0000_V4_06_00_NW_WM_FW.UPG -o <dir>/ota.zip`
   decrypts and verifies against the file's own SHA-224.
4. `scripts/extract-partition.py <dir>/ota.zip --extract <name> -o <dir>/<name>.img` for
   `boot`, `vbmeta`, `system` and `vendor`.

## 2. The kernel

The stock 4.14 kernel lacks the binder feature Android 13's keystore needs, so a GSI does not
get past first boot on it. `kernel/patches/` adds it (0001), the Himax touch firmware wait
(0003), exFAT for SD cards (0004) and the USB DAC's UAC2 gadget (0005, from
remove/ZX500-USB-DAC: 44.1 to 384 kHz, host volume and mute, the rate the host plays at).

The release `kernel-4.14.78-zx507-1` has 0001 to 0004 built: `Image-zx507-4.14.78-1` (sha256
`19c3af6fc902f74a47b73b7320821ba189021362d080e07dbe1e965b12afb336`), with its complete source,
`.config` and `SHA256SUMS` beside it. With it, everything works but the USB DAC, whose tile
then fails and puts USB back. For the USB DAC, build the kernel yourself:

1. Sony's GPL source for this player:
   `https://prodgpl.blob.core.windows.net/download/Audio/20211022/gpl_source.tgz`
   (MD5 `4ea368ef…`, checked by the script).
2. `kernel/build.sh gpl_source.tgz <out>` builds `Image` with Sony's own compiler and the stock
   release string, so the vendor's three modules (`/lib/modules/{wlan,cxd3778gf_dnc_core,icx_nvp_emmc}.ko`
   in `vendor.img`) still load. Check them against the build with
   `kernel/check-modversions.py <out>/Module.symvers 4.14.78-g69dd21e <module.ko>...`.
   The script stops if `Image` comes out larger than stock's 28,940,800 bytes. That keeps the
   boot image laid out as Sony's, rather than trying a larger kernel untested. To make room
   for UAC2 it leaves out the legacy `g_audio` gadget and the SuperSpeed loopback test function
   (`USB_CONFIGFS_F_LB_SS`). The result is exactly stock's size, with every vendor module's
   symbol CRCs unchanged.
3. `kernel/repack-boot.py <dir>/boot.img <out>/Image boot-zx507.img` puts that kernel into
   your stock boot image; ramdisk, command line and the partition tail stay as they were.

## 3. The system image

1. `scripts/fetch-tools.sh` downloads the GSI and the host tools, each pinned by sha256.
2. Release build:

   ```
   RELEASE=1 scripts/build-image.sh gsi/system-td-arm64-ab-vanilla-ci-20230905.img \
       <dir>/system.img <dir>/vendor.img system-zx507.img
   ```

   About 3 minutes. Add `KEEP_SU=1` to keep root (TrebleDroid's `su`, reachable from an
   authorized adb shell). Without `RELEASE=1` you get the debug build: a root telnet over USB
   during boot, adb open to any computer, logs mirrored to `/data/zxlog`. Use that only on
   your own desk.
3. `python3 -I scripts/image-manifest.py system-zx507.img` lists every file with its hash,
   mode, owner and SELinux label, for comparing two builds.
4. Optional, each for your own unit only, since the image then holds what you gave it:
   - `LDAC_DECODER=<libldacBTBC.so>` adds LDAC to the Bluetooth receiver with Sony's decoder
     from a NW-ZX300 or NW-WM1 firmware you have ([`ldac-receiver.md`](ldac-receiver.md)).
   - `LOW_GAIN_TABLES=<dir>` adds the Low gain switch from Walkman One's ZX300 `gain_l` tables
     ([`low-gain.md`](low-gain.md)).

   `make-install.sh` takes both too.

## 4. Install

The unit boots slot **b**. Never run `fastboot flashing lock` on a unit with anything but
Sony's own images on it.

On Windows, `scripts/flash-install.ps1` does steps 2 to 8 for an install set. Copy it into the
set's folder, or give it `-Set <folder>`. It checks the files against `install.json`, finds
the Walkman and shows the plan, and it asks you to type ERASE first. It unlocks only with
`-Unlock`, and `-CheckOnly` changes nothing:
`powershell -ExecutionPolicy Bypass -File flash.ps1 -CheckOnly`.

Use fastboot from platform-tools **r35.0.2** (`platform-tools_r35.0.2-win.zip` from
`dl.google.com/android/repository/`, sha256 `2975a3ea…0bb9`, unpacked as
`tools/platform-tools-windows-r35.0.2/`; the script looks there first). The 37.0.3 fastboot
flashes vbmeta_b and boot_b, then fails on system_b. It first reads a "super" partition with
`fetch`, which the Walkman's U-Boot does not have (`remote: 'unknown command'`), and then
crashes with `std::bad_alloc`. The script refuses a fastboot.exe with that check.

If the Walkman shows the SONY logo but `fastboot devices` is empty, the PC has a WinUSB driver
for the bootloader (U-Boot's "USB download gadget", VID 0525 PID A4A5) without Android's
interface GUID, as Zadig installs it. `scripts/fastboot-driver.ps1` adds the GUID once, with
admin rights. By hand:

1. Stock, Settings → Developer options → **OEM unlocking** on.
2. `adb reboot bootloader`
3. `fastboot flashing unlock`. **This wipes userdata.** The unit shows only the SONY logo
   and does not answer for about 10 minutes; `fastboot getvar unlocked` then reads `yes`.
   It also resets the A/B metadata, so the current slot becomes **a**.
4. `fastboot flash vbmeta_b <out-dir>/vbmeta.img`: `make-install.sh`'s vbmeta is your stock
   one with verity and verification already off. Flashing the plain stock vbmeta instead
   takes `--disable-verity --disable-verification`, which fastboot 37.0.0 fails with
   "Failed to find AVB_MAGIC at offset: 0" (the image is smaller than the partition).
5. `fastboot --set-active=b`
6. `fastboot flash boot_b boot-zx507.img`
7. `fastboot flash system_b system-zx507.img`
8. `fastboot -w` (about 10 minutes), then `fastboot reboot`.

A later boot takes about 80 seconds to the home screen; the first one after `-w` takes longer
(not timed for this build). The first boot sets the defaults once: the black and gold theme,
SystemUI at 0.75 scale and five Quick Settings tiles (`gsi-init/`), and microG's runtime
permissions (Android grants default permissions only then). Then it asks, where AOSP's
Provision went straight to an English home screen on GMT (`apps/setup`): the language; the
time zone, the language's country first (a Wi-Fi-only unit has nothing to detect one from);
Wi-Fi, through Settings' own network picker; and USB debugging, off unless you turn it on. The
home screen then has W.music and Sound adjustment in the dock and nothing else, from the same
app as Launcher3's partner layout. If the unit loops instead, the
bootloader falls back to stock on slot a, which finds Android 13's keys in userdata and asks
for a factory reset; after that, slot a runs stock again.

## USB DAC, Bluetooth receiver and Low gain

All three are Quick Settings tiles from ZX507 Modes, off after every install. Edit the tiles
to add them; they are not among the five defaults.

- **USB DAC**: the computer sees "ZX500 USB-DAC", a stereo UAC2 sound card at 44.1 to
  384 kHz, 24-bit. The Walkman plays it out of the output a plug is in (4.4 mm balanced
  first, then 3.5 mm). The Walkman's own volume keys set the level, which starts where the
  Walkman was; the computer's volume slider has no effect (the computer sends full scale),
  its mute does. Turn the Walkman down before you start. adb and MTP are gone
  while it is on, and come back when the tile goes off. A bridge that dies turns the mode off.
  Needs the kernel with patch 0005.
- **Bluetooth receiver**: a phone streams to the Walkman (A2DP sink, AVRCP controller; SBC
  and AAC, and LDAC only in an image built with `LDAC_DECODER=`, see
  [`ldac-receiver.md`](ldac-receiver.md)), which plays it out of its own outputs. The tile restarts Bluetooth, which
  forgets nothing paired. While it is on, the Walkman cannot send to Bluetooth headphones.
  Pair from Settings → Connected devices → Pair new device; phones list it as an audio
  device.
- **Low gain**: Walkman One's low-gain volume curve, quieter at every step, for sensitive
  earphones. Only in an image built with `LOW_GAIN_TABLES=`; otherwise the tile reads "Not
  in this build". With Sony's sound effects on, Sony's curve stays, and with the EU volume
  limit on, Sony's EU tables stay. Turning it off first turns the volume down, by up to 65
  steps, because Sony's curve is louder at the same step. See [`low-gain.md`](low-gain.md).

## Back to stock

`scripts/make-restore.sh <file.UPG> <icx_nvp.cfg> <stock-dir> <out-dir>` puts the four stock
partitions from your UPG in `<out-dir>`, as `unpack-stock.sh` checked them, with an
`install.json` for Walkman Manager's "Back to stock". By hand, with the player in fastboot:

1. `fastboot flash vbmeta_b vbmeta.img`, `fastboot flash boot_b boot.img`,
   `fastboot flash system_b system.img`, `fastboot flash vendor_b vendor.img`: the images as
   the UPG has them, vbmeta with its verification on again.
2. `fastboot --set-active=b`
3. `fastboot -w` (Android 9 cannot read Android 13's userdata), then `fastboot reboot`.

Slot a keeps its stock system through all of this. The bootloader stays unlocked; locking it
erases the player once more and is not part of going back. Run on the unit on 2026-10-21
from Walkman Manager: Sony's 4.06.00 came back on slot b with its stock kernel and files.

## Known issues

- Security patch level 2023-09 (TrebleDroid's last Android 13 build), on a device with Wi-Fi
  and a browser.
- Firefox renders in software: the Vivante GPU offers GLES 2.0 only.
- Status bar icons sit 11 px off.
- A few legacy GB2312 tags still show wrong in W.music (CP949 tags are fixed).
- microG's device registration and Cloud Messaging are off by default, so push messages do
  not arrive until you turn them on in microG settings.
- Transient frames while the screen rotates.
- Untested on the unit: Bluetooth audio to a paired headset (A2DP/LDAC; W.music's codec
  check, which threw on Android 13, is patched), battery life against stock, and the USB DAC
  and Bluetooth receiver modes (2026-11-28). The LDAC receiver's decoder has run on the unit
  under stock, not yet on Android 13.
- WM1ZM2 tuning is not ported: its firmware cannot be decrypted without a WM1ZM2's own key.
  The WM1A/WM1Z's (Linux-era) codec tables are already the ZX507's for normal playback.
  See [`wm1zm2-port.md`](wm1zm2-port.md). Walkman One's low-gain curve is the Low gain
  switch, untested on the unit.

## Supported

NW-ZX507 only. The NW-A105 shares the platform and the GPL source but has its own firmware key
and has not been tried.
