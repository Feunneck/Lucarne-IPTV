#!/bin/bash
# Construit Vendor/SonLucarne.xcframework : seulement les décodeurs de son utiles à Lucarne, sous licence LGPL.
set -euo pipefail
COMMIT=db69d06eeeab4f46da15030a80d539efb4503ca8 # n7.1.1
ICI=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d); cd "$T"
git init -q src; cd src; git fetch -q --depth 1 https://github.com/FFmpeg/FFmpeg "$COMMIT"; git checkout -q FETCH_HEAD; cd ..
faire() { # nom, sdk, cible
  mkdir "$1"; cd "$1"; local s; s=$(xcrun --sdk "$2" --show-sdk-path)
  ../src/configure --prefix="$PWD/fini" --enable-cross-compile --target-os=darwin --arch="${3%%-*}" --disable-x86asm --cc="xcrun -sdk $2 clang" --sysroot="$s" \
    --extra-cflags="-target $3 -Os -fno-common" --extra-ldflags="-target $3" --disable-everything --disable-programs --disable-doc --disable-network --disable-autodetect --disable-debug --disable-avformat --disable-avfilter --disable-avdevice --disable-swscale --disable-postproc \
    --enable-static --disable-shared --enable-pic --enable-small --enable-encoder=aac --enable-decoder=ac3,eac3,dca,truehd,mp3float,mp2float,flac,opus,vorbis > ../"$1".txt || { tail -30 ../"$1".txt ffbuild/config.log; exit 1; }
  make -j"$(sysctl -n hw.ncpu)" install >> ../"$1".txt 2>&1 || { tail -30 ../"$1".txt; exit 1; }
  # VLC contient déjà un autre FFmpeg : ici, seules les fonctions lucarne_* restent visibles.
  xcrun -sdk "$2" clang -target "$3" -isysroot "$s" -Os -c -Ifini/include "$ICI/Decodeur/lucarne_son.c" -o lucarne_son.o
  xcrun -sdk "$2" clang -target "$3" -isysroot "$s" -nostdlib -r -Wl,-exported_symbol,'_lucarne_*' -o son.o lucarne_son.o fini/lib/libavcodec.a fini/lib/libswresample.a fini/lib/libavutil.a
  nm -gU son.o | grep -v ' _lucarne_' && { echo "symboles visibles en trop"; exit 1; }
  libtool -static -o libSonLucarne.a son.o; cd ..
}
faire iphone iphoneos arm64-apple-ios18.0
faire simulateur iphonesimulator arm64-apple-ios18.0-simulator
faire simulateur-intel iphonesimulator x86_64-apple-ios18.0-simulator
lipo -create simulateur/libSonLucarne.a simulateur-intel/libSonLucarne.a -output deux.a && mv deux.a simulateur/libSonLucarne.a
rm -rf "$ICI/Vendor/SonLucarne.xcframework"; mkdir -p "$ICI/Vendor"
mkdir entetes; cp "$ICI/Decodeur/lucarne_son.h" entetes/
xcodebuild -create-xcframework -library iphone/libSonLucarne.a -headers entetes -library simulateur/libSonLucarne.a -headers entetes -output "$ICI/Vendor/SonLucarne.xcframework"
rm -rf "$T"
