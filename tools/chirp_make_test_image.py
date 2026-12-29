#!/usr/bin/env python3
"""Makes a test image with CHIRP itself: channels with every kind of tone, shift, split, TX off, power, mode,
skip and extras, and some settings changed. The app's tests decode it and compare with CHIRP's answers, and
write the same channels and compare the bytes.

    python3 tools/chirp_make_test_image.py <chirp checkout> <base.img> <out.img> <cases.json>
"""
import builtins, json, sys
builtins._ = lambda s: s
sys.path.insert(0, sys.argv[1])
from chirp import chirp_common, directory  # noqa
directory.import_drivers()
r = directory.get_radio_by_image(sys.argv[2])
P = r.POWER_LEVELS
cases = [
    # number, freq, duplex, offset, tmode, rtone, ctone, dtcs, rx_dtcs, pol, cross, mode, power, name, skip, bcl, pttid, scode
    (31, 146520000, '', 0, '', 88.5, 88.5, 23, 23, 'NN', 'Tone->Tone', 'FM', 0, 'CALL 2M', '', False, 'Off', 0),
    (32, 146940000, '-', 600000, 'Tone', 100.0, 88.5, 23, 23, 'NN', 'Tone->Tone', 'FM', 1, 'RPT MINUS', 'S', True, 'BOT', 3),
    (33, 444100000, '+', 5000000, 'TSQL', 88.5, 127.3, 23, 23, 'NN', 'Tone->Tone', 'NFM', 0, 'TSQL 127', '', False, 'EOT', 19),
    (34, 447000000, '-', 5000000, 'DTCS', 88.5, 88.5, 754, 754, 'RN', 'Tone->Tone', 'FM', 1, 'DCS INV', '', True, 'Both', 7),
    (35, 145500000, '', 0, 'Cross', 77.0, 103.5, 23, 23, 'NN', 'Tone->Tone', 'FM', 0, 'X T T', '', False, 'Off', 0),
    (36, 145510000, '', 0, 'Cross', 88.5, 88.5, 125, 645, 'NR', 'DTCS->DTCS', 'FM', 0, 'X D D', '', False, 'Off', 0),
    (37, 145520000, '', 0, 'Cross', 88.5, 151.4, 411, 23, 'NN', 'DTCS->Tone', 'NFM', 1, 'X D T', '', False, 'Off', 0),
    (38, 145530000, '', 0, 'Cross', 67.0, 88.5, 23, 23, 'NN', '->Tone', 'FM', 0, '>TONE', '', False, 'Off', 0),
    (39, 145540000, '', 0, 'Cross', 88.5, 88.5, 23, 532, 'NR', '->DTCS', 'FM', 0, '>DCS', '', False, 'Off', 0),
    (40, 146000000, 'split', 446000000, '', 88.5, 88.5, 23, 23, 'NN', 'Tone->Tone', 'FM', 0, 'SPLIT', '', False, 'Off', 0),
    (41, 162550000, 'off', 0, '', 88.5, 88.5, 23, 23, 'NN', 'Tone->Tone', 'NFM', 0, 'NOAA 7', '', False, 'Off', 0),
    (42, 121500000, '', 0, '', 88.5, 88.5, 23, 23, 'NN', 'Tone->Tone', 'AM', 0, 'AIR GUARD', '', False, 'Off', 0),
    (43, 462562500, '', 0, 'Tone', 141.3, 88.5, 23, 23, 'NN', 'Tone->Tone', 'NFM', 1, 'FRS-ish!@#', 'S', False, 'Off', 0),
    (999, 439987500, '+', 5000000, 'Tone', 254.1, 88.5, 23, 23, 'NN', 'Tone->Tone', 'FM', 0, 'LAST ONE 999', '', True, 'Off', 19),
]
for (n, f, dup, off, tm, rt, ct, dt, rdt, pol, cm, mode, pw, name, skip, bcl, pttid, scode) in cases:
    m = r.get_memory(n)
    m.empty = False
    m.freq, m.duplex, m.offset, m.tmode = f, dup, off, tm
    m.rtone, m.ctone, m.dtcs, m.rx_dtcs, m.dtcs_polarity, m.cross_mode = rt, ct, dt, rdt, pol, cm
    m.mode, m.power, m.name, m.skip = mode, P[pw], name, skip
    r.set_memory(m)
    m = r.get_memory(n)               # an empty channel has no extras until it holds something
    for e in m.extra:
        e.value = {'bcl': bcl, 'pttid': pttid, 'scode': str(scode + 1)}[e.get_name()]
    r.set_memory(m)
# settings changes
s = r.get_settings()
want = {'settings.squelch': '5', 'settings.tot': '120 sec', 'settings.beep': 'On', 'settings.roger': True,
        'settings.chaworkmode': 'Frequency', 'settings.chbworkmode': 'Channel', 'settings.voxsw': True,
        'vfo.a.freq': '146.520000', 'vfo.b.offset': '5.000000', 'vfo.a.sftd': '-', 'vfo.b.scode': '12',
        'ani.code': '123', 'pttid/0.code': '456', 'pttid/0.name': 'BASE', 'upcode.code': '12AB*#',
        'ani.separatecode': '#', 'settings.key1short': 'Search', 'settings.bluetooth': True}


def walk(g):
    for e in g:
        if type(e).__name__ != 'RadioSetting':
            walk(e)
        elif e.get_name() in want:
            e.value = want[e.get_name()]


walk(s)
r.set_settings(s)
r.save_mmap(sys.argv[3])
json.dump({'cases': cases, 'settings': want}, open(sys.argv[4], 'w'), indent=1)
print('ok')
