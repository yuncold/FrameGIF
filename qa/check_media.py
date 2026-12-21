"""Synthesize five video containers and verify actual GIF output from the app's Kotlin commands."""
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / '.cache/qa'
ENGINE = ROOT / 'app/src/main/java/com/yuncold/framegif/engine'
TOOLS = ROOT / '.tools'


def tool(name, fallback):
    explicit = os.environ.get(name.upper())
    if explicit:
        return explicit
    if fallback.is_file():
        return str(fallback)
    if found := shutil.which(name):
        return found
    raise FileNotFoundError(f'Set {name.upper()} to a {name} executable')


def require(condition, evidence):
    if not condition:
        raise AssertionError(evidence)


def compile_probe(work):
    java = [tool('java', TOOLS / 'jdk17/bin/java'), '-Xmx384m', '-XX:-UsePerfData',
            '-XX:ActiveProcessorCount=2', f'-Djava.io.tmpdir={work}', f'-Duser.home={work}']
    sources = [ENGINE / 'GifModels.kt', ENGINE / 'GifTimeline.kt', ENGINE / 'GifCommands.kt', ROOT / 'qa/MediaProbe.kt']
    jar = work / 'probe.jar'
    gradle_lib = Path(os.environ.get('GRADLE_HOME', TOOLS / 'gradle-8.13')) / 'lib'
    if gradle_lib.is_dir() and not os.environ.get('KOTLINC'):
        stdlib = gradle_lib / 'kotlin-stdlib-2.0.21.jar'
        compiler = [*java, '-cp', f'{gradle_lib}/*', 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                    '-no-reflect', '-no-stdlib', '-classpath', stdlib]
        runtime = [*java, '-cp', os.pathsep.join([str(jar), str(stdlib)]), 'com.yuncold.framegif.qa.MediaProbeKt']
    else:
        compiler = [os.environ.get('KOTLINC', 'kotlinc'), '-include-runtime']
        runtime = [*java, '-jar', jar]
    subprocess.run([*compiler, *sources, '-d', jar], check=True, timeout=180)
    return runtime


def synthesize(ffmpeg, work):
    # Increasing central gray patch for frame order. Right-hand blue patch for crop checks.
    # The lower region varies per pixel and per frame to exercise GIF quantization.
    rgb = bytearray()
    for t in range(40):
        row = bytes((235, 19, 20)) * 54 + bytes([28 + t * 5]) * (84 * 3) + bytes((12, 25, 232)) * 54
        rgb.extend(row * 36)
        for y in range(72):
            for x in range(192):
                rgb.extend(((x + 3*t + y) % 256, (3*y + 5*t) % 256, (x ^ y ^ (t*2)) % 256))
    codecs = {'mp4': 'libx264', 'mkv': 'ffv1', 'mov': 'mpeg4', 'webm': 'libvpx-vp9', 'avi': 'mjpeg'}
    for fmt, codec in codecs.items():
        subprocess.run([ffmpeg, '-v', 'error', '-f', 'rawvideo', '-s', '192x108', '-r', '20',
                        '-pix_fmt', 'rgb24', '-i', '-', '-c:v', codec, '-threads', '2', '-pix_fmt',
                        'yuvj420p' if fmt == 'avi' else 'yuv420p', work / f'合成 video.{fmt}'],
                       input=rgb, check=True, timeout=60)
    # Transparent animated GIF with patch frames, unequal delays and a long final hold.
    rgba = bytearray()
    for i in range(4):
        for y in range(48):
            for x in range(64):
                value = 32 + 64*i
                rgba.extend((value, value, value, 255) if 10 <= x < 54 and 10 <= y < 38 else (0, 0, 0, 0))
    subprocess.run([ffmpeg, '-v', 'error', '-f', 'rawvideo', '-s', '64x48', '-r', '10',
                    '-pix_fmt', 'rgba', '-i', '-', '-filter_complex',
                    'settb=1/100,setpts=N*N*10,split[a][b];[a]palettegen[p];[b][p]paletteuse',
                    '-fps_mode', 'passthrough', '-loop', '0', '-final_delay', '60', work / '合成 video.gif'],
                   input=rgba, check=True, timeout=60)
    require(gif_metadata(work / '合成 video.gif')[2] == [10, 30, 50, 60], 'Unexpected GIF timing')
    rotated = work / '合成 video.rotated.mp4'
    subprocess.run([ffmpeg, '-v', 'error', '-display_rotation:v:0', '90', '-i', work / '合成 video.mp4',
                    '-c', 'copy', rotated], check=True, timeout=60)
    details = subprocess.run([ffmpeg, '-hide_banner', '-i', rotated, '-frames:v', '1', '-f', 'null', '-'],
                             text=True, stderr=subprocess.PIPE, check=True, timeout=30).stderr
    require('108x192' in details and 'displaymatrix' in details.lower().replace(' ', '')
            and 'rotation of 90.00 degrees' in details, details)
    subprocess.run([ffmpeg, '-v', 'error', '-f', 'lavfi', '-i',
                    'testsrc2=size=960x540:rate=12:duration=2,noise=alls=20:allf=t', '-c:v', 'libx264',
                    '-threads', '2', '-preset', 'ultrafast', work / '合成 video.noise.mp4'],
                   check=True, timeout=60)


def gif_metadata(path):
    """Walk actual GIF blocks. A byte sequence inside image data must not count as an extension."""
    data = path.read_bytes()
    require(data[:6] == b'GIF89a', 'missing GIF89a header')
    w, h, packed = struct.unpack_from('<HHB', data, 6)
    index = 13
    if packed & 128:
        index += 3 * (2 << (packed & 7))
    loop, delay = None, None
    delays = []
    while data[index] != 0x3b:
        block = data[index]
        index += 1
        if block == 0x21:
            tag = data[index]
            index += 1
            if tag == 0xf9:
                require(data[index] == 4, 'invalid graphic control block')
                delay = struct.unpack_from('<H', data, index + 2)[0]
            if tag == 0xff and data[index + 1:index + 12] == b'NETSCAPE2.0':
                require(data[index + 12:index + 14] == b'\x03\x01', 'bad loop block')
                loop = struct.unpack_from('<H', data, index + 14)[0]
        elif block == 0x2c:
            x, y, width, height, flags = struct.unpack_from('<HHHHB', data, index)
            require(width and height and x + width <= w and y + height <= h, 'invalid subframe bounds')
            index += 9
            if flags & 128:
                index += 3 * (2 << (flags & 7))
            index += 1  # LZW minimum code size
            require(delay is not None and delay > 0, 'invalid frame delay')
            delays.append(delay)
            delay = None
        else:
            raise AssertionError(f'Unknown GIF block {block:#x}')
        while data[index]:
            index += data[index] + 1
        index += 1
    require(index + 1 == len(data) and delays, 'truncated GIF or trailing bytes')
    return w, h, delays, loop


def check(ffmpeg, work, line):
    name, filename, model_w, model_h, model_fps, attempts = line.split('\t')
    sizes = [int(v) for v in attempts.split(',')]
    path = work / filename
    w, h, delays, loop = gif_metadata(path)
    fps = int(model_fps)
    require((w, h) == (int(model_w), int(model_h)), (name, 'model vs file', w, h))
    expected = {
        'mp4': (160, 90, 20, 0), 'mkv': (100, 100, 10, None), 'mov': (111, 65, 10, 2),
        'webm': (160, 90, 20, 0), 'avi': (160, 90, 20, 0), 'crop': (96, 108, 24, 0),
        'slow': (96, 54, 10, 0), 'budget': (w, h, 2*fps, 0), 'tiny': (w, h, 2*fps, 0),
        'rotate': (108, 192, 30, 0), 'noise': (960, 540, 24, 0),
        'noise-shared': (960, 540, 24, 0), 'compact': (160, 90, 16, 0),
        'gif-fast': (40, 40, 15, 0), 'gif-single': (160, 90, 1, None),
        'gif-edit': (64, 48, 10, 0), 'gif-reverse': (32, 24, 15, 2), 'gif-tail': (64, 48, 1, None),
        'gif-slow': (64, 48, 30, 0), 'gif-bounce': (64, 48, 30, 0),
        'fast': (80, 45, 60, 0), 'short': (160, 90, 1, None), 'tail': (160, 90, 1, None),
    }
    require((w, h, len(delays), loop) == expected[name], (name, w, h, len(delays), loop, delays, expected[name]))
    require(abs(sum(delays) - 100 * len(delays) / fps) <= 1 and
            all(abs(delay - 100 / fps) <= 1 for delay in delays), (name, delays, fps))
    if name == 'budget':
        require(1 < len(sizes) <= 4 and sizes[0] > 65536 >= sizes[-1], (name, sizes))
    elif name == 'tiny':
        require(1 < len(sizes) <= 4 and sizes[0] > sizes[-1] > 1, (name, sizes))
    raw = subprocess.check_output([ffmpeg, '-v', 'error', '-ignore_loop', '1', '-i', path,
                                   '-fps_mode', 'passthrough', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'],
                                  timeout=60)
    frame_size = 3 * w * h
    require(len(raw) == frame_size * len(delays), (name, 'decoded frame count', len(raw) / frame_size))
    x, y = (w * 3 // 4 if name == 'crop' else w // 2), h // 6
    pos = (y * w + x) * 3
    pixels = [raw[i:i + 3] for i in range(pos, len(raw), frame_size)]
    levels = [round(sum(p) / 3) for p in pixels]
    if name == 'gif-fast':
        require(levels[-1] > levels[0] + 55, (name, levels))
    if name == 'gif-single':
        require(levels[0] < 70, (name, levels))
    if name in ('gif-edit', 'gif-reverse', 'gif-tail', 'gif-slow', 'gif-bounce'):
        sample = (w*(h//2) + w//2)*3
        gray = [raw[i] for i in range(sample, len(raw), frame_size)]
        levels = gray
        full = [32] + [96]*3 + [160]*5 + [224]*6
        desired = {'gif-edit': full[2:12], 'gif-reverse': full[::-1], 'gif-tail': [224],
                   'gif-slow': [v for v in full for _ in range(2)], 'gif-bounce': full + full[::-1]}[name]
        require(all(abs(a-b) <= 10 for a, b in zip(gray, desired)), (name, gray, desired))
        rgba = subprocess.check_output([ffmpeg, '-v', 'error', '-ignore_loop', '1', '-i', path,
                                       '-fps_mode', 'passthrough', '-pix_fmt', 'rgba', '-f', 'rawvideo', '-'], timeout=60)
        require(all(alpha == 0 for alpha in rgba[3::w*h*4]), (name, 'lost transparency'))
    if name == 'crop':
        require(all(b > 140 and max(r, g) < 100 for r, g, b in pixels), (name, pixels))
    if name == 'rotate':
        rotated = raw[(y*w + w//6)*3:(y*w + w//6)*3 + 3]
        require(rotated[2] > 140 and max(rotated[:2]) < 100, (name, rotated))
    if name in ('mp4', 'mov', 'compact'):
        require(levels[-1] - levels[0] > 130, (name, levels))
    if name == 'mkv':
        require(45 < levels[0] < 115 and 135 < levels[-1] < 210, (name, levels))
    if name == 'webm':
        require(levels[0] - levels[-1] > 130, (name, levels))
    if name == 'avi':
        require(levels[9] > levels[0] + 55 and levels[10] > levels[-1] + 55 and
                all(abs(a - b) <= 8 for a, b in zip(levels, reversed(levels))), (name, levels))
    if name == 'slow':
        require(95 < levels[0] < 170 and levels[-1] > levels[0] + 55, (name, levels))
    if name == 'tail':
        require(levels[0] > 185, (name, levels))
    if name == 'short':
        require(levels[0] < 70, (name, levels))
    return dict(case=name, width=w, height=h, frames=len(delays), delays_cs=delays, loop=loop,
                bytes_per_attempt=sizes, first_mid_last_level=[levels[0], levels[len(levels)//2], levels[-1]])


def main():
    ffmpeg = tool('ffmpeg', CACHE / 'ffmpeg')
    CACHE.mkdir(exist_ok=True, parents=True)
    work = Path(tempfile.mkdtemp(prefix='media-', dir=CACHE))
    print('Synthetic artifacts:', work.relative_to(ROOT), flush=True)
    version = subprocess.check_output([ffmpeg, '-version'], text=True).splitlines()[0]
    print(version, flush=True)
    runtime = compile_probe(work)
    synthesize(ffmpeg, work)
    run = subprocess.run([*runtime, ffmpeg, str(work)], text=True, stdout=subprocess.PIPE, timeout=180)
    evidence = []
    for line in run.stdout.splitlines():
        result = check(ffmpeg, work, line)
        print(json.dumps(result), flush=True)
        evidence.append(result)
    run.check_returncode()
    require(len(evidence) == 23, f'Only {len(evidence)} results')
    require((work / 'noise-1.gif').read_bytes() == (work / 'noise-shared-1.gif').read_bytes(),
            'One-pass and two-pass histogram outputs differ')
    output = json.dumps({'ffmpeg': version, 'cases': evidence}, indent=2)
    (work / 'results.json').write_text(output + '\n', encoding='utf-8')
    print('PASS: 23 production-command GIF exports, including identical one- and two-pass noise output')


if __name__ == '__main__':
    main()
