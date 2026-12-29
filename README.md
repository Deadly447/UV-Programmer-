# 5G Mini Programmer

An Android app that programs the **Baofeng UV-5G Mini** (GMRS) over Bluetooth: all 999 channels and every
setting, from the phone, without a cable or a PC.

It is a port of [CHIRP](https://chirpmyradio.com)'s UV-5G Mini driver (`baofeng_uv17Pro.py`, class `UV5GMini`) to
Java, with the Bluetooth layer of [H9 OPS](https://github.com/Deadly447/H9-OPS). Files are CHIRP `.img` files in
both directions: an image saved here opens in CHIRP as a Baofeng UV-5G Mini, and CHIRP's open here.

**Status: 0.2.0, test build.** The Bluetooth link and the radio's hello were checked on a radio (it answers
`06` on FFE1). Reading and writing a whole radio have been tested against a simulated radio and CHIRP's own output,
not yet on a radio. Read first, keep the backup, and check after writing.

## What it does

- **Read** the radio over Bluetooth LE. Every read is kept as a backup on the phone.
- **Channels:** all 999. Frequency, shift (+, −, split, TX off), CTCSS/DCS on TX and RX separately, wide or
  narrow, high or low power, scan, busy-channel lockout, PTT-ID and signal code, a 12-character name. Copy and
  clear. The radio's GMRS rules are kept: channels 1–30 have fixed frequencies, and 8–14 are narrow FM at low
  power (as CHIRP does).
- **Settings:** all 98 settings CHIRP offers for this radio, in CHIRP's groups and with CHIRP's help text: basic
  settings, VFO A and B, DTMF and ANI codes, signal code names. The table is generated from CHIRP's driver
  (`tools/gen_settings.py`).
- **Write** the radio. Only a radio that answers the UV-5G Mini V0.05 hello (`PROGRAMGMRS5RMIU`) is written to.
- **Open and save** CHIRP `.img` files; files for other radios are refused.
- **Import channels from a CSV:** CHIRP's CSV export, RepeaterBook's CHIRP export, or any file with CHIRP's
  column names. Every row goes into the next empty channel from 31 up; channels in use and the GMRS channels
  1-30 are never changed. A preview shows where each row goes and why any row can't be imported, before
  anything changes. Rows are read and checked as CHIRP imports them into this radio (power to the nearest of
  High 5 W / Low 1 W, the radio's modes, tones, steps and bands). One difference: in a file without a Location
  column CHIRP keeps only the last row; here every row is imported, in file order.
- No internet permission. Nothing leaves the phone except over Bluetooth to the radio.

## What it can't do: transmit range

The radio's transmit limits are in its firmware, not in the memory a programming app can reach. The radio's
16-byte band reply (shown under Radio info) is only information for programming software; the radio doesn't use
it (traced in the stock code by the [Open-UV5R-Mini](https://github.com/MegaTheLEGEND/Open-UV5R-Mini) project).
It also sits next to the radio's one-of-a-kind RF calibration, which this app never touches.

## Using it

1. On the radio: **Menu → Wireless CPS → On**.
2. In the app: **Read from radio**, choose `WALKIE-TALKIE`. A backup is saved.
3. Edit channels and settings. Changes stay on the phone until you write.
4. **Write to radio.** Then turn the radio off and on.
5. Read again to check: the app tells you whether the radio matches what it wrote.

If the radio doesn't answer, turn it off and on (after a read or write it can stay in programming mode).

## How it talks to the radio

| | |
|---|---|
| Bluetooth | LE, service `FFE0`, characteristic `FFE1` (write, and notify for replies); no pairing |
| Hello | `PROGRAMGMRS5RMIU` → `06`, then `F` (16 bytes), `M` (15), `SEND!…` (1) |
| Read | `R` addr16 len8 → `R` addr16 len8 + 64 scrambled bytes |
| Write | `W` addr16 len8 + 128 scrambled bytes → `06` (128-byte blocks over Bluetooth, as CHIRP does) |
| Memory | radio `0x0000` (0x8040: channels, VFOs), `0x9000` (0x40: settings), `0xA000` (0x1C0: DTMF and ANI) |
| Scrambling | XOR with "CO 7", skipping 00, FF and key bytes (CHIRP `_crypt`) |

## Building

Java 17 and the Android SDK (platform 34). No libraries.

```
./gradlew testDebugUnitTest assembleDebug
```

The tests (`app/src/test`) check the app against CHIRP itself:

- every channel and setting of two images decodes as CHIRP decodes it;
- making the same edits as CHIRP gives the same bytes, all 0x8240 of them;
- importing five CSV files (CHIRP export, RepeaterBook, no Location, minimal, edge cases) gives the bytes CHIRP's
  own import gives, and refuses the same rows (`tools/chirp_csv_golden.py`);
- a full read and write against a simulated radio built from CHIRP's clone code, including the 128-byte blocks and
  the FF padding, and refusing a radio that doesn't answer the V0.05 hello.

The test data is made with CHIRP: `tools/chirp_make_test_image.py` and `tools/chirp_expect.py`.

## Credits and license

GPL-3.0 (see LICENSE). The protocol, memory layout and settings come from CHIRP's `baofeng_uv17Pro.py`
(copyright Sander van der Wel and contributors, GPL-2.0-or-later). The test image `Baofeng_UV-5G_Mini.img` is
from CHIRP's tests. The Bluetooth layer, the CSV reader and the CSV test files are from H9 OPS.
