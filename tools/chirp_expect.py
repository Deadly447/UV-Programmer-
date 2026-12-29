#!/usr/bin/env python3
"""Writes what CHIRP itself reads from an image, for the app's parity tests:

    python3 tools/chirp_expect.py <chirp checkout> <image.img> <out.json>

Channels: frequency, duplex, offset, tones, mode, power, name, skip and extras. Settings: CHIRP's value as text.
Also crypt vectors: CHIRP's _crypt on fixed bytes.
"""
import builtins, json, sys
builtins._ = lambda s: s
sys.path.insert(0, sys.argv[1])
from chirp import chirp_common, directory  # noqa
from chirp.drivers import baofeng_uv17Pro as d  # noqa
directory.import_drivers()
r = directory.get_radio_by_image(sys.argv[2])
chans = {}


def tone(t):
    mode, val, pol = t
    if mode in ('Tone', 'TSQL'):
        return '%.1f Hz' % val
    if mode == 'DTCS':
        return 'D%03d%s' % (val, 'I' if pol == 'R' else 'N')
    return 'Off'



for n in range(1, 1000):
    m = r.get_memory(n)
    if m.empty:
        continue
    txrx = chirp_common.split_tone_encode(m)
    chans[n] = {'freq': m.freq, 'duplex': m.duplex, 'offset': m.offset, 'tmode': m.tmode, 'rtone': m.rtone,
                'ctone': m.ctone, 'dtcs': m.dtcs, 'rx_dtcs': m.rx_dtcs, 'dtcs_polarity': m.dtcs_polarity,
                'cross_mode': m.cross_mode, 'mode': m.mode, 'power': str(m.power).split(' ')[0], 'name': m.name,
                'skip': m.skip, 'tx': tone(txrx[0]), 'rx': tone(txrx[1]), 'extra': {e.get_name(): str(e.value) for e in m.extra}}
sets = {}


def walk(g):
    for e in g:
        if type(e).__name__ != 'RadioSetting':
            walk(e)
        else:
            sets[e.get_name()] = str(e.value)


walk(r.get_settings())
vec = bytes(range(256)) * 2
json.dump({'channels': chans, 'settings': sets,
           'crypt_in': vec.hex(), 'crypt_out': d._crypt(1, vec).hex()}, open(sys.argv[3], 'w'), indent=1)
print(len(chans), 'channels,', len(sets), 'settings')
