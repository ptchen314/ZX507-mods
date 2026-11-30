# Low gain (2026-11-28)

A quick-settings switch, off until you turn it on, that puts Walkman One's low-gain volume
curves for the NW-ZX300 on the ZX507. Every volume step plays at or below Sony's own level;
the top of the range is lower and the steps are spread lower. It is for sensitive earphones
that are loud at low steps. It needs Walkman One's tables, from its ZX300 firmware, which
this repository does not have. The image you build with them holds tables made from them,
so keep it to yourself.

## What it changes

Walkman One ships three gain settings for the ZX300 (`etc/.mod/gain/gain_{l,n,h}`).
`dac-table.py from-zx300` maps their codec tables onto the ZX507's
([`wm1zm2-port.md`](wm1zm2-port.md#the-wm1-familys-tables-nw-wm1awm1z-nw-zx300)), and
`not-louder` then checks every register of every step of every output table against Sony's
`ov_1295.tbl` / `ov_dsd_1295.tbl`.

- **Normal gain** is the WM1 tables, which the ZX507 already has.
- **High gain** is the ZX300's own louder curve, refused.
- **Low gain** passes, with one limit:
  - its volume table's second half, the curve the driver uses while Sony's sound effects run
    (`effect = sound_effect && rate <= 192000`), shifts gain from `play` to `sdin1` and fails;
  - its DSD table passes whole.

So the switch loads the effects-off half and the DSD table, and leaves the effects-on half
Sony's. With Sony's sound effects on, at 192 kHz and below, the volume follows Sony's curve
as before.

Against Sony's, with sound effects off:

| Output table | `play` (digital), every step | `hpout` (output stage) |
|---|---|---|
| SE_PCM_LG (3.5 mm) | 11–13 register steps lower | up to 8 lower, at 52 of 121 steps |
| SE_PCM_HG (3.5 mm, high gain) | 11–23 lower | up to 48 lower, at 72 steps |
| BTL_PCM_LG (4.4 mm) | 11–13 lower | up to 8 lower, at 32 steps |
| BTL_PCM_HG (4.4 mm, high gain) | 25–35 lower | up to 40 lower, at 40 steps |
| BTL_DSD64/128/256 LG and HG | as Sony's | up to 52 (LG) or 124 (HG) lower, at 37 to 56 steps; the DSD gain words lower at most steps |
| SE_PCM_NC, SE_PCM_AM (NC headphones) | as Sony's | as Sony's |

These are register steps: the driver source gives no dB scale for them.

## How it works

- **`scripts/lowgain-gsi.sh`** (the `LOW_GAIN_TABLES=` step):
  - It makes the two tables from Walkman One's `gain_l` and the stock vendor image's tables,
    and stops unless both pass `not-louder`.
  - It writes them to `/system/etc/zx507/tuning/`, with the loader and its init script.
  - It also writes `lowgain-off-steps`, below.
- **`gsi-init/zx507-lowgain.rc`** runs **`/system/bin/zx507-lowgain.sh`** (`tuning/`) when
  `persist.sys.zx507.tuning.lowgain` changes and each time Sony's own loader,
  `load_volume_table`, has finished. That loader runs at boot and again once Sony's apps
  set the region's volume limit, and each run puts Sony's tables back.
  - **Switch on:** the loader writes the low-gain tables to
    `/proc/icx_audio_cxd3778gf_data/{ovt,ovt_dsd}`. The driver applies a new table at once,
    or when playback next starts if the codec is idle.
  - **Switch off:** it runs Sony's loader again, with the argument init gives it.
  - **Status:** it reports in `sys.zx507.tuning.lowgain.state`: `on`, `off`, `eu`,
    `waiting` or `failed`. Its log lines are tagged `zx507-lowgain`.
- **EU volume limit.** Sony's `dacdat` loads its EU tables (`*_cew`) when
  `vendor.safe_volume.enabled` is exactly `01000000`; this was traced on 4.06.00's `dacdat`
  under qemu. Walkman One's own EU tables fail `not-louder` against Sony's EU ones. So with
  the limit on, the switch leaves Sony's EU tables in place and says so.
- **The driver's table lock.** The driver takes its table lock on the first write to one of
  those files and drops it only once the whole table is in; reads lock the same way. A
  writer that stopped halfway would leave the codec hung, so:
  - Each table goes in with a single `write()`: `dd bs=<size> count=1 conv=notrunc`. The
    test traces the image's own toybox to confirm this.
  - The loader never reads the files.
  - init never stops the loader, since that would kill a running `dacdat` too.

### Turning it off turns the volume down first

At the same step, Sony's curve is louder than low gain. So before the tile turns the switch
off, it lowers the volume through Sony's own `MasterVolumeService` (`setMasterVolume`, as the
volume keys do). The target is the step `lowgain-off-steps` gives for the current one.

- `dac-table.py down-steps` makes that file at build time. For each step, it holds the highest
  step at which Sony's tables are no louder than low gain was, register by register, across
  every output table, both halves and the DSD words.
- With no dB scale for the registers, that is conservative, and it follows the worst table
  (BTL high gain):

  | From | To |
  |---|---|
  | 37 or below | 0, mute |
  | 60 | 25 |
  | 90 and above | 55 |

  The tile shows the change ("Off, volume 80 → 45"); turn it back up from there.
- If the volume cannot be lowered, low gain stays on, and the tile says why. That happens
  when Sony's service is not reachable, or when Sony's volume warning is showing (its
  `setMasterVolume` refuses then).
- In EU mode low gain never went in, so nothing is lowered.

Turning it on needs no such step: every step only gets quieter.

## Building

Walkman One's ZX300 firmware has the tables in its system partition, under
`etc/.mod/gain/gain_l/`. The ones tested here came from Walkman One for the ZX300, 1.10:

| File | Bytes | sha256 |
|---|---|---|
| `ov_127x.tbl` | 84,950 | `293dbb0d3c7fa8bc18a0a19c8433cb533e9a6f217d1271c947371345c789e834` |
| `ov_dsd_127x.tbl` | 13,076 | `e289330cb0ae2651d1b74c7ccff1ed89c333a802d2d324dd2d00763f741b8ad4` |

Other copies work too, as long as they pass the step's checks.

```
LOW_GAIN_TABLES=<firmware>/etc/.mod/gain/gain_l RELEASE=1 scripts/build-image.sh <gsi.img> \
    <dir>/system.img <dir>/vendor.img system-zx507.img
```

`make-install.sh` takes the same variable. The step also checks that the vendor's
`load_volume_table` and `dacdat` are 4.06.00's, since the loader copies how they behave.
Without the variable, the image has the tile, shown as "Not in this build".

## Tested

- `tuning/test/run.sh <gain_l-dir> <stock vendor.img> <system.img>`, on the computer, passes
  (2026-11-28):
  - The tables pass `not-louder`.
  - `zx507-lowgain.sh` runs against stubs for the properties, the driver files and Sony's
    loader through 11 cases, each checked for its state, the tables left in the "driver" and
    how often Sony's loader ran:
    - boot before Sony's loader;
    - on and off;
    - Sony's loader running again while off;
    - the EU limit arriving while on, and off under it;
    - a broken table file;
    - the switch changing while Sony's loader runs.
  - The image's own toybox `dd`, under qemu with the image's bionic, opens without `O_TRUNC`
    and writes each table in one call of 15,738 and 6,300 bytes.
- `scripts/lowgain-gsi.sh`:
  - It refuses Walkman One's high-gain set (934 values above stock) and writes no image.
  - Run on the release image, it writes the files with their modes and labels
    (`system_file`, the loader `phhsu_exec`), and the image checks clean.

**Not tried yet, because this needs the unit on Android 13:** the loader on the real driver,
the volume step-down through Sony's service, and listening. Section H of
[`test-2026-11-28.md`](test-2026-11-28.md) covers them.
