"""Combine verified FFmpegKit Min JNI/Java glue with the locally built FFmpeg libraries."""
import argparse
import hashlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

UPSTREAM = 'bfbdb3fcc53c0583e08624ab1560309d936745fe63e965715017a764aaabdc6f'
ABIS = ('arm64-v8a', 'x86_64')
LIBS = ('avcodec', 'avdevice', 'avfilter', 'avformat', 'avutil', 'swresample', 'swscale')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('upstream', type=Path)
    parser.add_argument('jni', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.upstream.read_bytes()).hexdigest() != UPSTREAM:
        raise ValueError('Expected original ffmpeg-kit-min-8.1.9.aar')
    with ZipFile(args.upstream) as src:
        files = {i.filename: src.read(i) for i in src.infolist()
                 if not i.is_dir() and not i.filename.startswith('jni/')}
        for abi in ABIS:
            for lib in ('ffmpegkit', 'ffmpegkit_abidetect'):
                name = f'jni/{abi}/lib{lib}.so'
                files[name] = src.read(name)
            for lib in LIBS:
                soname = f'lib{lib}.so'
                files[f'jni/{abi}/{soname}'] = (args.jni / abi / soname).read_bytes()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(args.output, 'x') as dest:
        for name in sorted(files):
            entry = ZipInfo(name)
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            dest.writestr(entry, files[name], compress_type=ZIP_DEFLATED, compresslevel=9)
    print(hashlib.sha256(args.output.read_bytes()).hexdigest(), args.output)


if __name__ == '__main__':
    main()
