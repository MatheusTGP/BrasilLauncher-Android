#!/usr/bin/env bash
# Compila o LTW ("Large Thin Wrapper", https://github.com/MojoLauncher/LTW, LGPL-3.0) para as 4 ABIs do app e copia
# as bibliotecas para BrasilLauncher/src/main/jniLibs/<abi>/libltw.so. Sem elas o renderizador LTW não aparece no launcher.
#
# Pré-requisitos: git, Android SDK com NDK e CMake (cmake 3.22+ com ninja). Rode no Git Bash (Windows) ou no Linux/macOS:
#   ANDROID_SDK_ROOT=... NDK_VERSION=25.2.9519653 CMAKE_VERSION=3.22.1 bash BrasilLauncher/tools/ltw/build_ltw.sh
#
# O LTW é código de terceiros: confira o repositório antes de compilar. Para travar numa versão, defina LTW_REF.
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}}"
NDK_VERSION="${NDK_VERSION:-25.2.9519653}"
CMAKE_VERSION="${CMAKE_VERSION:-3.22.1}"
LTW_REF="${LTW_REF:-master}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
WORK="${TMPDIR:-/tmp}/ltw-build"
NDK="$SDK/ndk/$NDK_VERSION"
CMAKE_BIN="$SDK/cmake/$CMAKE_VERSION/bin"

[ -d "$NDK" ] || { echo "NDK não encontrado em $NDK"; exit 1; }
[ -d "$CMAKE_BIN" ] || { echo "CMake não encontrado em $CMAKE_BIN"; exit 1; }

rm -rf "$WORK" && mkdir -p "$WORK"
git clone --depth 1 --branch "$LTW_REF" https://github.com/MojoLauncher/LTW "$WORK/src" 2>/dev/null || git clone https://github.com/MojoLauncher/LTW "$WORK/src"
echo "LTW em $(git -C "$WORK/src" rev-parse --short HEAD)"
SRC="$WORK/src/ltw/src/main/tinywrapper"

for abi in arm64-v8a armeabi-v7a x86_64 x86; do
  echo "=== $abi"
  "$CMAKE_BIN/cmake" -S "$SRC" -B "$WORK/$abi" -G Ninja -DCMAKE_MAKE_PROGRAM="$(ls "$CMAKE_BIN"/ninja* | head -1)" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-26 \
    -DCMAKE_BUILD_TYPE=Release
  "$CMAKE_BIN/cmake" --build "$WORK/$abi"
  mkdir -p "$ROOT/BrasilLauncher/src/main/jniLibs/$abi"
  cp "$WORK/$abi/libltw.so" "$ROOT/BrasilLauncher/src/main/jniLibs/$abi/libltw.so"
done
echo "Pronto: libltw.so copiada para BrasilLauncher/src/main/jniLibs/<abi>/"
