#!/usr/bin/env python3
# Test tools for the LDAC receiver (ldac/test/run.sh). No numpy needed.
#
#   drive.py tone <rate> <seconds> <out.s32>
#       Stereo S32 test signal: 1 kHz at -6 dBFS on the left, 3.3 kHz at -12 dBFS on the right.
#   drive.py decode <rate> <in.pkts> <out.s32> -- <helper command...>
#       Runs zx507-ldacdec over pipes (proto.h): HELLO, CONFIGURE (32-bit stereo), each packet.
#   drive.py check <rate> <decoded.s32>
#       Fits each channel's tone (least squares, so no delay search) and prints level and SNR.
#       Fails unless left is 1 kHz near -6 dBFS, right 3.3 kHz near -12 dBFS, both with SNR
#       above 60 dB: a swapped, planar, wrongly scaled or garbled output cannot pass.
#
# SPDX-License-Identifier: Apache-2.0

import math
import struct
import subprocess
import sys

TONES = ((1000.0, 0.5), (3300.0, 0.25))  # (Hz, amplitude) for left, right
HELLO, CONFIGURE, PACKET, RESET = 1, 2, 3, 4


def tone(rate, seconds, out):
    n = int(rate * seconds)
    with open(out, "wb") as f:
        for i in range(n):
            f.write(struct.pack("<2i", *(int(a * math.sin(2 * math.pi * hz * i / rate) * 2147483647)
                                         for hz, a in TONES)))


def call(p, op, payload=b""):
    p.stdin.write(struct.pack("<2I", op, len(payload)) + payload)
    p.stdin.flush()
    hdr = p.stdout.read(8)
    if len(hdr) != 8:
        sys.exit("helper closed the pipe")
    status, n = struct.unpack("<iI", hdr)
    return status, p.stdout.read(n)


def decode(rate, pkts, out, cmd):
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    st, data = call(p, HELLO)
    if st != 0:
        sys.exit(f"HELLO: {st} {data.decode(errors='replace')}")
    print(f"decoder version {struct.unpack('<i', data)[0]:#x}")
    st, _ = call(p, CONFIGURE, struct.pack("<3i", rate, 32, 1))
    if st != 0:
        sys.exit(f"CONFIGURE: {st}")
    raw = open(pkts, "rb").read()
    pos = packets = frames = errors = 0
    with open(out, "wb") as f:
        while pos < len(raw):
            n, = struct.unpack_from("<H", raw, pos)
            st, pcm = call(p, PACKET, raw[pos + 2:pos + 2 + n])
            pos += 2 + n
            packets += 1
            if st < 0:
                errors += 1
            else:
                frames += st
            f.write(pcm)
    st, _ = call(p, RESET)
    p.stdin.close()
    p.wait()
    print(f"{packets} packets, {frames} frames decoded, {errors} packets failed, reset {st}")
    if errors or st:
        sys.exit(1)


def check(rate, path):
    raw = open(path, "rb").read()
    n = len(raw) // 8
    if n < rate // 2:
        sys.exit(f"only {n} samples")
    x = struct.unpack(f"<{n * 2}i", raw[:n * 8])
    skip = rate // 10  # codec start-up
    ok = True
    for ch, (hz, amp) in enumerate(TONES):
        w = 2 * math.pi * hz / rate
        ss = sc = cc = sx = cx = 0.0
        for i in range(skip, n - skip):
            s, c, v = math.sin(w * i), math.cos(w * i), x[2 * i + ch] / 2147483648
            ss += s * s; sc += s * c; cc += c * c; sx += s * v; cx += c * v
        det = ss * cc - sc * sc
        a, b = (sx * cc - cx * sc) / det, (cx * ss - sx * sc) / det
        sig = err = 0.0
        for i in range(skip, n - skip):
            fit = a * math.sin(w * i) + b * math.cos(w * i)
            v = x[2 * i + ch] / 2147483648
            sig += fit * fit
            err += (v - fit) ** 2
        level = 20 * math.log10(math.hypot(a, b))
        snr = 10 * math.log10(sig / err) if err else 999
        want = 20 * math.log10(amp)
        good = abs(level - want) < 0.5 and snr > 60
        ok &= good
        print(f"{'LR'[ch]}: {hz:.0f} Hz at {level:6.2f} dBFS (want {want:.2f}), SNR {snr:5.1f} dB"
              f" {'ok' if good else 'FAIL'}")
    if not ok:
        sys.exit(1)


if __name__ == "__main__":
    a = sys.argv
    if a[1] == "tone":
        tone(int(a[2]), float(a[3]), a[4])
    elif a[1] == "decode":
        decode(int(a[2]), a[3], a[4], a[a.index("--") + 1:])
    elif a[1] == "check":
        check(int(a[2]), a[3])
    else:
        sys.exit("usage: drive.py tone|decode|check ...")
