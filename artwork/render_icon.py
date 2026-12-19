"""Render the bundled FrameGIF paths and verify the Android artwork. Python 3.10+."""

import math
import re
import struct
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
SIZE, AA = 512, 4
PIXELS = SIZE * AA
SVG = ET.parse(HERE / 'framegif.svg').getroot()
VECTOR = ET.parse(HERE.parent / 'app/src/main/res/drawable/ic_launcher_foreground.xml')
ANDROID = '{http://schemas.android.com/apk/res/android}'


def edges(path):
    """The icon uses only absolute M/L/C/Z segments, one subpath per layer."""
    tokens = iter(re.findall(r'[A-Za-z]|-?\d+(?:\.\d+)?', path))
    point = lambda: complex(float(next(tokens)), float(next(tokens)))
    assert next(tokens) == 'M'
    start = cursor = point()
    for op in tokens:
        if op in ('L', 'Z'):
            end = point() if op == 'L' else start
            yield cursor, end
            cursor = end
        elif op == 'C':
            p0, p1, p2, p3 = cursor, point(), point(), point()
            for i in range(1, 65):
                t = i / 64
                u = 1 - t
                end = u**3*p0 + 3*u*u*t*p1 + 3*u*t*t*p2 + t**3*p3
                yield cursor, end
                cursor = end
        else:
            raise ValueError(op)


def spans(d):
    crossings = [[] for _ in range(PIXELS)]
    for a, b in edges(d):
        if a.imag > b.imag:
            a, b = b, a
        low, high = [math.ceil((p.imag - 18) * PIXELS / 72 - 0.5) for p in (a, b)]
        for y in range(low, high):
            v = 18 + (y + 0.5) * 72 / PIXELS
            x = a.real + (b.real - a.real) * (v - a.imag) / (b.imag - a.imag)
            crossings[y].append(math.ceil((x - 18) * PIXELS / 72 - 0.5))
    for row in crossings:
        row.sort()
        assert not len(row) % 2
    return crossings


def rasterize():
    layers = []
    for path, vector in zip(SVG.findall('{*}path'), VECTOR.findall('path'), strict=True):
        assert path.get('d') == vector.get(ANDROID + 'pathData')
        assert path.get('fill') == vector.get(ANDROID + 'fillColor')
        layers.append((bytes.fromhex(path.get('fill')[1:]), spans(path.get('d'))))
    assert len(layers) == 4
    start, end = [bytes.fromhex(s.get('stop-color')[1:]) for s in SVG.iterfind('.//{*}stop')]
    gradient = [bytes(round(a + (b - a)*(i+1)/(2*PIXELS)) for a, b in zip(start, end))
                for i in range(PIXELS * 2)]
    raw = bytearray()
    radius = PIXELS * float(SVG.find('{*}rect').get('rx')) / 72
    for y in range(0, PIXELS, AA):
        rows = []
        for v in range(y, y + AA):
            dy = max(0, radius - min(v + 0.5, PIXELS - v - 0.5))
            cut = round(radius - math.sqrt(radius*radius - dy*dy))
            line = [None]*cut + gradient[v+cut:v+PIXELS-cut] + [None]*cut
            for color, runs in layers:
                for x0, x1 in zip(runs[v][::2], runs[v][1::2]):
                    line[x0:x1] = [color]*(x1 - x0)
            rows.append(line)
        raw.append(0)
        for x in range(0, PIXELS, AA):
            samples = [p for row in rows for p in row[x:x+AA] if p]
            if samples:
                raw.extend(round(sum(c) / len(samples)) for c in zip(*samples))
                raw.append(round(255 * len(samples) / (AA*AA)))
            else:
                raw.extend(bytes(4))
    return raw


def chunk(kind, data):
    return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind+data))


if __name__ == '__main__':
    header = struct.pack('>2I5B', SIZE, SIZE, 8, 6, 0, 0, 0)
    pixels = rasterize()
    png = (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(pixels, 9))
           + chunk(b'IEND', b''))
    image = HERE / 'framegif.png'
    image.write_bytes(png)
    print(f'Android and SVG artwork match. Wrote {image.name} ({SIZE} × {SIZE}, {len(png)} bytes).')
