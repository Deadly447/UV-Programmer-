#!/usr/bin/env python3
"""Make app/src/main/assets/settings.json from CHIRP's UV-5G Mini driver.

The app's settings screens are built from this table, so every setting, its options, its label, its help
text and its place in the radio's memory match CHIRP exactly. Run it again when CHIRP's driver changes:

    python3 tools/gen_settings.py <chirp checkout> [out.json]

It loads CHIRP's own test image of a UV-5G Mini, asks the driver for its settings, and records for each one
where it lives (byte offset in the image, bit position and width) and how the app should edit it:

  list    an index into "options"          bool    0 or 1
  dtmf    DTMF digits 0-15, 0xFF fills      name    GB2312 text, 0xFF fills
  vfofreq 8 digit bytes, 10 Hz units        vfooff  6 digit bytes, kHz
  skey    a side-key code from "codes"
"""
import builtins
import json
import os
import sys

builtins._ = lambda s: s          # CHIRP's translation hook, normally set up by its UI

chirp_dir = sys.argv[1]
out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main',
                                                         'assets', 'settings.json')
sys.path.insert(0, chirp_dir)
from chirp import directory  # noqa: E402
from chirp.settings import (RadioSettingValueBoolean, RadioSettingValueList,  # noqa: E402
                            RadioSettingValueString)

directory.import_drivers()
radio = directory.get_radio_by_image(os.path.join(chirp_dir, 'tests', 'images', 'Baofeng_UV-5G_Mini.img'))
assert type(radio).__name__ == 'UV5GMini', type(radio).__name__


def element(path):
    obj = radio._memobj
    for part in path.split('.'):
        if '/' in part:
            name, i = part.split('/')
            obj = getattr(obj, name)[int(i)]
        else:
            obj = getattr(obj, part)
    return obj


# Side-key codes, as CHIRP's get_settings_pro_basic writes them. CHIRP's list for the UV-5R/5G Mini names six
# functions but only knows codes for some of them; the app offers the known ones and keeps any other code.
SKEY_CODES = {'FM Radio': 0x07, 'Scan': 0x1C, 'Search': 0x1D, 'VOX': 0x2D}

items = []


def walk(group, title):
    for e in group:
        if type(e).__name__ != 'RadioSetting':
            walk(e, e.get_shortname())
            continue
        key = e.get_name()
        v = e.value
        obj = element(key)
        it = {'group': title, 'key': key, 'label': e.get_shortname(),
              'doc': e.__dict__.get('__doc__') or ''}
        off = obj.get_offset()
        nbits = getattr(obj, '_nbits', 0)
        if key.endswith('.freq') and key.startswith('vfo.'):
            it.update(kind='vfofreq', offset=off, len=8)
        elif key.endswith('.offset') and key.startswith('vfo.'):
            it.update(kind='vfooff', offset=off, len=6)
        elif key.endswith('.code'):
            it.update(kind='dtmf', offset=off, len=len(obj), max=v._maxlength)
        elif key.endswith('.name'):
            it.update(kind='name', offset=off, len=len(obj), max=v._maxlength)
        elif key == 'settings.key1short':
            it.update(kind='skey', offset=off, codes=SKEY_CODES)
        elif isinstance(v, RadioSettingValueList):
            it.update(kind='list', offset=off, options=v.get_options())
        elif isinstance(v, RadioSettingValueBoolean):
            it.update(kind='bool', offset=off)
        else:
            raise SystemExit('no kind for ' + key)
        if nbits:   # a bitfield: value = (byte >> lsb) & ((1 << bits) - 1)
            it['lsb'] = obj._shift - nbits
            it['bits'] = nbits
        items.append(it)


walk(radio.get_settings(), '')
with open(out, 'w') as f:
    json.dump({'source': 'CHIRP baofeng_uv17Pro.py, class UV5GMini', 'settings': items}, f, indent=1)
print('%d settings -> %s' % (len(items), out))
