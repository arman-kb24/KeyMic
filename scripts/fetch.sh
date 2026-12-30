#!/usr/bin/env bash
# The engine's source and the models inside the app, each pinned: a commit for the source, a sha256 for every file.
set -euo pipefail
cd "$(dirname "$0")/.."
COMMIT=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
A=android/app/src/main/assets
BASE=$(sed -E 's/.*"base":"([^"]+)".*/\1/' $A/packs.json)
get() { [ -f "$A/$2" ] || curl -fsSL --retry 5 -o "$A/$2" "$BASE$1"; echo "$3  $A/$2" | sha256sum -c -; }
get en-ru-uk.tzf.gz en-ru-uk.tzf.bin 5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53
get silero_vad.onnx.gz silero_vad.onnx.bin 4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13
get tinylid.bin.gz tinylid.bin.bin 40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876
if [ ! -d vendor/tinyasr/src ]; then
  git clone --quiet --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr vendor/tinyasr
  git -C vendor/tinyasr sparse-checkout set --no-cone /src/ /include/ /Cargo.toml /LICENSE
  git -C vendor/tinyasr checkout --quiet $COMMIT
  git -C vendor/tinyasr apply ../../patches/keymic.patch      # our small changes: a hearing that leans toward English, how sure a language is, and words that stay
fi
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to NDK r27}"
BIN=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$BIN/aarch64-linux-android33-clang
(cd vendor/tinyasr && cargo build --release --features c-api --lib --target aarch64-linux-android)
mkdir -p android/app/src/main/jniLibs/arm64-v8a
"$BIN/aarch64-linux-android33-clang" -shared -fPIC -O2 -Wall -s -I vendor/tinyasr/include android/app/src/main/cpp/keymic.c \
  vendor/tinyasr/target/aarch64-linux-android/release/libtinyasr.a -Wl,-z,max-page-size=16384 -Wl,--no-undefined -Wl,--gc-sections -Wl,--exclude-libs,ALL \
  -lm -ldl -llog -o android/app/src/main/jniLibs/arm64-v8a/libkeymic.so
