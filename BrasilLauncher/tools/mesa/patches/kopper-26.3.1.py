#!/usr/bin/env python3
# Kopper (Zink apresentando direto por um swapchain Vulkan) no Android, portado para o Mesa 26.3.
#
# O Mesa oficial não tem isso: o platform_android.c só abre o Zink pelo caminho "swrast" (copia cada quadro pela CPU)
# e o próprio egl_dri2.c diz "Kopper won't work on Android without extra platform level support". O Kopper Zink do
# Amethyst/Zalith é o Mesa 23.0.4 com 14 commits do Swung0x48 (gitlab.freedesktop.org/Swung0x48/mesa, até 9ea0decb)
# que fazem esse suporte. Aqui está a mesma ideia escrita para a estrutura do 26.3:
#   1. zink: tipo KOPPER_ANDROID e criação da superfície com vkCreateAndroidSurfaceKHR (VK_KHR_android_surface);
#   2. dri: compila o kopper.c também no Android (antes ia o kopper_stubs.c);
#   3. EGL Android: com MESA_LOADER_DRIVER_OVERRIDE=zink e sem dispositivo DRM (MESA_ANDROID_NO_KMS_SWRAST=1, o caso
#      do Adreno com KGSL), abre o Zink com o loader do Kopper, que entrega a ANativeWindow para o Vulkan;
#   4. EGL: aceita a API OpenGL (desktop) no Android, que o Minecraft usa;
#   5. zink: VULKAN_PTR (o Vulkan/Turnip que o launcher já abriu), igual ao OSMesa do VulkanZink.
import re
import sys


def patch(path, old, new, count=1):
    text = open(path).read()
    if new in text:
        return  # já aplicado
    if text.count(old) != count:
        sys.exit(f'{path}: trecho esperado {count}x, achado {text.count(old)}x:\n{old[:200]}')
    open(path, 'w').write(text.replace(old, new))


# ---------- 1. zink: superfície Android no Kopper ----------
h = 'src/gallium/drivers/zink/zink_kopper.h'
patch(h, '   KOPPER_WIN32\n};', '   KOPPER_WIN32,\n   KOPPER_ANDROID\n};')

py = 'src/gallium/drivers/zink/zink_instance.py'
patch(py, '    Extension("VK_KHR_win32_surface"),\n',
      '    Extension("VK_KHR_win32_surface"),\n    Extension("VK_KHR_android_surface"),\n')

k = 'src/gallium/drivers/zink/zink_kopper.c'
WIN32_TYPE = '''   case VK_STRUCTURE_TYPE_WIN32_SURFACE_CREATE_INFO_KHR:
      cdt->type = KOPPER_WIN32;
      break;
#endif
'''
patch(k, WIN32_TYPE, WIN32_TYPE + '''#ifdef VK_USE_PLATFORM_ANDROID_KHR
   case VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR:
      cdt->type = KOPPER_ANDROID;
      break;
#endif
''')
WIN32_SURFACE = '''      error = VKSCR(CreateWin32SurfaceKHR)(screen->instance, win32, NULL, &surface);
      break;
   }
#endif
'''
patch(k, WIN32_SURFACE, WIN32_SURFACE + '''#ifdef VK_USE_PLATFORM_ANDROID_KHR
   case VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR: {
      VkAndroidSurfaceCreateInfoKHR *asci = (VkAndroidSurfaceCreateInfoKHR *)&cdt->info.bos;
      error = VKSCR(CreateAndroidSurfaceKHR)(screen->instance, asci, NULL, &surface);
      break;
   }
#endif
''')
WIN32_FIND = '''      he = _mesa_hash_table_search(&screen->dts, win32->hwnd);
      break;
   }
#endif
'''
patch(k, WIN32_FIND, WIN32_FIND + '''#ifdef VK_USE_PLATFORM_ANDROID_KHR
   case KOPPER_ANDROID: {
      VkAndroidSurfaceCreateInfoKHR *asci = (VkAndroidSurfaceCreateInfoKHR *)&cdt->info.bos;
      he = _mesa_hash_table_search(&screen->dts, asci->window);
      break;
   }
#endif
''')
WIN32_INSERT = '''      _mesa_hash_table_insert(&screen->dts, win32->hwnd, cdt);
      break;
   }
#endif
'''
patch(k, WIN32_INSERT, WIN32_INSERT + '''#ifdef VK_USE_PLATFORM_ANDROID_KHR
   case KOPPER_ANDROID: {
      VkAndroidSurfaceCreateInfoKHR *asci = (VkAndroidSurfaceCreateInfoKHR *)&cdt->info.bos;
      _mesa_hash_table_insert(&screen->dts, asci->window, cdt);
      break;
   }
#endif
''')
# Android, como X11 e Win32: o swapchain tem o tamanho atual da janela; a tabela de janelas é por ponteiro
patch(k, '   case KOPPER_X11:\n   case KOPPER_WIN32:\n      /* With Xcb',
      '   case KOPPER_X11:\n   case KOPPER_WIN32:\n   case KOPPER_ANDROID:\n      /* With Xcb')
patch(k, '         case KOPPER_WAYLAND:\n         case KOPPER_WIN32:\n            _mesa_hash_table_init',
      '         case KOPPER_WAYLAND:\n         case KOPPER_WIN32:\n         case KOPPER_ANDROID:\n            _mesa_hash_table_init')

# ---------- 2. dri: kopper.c no Android ----------
patch('src/gallium/frontends/dri/meson.build',
      'if with_gallium_zink and not with_platform_android\n',
      'if with_gallium_zink\n')

# ---------- 4. EGL: OpenGL (desktop) no Android ----------
patch('src/egl/main/eglcurrent.h', '#if HAVE_OPENGL && !DETECT_OS_ANDROID\n', '#if HAVE_OPENGL\n')

# ---------- 3. EGL Android com Kopper ----------
patch('src/egl/drivers/dri2/egl_dri2.c',
      ' &&\n                      !debug_get_bool_option("LIBGL_KOPPER_DISABLE", false) && disp->Platform != _EGL_PLATFORM_ANDROID;',
      ' &&\n                      !debug_get_bool_option("LIBGL_KOPPER_DISABLE", false);')

a = 'src/egl/drivers/dri2/platform_android.c'
patch(a, '#include "dri_util.h"\n',
      '#include "dri_util.h"\n#include "kopper_interface.h"\n#include <vulkan/vulkan_core.h>\n#include <vulkan/vulkan_android.h>\n')

# O loader do Kopper pede a janela durante dri2_create_drawable (SetSurfaceCreateInfo): guarda antes
patch(a, '''   if (!dri2_create_drawable(dri2_dpy, config, dri2_surf, dri2_surf))
      goto cleanup_surface;

   if (window) {''', '''   if (dri2_dpy->kopper && window)
      dri2_surf->window = window;

   if (!dri2_create_drawable(dri2_dpy, config, dri2_surf, dri2_surf))
      goto cleanup_surface;

   if (window) {''')

patch(a, '''   struct dri2_egl_surface *dri2_surf = dri2_egl_surface(surf);
   struct ANativeWindow *window = dri2_surf->window;

   if (ANativeWindow_setSwapInterval(window, interval))
      return EGL_FALSE;
''', '''   struct dri2_egl_display *dri2_dpy = dri2_egl_display(disp);
   struct dri2_egl_surface *dri2_surf = dri2_egl_surface(surf);
   struct ANativeWindow *window = dri2_surf->window;

   if (dri2_dpy->kopper) {
      /* o swapchain do Kopper (Vulkan) controla a sincronia: FIFO com intervalo, IMMEDIATE/MAILBOX sem */
      kopperSetSwapInterval(dri2_surf->dri_drawable, interval);
   } else if (ANativeWindow_setSwapInterval(window, interval))
      return EGL_FALSE;
''')

KOPPER_FUNCS = '''
/* ---------- Kopper (BrasilLauncher): o Zink apresenta direto num swapchain Vulkan da ANativeWindow ---------- */

static EGLBoolean
droid_kopper_swap_buffers(_EGLDisplay *disp, _EGLSurface *draw,
                          const EGLint *rects, EGLint n_rects)
{
   struct dri2_egl_surface *dri2_surf = dri2_egl_surface(draw);

   kopperSwapBuffers(dri2_surf->dri_drawable,
                     __DRI2_FLUSH_CONTEXT | __DRI2_FLUSH_INVALIDATE_ANCILLARY,
                     n_rects, rects);
   return EGL_TRUE;
}

static EGLint
droid_kopper_query_buffer_age(_EGLDisplay *disp, _EGLSurface *surface)
{
   struct dri2_egl_surface *dri2_surf = dri2_egl_surface(surface);

   return kopperQueryBufferAge(dri2_surf->dri_drawable);
}

static const struct dri2_egl_display_vtbl droid_display_kopper_vtbl = {
   .authenticate = NULL,
   .create_window_surface = droid_create_window_surface,
   .create_pbuffer_surface = droid_create_pbuffer_surface,
   .destroy_surface = droid_destroy_surface,
   .create_image = droid_create_image_khr,
   .swap_buffers = droid_kopper_swap_buffers,
   .swap_interval = droid_swap_interval,
   .query_buffer_age = droid_kopper_query_buffer_age,
   .query_surface = droid_query_surface,
};

static_assert(sizeof(struct kopper_vk_surface_create_storage) >=
                 sizeof(VkAndroidSurfaceCreateInfoKHR),
              "");

static void
droid_kopper_set_surface_create_info(void *_draw, struct kopper_loader_info *out)
{
   struct dri2_egl_surface *dri2_surf = _draw;
   VkAndroidSurfaceCreateInfoKHR *asci = (VkAndroidSurfaceCreateInfoKHR *)&out->bos;

   asci->sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
   asci->pNext = NULL;
   asci->flags = 0;
   asci->window = dri2_surf->window;
   out->has_alpha = false;
   out->present_opaque = dri2_surf->base.PresentOpaque;
   out->compression = 0;
}

static void
droid_kopper_get_drawable_info(struct dri_drawable *draw, int *w, int *h,
                               void *loaderPrivate)
{
   struct dri2_egl_surface *dri2_surf = loaderPrivate;

   if (dri2_surf->base.Type == EGL_WINDOW_BIT && dri2_surf->window) {
      int width = 0, height = 0;
      ANativeWindow_query(dri2_surf->window, ANATIVEWINDOW_QUERY_DEFAULT_WIDTH, &width);
      ANativeWindow_query(dri2_surf->window, ANATIVEWINDOW_QUERY_DEFAULT_HEIGHT, &height);
      if (width > 0 && height > 0) {
         dri2_surf->base.Width = width;
         dri2_surf->base.Height = height;
      }
   }
   *w = dri2_surf->base.Width;
   *h = dri2_surf->base.Height;
}

static const __DRIkopperLoaderExtension droid_kopper_loader_extension = {
   .SetSurfaceCreateInfo = droid_kopper_set_surface_create_info,
   .GetDrawableInfo = droid_kopper_get_drawable_info,
   .getCapability = droid_get_capability,
};

static const struct dri_loader_funcs droid_kopper_loader_funcs = {
   .image_lookup = &image_lookup_extension,
   .kopper = &droid_kopper_loader_extension,
};

static EGLBoolean
droid_load_driver(_EGLDisplay *disp, bool swrast)'''
patch(a, '\nstatic EGLBoolean\ndroid_load_driver(_EGLDisplay *disp, bool swrast)', KOPPER_FUNCS)

# Sem dispositivo DRM (KGSL, MESA_ANDROID_NO_KMS_SWRAST=1) e com Zink pedido: Kopper em vez de swrast
patch(a, '''      dri2_dpy->driver_name = strdup("swrast");
      dri2_dpy->loader_funcs = &droid_swrast_image_loader_funcs;
      dri2_dpy->fd_render_gpu = -1;
      dri2_dpy->pure_swrast = true;
      dri2_detect_swrast_kopper(disp);
''', '''      if (disp->Options.Zink && !debug_get_bool_option("LIBGL_KOPPER_DISABLE", false)) {
         dri2_dpy->driver_name = strdup("zink");
         dri2_dpy->loader_funcs = &droid_kopper_loader_funcs;
      } else {
         dri2_dpy->driver_name = strdup("swrast");
         dri2_dpy->loader_funcs = &droid_swrast_image_loader_funcs;
      }
      dri2_dpy->fd_render_gpu = -1;
      dri2_dpy->pure_swrast = true;
      dri2_detect_swrast_kopper(disp);
''')
patch(a, '   dri2_dpy->vtbl = &droid_display_vtbl;\n',
      '   dri2_dpy->vtbl = dri2_dpy->kopper ? &droid_display_kopper_vtbl : &droid_display_vtbl;\n')

# ---------- 6. dri: variáveis TLS do glapi com TLS emulado ----------
# Compilando para a API 26, o NDK usa TLS emulado: _mesa_glapi_tls_* viram __emutls_v._mesa_glapi_tls_*. O script de
# símbolos do libgallium exportava só o nome normal (o lld recusava) e o libEGL não achava o emulado.
d = 'src/gallium/targets/dri/dri.sym.in'
text = open(d).read()
for v in ('_mesa_glapi_tls_Context', '_mesa_glapi_tls_Dispatch'):
    if f'__emutls_v.{v};' not in text:
        text = text.replace(f'                {v};\n', f'                __emutls_v.{v};\n')
open(d, 'w').write(text)

# ---------- 7. nomes próprios das bibliotecas ----------
# O Kopper Zink Legado (kopper-zink-release.aar) já põe um libglapi.so no app, e o libzink_dri.so dele tem o soname
# libgallium_dri.so: com os mesmos nomes as duas versões colidiriam no APK. O EGL já sai como libEGL_mesa26.so
# (-Degl-lib-suffix); aqui o Zink vira libgallium_mesa26.so e o glapi, libglapi_mesa26.so.
patch('src/gallium/targets/dri/meson.build', "  libgallium_name = 'gallium_dri'\n", "  libgallium_name = 'gallium_mesa26'\n")
patch('src/mesa/glapi/shared-glapi/meson.build', "  'glapi',\n", "  'glapi_mesa26',\n")

# ---------- 9. texture*Lod em qualquer estágio no GLSL de desktop ----------
# Pelo padrão, texture2DLod & cia. só existem no vertex shader do GLSL 1.10/1.20, a não ser que o shader declare
# ARB_shader_texture_lod. Os drivers de PC aceitam em qualquer estágio, e os shaders do OptiFine (BSL, Sildur's...)
# contam com isso: no Mesa o composite falhava ("no function with name 'texture2DLod'") e a tela ficava preta.
# A opção force_glsl_extensions_warn resolveria, mas liga todas as extensões e derrubava o linker (SIGSEGV em
# cross_validate_globals ao montar o shader de pós-processamento do próprio Minecraft).
patch('src/compiler/glsl/builtin_functions.cpp',
      '''   return state->stage == MESA_SHADER_VERTEX ||
          state->is_version(130, 300) ||
          state->ARB_shader_texture_lod_enable ||''',
      '''   return state->stage == MESA_SHADER_VERTEX ||
          state->is_version(130, 300) ||
          !state->es_shader || /* BrasilLauncher: como os drivers de PC */
          state->ARB_shader_texture_lod_enable ||''')

# ---------- 8. sem dependência do libhardware.so ----------
# O libhardware.so é biblioteca privada do Android: o app não pode carregá-lo, e como dependência direta do
# libEGL_mesa26.so o dlopen do EGL inteiro falhava. O u_gralloc só o usa para achar o módulo de gralloc; aqui o
# hw_get_module é procurado em tempo de execução (se o sistema deixar, funciona como antes; se não, o gralloc fica
# indisponível) e o Kopper (que apresenta pelo Vulkan e não usa gralloc) segue sem ele.
HW_SHIM = '''
/* BrasilLauncher: hw_get_module em tempo de execução (o app não pode depender do libhardware.so) */
#include <dlfcn.h>
static int
bl_hw_get_module(const char *id, const struct hw_module_t **module)
{
   static int (*real)(const char *, const struct hw_module_t **) = NULL;
   if (!real) {
      void *lib = dlopen("libhardware.so", RTLD_NOW | RTLD_LOCAL);
      if (lib)
         real = (int (*)(const char *, const struct hw_module_t **))dlsym(lib, "hw_get_module");
   }
   return real ? real(id, module) : -1;
}
#define hw_get_module bl_hw_get_module
'''
for g in ('src/util/u_gralloc/u_gralloc_cros_api.c', 'src/util/u_gralloc/u_gralloc_fallback.c',
          'src/util/u_gralloc/u_gralloc_libdrm.c', 'src/util/u_gralloc/u_gralloc_qcom.c'):
    text = open(g).read()
    if 'bl_hw_get_module' in text:
        continue
    includes = list(re.finditer(r'^#include .*$', text, re.M))
    if not includes:
        sys.exit(f'{g}: sem #include')
    end = includes[-1].end()
    text = text[:end] + '\n' + HW_SHIM + text[end:]
    open(g, 'w').write(text)

# O stub do libhardware continua linkado; com --as-needed ele sai da lista de dependências (nada mais o usa)
patch('src/egl/meson.build',
      '  link_args : [ld_args_bsymbolic, ld_args_gc_sections, link_args_for_egl],\n',
      "  link_args : [ld_args_bsymbolic, ld_args_gc_sections, link_args_for_egl, '-Wl,--as-needed'],\n")

patch(a, '''   dri2_dpy->gralloc = u_gralloc_create(U_GRALLOC_TYPE_AUTO);
   if (dri2_dpy->gralloc == NULL) {''', '''   dri2_dpy->gralloc = u_gralloc_create(U_GRALLOC_TYPE_AUTO);
   /* Kopper (Zink sem DRM) apresenta pelo Vulkan e não precisa de gralloc */
   if (dri2_dpy->gralloc == NULL &&
       !(disp->Options.Zink && debug_get_bool_option("MESA_ANDROID_NO_KMS_SWRAST", false))) {''')

# ---------- 5. zink: VULKAN_PTR ----------
s = 'src/gallium/drivers/zink/zink_screen.c'
patch(s, '   screen->loader_lib = util_dl_open(VK_LIBNAME);\n', '''#ifdef __ANDROID__
   const char *vulkan_ptr = getenv("VULKAN_PTR");
   if (vulkan_ptr && *vulkan_ptr) {
      screen->loader_lib = (void *)(uintptr_t)strtoull(vulkan_ptr, NULL, 16);
      screen->loader_lib_external = true;
   } else
#endif
   screen->loader_lib = util_dl_open(VK_LIBNAME);
''')
patch(s, '   if (screen->loader_lib)\n      util_dl_close(screen->loader_lib);\n',
      '   if (screen->loader_lib && !screen->loader_lib_external)\n      util_dl_close(screen->loader_lib);\n')
t = 'src/gallium/drivers/zink/zink_types.h'
text = open(t).read()
if 'loader_lib_external' not in text:
    m = re.search(r'\n(\s*)struct util_dl_library \*loader_lib;\n', text)
    if not m:
        sys.exit('zink_types.h: campo loader_lib não encontrado')
    text = text[:m.end()] + m.group(1) + 'bool loader_lib_external;\n' + text[m.end():]
    open(t, 'w').write(text)

print('kopper android aplicado')
