#!/bin/bash
# Uso: build.sh <turnip|osmesa|kopper> <versao-do-mesa> <abi>
# Fontes ficam em /src (volume), saida em /out/<alvo>/<abi>/
set -euo pipefail
TARGET=$1; VER=$2; ABI=$3
API=26
case $ABI in
  arm64-v8a)   TRIPLE=aarch64-linux-android;   CPU_FAMILY=aarch64; CPU=armv8 ;;
  armeabi-v7a) TRIPLE=armv7a-linux-androideabi; CPU_FAMILY=arm;    CPU=armv7 ;;
  x86_64)      TRIPLE=x86_64-linux-android;    CPU_FAMILY=x86_64;  CPU=x86_64 ;;
  x86)         TRIPLE=i686-linux-android;      CPU_FAMILY=x86;     CPU=i686 ;;
  *) echo "ABI desconhecida: $ABI"; exit 1 ;;
esac
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64

mkdir -p /src && cd /src
# O Kopper mexe em EGL/dri/zink: fica numa cópia própria do código (o Turnip usa mesa-$VER sem esses patches)
SRC=mesa-$VER
[ "$TARGET" = kopper ] && SRC=mesa-$VER-kopper
if [ ! -d $SRC ]; then
  [ -f mesa-$VER.tar.xz ] || curl -fsSL -o mesa-$VER.tar.xz https://archive.mesa3d.org/mesa-$VER.tar.xz
  mkdir $SRC && tar xf mesa-$VER.tar.xz -C $SRC --strip-components=1
  if [ -f /patches/$TARGET-$VER.sh ]; then (cd $SRC && bash /patches/$TARGET-$VER.sh); fi
fi
cd $SRC

CROSS=/tmp/cross-$ABI.txt
cat > $CROSS <<EOF
[binaries]
ar = '$TC/bin/llvm-ar'
c = ['ccache_unused_placeholder']
cpp = ['ccache_unused_placeholder']
c_ld = 'lld'
cpp_ld = 'lld'
strip = '$TC/bin/llvm-strip'
pkg-config = ['/usr/bin/false']

[host_machine]
system = 'android'
cpu_family = '$CPU_FAMILY'
cpu = '$CPU'
endian = 'little'
EOF
sed -i "s#c = \['ccache_unused_placeholder'\]#c = ['$TC/bin/${TRIPLE}${API}-clang']#; s#cpp = \['ccache_unused_placeholder'\]#cpp = ['$TC/bin/${TRIPLE}${API}-clang++', '-static-libstdc++']#" $CROSS

BUILD=build-$TARGET-$ABI
rm -rf $BUILD
COMMON=(-Dbuildtype=release -Db_ndebug=true -Dstrip=true -Dllvm=disabled -Dzstd=disabled -Dxmlconfig=disabled
        -Dglx=disabled -Dgbm=disabled -Dgles1=disabled -Dvalgrind=disabled -Dlibunwind=disabled -Dlmsensors=disabled
        -Dplatform-sdk-version=$API)
CPPARGS="-Wno-c++11-narrowing"
# o OSMesa não usa -Dplatforms=android, mas o Zink inclui headers do Vulkan do Android: usa só os headers stub
[ "$TARGET" = osmesa ] && STUBINC="-I/src/$SRC/include/android_stub" || STUBINC=""
COMMON+=(-Dc_args="$STUBINC" -Dcpp_args="$CPPARGS $STUBINC" "-Dc_link_args=-llog -Wl,--build-id=sha1" "-Dcpp_link_args=-llog -Wl,--build-id=sha1")

if [ "$TARGET" = turnip ]; then
  meson setup $BUILD --cross-file $CROSS "${COMMON[@]}" \
    -Dplatforms=android -Dandroid-stub=true -Dandroid-strict=false -Degl=disabled -Dgles2=disabled -Dopengl=false \
    -Dgallium-drivers= -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl -Dvulkan-beta=true
  ninja -C $BUILD src/freedreno/vulkan/libvulkan_freedreno.so
  mkdir -p /out/turnip/$ABI && cp $BUILD/src/freedreno/vulkan/libvulkan_freedreno.so /out/turnip/$ABI/
elif [ "$TARGET" = kopper ]; then
  # Kopper Zink: EGL do Mesa (libEGL_mesa26.so) + Zink (libgallium_dri.so) na plataforma Android. O aparelho não tem
  # DRM (KGSL): o libdrm do subprojeto entra estático só para compilar.
  meson setup $BUILD --cross-file $CROSS "${COMMON[@]}" \
    -Dplatforms=android -Dandroid-stub=true -Dandroid-strict=false -Degl=enabled -Degl-lib-suffix=_mesa26 \
    -Dgles2=enabled -Dopengl=true -Dglvnd=disabled -Dxlib-lease=disabled \
    -Dgallium-drivers=zink -Dvulkan-drivers= -Dallow-fallback-for=libdrm -Dlibdrm:default_library=static
  ninja -C $BUILD
  mkdir -p /out/kopper/$ABI
  find $BUILD \( -name 'libEGL_mesa26.so' -o -name 'libgallium_mesa26.so' -o -name 'libglapi_mesa26.so' \) -exec cp {} /out/kopper/$ABI/ \;
else
  meson setup $BUILD --cross-file $CROSS "${COMMON[@]}" \
    -Dplatforms= -Degl=disabled -Dgles2=disabled -Dopengl=true -Dosmesa=true \
    -Dgallium-drivers=zink,softpipe -Dvulkan-drivers= -Dshared-glapi=disabled
  ninja -C $BUILD
  mkdir -p /out/osmesa/$ABI && cp $BUILD/src/gallium/targets/osmesa/libOSMesa.so* /out/osmesa/$ABI/ 2>/dev/null || find $BUILD -name 'libOSMesa.so*' -exec cp {} /out/osmesa/$ABI/ \;
fi
echo "DONE $TARGET $VER $ABI"
