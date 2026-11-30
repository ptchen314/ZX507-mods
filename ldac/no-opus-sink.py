#!/usr/bin/env python3
"""Take Opus out of the A2DP sink in the GSI's libbluetooth_jni.so (docs/ldac-receiver.md).

Why: with an Opus sink on offer, a Pixel on Android 16 never keeps LDAC. LDAC is a software
codec there (its offload list is SBC, AAC and Opus). The software audio path starts each
stream in low-latency mode, and the phone's stack then switches to Opus, its low-latency
codec, whenever the peer has an Opus sink. Sony's LDAC headphones have none, which is why
LDAC sticks with them (devlog 2026-11-29). Without the Opus sink, the phone picks LDAC by
itself.

persist.bluetooth.opus.enabled only covers the source codec, so this changes two jump-table
bytes in .rodata, both indexed by codec index (10 = BTAV_A2DP_CODEC_INDEX_SINK_OPUS). Each
entry is (target - base) / 4. Index 10 is pointed at the case the stack already takes for
LC3 (index 5), which it does not implement:
- A2dpCodecConfig::createCodec, vendor table at 0x1a6a0f (base 0x53d0ac): index 10 went to
  0x53d2cc (new A2dpCodecConfigOpusSink) and now goes to 0x53d1e4 (no codec, nullptr). No
  Opus sink in A2dpCodecs, the same as when the LDAC decoder fails to load.
- A2DP_VendorInitCodecConfig, table at 0x1a6cb1 for index - 2 (base 0x54b648): index 10 went
  to 0x54b678 (A2DP_VendorInitCodecConfigOpusSink, its only caller) and now goes to 0x54b660
  (return false). bta_av_co_audio_init is a tail call to A2DP_InitCodecConfig, so bta_av no
  longer registers an Opus sink SEP.
The Opus source (index 6) is untouched. Only the GSI's own build of the library is accepted.

Usage: no-opus-sink.py <libbluetooth_jni.so from the GSI> <out.so>
"""
import hashlib
import sys

GSI_SHA256 = "7f930a33c1523cd5efecfc245bd321ea230d270e95e49a5769ce585f7922edc4"
OUT_SHA256 = "08cf99f483b397a938985a4150fdd6b25c5ec30e8b368163d23dfce210bd2396"
PATCHES = [  # file offset (= address in .rodata), byte in the GSI's library, new byte
    (0x1A6A0F + 10, 0x88, 0x4E),
    (0x1A6CB1 + 10 - 2, 0x0C, 0x06),
]


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__.rsplit("Usage: ", 1)[1].strip())
    src, dst = sys.argv[1], sys.argv[2]
    with open(src, "rb") as f:
        data = bytearray(f.read())
    sha = hashlib.sha256(data).hexdigest()
    if sha != GSI_SHA256:
        sys.exit(f"{src}: sha256 {sha}, not the GSI's libbluetooth_jni.so ({GSI_SHA256})")
    for off, old, new in PATCHES:
        if data[off] != old:
            sys.exit(f"{src}: byte at {off:#x} is {data[off]:#04x}, expected {old:#04x}")
        data[off] = new
    sha = hashlib.sha256(data).hexdigest()
    if sha != OUT_SHA256:
        sys.exit(f"patched library has sha256 {sha}, expected {OUT_SHA256}")
    with open(dst, "wb") as f:
        f.write(data)


if __name__ == "__main__":
    main()
