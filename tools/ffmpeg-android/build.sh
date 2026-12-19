#!/usr/bin/env bash
# Builds ffmpeg + ffprobe for the LocalFlix phone app, from the official sources, with the Android NDK.
# Runs on GitHub Actions (ubuntu, see .github/workflows/ffmpeg-android.yml). Not meant for Windows.
#
# Output: ffmpeg-android-<version>.zip with arm64-v8a/ and armeabi-v7a/ folders of .so files, ready to drop into jniLibs.
#   libavcodec.so, libavformat.so, ...  the ffmpeg libraries (shared, so ffmpeg and ffprobe share one copy)
#   libffmpeg.so, libffprobe.so         the two PROGRAMS, renamed so Android unpacks them next to the libraries
#
# Only what LocalFlix needs is switched on for OUTPUT (H.264/AAC MP4, JPEG frames, SRT subtitles).
# Every decoder and demuxer stays on, because the point is to read odd and damaged files.
set -euo pipefail

FFMPEG_VERSION="${FFMPEG_VERSION:-7.1.1}"
# FFmpeg release signing key (https://ffmpeg.org/download.html#releases).
FFMPEG_KEY_FPR="FCF986EA15E6E293A5644F10B4322F04D67658D8"
API=24
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?Android NDK not found}}"
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
ROOT="$PWD"
WORK="$ROOT/ffbuild"
OUT="$ROOT/ffmpeg-android"
JOBS="$(nproc)"

rm -rf "$WORK" "$OUT"
mkdir -p "$WORK" "$OUT"
cd "$WORK"

echo "== ffmpeg $FFMPEG_VERSION source, checked against the FFmpeg release key"
curl -fsSLO "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz"
curl -fsSLO "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz.asc"
curl -fsSL "https://ffmpeg.org/ffmpeg-devel.asc" -o ffmpeg-devel.asc
export GNUPGHOME="$WORK/gnupg"; mkdir -p "$GNUPGHOME"; chmod 700 "$GNUPGHOME"
gpg --batch --import ffmpeg-devel.asc
gpg --batch --status-fd 1 --verify "ffmpeg-$FFMPEG_VERSION.tar.xz.asc" "ffmpeg-$FFMPEG_VERSION.tar.xz" | tee verify.txt
grep -q "VALIDSIG $FFMPEG_KEY_FPR" verify.txt || { echo "ffmpeg signature is not from the FFmpeg release key"; exit 1; }
tar xf "ffmpeg-$FFMPEG_VERSION.tar.xz"

echo "== x264 (VideoLAN, stable branch)"
git clone --depth 1 -b stable https://code.videolan.org/videolan/x264.git x264-src
X264_COMMIT="$(git -C x264-src rev-parse HEAD)"

for ABI in arm64-v8a armeabi-v7a; do
  case "$ABI" in
    arm64-v8a)   CLANG="aarch64-linux-android$API-clang";   ARCH=aarch64; CPU=armv8-a; XHOST=aarch64-linux-android;  XASM="" ;;
    armeabi-v7a) CLANG="armv7a-linux-androideabi$API-clang"; ARCH=arm;     CPU=armv7-a; XHOST=arm-linux-androideabi; XASM="--disable-asm" ;;
  esac
  CC="$TC/bin/$CLANG"
  X="$WORK/x264-$ABI"
  F="$WORK/ff-$ABI"

  echo "== x264 for $ABI"
  rm -rf "build-x264-$ABI"; cp -r x264-src "build-x264-$ABI"
  ( cd "build-x264-$ABI"
    CC="$CC" ./configure --prefix="$X" --host="$XHOST" --cross-prefix="$TC/bin/llvm-" --sysroot="$TC/sysroot" \
      --enable-static --enable-pic --disable-cli $XASM
    make -j"$JOBS" && make install )

  echo "== ffmpeg for $ABI"
  rm -rf "build-ff-$ABI"; mkdir "build-ff-$ABI"
  ( cd "build-ff-$ABI"
    PKG_CONFIG_PATH="$X/lib/pkgconfig" "../ffmpeg-$FFMPEG_VERSION/configure" \
      --prefix="$F" --target-os=android --arch="$ARCH" --cpu="$CPU" --enable-cross-compile \
      --cc="$CC" --cxx="$CC++" --ld="$CC" \
      --ar="$TC/bin/llvm-ar" --ranlib="$TC/bin/llvm-ranlib" --nm="$TC/bin/llvm-nm" --strip="$TC/bin/llvm-strip" \
      --sysroot="$TC/sysroot" --pkg-config=pkg-config --pkg-config-flags=--static \
      --extra-cflags="-I$X/include -O2" --extra-ldflags="-L$X/lib" \
      --enable-shared --disable-static --enable-pic --enable-gpl --enable-libx264 \
      --disable-doc --disable-ffplay --disable-debug --disable-avdevice --disable-devices \
      --disable-jni --disable-mediacodec --disable-vulkan --disable-hwaccels \
      --disable-encoders --enable-encoder=libx264,aac,mjpeg,png,srt,subrip,webvtt,ass,ssa,mov_text \
      --disable-muxers --enable-muxer=mp4,mov,ipod,matroska,mpegts,image2,image2pipe,mjpeg,srt,webvtt,ass,null \
      --disable-protocols --enable-protocol=file,pipe,http,tcp
    make -j"$JOBS" && make install )

  mkdir -p "$OUT/$ABI"
  for lib in "$F"/lib/lib*.so; do cp -L "$lib" "$OUT/$ABI/"; done
  cp "$F/bin/ffmpeg" "$OUT/$ABI/libffmpeg.so"
  cp "$F/bin/ffprobe" "$OUT/$ABI/libffprobe.so"
  "$TC/bin/llvm-strip" --strip-unneeded "$OUT/$ABI"/*.so
  echo "-- $ABI needs:"; "$TC/bin/llvm-readelf" -d "$OUT/$ABI/libffmpeg.so" | grep NEEDED
  ls -la "$OUT/$ABI"
done

cp "ffmpeg-$FFMPEG_VERSION/COPYING.GPLv3" "$OUT/COPYING.GPLv3"
cat > "$OUT/BUILDINFO.txt" <<INFO
FFmpeg $FFMPEG_VERSION, https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz (signature checked, key $FFMPEG_KEY_FPR)
x264 stable, https://code.videolan.org/videolan/x264 commit $X264_COMMIT
Android NDK $(basename "$NDK"), API $API, ABIs arm64-v8a armeabi-v7a
Built with --enable-gpl --enable-libx264. License: GPL (see COPYING.GPLv3). Source: the URLs above.
INFO

cd "$OUT"
zip -r -9 "$ROOT/ffmpeg-android-$FFMPEG_VERSION.zip" .
cd "$ROOT"
sha256sum "ffmpeg-android-$FFMPEG_VERSION.zip" | tee "ffmpeg-android-$FFMPEG_VERSION.zip.sha256"
