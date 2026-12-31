"""Verify the merged release manifest, signed APK and every native library. No phone access."""
import argparse
import hashlib
import json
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
APP_NAMESPACE = 'com.yuncold.framegif'
APP_IDS = {APP_NAMESPACE, 'dev.yuncold.framegif'}
BASE_PERMISSIONS = {f'android.permission.{p}' for p in [
    'POST_NOTIFICATIONS', 'WAKE_LOCK', 'FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_DATA_SYNC',
    'FOREGROUND_SERVICE_MEDIA_PROCESSING',
]}


def require(condition, evidence):
    if not condition:
        raise ValueError(evidence)


def verify_permissions(permissions, app_id, source):
    require('android.permission.INTERNET' not in permissions, f'{source} declares INTERNET permission')
    expected = BASE_PERMISSIONS | {f'{app_id}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'}
    require(permissions == expected, (f'{source} permissions differ', permissions ^ expected))


def verify_manifest(path, app_id):
    tree = ElementTree.parse(path).getroot()
    require(tree.get('package') == app_id, 'Application ID')
    sdk = tree.find('uses-sdk')
    require(sdk.get(ANDROID + 'minSdkVersion') == '29' and sdk.get(ANDROID + 'targetSdkVersion') == '36', 'SDK')
    permissions = {node.get(ANDROID + 'name') for node in tree if node.tag.startswith('uses-permission')}
    verify_permissions(permissions, app_id, 'Merged manifest')
    app = tree.find('application')
    require(app.get(ANDROID + 'extractNativeLibs') == 'true', 'Install-time native extraction')
    for key in ['allowBackup', 'usesCleartextTraffic']:
        require(app.get(ANDROID + key) == 'false', key)
    require(app.get(ANDROID + 'dataExtractionRules') == '@xml/data_extraction_rules', 'Backup rules')
    rules = ElementTree.parse(ROOT / 'app/src/main/res/xml/data_extraction_rules.xml').getroot()
    for scope in ['cloud-backup', 'device-transfer']:
        deny = {e.get('domain') for e in rules.findall(scope + '/exclude') if e.get('path') == '.'}
        require({'root', 'file', 'database', 'sharedpref', 'external'} <= deny, scope)
    require(app.get(ANDROID + 'icon') == '@mipmap/ic_launcher', 'icon')
    require(app.get(ANDROID + 'theme') == '@style/Theme.FrameGIF', 'theme')
    service, = app.findall('service')
    require(service.get(ANDROID + 'name') == f'{APP_NAMESPACE}.queue.ConversionService', 'conversion service')
    require(service.get(ANDROID + 'exported') == 'false', 'service exported')
    require(set(service.get(ANDROID + 'foregroundServiceType').split('|')) == {'dataSync', 'mediaProcessing'}, 'FGS')
    public = [c.get(ANDROID + 'name') for c in app if c.get(ANDROID + 'exported') == 'true' and
              not c.get(ANDROID + 'permission')]
    require(public == [f'{APP_NAMESPACE}.MainActivity'], ('Exported components', public))
    print('PASS merged manifest. min 29, target 36, expected permission list, backup exclusions, private service, icon and theme')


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


def native_links(blob):
    """Read ELF64 section links without invoking a host-architecture linker."""
    start, = struct.unpack_from('<Q', blob, 40)
    size, count = struct.unpack_from('<HH', blob, 58)
    sections = [struct.unpack_from('<IIQQQQIIQQ', blob, start + i * size) for i in range(count)]
    needed, provided, required = set(), set(), set()
    for _, kind, _, _, offset, length, link, _, _, stride in sections:
        if kind not in (6, 11):  # SHT_DYNAMIC, SHT_DYNSYM
            continue
        strings = sections[link][4]

        def string(index):
            pos = strings + index
            return blob[pos:blob.index(b'\0', pos)].decode('ascii')

        for pos in range(offset, offset + length, stride):
            if kind == 6:
                tag, value = struct.unpack_from('<qQ', blob, pos)
                if tag == 1:  # DT_NEEDED
                    needed.add(string(value))
            else:
                index, binding, visibility, section = struct.unpack_from('<IBBH', blob, pos)
                if index and (binding >> 4) in (1, 2) and visibility & 3 in (0, 3):
                    if section:
                        provided.add(string(index))
                    elif binding >> 4 == 1:
                        required.add(string(index))
    require(needed and provided, 'Missing dynamic tables')
    return needed, provided, required


def verify_native_links(links):
    platform = {'libandroid.so', 'libc.so', 'libdl.so', 'liblog.so', 'libm.so', 'libmediandk.so', 'libz.so'}
    for name, (needed, _, imports) in links.items():
        missing = needed - links.keys() - platform
        require(not missing, (name, 'Missing native libraries', missing))
        seen, exports = set(), set()
        pending = list(needed - platform)
        while pending:
            dep = pending.pop()
            if dep in seen:
                continue
            seen.add(dep)
            deps, symbols, _ = links[dep]
            exports.update(symbols)
            pending.extend(deps - platform)
        unresolved = {s for s in imports if s.startswith(('av_', 'avcodec_', 'avformat_', 'avfilter_',
                      'avdevice_', 'avpriv_', 'avutil_', 'avio_', 'swr_', 'sws_', 'swresample_', 'swscale_'))} - exports
        require(not unresolved, (name, 'Unresolved FFmpeg symbols', unresolved))
    print('PASS native dependency closure and FFmpeg imports')


def verify_zip(apk, expected_abi):
    links = {}
    libraries = set()
    required = {'classes.dex', 'resources.arsc', 'AndroidManifest.xml', 'assets/NOTICE.txt',
                'assets/LGPL-3.0.txt', 'assets/GPL-3.0.txt', 'assets/BSD-3-Clause.txt'}
    total = 0
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
        require(len(names) == len(z.infolist()) and z.testzip() is None, 'Duplicate member or CRC error')
        require(required <= names, ('Missing members', required - names))
        for file in (ROOT / 'docs/ffmpeg').iterdir():
            if file.is_file() and not file.name.startswith('.'):
                require(z.read('assets/' + file.name) == file.read_bytes(), ('License mismatch', file.name))
        dex = [entry for entry in z.infolist() if entry.filename.endswith('.dex')]
        require(all(entry.compress_type == zipfile.ZIP_DEFLATED for entry in dex), 'Uncompressed DEX')
        bytecode = b''.join(z.read(entry) for entry in dex)
        for symbol in (b'Lcom/arthenica/ffmpegkit/FFmpegKitConfig;', b'Lcom/arthenica/ffmpegkit/AbiDetect;',
                       b'ffmpegExecute', b'ffprobeExecute', b'statistics', b'safOpen', b'safClose'):
            require(symbol in bytecode, ('Missing FFmpegKit JNI symbol after shrinking', symbol))
        print('PASS compressed DEX and JNI names', len(bytecode), '->', sum(e.compress_size for e in dex))
        for entry in z.infolist():
            name = entry.filename
            require(not name.endswith(('.p12', '.jks', '.pass', '.keystore', '.pem', '.py', '.sh')), name)
            if not name.endswith('.so'):
                continue
            prefix, abi, short = name.split('/')
            require(prefix == 'lib' and abi == expected_abi, ('Unexpected ABI', name))
            libraries.add(short)
            # Compressed .so files are extracted on install. ELF segments still need 16 KiB alignment.
            require(entry.compress_type == zipfile.ZIP_DEFLATED, ('Uncompressed native lib', name))
            blob = z.read(entry)
            total += verify_lib(blob, abi, name)
            links[short] = native_links(blob)
    expected = {'libffmpegkit.so', 'libffmpegkit_abidetect.so', 'libavcodec.so', 'libavdevice.so', 'libavfilter.so',
                'libavformat.so', 'libavutil.so', 'libswresample.so', 'libswscale.so'}
    expected.add('libandroidx.graphics.path.so')
    require(expected == libraries, (expected_abi, expected ^ libraries))
    verify_native_links(links)
    print(f'PASS {expected_abi}, {len(libraries)} compressed shared libraries')
    print(f'PASS {total} PT_LOAD segments, ELF alignment >= 16 KiB with matching offsets')


def native(name):
    local = TOOLS / 'native/build-tools' / name
    suffixes = ('', '.exe', '.bat', '.cmd') if os.name == 'nt' else ('',)
    for candidate in [local.with_name(local.name + suffix) for suffix in suffixes] + [BT / (name + suffix) for suffix in suffixes]:
        if candidate.is_file():
            return candidate
    for suffix in suffixes:
        found = shutil.which(name + suffix)
        if found:
            return found
    return BT / (name + ('.exe' if os.name == 'nt' else ''))


def java_executable():
    suffix = '.exe' if os.name == 'nt' else ''
    candidates = []
    if os.environ.get('JAVA_HOME'):
        candidates.append(Path(os.environ['JAVA_HOME']) / 'bin' / ('java' + suffix))
    candidates.append(TOOLS / 'jdk17' / 'bin' / ('java' + suffix))
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    return shutil.which('java') or 'java'


def verify_signature(apk, expected_cert):
    cmd = [java_executable(), '-jar', BT / 'lib/apksigner.jar', 'verify', '--verbose', '--print-certs']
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
    if expected_cert:
        require(certificate[0] == expected_cert.lower(), 'Wrong update signing certificate')


def verify_apk(apk, abi, version, code, app_id):
    subprocess.run([native('zipalign'), '-c', '-P', '16', '4', apk], check=True)
    dump = subprocess.check_output([native('aapt2'), 'dump', 'badging', apk], encoding='utf-8')
    require(re.search(r"^(?:minSdkVersion|sdkVersion):'29'$", dump, re.MULTILINE), 'Packaged minimum SDK')
    for item in [f"package: name='{app_id}'", f"versionName='{version}'", f"versionCode='{code}'",
                 "targetSdkVersion:'36'", f"launchable-activity: name='{APP_NAMESPACE}.MainActivity'", '帧影 GIF']:
        require(item in dump, ('Missing in packaged manifest', item))
    permissions = set(re.findall(r"^uses-permission[^:]*: name='([^']+)'", dump, flags=re.MULTILINE))
    verify_permissions(permissions, app_id, 'Packaged manifest')
    print('PASS packaged manifest', ', '.join(sorted(permissions)))
    require('application-debuggable' not in dump, 'Debuggable release')
    verify_zip(apk, abi)
    print('APK bytes', apk.stat().st_size, 'SHA256', hashlib.sha256(apk.read_bytes()).hexdigest())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--abi', choices=ABIS, required=True)
    parser.add_argument('--application-id', choices=sorted(APP_IDS), default=APP_NAMESPACE,
                        help='Require the formal or isolated local development application ID')
    parser.add_argument('--certificate', help='Require this public signing certificate SHA-256')
    parser.add_argument('--tag', help='Require the version matching this release tag')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--manifest-only', action='store_true')
    mode.add_argument('--unsigned', action='store_true', help='Inspect the local unsigned Gradle output')
    parser.add_argument('apk', type=Path, nargs='?')
    args = parser.parse_args()
    if (args.unsigned or args.manifest_only) and (args.apk or args.certificate):
        parser.error('Signature checks and explicit files require signed mode')
    manifest = ROOT / 'app/build/intermediates/merged_manifests/release/processReleaseManifest'
    verify_manifest(manifest / args.abi / 'AndroidManifest.xml', args.application_id)
    if args.manifest_only:
        return
    out = ROOT / 'app/build/outputs/apk/release'
    metadata = json.loads((out / 'output-metadata.json').read_text(encoding='utf-8'))
    elements = metadata['elements']
    require(len(elements) == len(ABIS) and {e['filters'][0]['value'] for e in elements} == set(ABIS),
            'Expected exactly two ABI splits')
    output, = (e for e in elements if e['filters'] == [{'filterType': 'ABI', 'value': args.abi}])
    version = output['versionName']
    if args.tag:
        require(args.tag == 'v' + version, 'Tag/version mismatch')
    if args.unsigned:
        apk = out / output['outputFile']
    else:
        apk = args.apk or ROOT / 'dist' / f'FrameGIF-{version}-{args.abi}.apk'
        verify_signature(apk, args.certificate)
    verify_apk(apk, args.abi, version, output['versionCode'], args.application_id)


if __name__ == '__main__':
    main()
