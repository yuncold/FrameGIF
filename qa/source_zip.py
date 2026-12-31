"""Package and verify a reproducible Android Studio source ZIP using an allowlist."""
import argparse
import hashlib
from io import BytesIO
from pathlib import Path
import posixpath
import re
import zipfile


ROOT = Path(__file__).resolve().parents[1]
WRAPPER_SHA = '81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f'
BINARY_SHA = {
    'app/libs/framegif-ffmpegkit-8.1.9.aar': 'daf252676292055a130e4d734259d69e9760cf3cf0b63fb15578142894e548a4',
    'app/src/androidTest/assets/camera.mp4': 'b45bfa2b3938d61945a6d59f8ff6f2cffb843517419f1a692735a34d890f467a',
    'app/src/androidTest/assets/rotated.mp4': 'db62ba4b510078ad6db8a5a486931eeb65e695e38baf4313e2215e4ccfbcf436',
    'app/src/androidTest/assets/screen.webm': '58538f40d0df9bc7e99cea01c74d6ef4e508a2a1ca7ec982f876ffc7d646cc75',
    'app/src/androidTest/assets/transparent.gif': 'c04b4c70fec0a367edbff4b9a5133a4d1b4e4a25ce45b11bde550e48b98ebb06',
}
FILES = {
    *BINARY_SHA,
    '.github/workflows/ffmpeg.yml', '.github/workflows/native-smoke.yml',
    'tools/ffmpeg/build.sh', 'tools/ffmpeg/package_aar.py',
    '.gitignore', 'LICENSE', 'README.md', 'build.gradle', 'settings.gradle', 'app/build.gradle', 'gradle.properties',
    'app/proguard-rules.pro', '.github/workflows/ci.yml', '.github/workflows/release.yml',
    'docs/screenshots/home.webp', 'docs/screenshots/trim.webp', 'docs/screenshots/quality.webp',
    'docs/screenshots/playback.webp', 'docs/screenshots/queue.webp', 'docs/screenshots/works.webp',
    'gradle/wrapper/gradle-wrapper.jar', 'gradle/wrapper/gradle-wrapper.properties', 'gradlew', 'gradlew.bat',
    'artwork/framegif.png', 'artwork/framegif.svg', 'artwork/render_icon.py',
    'qa/MediaProbe.kt', 'qa/check_media.py', 'qa/check_apk.py', 'qa/source_zip.py',
    'docs/BUILD.md', 'docs/ACCEPTANCE.md', 'docs/USAGE.md', 'docs/ffmpeg/NOTICE.txt', 'docs/ffmpeg/BSD-3-Clause.txt',
    'docs/ffmpeg/GPL-3.0.txt', 'docs/ffmpeg/LGPL-3.0.txt',
}
SOURCES = {
    'app/src/androidTest/java/com/yuncold/framegif/qa/NativeSmoke.kt',
    'app/src/main/AndroidManifest.xml', 'app/src/main/java/com/yuncold/framegif/MainActivity.kt',
    'app/src/main/java/com/yuncold/framegif/engine/GifEngine.kt', 'app/src/main/java/com/yuncold/framegif/engine/GifCommands.kt',
    'app/src/main/java/com/yuncold/framegif/queue/ConversionService.kt', 'app/src/main/java/com/yuncold/framegif/ui/Theme.kt',
    'app/src/main/java/com/yuncold/framegif/editor/EditorScreen.kt', 'app/src/main/res/values/strings.xml',
    'app/src/test/java/com/yuncold/framegif/engine/GifSettingsTest.kt', 'app/src/test/java/com/yuncold/framegif/editor/BatchTest.kt',
}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def contents():
    names = FILES.copy()
    for path in (ROOT / 'app/src').rglob('*'):
        relative = path.relative_to(ROOT)
        if path.is_symlink() or path.resolve() != path:
            raise ValueError('Link in source tree: ' + str(relative))
        if path.is_dir():
            continue
        if relative.as_posix() in BINARY_SHA:
            continue
        if (relative.parts[2] not in ('main', 'test', 'androidTest') or any(p.startswith('.') for p in relative.parts)
                or path.suffix not in ('.xml', '.kt', '.java', '.png', '.webp')):
            raise ValueError('Review additional source: ' + str(relative))
        names.add(relative.as_posix())
    if not SOURCES <= names:
        raise ValueError(f'Incomplete source set: {SOURCES - names}')
    selected = {}
    for relative in sorted(names):
        path = ROOT / relative
        if path.resolve() != path or not path.is_file():
            raise ValueError('Missing file or unexpected link: ' + relative)
        data = path.read_bytes()
        if relative.endswith('.jar') and digest(data) != WRAPPER_SHA:
            raise ValueError('Gradle Wrapper SHA-256 does not match pinned 8.13')
        if relative in BINARY_SHA:
            if digest(data) != BINARY_SHA[relative]:
                raise ValueError('Unexpected binary checksum: ' + relative)
        elif path.suffix not in ('.jar', '.png', '.webp'):
            text = data.decode('utf-8')
            if re.search(r'-{5}BEGIN\s+[^\r\n]*PRIVATE KEY-{5}|(?:storePassword|keyPassword|apiKey)\s*[=:]\s*\S', text, re.I):
                raise ValueError('Review possible secret in ' + relative)
        selected['FrameGIF/' + relative] = data
    for name, data in selected.items():
        if name.endswith('.md'):
            for link in re.findall(r'(?:\]\(|(?:src|href)=")([^")]+)', data.decode('utf-8')):
                if link.startswith(('https://', '#')):
                    continue
                target = posixpath.normpath(posixpath.join(posixpath.dirname(name), link))
                if target not in selected:
                    raise ValueError(f'Broken relative Markdown link in {name}: {link}')
    return selected


def make_zip(selected):
    output = BytesIO()
    with zipfile.ZipFile(output, 'w') as z:
        for name, data in selected.items():
            entry = zipfile.ZipInfo(name)  # fixed ZIP timestamp, stable output independent of local paths
            entry.create_system = 3
            entry.external_attr = (0o100755 if name == 'FrameGIF/gradlew' else 0o100644) << 16
            z.writestr(entry, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    packed = output.getvalue()
    with zipfile.ZipFile(BytesIO(packed)) as z:
        if z.testzip() or z.namelist() != list(selected) or any(z.read(n) != v for n, v in selected.items()):
            raise ValueError('ZIP contents differ from source')
    return packed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='build in memory and check without writing')
    args = parser.parse_args()
    selected = contents()
    payload = make_zip(selected)
    version_match = re.search(
        rb"versionName\s+'([0-9]+\.[0-9]+\.[0-9]+(?:-dev\.[0-9]+)?)'",
        selected['FrameGIF/app/build.gradle'],
    )
    if not version_match:
        raise ValueError('Expected a numeric release or dev versionName in app/build.gradle')
    version = version_match[1].decode('ascii')
    target = ROOT / 'dist' / f'FrameGIF-{version}-source-{digest(payload)[:12]}.zip'
    if target.resolve() != target:
        raise ValueError('Output path is redirected')
    if not args.check:
        target.parent.mkdir(exist_ok=True)
        if not target.exists():
            with target.open('xb') as out:
                out.write(payload)
        if target.read_bytes() != payload:
            raise ValueError('Output differs from verified source archive')
    print(f'{len(selected)} files, {len(payload)} bytes, SHA256 {digest(payload)}')
    print('Checked in memory' if args.check else target.relative_to(ROOT))


if __name__ == '__main__':
    main()
