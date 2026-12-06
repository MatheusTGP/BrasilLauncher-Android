#!/bin/bash
# Patch do Pojav/BrasilLauncher para o Zink: o launcher já abre o Vulkan (Turnip ou o do sistema) e passa o
# handle do dlopen em VULKAN_PTR (hexadecimal). Sem isto o Zink abriria o libvulkan.so do sistema por conta própria.
set -euo pipefail
python3 - <<'PY'
import re, sys
p = 'src/gallium/drivers/zink/zink_screen.c'
t = open(p).read()
old_open = "   screen->loader_lib = util_dl_open(VK_LIBNAME);\n"
new_open = """#ifdef __ANDROID__
   const char *vulkan_ptr = getenv("VULKAN_PTR");
   if (vulkan_ptr && *vulkan_ptr) {
      screen->loader_lib = (void *)(uintptr_t)strtoull(vulkan_ptr, NULL, 16);
      screen->loader_lib_external = true;
   } else
#endif
   screen->loader_lib = util_dl_open(VK_LIBNAME);
"""
assert t.count(old_open) == 1, 'loader open not found'
t = t.replace(old_open, new_open)
old_close = "   if (screen->loader_lib)\n      util_dl_close(screen->loader_lib);\n"
assert t.count(old_close) == 1, 'loader close not found'
t = t.replace(old_close, "   if (screen->loader_lib && !screen->loader_lib_external)\n      util_dl_close(screen->loader_lib);\n")
open(p, 'w').write(t)

p = 'src/gallium/drivers/zink/zink_types.h'
t = open(p).read()
m = re.search(r'\n(\s*)struct util_dl_library \*loader_lib;\n', t)
assert m, 'loader_lib field not found'
t = t[:m.end()] + m.group(1) + 'bool loader_lib_external;\n' + t[m.end():]
open(p, 'w').write(t)
print('patched zink VULKAN_PTR')
PY
# Sem -Dplatforms=android não há libcutils: desliga o atrace (o OSMesa antigo do launcher também não usa)
sed -i 's/^#elif DETECT_OS_ANDROID \&\& !defined(__cplusplus)$/#elif DETECT_OS_ANDROID \&\& !defined(__cplusplus) \&\& defined(MESA_USE_ATRACE)/' src/util/perf/cpu_trace.h
grep -q "defined(MESA_USE_ATRACE)" src/util/perf/cpu_trace.h
echo "patched cpu_trace atrace"
# os_misc.c: troca as APIs do AOSP (log/log.h, cutils/properties.h) pelas equivalentes públicas do NDK
f=src/util/os_misc.c
sed -i 's|^#  include <log/log.h>$|#  include <android/log.h>|' $f
sed -i 's|^#  include <cutils/properties.h>$|#  include <sys/system_properties.h>\n#  ifndef PROPERTY_VALUE_MAX\n#    define PROPERTY_VALUE_MAX PROP_VALUE_MAX\n#  endif|' $f
sed -i 's|LOG_PRI(ANDROID_LOG_ERROR, LOG_TAG, "%s", message);|__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", message);|' $f
sed -i 's|property_get(full_key, os_android_option_value, NULL)|__system_property_get(full_key, os_android_option_value)|' $f
grep -q "__system_property_get(full_key" $f && grep -q "android/log.h" $f
echo "patched os_misc"
sed -i 's|^#    define PROPERTY_VALUE_MAX PROP_VALUE_MAX$|#    define PROPERTY_VALUE_MAX PROP_VALUE_MAX\n#    define PROPERTY_KEY_MAX PROP_NAME_MAX|' src/util/os_misc.c
grep -q "define PROPERTY_KEY_MAX" src/util/os_misc.c
echo "patched PROPERTY_KEY_MAX"
# O alvo OSMesa só liga o softpipe/llvmpipe: liga também o Zink (GALLIUM_DRIVER=zink escolhe ele em tempo de execução)
f=src/gallium/targets/osmesa/meson.build
sed -i 's|dep_ws2_32, dep_thread, dep_clock, dep_unwind, driver_swrast, idep_mesautil,|dep_ws2_32, dep_thread, dep_clock, dep_unwind, driver_swrast, driver_zink, idep_mesautil,|' $f
grep -q "driver_zink, idep_mesautil" $f
h=src/gallium/auxiliary/target-helpers/inline_sw_helper.h
grep -q "zink_public.h" $h || sed -i 's|^#ifdef GALLIUM_VIRGL$|#ifdef GALLIUM_ZINK\n#include "zink/zink_public.h"\n#endif\n\n#ifdef GALLIUM_VIRGL|' $h
echo "patched osmesa zink link"
# O Zink usa as opções do driconf (xmlconfig): liga a biblioteca no alvo OSMesa
f=src/gallium/targets/osmesa/meson.build
sed -i 's|driver_zink, idep_mesautil,|driver_zink, idep_xmlconfig, idep_mesautil,|' $f
grep -q "idep_xmlconfig, idep_mesautil" $f
echo "patched osmesa xmlconfig"
# x86_64 Android: o despacho em assembly do glapi espera uma variável TLS que não existe no Android; usa o caminho em C
python3 - <<'PY'
p = 'meson.build'
t = open(p).read()
old = "elif host_machine.cpu_family() == 'x86_64'\n  if system_has_kms_drm\n"
new = "elif host_machine.cpu_family() == 'x86_64'\n  if system_has_kms_drm and host_machine.system() != 'android'\n"
if old in t:
    t = t.replace(old, new); open(p, 'w').write(t)
assert new in open(p).read()
print('patched x86_64 asm')
PY
# Se o Zink não conseguir criar a tela (driver Vulkan sem o que ele exige), o OSMesa usava a tela NULL e o jogo
# caía com SIGSEGV dentro do st_api_create_context. Agora OSMesaCreateContext devolve NULL e o launcher mostra o erro.
f=src/gallium/frontends/osmesa/osmesa.c
grep -q "BrasilLauncher: no screen" $f || sed -i 's|^   osmesa->st = st_api_create_context(get_st_manager(),$|   if (!get_st_manager() \|\| !get_st_manager()->screen) { /* BrasilLauncher: no screen */\n      fprintf(stderr, "OSMesa: o driver Gallium (Zink) nao criou a tela%c", 10);\n      FREE(osmesa);\n      return NULL;\n   }\n   osmesa->st = st_api_create_context(get_st_manager(),|' $f
grep -q "BrasilLauncher: no screen" $f
echo "patched osmesa null screen"
# Cache de shaders em disco: no Mesa 25 o disk_cache_enabled() devolve false sempre no Android (lá quem guarda é o
# EGL do sistema). O launcher não passa pelo EGL do sistema, então todo shader era compilado de novo a cada abertura.
# Troca pela regra do Mesa 26: desligado por padrão no Android, ligado com MESA_SHADER_CACHE_DISABLE=false.
f=src/util/disk_cache_os.c
grep -q "BrasilLauncher: android cache" $f || python3 - <<'PY'
p = 'src/util/disk_cache_os.c'
t = open(p).read()
old = "   if (DETECT_OS_ANDROID)\n      return false;\n"
new = ("   /* BrasilLauncher: android cache */\n"
       "   if (DETECT_OS_ANDROID && debug_get_bool_option(\"MESA_SHADER_CACHE_DISABLE\", true))\n"
       "      return false;\n")
assert t.count(old) == 1, 'android disk cache check not found'
open(p, 'w').write(t.replace(old, new))
PY
grep -q "BrasilLauncher: android cache" $f
echo "patched android disk cache"
