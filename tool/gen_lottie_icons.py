"""Generates tinted Lottie icons for the nav bar from Material Symbols glyph outlines.

Usage:
    python3 -m venv venv && venv/bin/pip install fonttools
    venv/bin/python tool/gen_lottie_icons.py

Each icon is the exact glyph outline (FILL=1, wght=400, opsz=24) from
app/src/main/res/font/material_symbols.ttf on a 500x500 canvas (same format as
the original Komet's assets/lottie/ic_settings.json: 60fps, 60 frames, a single
vector layer with an eased transform animation). Colors are irrelevant — the
app tints via LottieProperty.COLOR at runtime.
"""
import json
import os

from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.pens.recordingPen import RecordingPen

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = os.path.join(ROOT, 'app/src/main/res/font/material_symbols.ttf')
OUT = os.path.join(ROOT, 'app/src/main/assets/lottie/')

font = TTFont(FONT)
instantiateVariableFont(font, {'FILL': 1.0, 'wght': 400.0, 'opsz': 24.0, 'GRAD': 0.0}, inplace=True)
glyphset = font.getGlyphSet()
UPM = float(font['head'].unitsPerEm)
SCALE = 500.0 / UPM


def mid(a, b):
    return ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)


def tr(pt):
    return [round(pt[0] * SCALE, 2), round((UPM - pt[1]) * SCALE, 2)]


def sub(a, b):
    return [round(a[0] - b[0], 2), round(a[1] - b[1], 2)]


class Contour:
    def __init__(self, start):
        self.v = [tr(start)]
        self.i = [[0, 0]]
        self.o = [[0, 0]]
        self.cur = start

    def line_to(self, p):
        self.v.append(tr(p))
        self.i.append([0, 0])
        self.o.append([0, 0])
        self.cur = p

    def quad_to(self, q, p):
        p0 = self.cur
        c1 = (p0[0] + 2 / 3 * (q[0] - p0[0]), p0[1] + 2 / 3 * (q[1] - p0[1]))
        c2 = (p[0] + 2 / 3 * (q[0] - p[0]), p[1] + 2 / 3 * (q[1] - p[1]))
        self.o[-1] = sub(tr(c1), tr(p0))
        self.v.append(tr(p))
        self.i.append(sub(tr(c2), tr(p)))
        self.o.append([0, 0])
        self.cur = p

    def curve_to(self, c1, c2, p):
        self.o[-1] = sub(tr(c1), tr(self.cur))
        self.v.append(tr(p))
        self.i.append(sub(tr(c2), tr(p)))
        self.o.append([0, 0])
        self.cur = p

    def close(self):
        if len(self.v) > 1 and self.v[0] == self.v[-1]:
            self.i[0] = self.i[-1]
            self.v.pop()
            self.i.pop()
            self.o.pop()
        return {'v': self.v, 'i': self.i, 'o': self.o}


def glyph_paths(name):
    rec = RecordingPen()
    glyphset[name].draw(rec)
    paths = []
    c = None
    for op, args in rec.value:
        if op == 'moveTo':
            c = Contour(args[0])
        elif op == 'lineTo':
            c.line_to(args[0])
        elif op == 'qCurveTo':
            pts = list(args)
            if pts[-1] is None:
                start = mid(pts[-2], pts[0])
                c = Contour(start)
                pts[-1] = start
            ctrls, end = pts[:-1], pts[-1]
            for k, q in enumerate(ctrls):
                target = mid(q, ctrls[k + 1]) if k < len(ctrls) - 1 else end
                c.quad_to(q, target)
        elif op == 'curveTo':
            c.curve_to(*args)
        elif op == 'closePath':
            paths.append(c.close())
            c = None
    return paths


def ease_kf(frames):
    out = []
    for idx, (t, val) in enumerate(frames):
        arr = val if isinstance(val, list) else [val]
        kf = {'t': t, 's': arr}
        if idx < len(frames) - 1:
            kf['i'] = {'x': [0.38] * len(arr), 'y': [1] * len(arr)}
            kf['o'] = {'x': [0.333] * len(arr), 'y': [0] * len(arr)}
        out.append(kf)
    return out


def lottie(name, paths, rotation=None, scale=None):
    shapes = [{'ty': 'sh', 'nm': f'p{i}', 'ks': {'a': 0, 'k': {'c': True, **p}}}
              for i, p in enumerate(paths)]
    group = {
        'ty': 'gr', 'nm': 'Group 1',
        'it': shapes + [
            {'ty': 'fl', 'nm': 'Fill 1', 'c': {'a': 0, 'k': [0.1, 0.1, 0.1, 1]}, 'o': {'a': 0, 'k': 100}, 'r': 1},
            {'ty': 'tr', 'p': {'a': 0, 'k': [0, 0]}, 'a': {'a': 0, 'k': [0, 0]},
             's': {'a': 0, 'k': [100, 100]}, 'r': {'a': 0, 'k': 0}, 'o': {'a': 0, 'k': 100}},
        ],
    }
    ks = {
        'o': {'a': 0, 'k': 100},
        'r': {'a': 1, 'k': ease_kf(rotation)} if rotation else {'a': 0, 'k': 0},
        'p': {'a': 0, 'k': [250, 250, 0]},
        'a': {'a': 0, 'k': [250, 250, 0]},
        's': {'a': 1, 'k': ease_kf(scale)} if scale else {'a': 0, 'k': [100, 100, 100]},
    }
    return {
        'v': '5.7.1', 'fr': 60, 'ip': 0, 'op': 60, 'w': 500, 'h': 500, 'nm': name,
        'ddd': 0, 'assets': [],
        'layers': [{
            'ddd': 0, 'ind': 1, 'ty': 4, 'nm': '.primary.design', 'sr': 1,
            'ks': ks, 'ao': 0, 'shapes': [group], 'ip': 0, 'op': 60, 'st': 0, 'bm': 0,
        }],
    }


ICONS = {
    'ic_chat.json': lottie('hover-chat', glyph_paths('chat_bubble'),
        scale=[(0, [100, 100, 100]), (14, [116, 116, 100]), (30, [95, 95, 100]),
               (44, [103, 103, 100]), (60, [100, 100, 100])]),
    'ic_call.json': lottie('hover-call', glyph_paths('call'),
        rotation=[(0, 0), (8, -14), (20, 11), (32, -7), (44, 4), (60, 0)]),
    'ic_contacts.json': lottie('hover-contacts', glyph_paths('person_pin'),
        scale=[(0, [100, 100, 100]), (12, [112, 112, 100]), (28, [96, 96, 100]),
               (42, [102, 102, 100]), (60, [100, 100, 100])],
        rotation=[(0, 0), (16, -6), (34, 4), (60, 0)]),
}

for fname, data in ICONS.items():
    path = os.path.join(OUT, fname)
    with open(path, 'w') as fh:
        json.dump(data, fh, separators=(',', ':'))
    print(fname, os.path.getsize(path))
