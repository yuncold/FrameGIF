"""Verify the merged release manifest, signed APK and every native library. No phone access."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
from xml.etree import ElementTree
import zipfile


ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / '.tools'
SDK = Path(os.environ.get('ANDROID_HOME', TOOLS / 'android-sdk'))
BT = SDK / 'build-tools/35.0.0'
ABIS = {'arm64-v8a': 183, 'x86_64': 62}
PAGE = 16384
ANDROID = '{http://schemas.android.com/apk/res/android}'
APP_ID = 'com.yuncold.framegif'
PERMISSIONS = {f'android.permission.{p}' for p in [
    'POST_NOTIFICATIONS', 'WAKE_LOCK', 'FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_DATA_SYNC',
    'FOREGROUND_SERVICE_MEDIA_PROCESSING',
]} | {f'{APP_ID}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'}


def require(condition, evidence):
    if not condition:
        raise ValueError(evidence)


def verify_manifest(path):
    tree = ElementTree.parse(path).getroot()
    require(tree.get('package') == APP_ID, 'Application ID')
    sdk = tree.find('uses-sdk')
    require(sdk.get(ANDROID + 'minSdkVersion') == '29' and sdk.get(ANDROID + 'targetSdkVersion') == '36', 'SDK')
    permissions = {node.get(ANDROID + 'name') for node in tree if node.tag.startswith('uses-permission')}
    require(permissions == PERMISSIONS, ('Merged permissions differ', permissions ^ PERMISSIONS))
    app = tree.find('application')
    for key in ['allowBackup', 'usesCleartextTraffic', 'extractNativeLibs']:
        require(app.get(ANDROID + key) == 'false', key)
    require(app.get(ANDROID + 'dataExtractionRules') == '@xml/data_extraction_rules', 'Backup rules')
    rules = ElementTree.parse(ROOT / 'app/src/main/res/xml/data_extraction_rules.xml').getroot()
    for scope in ['cloud-backup', 'device-transfer']:
        deny = {e.get('domain') for e in rules.findall(scope + '/exclude') if e.get('path') == '.'}
        require({'root', 'file', 'database', 'sharedpref', 'external'} <= deny, scope)
    require(app.get(ANDROID + 'icon') == '@mipmap/ic_launcher', 'icon')
    require(app.get(ANDROID + 'theme') == '@style/Theme.FrameGIF', 'theme')
    service, = app.findall('service')
    require(service.get(ANDROID + 'name') == f'{APP_ID}.queue.ConversionService', 'conversion service')
    require(service.get(ANDROID + 'exported') == 'false', 'service exported')
    require(set(service.get(ANDROID + 'foregroundServiceType').split('|')) == {'dataSync', 'mediaProcessing'}, 'FGS')
    public = [c.get(ANDROID + 'name') for c in app if c.get(ANDROID + 'exported') == 'true' and
              not c.get(ANDROID + 'permission')]
    require(public == [f'{APP_ID}.MainActivity'], ('Exported components', public))
    print('PASS merged manifest. min 29, target 36, offline permission list, backup exclusions, private service, icon and theme')


def verify_lib(blob, abi, name):
    require(blob[:6] == b'\x7fELF\x02\x01', ('Not ELF64 little endian', name))
    require(struct.unpack_from('<H', blob, 18)[0] == ABIS[abi], ('ELF machine', name))
    table = struct.unpack_from('<Q', blob, 32)[0]
    size, count = struct.unpack_from('<HH', blob, 54)
    loads = 0
    for idx in range(count):
        kind, _, offset, addr, _, _, _, align = struct.unpack_from('<IIQQQQQQ', blob, table + idx * size)
        if kind == 1:
            require(align >= PAGE and (addr - offset) % PAGE == 0, ('PT_LOAD alignment', name, align))
            loads += 1
    require(loads > 0, ('No PT_LOAD', name))
    return loads


def verify_zip(apk):
    libraries = {abi: set() for abi in ABIS}
    required = {'classes.dex', 'resources.arsc', 'AndroidManifest.xml', 'assets/NOTICE.txt',
                'assets/LGPL-3.0.txt', 'assets/GPL-3.0.txt', 'assets/BSD-3-Clause.txt'}
    total = 0
    with zipfile.ZipFile(apk) as z, apk.open('rb') as stream:
        names = set(z.namelist())
        require(len(names) == len(z.infolist()) and z.testzip() is None, 'Duplicate member or CRC error')
        require(required <= names, ('Missing members', required - names))
        for file in (ROOT / 'docs/ffmpeg').iterdir():
            if file.is_file() and not file.name.startswith('.'):
                require(z.read('assets/' + file.name) == file.read_bytes(), ('License mismatch', file.name))
        for entry in z.infolist():
            name = entry.filename
            require(not name.endswith(('.p12', '.jks', '.pass', '.keystore', '.pem', '.py', '.sh')), name)
            if not name.endswith('.so'):
                continue
            prefix, abi, short = name.split('/')
            require(prefix == 'lib' and abi in ABIS, ('Unexpected ABI', name))
            libraries[abi].add(short)
            require(entry.compress_type == zipfile.ZIP_STORED, ('Compressed native lib', name))
            stream.seek(entry.header_offset + 26)
            name_len, extra_len = struct.unpack('<HH', stream.read(4))
            data_offset = entry.header_offset + 30 + name_len + extra_len
            require(data_offset % PAGE == 0, ('Unaligned ZIP', name, data_offset))
            total += verify_lib(z.read(entry), abi, name)
    expected = {'libffmpegkit.so', 'libffmpegkit_abidetect.so', 'libavcodec.so', 'libavdevice.so', 'libavfilter.so',
                'libavformat.so', 'libavutil.so', 'libc++_shared.so', 'libswresample.so', 'libswscale.so'}
    for abi, libs in libraries.items():
        require(expected <= libs, (abi, expected - libs))
        print(f'PASS {abi}, {len(libs)} shared libraries, uncompressed, ZIP 16 KiB aligned')
    print(f'PASS {total} PT_LOAD segments, ELF alignment >= 16 KiB with matching offsets')


def native(name):
    local = TOOLS / 'native/build-tools' / name
    return local if local.is_file() else shutil.which(name) or BT / name


def verify_apk(apk):
    java = TOOLS / 'jdk17/bin/java'
    cmd = [java if java.exists() else 'java', '-jar', BT / 'lib/apksigner.jar', 'verify', '--verbose', '--print-certs']
    result = subprocess.check_output([*cmd, apk], text=True)
    # SDK 29+ accepts v3. Default verification can skip the older v2 scheme.
    require(re.search(r'Verified using v3 scheme .*: true', result), result)
    certificate = re.findall(r'Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})', result)
    require(len(certificate) == 1 and 'Number of signers: 1' in result, result)
    extended = subprocess.check_output([*cmd, '--min-sdk-version', '24', apk], text=True)
    for version in (2, 3):
        require(re.search(rf'Verified using v{version} scheme .*: true', extended), extended)
    require('Signer #1 certificate SHA-256 digest: ' + certificate[0] in extended, 'Signing certificates differ')
    print('PASS APK signature v3 by default, v2+v3 with min SDK override 24, certificate SHA256', certificate[0])
    subprocess.run([native('zipalign'), '-c', '-P', '16', '4', apk], check=True)
    dump = subprocess.check_output([native('aapt2'), 'dump', 'badging', apk], text=True)
    require(re.search(r"^(?:minSdkVersion|sdkVersion):'29'$", dump, re.MULTILINE), 'Packaged minimum SDK')
    for item in [f"package: name='{APP_ID}'", "versionName='1.0.0'", "versionCode='1'",
                 "targetSdkVersion:'36'", f"launchable-activity: name='{APP_ID}.MainActivity'", '帧影 GIF']:
        require(item in dump, ('Missing in packaged manifest', item))
    permissions = set(re.findall(r"^uses-permission[^:]*: name='([^']+)'", dump, flags=re.MULTILINE))
    require(permissions == PERMISSIONS, ('Packaged permissions differ', permissions ^ PERMISSIONS))
    print('PASS packaged manifest', ', '.join(sorted(permissions)))
    verify_zip(apk)
    print('APK bytes', apk.stat().st_size, 'SHA256', hashlib.sha256(apk.read_bytes()).hexdigest())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path, nargs='?', default=ROOT / 'dist/FrameGIF-1.0.0.apk')
    parser.add_argument('--manifest', type=Path, default=ROOT / (
        'app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml'))
    parser.add_argument('--manifest-only', action='store_true')
    args = parser.parse_args()
    verify_manifest(args.manifest)
    if not args.manifest_only:
        verify_apk(args.apk)


if __name__ == '__main__':
    main()
