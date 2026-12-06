# NDK_TOOLCHAIN_VERSION := 4.9
APP_PLATFORM := android-21
APP_STL := system
# APP_ABI := armeabi-v7a arm64-v8a x86 x86_64

# Páginas de 16 KB (Android 15+): alinha os segmentos das bibliotecas que o próprio projeto compila.
# As bibliotecas prontas (jniLibs, .aar) vêm alinhadas pelos seus autores; veja tools/check16kb/check_elf16k.js.
APP_LDFLAGS += -Wl,-z,max-page-size=16384
