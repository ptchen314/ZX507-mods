#!/usr/bin/env python3
# Makes Sony's 32-bit glibc LDAC library (libldacBTBC.so from a NW-ZX300/WM1 firmware, which
# you extract yourself) loadable by Android's 32-bit linker, without moving anything in the file:
#
# - DT_NEEDED: libc.so.6 and libm.so.6 become libc.so and libm.so (rewritten in place in
#   .dynstr); libpthread, librt, libstdc++, libgcc_s and ld-linux go (bionic's libc and libm
#   export everything the library takes from them).
# - The GNU symbol-version tags go, so every import is looked up unversioned, and so does
#   DT_RPATH.
# - floorf, sin and sincos are renamed zxflrf, zxs and zxsncs. The library was built for the
#   hard-float ABI (float arguments in VFP registers) and Android's armeabi-v7a is softfp, so it
#   must not call bionic's libm directly: zx507-ldacdec exports hard-float wrappers under those
#   names.
#
# Every edit is checked first (string not shared with another, no other entry pointing into it,
# no text relocations, no W+X segment). Prints nothing and writes nothing on any surprise.
#
# Usage: patch-lib.py <libldacBTBC.so> <out.so>

import struct
import sys

NEEDED_KEEP = {b"libc.so.6": b"libc.so", b"libm.so.6": b"libm.so"}
NEEDED_DROP = {b"libpthread.so.0", b"librt.so.1", b"libstdc++.so.6", b"libgcc_s.so.1",
               b"ld-linux-armhf.so.3"}
RENAME = {b"floorf": b"zxflrf", b"sin": b"zxs", b"sincos": b"zxsncs"}
DT_NULL, DT_NEEDED, DT_STRTAB, DT_SYMTAB, DT_STRSZ, DT_SONAME, DT_TEXTREL = 0, 1, 5, 6, 10, 14, 22
DT_RPATH, DT_RUNPATH = 15, 29  # glibc paths, meaningless here (bionic would warn on every load)
SHT_DYNSYM = 11
DT_FLAGS, DF_TEXTREL = 30, 4
VERSION_TAGS = {0x6ffffff0, 0x6ffffffc, 0x6ffffffd, 0x6ffffffe, 0x6fffffff}  # VERSYM, VERDEF(NUM), VERNEED(NUM)
PT_LOAD, PT_DYNAMIC, PF_X, PF_W = 1, 2, 1, 2


def die(msg):
    sys.exit(f"patch-lib.py: {msg}")


def main(src, dst):
    d = bytearray(open(src, "rb").read())
    if d[:4] != b"\x7fELF" or d[4] != 1 or d[5] != 1:
        die("not a 32-bit little-endian ELF")
    e_type, e_machine = struct.unpack_from("<HH", d, 16)
    if e_type != 3 or e_machine != 40:
        die("not an ARM shared object")
    e_phoff, = struct.unpack_from("<I", d, 28)
    e_phentsize, e_phnum = struct.unpack_from("<HH", d, 42)
    loads, dyn = [], None
    for i in range(e_phnum):
        p_type, p_off, p_vaddr, _, p_filesz, p_memsz, p_flags, _ = struct.unpack_from(
            "<8I", d, e_phoff + i * e_phentsize)
        if p_type == PT_LOAD:
            if p_flags & PF_W and p_flags & PF_X:
                die("has a writable and executable segment")
            loads.append((p_vaddr, p_off, p_filesz))
        elif p_type == PT_DYNAMIC:
            dyn = (p_off, p_filesz)
    if dyn is None:
        die("no PT_DYNAMIC")

    def off(vaddr):
        for v, o, sz in loads:
            if v <= vaddr < v + sz:
                return vaddr - v + o
        die(f"address {vaddr:#x} is not in the file")

    entries = []
    for i in range(dyn[1] // 8):
        tag, val = struct.unpack_from("<iI", d, dyn[0] + i * 8)
        entries.append((tag, val))
        if tag == DT_NULL:
            break
    tags = dict((t, v) for t, v in entries)
    if DT_TEXTREL in tags or tags.get(DT_FLAGS, 0) & DF_TEXTREL:
        die("has text relocations")
    strtab, strsz, symtab = off(tags[DT_STRTAB]), tags[DT_STRSZ], off(tags[DT_SYMTAB])

    def string(o):
        end = d.index(0, strtab + o)
        return bytes(d[strtab + o:end])

    # Every string offset in use: DT_NEEDED/SONAME and the symbol names. The symbol count comes
    # from .dynsym's section header (the library has only a GNU hash table).
    e_shoff, = struct.unpack_from("<I", d, 32)
    e_shentsize, e_shnum = struct.unpack_from("<HH", d, 46)
    nsyms = None
    for i in range(e_shnum):
        _, sh_type, _, _, sh_off, sh_size, _, _, _, sh_entsize = struct.unpack_from(
            "<10I", d, e_shoff + i * e_shentsize)
        if sh_type == SHT_DYNSYM:
            if sh_off != symtab or sh_entsize != 16:
                die(".dynsym does not match DT_SYMTAB")
            nsyms = sh_size // 16
    if nsyms is None:
        die("no .dynsym section")
    sym_names = [struct.unpack_from("<I", d, symtab + i * 16)[0] for i in range(nsyms)]
    used = [v for t, v in entries if t in (DT_NEEDED, DT_SONAME)] + sym_names

    def rewrite(o, old, new):
        if o > 0 and d[strtab + o - 1] != 0:
            die(f"{old.decode()} shares its bytes with another string")
        for u in used:
            if u != o and o <= u < o + len(old) + 1:
                die(f"another entry points into {old.decode()}")
        if used.count(o) != 1:
            die(f"{old.decode()} is used {used.count(o)} times")
        d[strtab + o:strtab + o + len(old)] = new + b"\0" * (len(old) - len(new))

    out, seen_needed = [], set()
    for tag, val in entries:
        if tag == DT_NEEDED:
            name = string(val)
            seen_needed.add(name)
            if name in NEEDED_KEEP:
                rewrite(val, name, NEEDED_KEEP[name])
                out.append((tag, val))
            elif name not in NEEDED_DROP:
                die(f"unexpected DT_NEEDED {name.decode()}")
        elif tag in VERSION_TAGS or tag in (DT_RPATH, DT_RUNPATH):
            pass
        elif tag != DT_NULL:
            out.append((tag, val))
    if set(NEEDED_KEEP) - seen_needed:
        die("libc.so.6 or libm.so.6 is not among its DT_NEEDED")

    renamed = set()
    for i, o in enumerate(sym_names):
        if o == 0:
            continue
        name = string(o)
        if name in RENAME:
            shndx, = struct.unpack_from("<H", d, symtab + i * 16 + 14)
            if shndx != 0:
                die(f"{name.decode()} is defined in the library, not imported")
            rewrite(o, name, RENAME[name])
            renamed.add(name)
    if renamed != set(RENAME):
        die("does not import " + ", ".join(sorted(n.decode() for n in set(RENAME) - renamed)))

    for i in range(len(entries)):
        tag, val = out[i] if i < len(out) else (DT_NULL, 0)
        struct.pack_into("<iI", d, dyn[0] + i * 8, tag, val)
    open(dst, "wb").write(d)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: patch-lib.py <libldacBTBC.so> <out.so>")
    main(sys.argv[1], sys.argv[2])
