#!/bin/bash
# Builds the bundled FFmpeg (eac3/ac3 decoders only, release/6.0) and the vendored Media3 JNI
# glue into app/src/main/jniLibs/<abi>/libffmpegJNI.so for the two ARM ABIs.
#
# Run by the buildFfmpegJni Gradle task before packaging. Skipped when already built, and
# skipped quietly when there is no Android SDK to build against (a plain JVM compile then
# simply ships without the FFmpeg renderer, which the player only uses when available).
set -eu
cd "$(dirname "$0")/../../../.."
FF="$PWD/src/main/cpp/ffmpeg/jni"
if [ -f "src/main/jniLibs/arm64-v8a/libffmpegJNI.so" ] && [ -f "src/main/jniLibs/armeabi-v7a/libffmpegJNI.so" ]; then
    echo "build-ffmpeg-jni: already built, skipping"
    exit 0
fi
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
    echo "build-ffmpeg-jni: no Android SDK found, skipping (FFmpeg renderer stays unavailable)"
    exit 0
fi
NDK_PATH="$(ls -d "$SDK"/ndk/*/ 2>/dev/null | sort -V | tail -1)"
NDK_PATH="${NDK_PATH%/}"
if [ -z "$NDK_PATH" ] || [ ! -d "$NDK_PATH/toolchains" ]; then
    NDK_VER="27.2.12479018"
    echo "build-ffmpeg-jni: installing NDK $NDK_VER"
    yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null || true
    "$SDK/cmdline-tools/latest/bin/sdkmanager" "ndk;$NDK_VER"
    NDK_PATH="$SDK/ndk/$NDK_VER"
fi
echo "build-ffmpeg-jni: using $NDK_PATH"
if [ ! -d "$FF/ffmpeg" ]; then
    echo "build-ffmpeg-jni: cloning FFmpeg release/6.0"
    git clone --depth 1 --branch release/6.0 https://github.com/FFmpeg/FFmpeg "$FF/ffmpeg"
fi
bash "$FF/build_ffmpeg.sh" "$PWD/src/main/cpp/ffmpeg" "$NDK_PATH" linux-x86_64 26 eac3 ac3
for abi in arm64-v8a armeabi-v7a; do
    case "$abi" in
        arm64-v8a)   TC=aarch64-linux-android26-clang++ ;;
        armeabi-v7a) TC=armv7a-linux-androideabi26-clang++ ;;
    esac
    mkdir -p "src/main/jniLibs/$abi"
    EXTRA=""
    if [ "$abi" = "arm64-v8a" ]; then EXTRA="-Wl,-Bsymbolic"; fi
    "$NDK_PATH/toolchains/llvm/prebuilt/linux-x86_64/bin/$TC" \
        -shared -fPIC -O2 -std=c++11 -static-libstdc++ \
        -I"$FF/ffmpeg" \
        "$FF/ffmpeg_jni.cc" \
        -o "src/main/jniLibs/$abi/libffmpegJNI.so" \
        "$FF/ffmpeg/android-libs/$abi/libavcodec.a" \
        "$FF/ffmpeg/android-libs/$abi/libswresample.a" \
        "$FF/ffmpeg/android-libs/$abi/libavutil.a" \
        -Wl,-z,max-page-size=16384 $EXTRA \
        -llog -landroid -lm -ldl
done
echo "build-ffmpeg-jni: done"
