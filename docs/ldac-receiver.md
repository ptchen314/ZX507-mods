# LDAC for the Bluetooth receiver (2026-11-28)

Android 13's A2DP sink can take LDAC, but only through a decoder library that neither AOSP
nor the ZX507's firmware has. `a2dp_vendor_ldac_decoder.cc` dlopens `libldacBT_bco.so` and
needs six functions from it, `ldac_BCO_init`, `_cleanup`, `_configure`, `_decode_packet`,
`_start` and `_suspend`. Without it, the receiver offers SBC, AAC and Opus. With it, the
receiver offers LDAC, AAC and SBC: the Opus sink has to go, or a Pixel never keeps LDAC
(below).

The only LDAC decoder Sony has shipped is in its Linux-era players. The NW-ZX300, NW-WM1A and
NW-WM1Z firmware has `/system/lib/libldacBTBC.so`, which their own Bluetooth receiver mode uses
through the BlueAngel stack. That library is 32-bit ARM, built for glibc with the hard-float
ABI. This page covers adding it to an image for your own unit, from a firmware you have.
Nothing of Sony's is in this repository, and the image that comes out holds Sony's library,
so keep it to yourself.

## How it fits together

```
Bluetooth app, 64-bit                        zx507-ldacdec, 32-bit (same app, same domain)
  a2dp_vendor_ldac_decoder.cc                  /system/lib/libldacBTBC.so, patched for bionic
    -> libldacBT_bco.so (inside the APEX) ==socketpair==> ldac_decode, one frame at a time
       <- 32-bit PCM to the stack's callback <==
```

- **`ldac/bco.c` → `libldacBT_bco.so`**: the six functions. On init it starts the helper with
  `posix_spawn`, and on each packet it sends the A2DP payload (frame-count byte, then the
  frames) and hands the PCM to the stack's callback. The stack sizes its track for 32-bit
  samples on LDAC (`A2DP_VendorGetTrackBitsPerSampleLdac` returns 32), and the helper
  decodes to that.

  None of this can take the Bluetooth process down:
  - Socket writes use `MSG_NOSIGNAL`, and every read times out after a second.
  - A helper that dies or stalls drops packets (silence), and it is started again at most once
    a second. If it cannot load the decoder, it is retried after 30 seconds.
- **`ldac/ldacdec.c` → `/system/bin/zx507-ldacdec`**: loads the decoder from
  `/system/lib/libldacBTBC.so` and serves the protocol in `ldac/proto.h`. The library has to be
  directly in `/system/lib`. A `/system/bin` program's default linker namespace is isolated: it
  searches `/system/lib` itself and permits a short list of other paths (`/system/lib/hw`,
  `/system/lib/drm`, `/data`, ...). The first images had it in `/system/lib/zx507`, which the
  linker refused ("not accessible for the namespace"). Sony's library has no header. Its interface, read from its machine code:
  - `ldac_get_handle()`
  - `ldac_init_handle_decode(h, channel_config, rate, nshift, 0, 0)`, with channel config 0
    mono, 1 dual, 2 stereo.
  - `ldac_decode(h, frame, pcm, fmt, frame_bytes, &used, &written)`, with fmt 2, 3 or 4 for
    S16, S24 or S32.

  `ldac_decode` re-initialises itself when a frame's header changes the rate or the channels.
- **`ldac/patch-lib.py`**: makes the library load on Android's 32-bit linker without moving
  anything in the file.
  - Its glibc `DT_NEEDED` entries become `libc.so` and `libm.so`.
  - The symbol versions and `DT_RPATH` go.
  - Its three libm imports, `floorf`, `sin` and `sincos`, are renamed. They take floats in VFP
    registers (hard-float), while Android's armeabi-v7a passes them in core registers, so the
    helper exports hard-float wrappers under the new names (`__attribute__((pcs("aapcs-vfp")))`).
  - It needs only one other function, `__printf_chk`. Bionic has the rest.
- **`scripts/ldac-gsi.sh`**: writes the helper and the patched library into `/system`, and the
  adapter into the Bluetooth APEX's `lib64`. It has to go there: the Bluetooth stack runs in
  that APEX's linker namespace, which searches only the APEX's own `lib64` (linkerconfig's
  `InitializeWithApex`). It can see `/system/lib64` only by full path, and the stack asks by
  name.

  The GSI's `/system/build.prop` sets `ro.apex.updatable=false`, so apexd bind-mounts the
  flattened copy, `/system/system_ext/apex/com.android.btservices`, on
  `/apex/com.android.btservices`. The packed `/system/apex/com.android.btservices.apex` is
  never mounted. The adapter is a plain file in the flattened `lib64`, labelled
  `system_lib_file` like the files next to it. The script stops if the image's `build.prop`
  does not say `ro.apex.updatable=false`.

  The first images (2026-11-28) re-signed the packed APEX instead. It was never used, and the
  phone was offered only SBC and AAC (devlog 2026-11-29).
- **`ldac/no-opus-sink.py`**: takes Opus out of the A2DP sink, by changing two bytes in the
  GSI's `libbluetooth_jni.so`. `ldac-gsi.sh` writes the result over the one in the flattened
  `lib64`. Here is why it is needed. A Pixel 10 Pro XL on Android 16 sends LDAC from software
  (its hardware offload covers SBC, AAC and Opus). That software audio path starts every
  stream in low-latency mode, and the phone's Bluetooth stack then switches to Opus, its
  low-latency codec, if the peer offers an Opus sink. So LDAC lasted about a second, every
  time. Sony's LDAC headphones offer no Opus, which is why LDAC stays with them.
  `persist.bluetooth.opus.enabled` covers only the Opus source, and the image's stack has no
  switch for the sink. The script points the sink-Opus entry (codec index 10) of two jump
  tables at the case the stack already uses for LC3, which it does not implement:
  - `A2dpCodecConfig::createCodec` makes no codec.
  - `A2DP_VendorInitCodecConfig` returns false, so no SEP is registered.

  The script accepts only the GSI's own build of the library (sha256 `7f930a33…`), and its
  docstring has the addresses. Images without LDAC keep the Opus sink, the best codec they
  have.

No SELinux change is needed. The image's policy already lets every app domain run `/system`
executables in its own domain (`execute_no_trans` on `system_file`), create socketpairs and
fork. The helper also runs under the app's seccomp filter: Android installs one for arm64 and
one for arm32 in every app. Whether that filter lets a 32-bit helper run has not been tried on
Android 13 (G4 on the test list).

## Building

You need the library, from the system partition of a NW-ZX300 or NW-WM1A/WM1Z firmware
(`lib/libldacBTBC.so`). The one tested here reports version `0x10204` and is 85,780 bytes, with
sha256 `5b52aae5319221591d6f8580158e10eef0e7cb4d74c569d3bba6225ec7cf0c15`. It came from a ZX300
3.02-based firmware.

```
LDAC_DECODER=<path>/libldacBTBC.so RELEASE=1 scripts/build-image.sh <gsi.img> \
    <dir>/system.img <dir>/vendor.img system-zx507-ldac.img
```

The step runs after `modes-gsi.sh`. It needs the NDK (`NDK=`, r27c) for `ldac/build.sh`. Boot
and vbmeta stay the same as without it.

## Tested

- **On the computer** (`ldac/test/run.sh <libldacBTBC.so> <system.img>`): AOSP's own LDAC
  encoder (`external/libldac`, the one the Android sender side uses) encodes a two-tone signal:
  1 kHz at −6 dBFS on the left, 3.3 kHz at −12 dBFS on the right. That runs at 44.1, 48, 88.2
  and 96 kHz, at LDAC's highest and lowest settings: 990 and 330 kbps at 48 and 96 kHz, 909 and
  303 kbps at 44.1 and 88.2 kHz. The helper, under qemu with the image's own bionic, decodes
  every stream.
  - A least-squares fit on each channel finds both tones at their exact levels (±0.01 dB), on
    the right side.
  - SNR is 78 to 131 dB: 78–92 dB at the lowest setting, 117–131 dB at the highest.
  - Driving `libldacBT_bco.so` the way the stack does gives the same result through the helper.

  A swapped, planar, wrongly scaled or ABI-garbled output would fail this fit.
- **On the ZX507** (`ldac/test/device.sh`, stock 4.06.00 over adb, run 2026-11-28): the same
  adapter, helper and library run in `/data/local/tmp`.
  - 96 kHz at 990 kbps decodes at 5.9 % of real time on one core, and 44.1 kHz at 303 kbps at
    2.6 %.
  - The PCM is identical to the computer's.
  - The test removes what it pushed.
- **The image**: the adapter is in the flattened `lib64` with `system_lib_file`, and the new
  files in `/system` have their modes and labels.
- **On the ZX507 on Android 13** (2026-11-29): the adapter, mounted by hand over
  `/apex/com.android.btservices/lib64` with the files already there. After a Bluetooth
  restart, the stack logged `initialized Sink codec LDAC SINK` next to AAC and SBC, and the
  Bluetooth process mapped `libldacBT_bco.so`.

**On the unit with a phone** (2026-11-29, a Pixel 10 Pro XL on Android 16):
- On the image with the adapter in place, LDAC picked by hand never lasted. First, the helper
  could not load the decoder from `/system/lib/zx507`. Then, with the decoder reachable, the
  phone went back to Opus about a second after every LDAC start. Sound heard before then was
  Opus.
- With the library moved, the patched `libbluetooth_jni.so`, and the new helper, all
  bind-mounted by hand for the Bluetooth process, the receiver offered LDAC, AAC and SBC. The
  Pixel reconnected and picked LDAC by itself: 96 kHz, 32 bit, adaptive bitrate at 660 kbps.
  The owner heard it, and it stayed LDAC. The helper used about 5 % of one core.

**Not tried yet:**
- The image built with both fixes (the test above used hand mounts).
- Bitrate and rate changes, pause, skip and reconnect (G5, G6).

[`test-2026-11-28.md`](test-2026-11-28.md) section G covers them.

## If something is wrong

- **Receiver works but the phone offers no LDAC**: the stack did not load the adapter. Look in
  `adb logcat -d` for `cannot open LDAC decoder library` (with the linker's reason) and lines
  tagged `zx507-ldac`. `initialized Sink codec LDAC SINK` means it loaded.
- **LDAC chosen but silent**: lines tagged `zx507-ldac` or `zx507-ldacdec` say why the helper
  did not start or what it refused. While a stream plays, `adb shell ps -A | grep ldacdec`
  shows the helper.
- **The phone goes back to Opus a second after LDAC starts**: the receiver still offers Opus.
  `adb logcat -d | grep 'initialized Sink codec'` should list LDAC, AAC and SBC, without
  Opus.
- **Logs**: AOSP's LDAC decoder logs a line per packet (`a2dp_vendor_ldac_decoder_decode_packet`),
  which fills logcat within a minute or two. Read it live, for example
  `adb logcat a2dp_vendor_ldac_decoder:S`.

The receiver advertises what AOSP's sink does: 44.1 to 96 kHz, mono, dual and stereo. The phone
picks the bitrate (330, 660, 990 kbps or adaptive).
