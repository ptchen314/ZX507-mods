#!/usr/bin/env python3
"""Check CXD3778GF tuning tables (/vendor/usr/share/audio_dac/*.tbl) before loading them.

Sony's boot script hands these to /proc/icx_audio_cxd3778gf_data/<table> through
/vendor/bin/dacdat (load_volume_table). A file is the table as the driver stores it
(sound/soc/codecs/cxd3778gf/cxd3778gf_table.c) followed by two little-endian words: the
byte sum and the XOR of each byte shifted by (offset % 4) * 8. The driver refuses a file
whose words do not match, or whose payload is all zero.

  ovt      master volume: [2][13 output tables][121 steps] x 5 register bytes
           (sdin1, sdin2, play, hpout, hpout3_ctrl3); the first three are signed
  ovt_dsd  DSD volume: [13][121] little-endian words
  tct      tone control: [3][320] codec RAM bytes

Commands:
  info <kind> <file>                 sizes, checksums, per-field monotonicity
  not-louder <kind> <new> <stock>    exit 1 if any register of any step is above stock
  seal <kind> <payload> <out>        append the two check words to a raw table
  from-zx300 <kind> <zx300> <stock> <out> [effects-off]
                                     a NW-ZX300/WM1A/WM1Z table in this unit's layout
  down-steps <new-ovt> <new-dsd> <stock-ovt> <stock-dsd> <out>
                                     per volume step of <new>, the highest step at which
                                     stock is no louder (where to turn the volume down to
                                     before going back to stock)

from-zx300: the Linux-era players (kernel 3.10, the same CXD3778GF driver, Sony's GPL source
for the NW-ZX300) store [2][27 tables][121] x 13 bytes (linein, sdin1, sdin2, play, lineout,
hpout, six cmx, hpout2_ctrl3), [27][121] DSD words and [9][320] tone bytes, under the same
check words. Their tables map onto this unit's by name: OFF and the SE_LG/HG/NC/AM ones
directly, BTL_50/BTL_100 to BTL_PCM_LG/HG, BTL_50/100_DSD64/128/256 to BTL_DSD*_LG/HG; tone
NO_HP and SAMP_GENERAL_HP directly. Taken from the source: sdin1, play, hpout and the DSD
words. Kept from <stock>: sdin2 (this unit holds it at one value on every table),
hpout3_ctrl3 (their hpout2_ctrl3 drives another register), the NC and AM tables and the
NW510N tone table (other headsets). With effects-off, an ovt takes only the source's first
half, the curve the driver uses while Sony's sound effects are off; the second half (effects
on) stays stock's. The result still has to pass not-louder.

"not-louder" is field by field: every gain register of every step and output table must be
at most stock's. In ov_1295.tbl each of the five rises with the step (the first three read
as signed), so a table that passes cannot be louder at any step, whatever the register
scales are. It is stricter than "the total gain is no higher": a table that trades one
stage for another fails it: stock's own EU-limited ov_1295_cew.tbl, quieter overall, has
406 register values above ov_1295.tbl, mostly a higher hpout under a lower digital gain.

down-steps writes 121 lines, one per step from 0: the highest step at or below it at which
every register of every output table, both halves and the DSD words, is at most <new>'s at
that step. Volume at that step, then the stock tables, is no louder anywhere than volume at
the old step with <new>. Step 0 is mute (sdin1 holds a mute code there, not a gain), so it
is where a step goes when no step above 0 fits.

Usage: dac-table.py info|not-louder|seal|from-zx300|down-steps ...
"""

import struct
import sys

SIZES = {"ovt": 2 * 13 * 121 * 5, "ovt_dsd": 13 * 121 * 4, "tct": 3 * 320}
TABLES = ["OFF", "SE_PCM_LG", "SE_PCM_HG", "SE_PCM_NC", "SE_PCM_AM", "BTL_PCM_LG",
          "BTL_PCM_HG", "BTL_DSD64_LG", "BTL_DSD64_HG", "BTL_DSD128_LG", "BTL_DSD128_HG",
          "BTL_DSD256_LG", "BTL_DSD256_HG"]
FIELDS = ["sdin1", "sdin2", "play", "hpout", "hpout3_ctrl3"]


def words(payload):
    total = sum(payload) & 0xFFFFFFFF
    xor = 0
    for n, b in enumerate(payload):
        xor ^= b << ((n % 4) * 8)
    return total, xor


ZX300_SIZES = {"ovt": 2 * 27 * 121 * 13, "ovt_dsd": 27 * 121 * 4, "tct": 9 * 320}
# This unit's table -> the ZX300's (cxd3778gf_table.h of each); None keeps this unit's own.
ZX300_OVT = [0, 1, 2, None, None, 5, 6, 18, 19, 20, 21, 22, 23]
ZX300_TCT = [0, 5, None]
ZX300_FIELDS = {0: 1, 2: 3, 3: 5}  # sdin1, play, hpout <- their sdin1, play, hpout


def load(kind, path, sizes=SIZES):
    data = open(path, "rb").read()
    want = sizes[kind] + 8
    if len(data) != want:
        sys.exit(f"{path}: {len(data)} bytes, a {kind} table file has {want}")
    payload = data[:-8]
    if (sum(payload) & 0xFFFFFFFF) == 0:
        sys.exit(f"{path}: all zero (the driver refuses it)")
    if words(payload) != struct.unpack("<II", data[-8:]):
        sys.exit(f"{path}: check words do not match (the driver refuses it)")
    return payload


def s8(b):
    return b - 256 if b > 127 else b


def ovt_value(p, half, table, step, field):
    b = p[((half * 13 + table) * 121 + step) * 5 + field]
    return s8(b) if field < 3 else b


def dsd_value(p, table, step):
    return struct.unpack_from("<I", p, (table * 121 + step) * 4)[0]


def info(kind, path):
    p = load(kind, path)
    print(f"{path}: {kind}, {len(p)} bytes, check words OK")
    if kind == "ovt":
        for half in (0, 1):
            for t in range(1, 13):
                marks = []
                for f in range(5):
                    v = [ovt_value(p, half, t, s, f) for s in range(1, 121)]
                    marks.append("=" if len(set(v)) == 1 else
                                 "+" if all(a <= b for a, b in zip(v, v[1:])) else "~")
                print(f"  [{half}] {TABLES[t]:<14} " +
                      " ".join(f"{FIELDS[f]}{m}" for f, m in enumerate(marks)))
        print("  (+ rises with the step, = constant, ~ neither; step 0 is mute)")


def not_louder(kind, new, stock):
    a, b = load(kind, new), load(kind, stock)
    over = []
    if kind == "ovt":
        for half in (0, 1):
            for t in range(13):
                for s in range(121):
                    for f in range(5):
                        x, y = ovt_value(a, half, t, s, f), ovt_value(b, half, t, s, f)
                        if x > y:
                            over.append(f"[{half}] {TABLES[t]} step {s} {FIELDS[f]}: {x} > {y}")
    elif kind == "ovt_dsd":
        for t in range(13):
            for s in range(121):
                x, y = dsd_value(a, t, s), dsd_value(b, t, s)
                if x > y:
                    over.append(f"{TABLES[t]} step {s}: {x:#x} > {y:#x}")
    else:
        sys.exit("not-louder compares volume tables (ovt, ovt_dsd)")
    for line in over[:20]:
        print(f"  above stock: {line}")
    if over:
        print(f"{new}: {len(over)} register values above {stock}")
        return 1
    print(f"{new}: no register above {stock} at any step")
    return 0


def seal(kind, payload_path, out):
    p = open(payload_path, "rb").read()
    if len(p) != SIZES[kind]:
        sys.exit(f"{payload_path}: {len(p)} bytes, a {kind} payload has {SIZES[kind]}")
    open(out, "wb").write(p + struct.pack("<II", *words(p)))


def from_zx300(kind, src, stock, out, halves=(0, 1)):
    z, p = load(kind, src, ZX300_SIZES), bytearray(load(kind, stock))
    if kind == "ovt":
        for half in halves:
            for t, t3 in enumerate(ZX300_OVT):
                if t3 is None:
                    continue
                for s in range(121):
                    for f, f3 in ZX300_FIELDS.items():
                        p[((half * 13 + t) * 121 + s) * 5 + f] = z[((half * 27 + t3) * 121 + s) * 13 + f3]
    elif kind == "ovt_dsd":
        for t, t3 in enumerate(ZX300_OVT):
            if t3 is not None:
                p[t * 484:(t + 1) * 484] = z[t3 * 484:(t3 + 1) * 484]
    else:
        for t, t3 in enumerate(ZX300_TCT):
            if t3 is not None:
                p[t * 320:(t + 1) * 320] = z[t3 * 320:(t3 + 1) * 320]
    base = load(kind, stock)
    changed = sum(a != b for a, b in zip(p, base))
    open(out, "wb").write(bytes(p) + struct.pack("<II", *words(bytes(p))))
    print(f"{out}: {kind} from {src}, {changed} of {len(p)} bytes differ from {stock}")


def down_steps(new_ovt, new_dsd, stock_ovt, stock_dsd, out):
    a, b = load("ovt", new_ovt), load("ovt", stock_ovt)
    c, d = load("ovt_dsd", new_dsd), load("ovt_dsd", stock_dsd)

    def fits(lower, step):  # stock at <lower> is no louder than new at <step>
        return (all(ovt_value(b, half, t, lower, f) <= ovt_value(a, half, t, step, f)
                    for half in (0, 1) for t in range(13) for f in range(5)) and
                all(dsd_value(d, t, lower) <= dsd_value(c, t, step) for t in range(13)))

    steps = [0]
    for s in range(1, 121):
        lower = s
        while lower > 0 and not fits(lower, s):
            lower -= 1
        steps.append(lower)  # 0: mute, below every table's step 1
    open(out, "w").write("".join(f"{x}\n" for x in steps))
    drops = [s - x for s, x in enumerate(steps)]
    print(f"{out}: down by 0 to {max(drops)} steps, at {sum(x > 0 for x in drops)} of 121")


def main():
    args = sys.argv[1:]
    usage = {"info": 3, "not-louder": 4, "seal": 4, "from-zx300": 5, "down-steps": 6}
    off = args[:1] == ["from-zx300"] and len(args) == 6 and args[5] == "effects-off"
    if off:
        args = args[:5]
        if args[1] != "ovt":
            sys.exit("effects-off is for ovt (the other tables have one curve)")
    if not args or usage.get(args[0]) != len(args):
        sys.exit(__doc__[__doc__.index("Commands:"):__doc__.index('"not-louder" is')].rstrip())
    if args[0] == "down-steps":
        return down_steps(*args[1:])
    if args[1] not in SIZES:
        sys.exit(f"kind is one of {', '.join(SIZES)}")
    if args[0] == "info":
        info(args[1], args[2])
    elif args[0] == "not-louder":
        sys.exit(not_louder(args[1], args[2], args[3]))
    elif args[0] == "from-zx300":
        from_zx300(args[1], args[2], args[3], args[4], (0,) if off else (0, 1))
    else:
        seal(args[1], args[2], args[3])


if __name__ == "__main__":
    main()
