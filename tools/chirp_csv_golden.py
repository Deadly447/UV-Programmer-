#!/usr/bin/env python3
"""Expected CSV imports, made by CHIRP itself, for the app's tests:

    python3 tools/chirp_csv_golden.py <chirp checkout>

For each app/src/test/resources/csv/*.csv: CHIRP reads it (generic_csv), then each row, in CHIRP's order, goes
through CHIRP's import_logic.import_mem and the UV-5G Mini driver's set_memory into the next empty channel from
31 up, starting from CHIRP's test image. A row CHIRP refuses (DestNotCompatible) takes no channel. Writes
<name>.bin (the image after the import) and <name>.json (row Location -> channel, and refused rows).
"""
import builtins, glob, json, os, sys
builtins._ = lambda s: s
sys.path.insert(0, sys.argv[1])
from chirp import directory, import_logic  # noqa
directory.import_drivers()
res = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'test', 'resources')
for path in sorted(glob.glob(os.path.join(res, 'csv', '*.csv'))):
    dst = directory.get_radio_by_image(os.path.join(res, 'Baofeng_UV-5G_Mini.img'))
    src = directory.get_radio_by_image(path)
    lo, hi = src.get_features().memory_bounds
    rows = [m for m in (src.get_memory(n) for n in range(lo, hi + 1)) if not m.empty]
    empties = [n for n in range(31, 1000) if dst.get_memory(n).empty]
    placed, refused = [], []
    for m in rows:
        if not empties:
            refused.append({'location': m.number, 'reason': 'no empty channel left'})
            continue
        n = empties[0]
        try:
            mem = import_logic.import_mem(dst, src.get_features(), m, {'number': n})
        except import_logic.DestNotCompatible as e:
            refused.append({'location': m.number, 'reason': str(e)})
            continue
        dst.set_memory(mem)
        empties.pop(0)
        placed.append({'location': m.number, 'channel': n})
    name = os.path.splitext(os.path.basename(path))[0]
    open(os.path.join(res, 'csv', name + '.bin'), 'wb').write(dst.get_mmap().get_packed())
    json.dump({'placed': placed, 'refused': refused}, open(os.path.join(res, 'csv', name + '.json'), 'w'), indent=1)
    print('%-12s %2d placed, %2d refused' % (name, len(placed), len(refused)))
