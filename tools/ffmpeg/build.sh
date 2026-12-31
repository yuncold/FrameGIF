#!/usr/bin/env bash
# Rebuild the seven FFmpeg shared libraries for the existing FFmpegKit JNI.
set -euo pipefail
export LC_ALL=C
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to an extracted NDK r27c}"
src=$(realpath "$1")
build=$(realpath -m "$2")
abi=$3
case "$abi" in
  arm64-v8a) arch=aarch64; cpu=armv8-a ;;
  x86_64) arch=x86_64; cpu=x86-64 ;;
  *) echo "Unsupported ABI $abi" >&2; exit 1 ;;
esac
echo "8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac  $src" | sha256sum -c -
mkdir -p "$build"
cd "$build"
mkdir "$abi"
cd "$abi"
tar -xJf "$src" --strip-components=1
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
# FFmpegKit registers these two callbacks on JNI_OnLoad even for ordinary paths.
# FrameGIF opens content URIs in Android, then only passes local paths to FFmpeg.
cat >>libavutil/utils.c <<'C'

/* FrameGIF: FFmpegKit callback registration ABI (no saf: protocol). */
typedef int (*FrameGifSafCallback)(int);
static FrameGifSafCallback framegif_open, framegif_close;
void av_set_saf_open(FrameGifSafCallback cb);
void av_set_saf_close(FrameGifSafCallback cb);
FrameGifSafCallback av_get_saf_open(void);
FrameGifSafCallback av_get_saf_close(void);
void av_set_saf_open(FrameGifSafCallback cb) { framegif_open = cb; }
void av_set_saf_close(FrameGifSafCallback cb) { framegif_close = cb; }
FrameGifSafCallback av_get_saf_open(void) { return framegif_open; }
FrameGifSafCallback av_get_saf_close(void) { return framegif_close; }
C

# Start from built-in video decoders, including legacy MOV/AVI codecs.
# Some MediaCodec decoders and AV1 follow the audio section.
video=$(sed '/\/\* audio codecs \*\//,$d' libavcodec/allcodecs.c |
    sed -n 's/^extern const FFCodec ff_\(.*\)_decoder;$/\1/p' | paste -sd, -)
video+=,av1,av1_mediacodec,hevc_mediacodec,mpeg4_mediacodec,vp8_mediacodec,vp9_mediacodec
# Exclude standalone image/game formats that have no mapping in the allowed
# demuxers or their MOV, RIFF, NUT and Matroska codec tables. Do not compare
# decoder names alone: e.g. eightbps, zero12v and flv use different codec IDs.
unused=anm,ansi,argo,avs,bethsoftvid,bfi,bink,bmv_video,c93,cdgraphics,cdxl,cri,dds,dfa,dsicinvideo,dxa
unused+=,eacmv,eamad,eatgq,eatgv,eatqi,escape124,gdv,gem,hnm4_video,idcin,iff_ilbm,interplay_video,ipu
unused+=,jv,mdec,mmvideo,mobiclip,motionpixels,msp2,mvc1,mvc2,nuv,paf_video,pam,pbm,pcx,pdv,pfm,pgm,pgmyuv
unused+=,pgx,phm,photocd,pictor,ppm,psd,ptx,qoi,rl2,roq,sanm,sga,simbiosis_imx,smacker,sunrast,thp
unused+=,tiertexseqvideo,tmv,txd,vb,vbn,vmdvideo,vqa,wbmp,xan_wc3,xbm,xpm,xwd,yop
# A few audio-only codecs are listed in the same source section.
unused+=,comfortnoise,dvaudio,eightsvx_exp,eightsvx_fib,rka,s302m,speex
inputs=mov,matroska,avi,flv,live_flv,mpegps,mpegvideo,mpegts,asf,ogg,rm,mxf,dv,nut,ivf,h264,hevc,av1,obu,gif,apng,flac,image_png_pipe
filters=fps,tpad,trim,crop,scale,setsar,setpts,settb,split,palettegen,paletteuse,reverse,concat,format,null
# ffmpeg CLI inserts these automatically for display matrices and stream trim.
filters+=,transpose,hflip,vflip,rotate,aformat,anull,atrim
./configure --host-cc="${HOSTCC:-cc}" --arch="$arch" --cpu="$cpu" --target-os=android --enable-cross-compile \
    --cc="clang --target=$arch-linux-android29" --cxx="clang++ --target=$arch-linux-android29" \
    --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip --nm=llvm-nm \
    --enable-version3 --enable-shared --disable-static --enable-pic --disable-programs \
    --disable-doc --disable-autodetect --disable-network --disable-everything \
    --enable-small --enable-lto --disable-debug --enable-pthreads --enable-zlib \
    --enable-jni --enable-mediacodec --enable-decoder="$video" --disable-decoder="$unused" --enable-encoder=gif,png \
    --enable-demuxer="$inputs" --enable-muxer=gif,image2 --enable-filter="$filters" \
    --enable-parsers --enable-bsf=h264_mp4toannexb,hevc_mp4toannexb,extract_extradata,av1_frame_merge,vp9_superframe_split \
    --enable-protocol=file --extra-cflags="-ffunction-sections -fdata-sections -fno-unwind-tables -fno-asynchronous-unwind-tables" \
    --extra-ldflags="-Wl,-z,max-page-size=16384 -Wl,--gc-sections -Wl,--icf=safe -Wl,--pack-dyn-relocs=android"
for required in FFV1_DECODER FLV_DECODER MPEG4_DECODER PRORES_DECODER THEORA_DECODER H264_DECODER HEVC_DECODER AV1_DECODER VP9_DECODER GIF_DECODER PNG_DECODER \
                GIF_ENCODER PNG_ENCODER IMAGE_PNG_PIPE_DEMUXER LIVE_FLV_DEMUXER TRANSPOSE_FILTER \
                TPAD_FILTER PALETTEGEN_FILTER PALETTEUSE_FILTER; do
    grep -qx "#define CONFIG_$required 1" config_components.h || { echo "Missing $required"; exit 1; }
done
for name in ${inputs//,/ }; do
    grep -qx "#define CONFIG_${name^^}_DEMUXER 1" config_components.h || exit 1
done
for name in ${filters//,/ }; do
    grep -qx "#define CONFIG_${name^^}_FILTER 1" config_components.h || exit 1
done
make -j"${JOBS:-4}"
out="$build/jni/$abi"
mkdir -p "$out"
for lib in avcodec avformat avfilter avdevice avutil swresample swscale; do
    llvm-strip --strip-unneeded "lib$lib/lib$lib.so" -o "$out/lib$lib.so"
done
