# WM1ZM2 tuning and features on the ZX507 (2026-11-28)

What the NW-WM1ZM2 shares with the ZX507, what of it could come over, and what stands in the
way. Inputs: `NW-WM1ZM2_0001_V1_09_00_NW_WM_FW.UPG` (the latest WM1ZM2 firmware), Sony's GPL
source for the WM1AM2/WM1ZM2 (`oss.sony.net`, NW-WM1AM2_20240627,
`devkeys-icx1298-05.00.R.1.09.00-000-user-gpl.tar.gz`), and the ZX507's own 4.06.00
firmware and GPL source.

## The firmware cannot be opened

The WM1ZM2 UPG is the same "NWWM" container as the ZX507's: AES-256-CBC from byte 128 and a
SHA-224 of the plaintext. The key is the `_KAS_` line of that model's
`/vendor/usr/data/icx_nvp.cfg`, which sits inside the encrypted image.

- No WM1ZM2 or WM1AM2 key has been published. Searched: Head-Fi's WM1Z M2/WM1A M2 and ZX500
  threads, 97lily/2019_android_walkman, roobscoob/SonyWalkmanFirmwarePatcher (Linux-era
  formats only) and superwilso/Cinder ("no known KAS decrypts").
- AES-256 cannot be searched. The ZX507's own key (read from the unit) is 48 characters of
  mixed case and digits, 33 distinct. It is no hash or encoding of any other field in
  `icx_nvp.cfg`, the model names, board ids or firmware strings tried
  (MD5/SHA-1/SHA-2 of each, upper and lower case). Nothing suggests a derivation to extend
  to the WM1ZM2.
- `icx_nvp.cfg` is a read-only vendor file, so it is the same on every unit of a model.
  `adb shell cat /vendor/usr/data/icx_nvp.cfg` on any WM1ZM2 needs no root. That is the one
  way in. A WM1AM2's may also work: same platform, but untested.

## What the two players share

| | ZX507 | WM1ZM2 |
|---|---|---|
| SoC | i.MX 8M Mini (icx1295) | i.MX 8M Plus (icx1298/icx1299), with a HiFi4 DSP the 8MM lacks |
| Kernel | 4.14.78 | 5.4.233 (GKI) |
| Codec | CXD3778GF | CXD3778GF |
| Codec driver | `sound/soc/codecs/cxd3778gf/` | the same driver. `cxd3778gf_table.c/.h` are byte-identical, and so are all 83 ALSA control names. |

The WM1ZM2 driver's changes are platform work: hardware mute moved to a global, the 8MP's
clock enable and disable, GPIO diagnostics, and an ext-func Kconfig stub. The GPL source holds
no tuning data.

## Where the tuning is

Both drivers keep the tables empty and take them from userspace at boot, through
`/proc/icx_audio_cxd3778gf_data/{ovt,dgt,tct,ovt_dsd,tct_nh,tct_sg,tct_snw510}`. On the ZX507
(stock 4.06.00 vendor):

- `init.icx1295.rc` starts `load_volume_table` once `vendor.load_sony_driver.done=1` and
  `vendor.safe_volume.enabled` are set. That is `dacdat auto icx1295 0x310000
  ${vendor.safe_volume.enabled}`, which loads `/vendor/usr/share/audio_dac/`:
  `ov_1295.tbl` (volume), `ov_1295_cew.tbl` (the EU volume-limited one), `ov_dsd_1295*.tbl`
  (DSD volume) and `tc_1295.tbl` (tone).
- Nothing on the vendor side sets `vendor.safe_volume.enabled`. Sony's VolumeCtrlPanelApp,
  SoundEffectApp, IzmAudioManager and W.music do (`public_vendor_default_prop`, which the
  vendor policy lets `system_app` and `platform_app` set). All four are in the Android 13
  image (`add-sony-apps.sh`). Whether one sets it early enough on Android 13 is item A3 of
  the test list.
- File format (`cxd3778gf_table.c`): the table as the driver stores it, then the 32-bit byte
  sum and a 32-bit XOR of each byte shifted by `(offset % 4) * 8`, both little-endian. The
  driver refuses a file whose two words do not match. `ovt` is
  `[2][13 output tables][121 steps]` of five register bytes
  (`sdin1, sdin2, play, hpout, hpout3_ctrl3`, the first three signed), 15,730 bytes. `ovt_dsd`
  is `[13][121]` words; `tct` is `[3][320]` codec-RAM bytes.

A WM1ZM2 port of the tuning is therefore data: its `ov_1298*.tbl` and `tc_1298.tbl`
(presumably named for its board id), loaded into the same `/proc` files by the same
`dacdat`. The WM1ZM2's sound beyond the codec, DSEE Ultimate and the HAL's DSP files (such as
`DseeAi_ICX1298.*`), runs on the 8MP's HiFi4 DSP, which the ZX507 does not have.

## Safety check, ready for the data

`scripts/dac-table.py` checks a table before anything loads it:

- `info <kind> <file>`: size, check words, and which registers rise with the step.
- `not-louder ovt|ovt_dsd <new> <stock>` fails if any register of any step of any output table
  is above stock's. Every field of `ov_1295.tbl` rises with the step (the first three read as
  signed), so a table that passes cannot be louder anywhere, whatever the register scales.
  It is strict: stock's own EU table, quieter overall, fails it at 406 register values
  because it trades output-stage gain for digital gain.
- `seal <kind> <payload> <out>` appends the two check words.

Tested on the stock tables: stock against itself passes; one hpout step raised by one is
caught; a corrupted byte is refused; `seal` rebuilds `ov_1295.tbl` byte for byte.

## The plan once the tables exist

As chosen (tone and volume, both opt-in, volume on its own switch), about 20 lines on top of
the kit:

1. A build step takes `tc_1298.tbl` (tone) and `ov_1298.tbl` / `ov_dsd_1298.tbl` (volume)
   from a WM1ZM2 vendor image, refuses any volume table `dac-table.py not-louder` fails
   against the ZX507's own, and writes the passing files to `/system/etc/zx507/tuning/`.
2. An init script, after `init.svc.load_volume_table=stopped`: with
   `persist.sys.zx507.tuning.tone=true`, `dacdat tct` the WM1ZM2 tone table. With
   `persist.sys.zx507.tuning.volume=true`, `dacdat ovt`/`ovt_dsd` the volume tables. Each
   switch going false runs `load_volume_table` again, which puts Sony's ZX507 tables back.
   Both are off by default.
3. Tiles for both switches in ZX507 Modes.

Not shipped now: with nothing to load, the switches would only be untested code in the image.

## USB DAC and Bluetooth receiver

Neither is the WM1ZM2's own code: its kernel's `f_uac2.c` is mainline 5.4's (one rate), so its
USB DAC is userspace inside the encrypted firmware. Both came over another way, see
[`devlog/2026-11-28.md`](../devlog/2026-11-28.md):

- USB DAC: remove/ZX500-USB-DAC's UAC2 kernel patch (`kernel/patches/0005`) and bridge
  (`usbdac/`), with init and a quick-settings tile in place of KernelSU.
- Bluetooth receiver: AOSP's own A2DP sink and AVRCP controller, which the GSI carries switched
  off. SBC, AAC and Opus. For LDAC the stack loads a decoder library, `libldacBT_bco.so`.
  AOSP has only Sony's encoder, and the stock ZX507 firmware has only `libldacBT_enc.so` and
  `libldacBT_abr.so`. Sony's Linux-era players do have a decoder (`libldacBTBC.so`, 32-bit):
  an image built with `LDAC_DECODER=` runs it through an adapter, see
  [`ldac-receiver.md`](ldac-receiver.md).

## The WM1 family's tables (NW-WM1A/WM1Z, NW-ZX300)

"WM1Z tuning" for a ZX300 (Walkman One) has three parts:

- MediaTek NVRAM and LK images. These belong to a MediaTek SoC, and the ZX507 is an i.MX8MM.
- A WM1Z model ID and NVP swaps.
- The WM1 family's codec tables in place of the ZX300's own: `dacdat` loads `ov_127x`,
  `ov_dsd_127x` and `tc_127x` instead of the `*_1280` ones.

Only the tables could apply here. The ZX300's kernel is 3.10, on the same CXD3778GF driver;
Sony publishes its GPL source as `NW-ZX300/linux-kernel-3.10.26.tar.gz`. That driver stores
`[2][27 tables][121]` × 13 bytes, `[27][121]` DSD words and `[9][320]` tone bytes, under the
same check words. `dac-table.py from-zx300` maps them onto the ZX507's layout by table and
register name, then `not-louder` gates the result (the command's help gives the mapping).

The result: the WM1 tables already are the ZX507's.

- **Normal playback** (Sony's sound effects off, the table's first half): sdin1, play and hpout
  match `ov_1295.tbl` at every step of every SE and BTL table.
- **DSD**: the six BTL tables match word for word.
- **Tone**: all three ZX507 tables match the WM1's NO_HP and GENERAL tables byte for byte.
- **What differs**:
  - SDIN2, which the ZX507 holds at one value.
  - The NC and AM tables, which are tuned for the ZX300's NC earphones (NW500N/750N, against
    the ZX507's NW510N).
  - The second half of the volume table, the curve the driver uses while Sony's sound effects
    run. Its sdin1 + play total is equal up to about step 70 and then capped, up to 36 lower
    at the top; hpout is the same. Since it moves gain from play to sdin1, `not-louder` refuses
    it at 1,070 values.

The other tables in the firmware, run through the same translator and gate:

| Tables | Normal playback | Gate |
|---|---|---|
| ZX300's own (`*_1280`) | louder in play and hpout | refused (2,242 volume values, 162 DSD) |
| Walkman One "high gain" | the ZX300's own curve on every table the ZX507 uses | refused |
| Walkman One "low gain" | quieter (0 values above stock) | refused in the effects-on half; the effects-off half and DSD pass |

Walkman One's low gain is the one set that changes sound here and passes. Its effects-off half
and its DSD table are an opt-in switch, **Low gain**, in an image built with
`LOW_GAIN_TABLES=`: see [`low-gain.md`](low-gain.md). Nothing else is worth loading, so the
tone and volume switches of the plan above stay unbuilt for the WM1 tables. The translator
stays, for any table set that does differ.
