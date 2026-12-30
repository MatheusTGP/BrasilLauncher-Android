// Camada nativa do SDL para o Minecraft 26.x no Android.
//
// Portado do ZalithLauncher2 (sdl_hook.c / sdl_dlopen_hook.c), que por sua vez parte do Amethyst-Android.
// Resolve cinco coisas que o SDL no Android não faz sozinho:
//  1. Janela única: o RenderPearl (Minecraft 26.3) cria uma janela escondida de utilidade (com o contexto GL)
//     e depois outras; o SDL Android só aceita uma. As criações seguintes reaproveitam a primeira janela
//     (contagem de referências) e a janela real só é destruída quando a última referência é liberada.
//  2. EGL/ES: renderizadores móveis são OpenGL ES, mas o jogo inicializa o SDL em estilo desktop. O perfil é
//     forçado para ES antes de criar a janela e eglChooseConfig/eglCreateContext ganham tentativas de
//     compatibilidade quando o EGL do aparelho recusa os atributos.
//  3. Vulkan: o Minecraft exige que o SDL e o LWJGL usem o MESMO carregador Vulkan (compara
//     vkGetInstanceProcAddr). O carregador do launcher (Turnip) fica em um namespace privado (VULKAN_PTR);
//     aqui o SDL recebe esse mesmo handle.
//  4. Eventos: o foco do mouse do SDL pode ser perdido com o cursor virtual; a janela do evento cai para a
//     última janela válida (Android só tem uma).
//  5. OSMesa: com o VulkanZink (Zink sobre OSMesa, sem EGL) as funções SDL_GL_* vão para a ponte do launcher
//     (a mesma do GLFW) e a janela é criada sem SDL_WINDOW_OPENGL. Ver "OpenGL pelo OSMesa" abaixo.
//
// O LWJGL resolve as funções do SDL por dlsym e chama direto, então só um hook de GOT (bytehook_hook_all)
// não pega essas chamadas: custom_dlsym (dlopen_hook.c) chama sdlDlsymProxy no resultado do dlsym.
// O rastreio de controles e SDL_InitSubSystem continuam em sdl_hook.c.

#include <android/log.h>
#include <bytehook.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "native_hooks.h"
#include "environ/environ.h"
#include "utils.h"

#define LOG_TO_I(...) __android_log_print(ANDROID_LOG_INFO, "SDL_Hook", __VA_ARGS__)
#define LOG_TO_W(...) __android_log_print(ANDROID_LOG_WARN, "SDL_Hook", __VA_ARGS__)
#define LOG_TO_E(...) __android_log_print(ANDROID_LOG_ERROR, "SDL_Hook", __VA_ARGS__)

typedef struct SDL_Window SDL_Window;

typedef SDL_Window *(*SDL_GetWindowFromEvent_t)(const void *event);
typedef SDL_Window *(*SDL_GetWindowFromID_t)(uint32_t id);
typedef void *(*SDL_LoadObject_t)(const char *path);
typedef void (*SDL_UnloadObject_t)(void *handle);
typedef void *(*SDL_LoadFunction_t)(void *handle, const char *name);
typedef SDL_Window *(*SDL_CreateWindow_t)(const char *title, int w, int h, uint64_t flags);
typedef SDL_Window *(*SDL_CreateWindowWithProperties_t)(uint32_t props);
typedef void (*SDL_DestroyWindow_t)(SDL_Window *window);
typedef void *(*SDL_EGL_GetProcAddress_t)(const char *proc);
typedef bool (*SDL_GL_SetAttribute_t)(int attr, int value);

// egl_bridge.c (libpojavexec.so): conta quadros quando o SDL troca os buffers
void calculateFPS(void);

typedef void *EGLDisplay;
typedef void *EGLConfig;
typedef int EGLint;
typedef int EGLBoolean;
typedef EGLBoolean (*eglChooseConfig_t)(EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs,
                                        EGLint config_size, EGLint *num_config);
typedef void *(*eglCreateContext_t)(EGLDisplay dpy, EGLConfig config, void *share, const EGLint *attrib_list);
typedef EGLBoolean (*eglSwapBuffers_t)(EGLDisplay dpy, void *surface);

// Constantes de EGL/egl.h (evita incluir o header completo)
#define EGL_NONE                      0x3038
#define EGL_RENDERABLE_TYPE           0x3040
#define EGL_OPENGL_BIT                0x0008
#define EGL_OPENGL_ES2_BIT            0x0004
#define EGL_OPENGL_ES3_BIT            0x0040
#define EGL_CONTEXT_CLIENT_VERSION    0x3098
#define EGL_CONTEXT_MAJOR_VERSION_KHR 0x30FB
#define EGL_CONTEXT_MINOR_VERSION_KHR 0x30FC

// ---------- Resolução da janela de eventos ----------

static SDL_Window *sdlLastEventWindow = NULL;

static SDL_Window *custom_SDL_GetWindowFromEvent_Func(const void *event) {
    SDL_Window *window = BYTEHOOK_CALL_PREV(custom_SDL_GetWindowFromEvent_Func, SDL_GetWindowFromEvent_t, event);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    BYTEHOOK_POP_STACK();
    return window;
}

static SDL_Window *custom_SDL_GetWindowFromID_Func(uint32_t id) {
    SDL_Window *window = BYTEHOOK_CALL_PREV(custom_SDL_GetWindowFromID_Func, SDL_GetWindowFromID_t, id);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    BYTEHOOK_POP_STACK();
    return window;
}

// ---------- Compatibilidade de EGL com renderizadores OpenGL ES ----------

// Alguns libEGL não aceitam RENDERABLE_TYPE com ES3_BIT/OPENGL_BIT: normaliza para ES2_BIT
// (só numa nova tentativa, depois que o pedido original falhou)
static bool normalizeEglChooseConfigList(const EGLint *attrib_list, EGLint *fixed, int cap) {
    if (attrib_list == NULL) return false;
    int n = 0;
    for (int i = 0; n < cap - 2; i += 2) {
        EGLint attr = attrib_list[i];
        EGLint val = attrib_list[i + 1];
        if (attr == EGL_NONE) {
            fixed[n] = EGL_NONE;
            fixed[n + 1] = 0;
            n += 2;
            break;
        }
        if (attr == EGL_RENDERABLE_TYPE) {
            if ((val & (EGL_OPENGL_ES3_BIT | EGL_OPENGL_BIT)) != 0 && (val & EGL_OPENGL_ES2_BIT) == 0) {
                val = (val & ~(EGL_OPENGL_ES3_BIT | EGL_OPENGL_BIT)) | EGL_OPENGL_ES2_BIT;
            }
        }
        fixed[n] = attr;
        fixed[n + 1] = val;
        n += 2;
    }
    return n > 0;
}

// Remove os atributos de versão KHR que o EGL do aparelho não reconhece; devolve a versão maior pedida (0 = nenhuma)
static int normalizeEglContextAttribs(const EGLint *attrib_list, EGLint *fixed, int cap, bool esSemantics) {
    int version = 0;
    bool hasClientVersion = false;
    if (attrib_list == NULL) return 0;
    int n = 0;
    for (int i = 0; n < cap - 2; i += 2) {
        EGLint attr = attrib_list[i];
        EGLint val = attrib_list[i + 1];
        if (attr == EGL_NONE) break;
        if (attr == EGL_CONTEXT_MAJOR_VERSION_KHR) {
            if (version == 0) version = val;
            continue;
        }
        if (attr == EGL_CONTEXT_MINOR_VERSION_KHR) continue;
        if (attr == EGL_CONTEXT_CLIENT_VERSION) {
            hasClientVersion = true;
            if (version == 0) version = val;
        }
        if (n >= cap - 2) return 0;
        fixed[n++] = attr;
        fixed[n++] = val;
    }
    // Só em ES completa CLIENT_VERSION (senão volta à versão padrão do driver); contexto desktop não usa isso
    if (esSemantics && version > 0 && !hasClientVersion) {
        if (n >= cap - 2) return 0;
        fixed[n++] = EGL_CONTEXT_CLIENT_VERSION;
        fixed[n++] = version;
    }
    if (n >= cap - 2) return 0;
    fixed[n++] = EGL_NONE;
    fixed[n++] = 0;
    return version;
}

static bool isMobileGluesEgl(void) {
    const char *egl = getenv("POJAVEXEC_EGL");
    if (egl == NULL) egl = getenv("SDL_EGL_LIBRARY");
    if (egl == NULL) return false;
    const char *base = strrchr(egl, '/');
    const char *name = base != NULL ? base + 1 : egl;
    return strcmp(name, "libmobileglues.so") == 0 || strcmp(name, "libmobileglues_light.so") == 0;
}

// Camada de compatibilidade GLES (perfil ES forçado, RENDERABLE_TYPE normalizado, CV=2 de último recurso).
// Só vale para renderizadores móveis em ES; Mesa/OSMesa (desktop) não podem ser "ES-izados".
static bool sdlGlesCompatEnabled(void) {
    const char *renderer = getenv("POJAV_RENDERER");
    if (renderer == NULL) return isMobileGluesEgl();
    if (strstr(renderer, "desktopgl") != NULL) return false;
    if (strncmp(renderer, "gallium_", 8) == 0) return false;
    if (strcmp(renderer, "custom_gallium") == 0 || strcmp(renderer, "vulkan_zink") == 0) return false;
    if (strncmp(renderer, "opengles", 8) == 0) return true;
    return isMobileGluesEgl();
}

static bool sForcedEsProfile = false;

static bool shouldReusePrimaryWindow(void) {
    const char *value = getenv("POJAV_SDL_REUSE_WINDOW");
    if (value != NULL) return strcmp(value, "1") == 0;
    return true;
}

static eglChooseConfig_t sOrigEglChooseConfig = NULL;
static eglCreateContext_t sOrigEglCreateContext = NULL;
static eglSwapBuffers_t sOrigEglSwapBuffers = NULL;

static void *proxyEglCreateContext(EGLDisplay dpy, EGLConfig config, void *share, const EGLint *attrib_list) {
    if (sOrigEglCreateContext == NULL) {
        LOG_TO_E("eglCreateContext was not resolved");
        return NULL;
    }

    void *ctx = sOrigEglCreateContext(dpy, config, share, attrib_list);
    if (ctx != NULL || !sdlGlesCompatEnabled()) return ctx;

    bool esSemantics = sForcedEsProfile;
    EGLint fixed[64];
    int version = normalizeEglContextAttribs(attrib_list, fixed, 64, esSemantics);
    if (version == 0) return ctx;

    LOG_TO_W("retrying eglCreateContext without KHR version attrs (CV=%d)", version);
    ctx = sOrigEglCreateContext(dpy, config, share, fixed);
    if (ctx != NULL || !esSemantics || version <= 2) return ctx;

    LOG_TO_W("retrying eglCreateContext with CV=2 after CV=%d failed", version);
    EGLint es2[3] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
    return sOrigEglCreateContext(dpy, config, share, es2);
}

static EGLBoolean proxyEglChooseConfig(EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs,
                                       EGLint config_size, EGLint *num_config) {
    if (sOrigEglChooseConfig == NULL) {
        LOG_TO_E("eglChooseConfig was not resolved");
        return 0;
    }

    EGLBoolean result = sOrigEglChooseConfig(dpy, attrib_list, configs, config_size, num_config);
    if (result && num_config != NULL && *num_config > 0) return result;
    if (!sdlGlesCompatEnabled()) return result;

    EGLint fixed[64];
    if (!normalizeEglChooseConfigList(attrib_list, fixed, 64)) return result;
    EGLint fallbackCount = 0;
    EGLBoolean fallbackResult = sOrigEglChooseConfig(dpy, fixed, configs, config_size, &fallbackCount);
    if (fallbackResult && num_config != NULL) *num_config = fallbackCount;
    LOG_TO_W("eglChooseConfig compatibility fallback result=%d count=%d", fallbackResult, fallbackCount);
    return fallbackResult;
}

static EGLBoolean proxyEglSwapBuffers(EGLDisplay dpy, void *surface) {
    if (sOrigEglSwapBuffers == NULL) {
        LOG_TO_E("eglSwapBuffers was not resolved");
        return 0;
    }
    calculateFPS();
    return sOrigEglSwapBuffers(dpy, surface);
}

// Troca a função resolvida pelo proxy (usado pelo hook do bytehook e pelo proxy do dlsym)
static void *injectEglProxy(const char *name, void *resolved) {
    if (name == NULL) return resolved;
    if (strcmp(name, "eglChooseConfig") == 0) {
        if (resolved != NULL && sOrigEglChooseConfig == NULL) sOrigEglChooseConfig = (eglChooseConfig_t) resolved;
        if (sOrigEglChooseConfig != NULL && resolved != (void *) proxyEglChooseConfig) resolved = (void *) proxyEglChooseConfig;
    } else if (strcmp(name, "eglCreateContext") == 0) {
        if (resolved != NULL && sOrigEglCreateContext == NULL) sOrigEglCreateContext = (eglCreateContext_t) resolved;
        if (sOrigEglCreateContext != NULL && resolved != (void *) proxyEglCreateContext) resolved = (void *) proxyEglCreateContext;
    } else if (strcmp(name, "eglSwapBuffers") == 0) {
        if (resolved != NULL && sOrigEglSwapBuffers == NULL) sOrigEglSwapBuffers = (eglSwapBuffers_t) resolved;
        if (sOrigEglSwapBuffers != NULL && resolved != (void *) proxyEglSwapBuffers) resolved = (void *) proxyEglSwapBuffers;
    }
    return resolved;
}

static void *custom_SDL_LoadFunction_Func(void *handle, const char *name) {
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_LoadFunction_Func, SDL_LoadFunction_t, handle, name);
    BYTEHOOK_POP_STACK();
    return injectEglProxy(name, r);
}

static void *custom_SDL_EGLGetProcAddress_Func(const char *proc) {
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_EGLGetProcAddress_Func, SDL_EGL_GetProcAddress_t, proc);
    BYTEHOOK_POP_STACK();
    if (proc == NULL || r == NULL) return r;
    return injectEglProxy(proc, r);
}

// ---------- Carregador Vulkan igual ao do LWJGL ----------

static void *launcherVulkanHandle(void) {
    const char *vkptr = getenv("VULKAN_PTR");
    if (vkptr == NULL || vkptr[0] == '\0') return NULL;
    return (void *) (uintptr_t) strtoull(vkptr, NULL, 16);
}

static void *custom_SDL_LoadObject_Func(const char *path) {
    if (path != NULL && strstr(path, "libvulkan") != NULL) {
        void *handle = launcherVulkanHandle();
        if (handle != NULL) {
            BYTEHOOK_POP_STACK();
            return handle;
        }
    }
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_LoadObject_Func, SDL_LoadObject_t, path);
    BYTEHOOK_POP_STACK();
    return r;
}

static void custom_SDL_UnloadObject_Func(void *handle) {
    void *vulkanHandle = launcherVulkanHandle();
    if (vulkanHandle != NULL && handle == vulkanHandle) {
        BYTEHOOK_POP_STACK();
        return; // o launcher é dono desse handle
    }
    BYTEHOOK_CALL_PREV(custom_SDL_UnloadObject_Func, SDL_UnloadObject_t, handle);
    BYTEHOOK_POP_STACK();
}

// ---------- Janela única ----------

static SDL_Window *sPrimaryWindow = NULL;
// Referências lógicas da janela principal: 1 na criação real, +1 a cada reaproveitamento
static unsigned int sPrimaryWindowRefs = 0;

// Libera uma referência; true = destruir de verdade
static bool releasePrimaryWindow(SDL_Window *window) {
    if (window == sPrimaryWindow) {
        if (sPrimaryWindowRefs > 0) {
            sPrimaryWindowRefs--;
            LOG_TO_I("releasing logical window %p, refs=%u", window, sPrimaryWindowRefs);
            if (sPrimaryWindowRefs > 0) {
                if (window == sdlLastEventWindow) sdlLastEventWindow = NULL;
                return false;
            }
            sPrimaryWindow = NULL;
        }
        if (window == sdlLastEventWindow) sdlLastEventWindow = NULL;
    } else if (window == sdlLastEventWindow) {
        sdlLastEventWindow = NULL;
    }
    return true;
}

static void custom_SDL_DestroyWindow_Func(SDL_Window *window) {
    if (releasePrimaryWindow(window)) {
        BYTEHOOK_CALL_PREV(custom_SDL_DestroyWindow_Func, SDL_DestroyWindow_t, window);
    }
    BYTEHOOK_POP_STACK();
}

// Móveis são OpenGL ES, mas o jogo inicializa o SDL em estilo desktop (perfil não-ES é recusado pelo EGL):
// antes de cada criação de janela o perfil é forçado para ES.
static void forceEglProfileEs(void) {
    if (!sdlGlesCompatEnabled()) return;
    void *sdl = dlopen("libSDL3.so", RTLD_NOLOAD);
    if (sdl == NULL) return;
    SDL_GL_SetAttribute_t setAttribute = (SDL_GL_SetAttribute_t) dlsym(sdl, "SDL_GL_SetAttribute");
    if (setAttribute != NULL) {
        setAttribute(20 /* SDL_GL_CONTEXT_PROFILE_MASK */, 4 /* SDL_GL_CONTEXT_PROFILE_ES */);
        sForcedEsProfile = true;
    }
}

static SDL_Window *reusePrimaryWindow(void) {
    ++sPrimaryWindowRefs;
    LOG_TO_I("reusing primary window %p, refs=%u", sPrimaryWindow, sPrimaryWindowRefs);
    return sPrimaryWindow;
}

// ---------- OpenGL pelo OSMesa (VulkanZink no Minecraft 26.x) ----------
// O Zink do launcher roda sobre o OSMesa, que não tem EGL: ele desenha num buffer da CPU e a ponte
// (osm_bridge.c) copia esse buffer para a superfície com ANativeWindow_lock. O SDL, por outro lado, só sabe
// criar OpenGL pelo EGL do aparelho. Sem isto o 26.x falhava com "glGetError mismatch" (o LWJGL achava o
// glGetError no OSMesa e o SDL no driver da Qualcomm) e, se passasse disso, o EGL do SDL e o OSMesa brigariam
// pela mesma superfície.
// Então, com o renderizador vulkan_zink, as funções SDL_GL_* que o Minecraft usa vão para a mesma ponte que o
// GLFW usa nas versões antigas (pojavCreateContext/pojavMakeCurrent/pojavSwapBuffers) e a janela do SDL é
// criada sem SDL_WINDOW_OPENGL, para o SDL não ligar o EGL na superfície. SDL_GL_SetAttribute e
// SDL_GL_GetAttribute continuam no SDL real (o Minecraft só guarda e lê de volta os atributos).

#define SDL_WINDOW_OPENGL_FLAG 0x2ULL
#define SDL_GL_SHARE_WITH_CURRENT_CONTEXT_ATTR 22
#define GL_EXTENSIONS_ENUM 0x1F03
#define GL_NUM_EXTENSIONS_ENUM 0x821D

// libpojavexec.so (egl_bridge.c): a ponte de contexto do launcher, a mesma do GLFW
int pojavInitOpenGL(void);
void *pojavCreateContext(void *contextSrc);
void pojavSdlMakeCurrent(void *window);   // ativa/desativa (o pojavMakeCurrent ignora o "desativar" do GLFW)
void pojavSetSdlOwnsContext(bool owns);
void *pojavGetCurrentContext(void);
void pojavSwapBuffers(void);
void pojavSwapInterval(int interval);

typedef bool (*SDL_GL_GetAttribute_t)(int attr, int *value);
typedef bool (*SDL_SetError_t)(const char *fmt, ...);
typedef bool (*SDL_SetHint_t)(const char *name, const char *value);
typedef bool (*SDL_SetBooleanProperty_t)(uint32_t props, const char *name, bool value);
typedef int64_t (*SDL_GetNumberProperty_t)(uint32_t props, const char *name, int64_t default_value);
typedef bool (*SDL_SetNumberProperty_t)(uint32_t props, const char *name, int64_t value);
typedef void *(*OSMesaGetProcAddress_t)(const char *name); /* também serve para glXGetProcAddress */
typedef void (*glGetIntegerv_t)(unsigned int pname, int *data);
typedef const unsigned char *(*glGetStringi_t)(unsigned int name, unsigned int index);

static bool sdlOsmesaMode(void) {
    static int mode = -1;
    if (mode < 0) {
        const char *renderer = getenv("POJAV_RENDERER");
        // VulkanZink (OSMesa) e Kopper Zink (EGL do Mesa): o contexto é o da ponte do launcher, a mesma do GLFW
        mode = renderer != NULL && (strcmp(renderer, "vulkan_zink") == 0 || strstr(renderer, "kopper") != NULL);
        if (mode) LOG_TO_I("SDL OpenGL goes through the launcher bridge (renderer %s)", renderer);
    }
    return mode == 1;
}

static void *sdlRealSymbol(const char *name) {
    void *sdl = dlopen("libSDL3.so", RTLD_NOLOAD);
    return sdl != NULL ? dlsym(sdl, name) : NULL;
}

static void sdlSetError(const char *message) {
    SDL_SetError_t setError = (SDL_SetError_t) sdlRealSymbol("SDL_SetError");
    if (setError != NULL) setError("%s", message);
    LOG_TO_E("%s", message);
}

// A janela do SDL não pode ter SDL_WINDOW_OPENGL: o SDL criaria uma superfície EGL na mesma ANativeWindow que
// o OSMesa trava com ANativeWindow_lock
static uint64_t sdlWindowFlagsFor(uint64_t flags) {
    if (!sdlOsmesaMode() || (flags & SDL_WINDOW_OPENGL_FLAG) == 0) return flags;
    SDL_SetHint_t setHint = (SDL_SetHint_t) sdlRealSymbol("SDL_SetHint");
    if (setHint != NULL) setHint("SDL_VIDEO_EXTERNAL_CONTEXT", "1");
    LOG_TO_I("creating the SDL window without SDL_WINDOW_OPENGL (OSMesa draws to the surface)");
    return flags & ~SDL_WINDOW_OPENGL_FLAG;
}

static void sdlWindowPropsFor(uint32_t props) {
    if (!sdlOsmesaMode()) return;
    SDL_SetBooleanProperty_t setBool = (SDL_SetBooleanProperty_t) sdlRealSymbol("SDL_SetBooleanProperty");
    SDL_GetNumberProperty_t getNumber = (SDL_GetNumberProperty_t) sdlRealSymbol("SDL_GetNumberProperty");
    SDL_SetNumberProperty_t setNumber = (SDL_SetNumberProperty_t) sdlRealSymbol("SDL_SetNumberProperty");
    if (setBool != NULL) setBool(props, "SDL.window.create.opengl", false);
    if (getNumber != NULL && setNumber != NULL) {
        int64_t flags = getNumber(props, "SDL.window.create.flags", 0);
        setNumber(props, "SDL.window.create.flags", (int64_t) sdlWindowFlagsFor((uint64_t) flags));
    }
}

static void *sOsmHandle = NULL;
static OSMesaGetProcAddress_t sOsmGetProcAddress = NULL;
static bool sOsmReady = false;
static SDL_Window *sOsmCurrentWindow = NULL;
static int sOsmSwapInterval = 0;

// A biblioteca de OpenGL do LWJGL (SDL_OPENGL_LIBRARY = -Dorg.lwjgl.opengl.libname): o OSMesa no VulkanZink, o
// libglxshim.so no Kopper. O dlopen devolve o mesmo handle, então os endereços batem com os que o LWJGL acha.
static void *osmesaHandle(void) {
    if (sOsmHandle != NULL) return sOsmHandle;
    const char *name = getenv("SDL_OPENGL_LIBRARY");
    if (name == NULL) name = getenv("LIB_MESA_NAME");
    const char *dir = getenv("POJAV_NATIVEDIR");
    if (name == NULL) return NULL;
    char path[1024];
    if (name[0] == '/') snprintf(path, sizeof(path), "%s", name);
    else snprintf(path, sizeof(path), "%s/%s", dir != NULL ? dir : "", name);
    sOsmHandle = dlopen(path, RTLD_LAZY | RTLD_LOCAL);
    if (sOsmHandle == NULL) LOG_TO_E("dlopen %s failed: %s", path, dlerror());
    return sOsmHandle;
}

// Liga a ponte OSMesa (Vulkan/Turnip, GALLIUM_DRIVER=zink, tabela osm) uma vez, como o glfwInit faz no GLFW
static bool osmEnsureReady(void) {
    if (sOsmReady) return true;
    if (pojav_environ == NULL || pojav_environ->pojavWindow == NULL) {
        sdlSetError("BrasilLauncher: a superficie do jogo ainda nao existe (OSMesa)");
        return false;
    }
    if (osmesaHandle() == NULL) {
        sdlSetError("BrasilLauncher: nao foi possivel abrir a biblioteca do OSMesa");
        return false;
    }
    pojavInitOpenGL();
    pojavSetSdlOwnsContext(true);
    // Mesma ordem do LWJGL: glXGetProcAddress (libglxshim -> eglGetProcAddress do EGL do Mesa) e OSMesaGetProcAddress
    sOsmGetProcAddress = (OSMesaGetProcAddress_t) dlsym(sOsmHandle, "glXGetProcAddress");
    if (sOsmGetProcAddress == NULL) sOsmGetProcAddress = (OSMesaGetProcAddress_t) dlsym(sOsmHandle, "glXGetProcAddressARB");
    if (sOsmGetProcAddress == NULL) sOsmGetProcAddress = (OSMesaGetProcAddress_t) dlsym(sOsmHandle, "OSMesaGetProcAddress");
    sOsmReady = true;
    LOG_TO_I("OSMesa bridge ready for SDL (handle %p)", sOsmHandle);
    return true;
}

static bool proxy_SDL_GL_LoadLibrary(const char *path) {
    (void) path; // o Minecraft passa o caminho do LWJGL (o próprio OSMesa)
    return osmEnsureReady();
}

static void proxy_SDL_GL_UnloadLibrary(void) {
    // A ponte e o OSMesa ficam carregados até o fim do processo (como no GLFW)
}

// Mesma ordem do LWJGL (GL.create): OSMesaGetProcAddress e, se não achar, o símbolo exportado.
// O Minecraft compara o glGetError dos dois lados ("glGetError mismatch").
static void *proxy_SDL_GL_GetProcAddress(const char *proc) {
    if (proc == NULL || !osmEnsureReady()) return NULL;
    void *address = sOsmGetProcAddress != NULL ? sOsmGetProcAddress(proc) : NULL;
    if (address == NULL) address = dlsym(sOsmHandle, proc);
    return address;
}

// Diagnóstico: o que o OSMesa acha que está atual nesta thread e se o GL responde
static void osmLogCurrentState(const char *where) {
    typedef void *(*OSMesaGetCurrentContext_t)(void);
    typedef const unsigned char *(*glGetString_t)(unsigned int name);
    OSMesaGetCurrentContext_t getCurrent = (OSMesaGetCurrentContext_t) dlsym(sOsmHandle, "OSMesaGetCurrentContext");
    glGetString_t getString = (glGetString_t) proxy_SDL_GL_GetProcAddress("glGetString");
    const unsigned char *version = getString != NULL ? getString(0x1F02 /* GL_VERSION */) : NULL;
    LOG_TO_I("%s: thread %d, bridge ctx %p, OSMesa ctx %p, GL_VERSION %s", where, gettid(),
             pojavGetCurrentContext(), getCurrent != NULL ? getCurrent() : NULL,
             version != NULL ? (const char *) version : "(null)");
}

static void *proxy_SDL_GL_CreateContext(SDL_Window *window) {
    if (!osmEnsureReady()) return NULL;
    void *share = NULL;
    int shareWithCurrent = 0;
    SDL_GL_GetAttribute_t getAttribute = (SDL_GL_GetAttribute_t) sdlRealSymbol("SDL_GL_GetAttribute");
    if (getAttribute != NULL && getAttribute(SDL_GL_SHARE_WITH_CURRENT_CONTEXT_ATTR, &shareWithCurrent) && shareWithCurrent) {
        share = pojavGetCurrentContext();
    }
    void *context = pojavCreateContext(share);
    if (context == NULL) {
        sdlSetError("BrasilLauncher: o OSMesa nao criou o contexto (o Zink nao abriu o driver Vulkan)");
        return NULL;
    }
    // Como no SDL, o contexto novo já fica atual na janela
    pojavSdlMakeCurrent(context);
    sOsmCurrentWindow = window;
    LOG_TO_I("OSMesa context %p created (share %p)", context, share);
    osmLogCurrentState("after create");
    return context;
}

static bool proxy_SDL_GL_MakeCurrent(SDL_Window *window, void *context) {
    if (!osmEnsureReady()) return false;
    pojavSdlMakeCurrent(context);
    sOsmCurrentWindow = context != NULL ? window : NULL;
    return true;
}

static void *proxy_SDL_GL_GetCurrentContext(void) {
    return sOsmReady ? pojavGetCurrentContext() : NULL;
}

static SDL_Window *proxy_SDL_GL_GetCurrentWindow(void) {
    return sOsmReady && pojavGetCurrentContext() != NULL ? sOsmCurrentWindow : NULL;
}

static bool proxy_SDL_GL_SwapWindow(SDL_Window *window) {
    (void) window; // só existe uma superfície no Android
    if (!sOsmReady || pojavGetCurrentContext() == NULL) {
        sdlSetError("BrasilLauncher: SDL_GL_SwapWindow sem contexto atual");
        return false;
    }
    pojavSwapBuffers(); // já conta o FPS
    return true;
}

static bool proxy_SDL_GL_SetSwapInterval(int interval) {
    sOsmSwapInterval = interval;
    if (sOsmReady) pojavSwapInterval(interval);
    return true;
}

static bool proxy_SDL_GL_GetSwapInterval(int *interval) {
    if (interval != NULL) *interval = sOsmSwapInterval;
    return true;
}

// O contexto do OSMesa é o mesmo "bundle" que guarda a superfície principal: destruí-lo deixaria a ponte sem
// janela. O Minecraft só destrói o contexto ao fechar, então aqui ele só sai de uso.
static bool proxy_SDL_GL_DestroyContext(void *context) {
    if (context == NULL) return false;
    if (sOsmReady && context == pojavGetCurrentContext()) {
        pojavSdlMakeCurrent(NULL);
        sOsmCurrentWindow = NULL;
    }
    return true;
}

static bool proxy_SDL_GL_ExtensionSupported(const char *extension) {
    if (extension == NULL || !sOsmReady || pojavGetCurrentContext() == NULL) return false;
    glGetIntegerv_t getIntegerv = (glGetIntegerv_t) proxy_SDL_GL_GetProcAddress("glGetIntegerv");
    glGetStringi_t getStringi = (glGetStringi_t) proxy_SDL_GL_GetProcAddress("glGetStringi");
    if (getIntegerv == NULL || getStringi == NULL) return false;
    int count = 0;
    getIntegerv(GL_NUM_EXTENSIONS_ENUM, &count);
    for (int i = 0; i < count; i++) {
        const unsigned char *name = getStringi(GL_EXTENSIONS_ENUM, (unsigned int) i);
        if (name != NULL && strcmp((const char *) name, extension) == 0) return true;
    }
    return false;
}

// NULL = não é uma função de GL do SDL (ou o renderizador não é OSMesa)
static void *sdlOsmesaGlProxy(const char *symbol) {
    if (strncmp(symbol, "SDL_GL_", 7) != 0 || !sdlOsmesaMode()) return NULL;
    const char *name = symbol + 7;
    if (strcmp(name, "LoadLibrary") == 0) return (void *) proxy_SDL_GL_LoadLibrary;
    if (strcmp(name, "UnloadLibrary") == 0) return (void *) proxy_SDL_GL_UnloadLibrary;
    if (strcmp(name, "GetProcAddress") == 0) return (void *) proxy_SDL_GL_GetProcAddress;
    if (strcmp(name, "CreateContext") == 0) return (void *) proxy_SDL_GL_CreateContext;
    if (strcmp(name, "MakeCurrent") == 0) return (void *) proxy_SDL_GL_MakeCurrent;
    if (strcmp(name, "GetCurrentContext") == 0) return (void *) proxy_SDL_GL_GetCurrentContext;
    if (strcmp(name, "GetCurrentWindow") == 0) return (void *) proxy_SDL_GL_GetCurrentWindow;
    if (strcmp(name, "SwapWindow") == 0) return (void *) proxy_SDL_GL_SwapWindow;
    if (strcmp(name, "SetSwapInterval") == 0) return (void *) proxy_SDL_GL_SetSwapInterval;
    if (strcmp(name, "GetSwapInterval") == 0) return (void *) proxy_SDL_GL_GetSwapInterval;
    if (strcmp(name, "DestroyContext") == 0) return (void *) proxy_SDL_GL_DestroyContext;
    if (strcmp(name, "ExtensionSupported") == 0) return (void *) proxy_SDL_GL_ExtensionSupported;
    return NULL;
}

static SDL_Window *custom_SDL_CreateWindow_Func(const char *title, int w, int h, uint64_t flags) {
    forceEglProfileEs();
    const bool reuse = shouldReusePrimaryWindow();
    if (reuse && sPrimaryWindow != NULL) {
        BYTEHOOK_POP_STACK();
        return reusePrimaryWindow();
    }
    SDL_Window *wnd = BYTEHOOK_CALL_PREV(custom_SDL_CreateWindow_Func, SDL_CreateWindow_t, title, w, h, sdlWindowFlagsFor(flags));
    if (reuse && wnd != NULL) {
        sPrimaryWindow = wnd;
        sPrimaryWindowRefs = 1;
    }
    BYTEHOOK_POP_STACK();
    return wnd;
}

static SDL_Window *custom_SDL_CreateWindowWithProperties_Func(uint32_t props) {
    forceEglProfileEs();
    const bool reuse = shouldReusePrimaryWindow();
    if (reuse && sPrimaryWindow != NULL) {
        BYTEHOOK_POP_STACK();
        return reusePrimaryWindow();
    }
    sdlWindowPropsFor(props);
    SDL_Window *wnd = BYTEHOOK_CALL_PREV(custom_SDL_CreateWindowWithProperties_Func, SDL_CreateWindowWithProperties_t, props);
    if (reuse && wnd != NULL) {
        sPrimaryWindow = wnd;
        sPrimaryWindowRefs = 1;
    }
    BYTEHOOK_POP_STACK();
    return wnd;
}

// ---------- Proxy no dlsym (chamadas do LWJGL) ----------
// O LWJGL resolve as funções do SDL por dlsym e chama direto: o hook de GOT acima não pega. custom_dlsym
// (dlopen_hook.c) chama sdlDlsymProxy no resultado, e o proxy usa a função real em cache e compartilha o
// mesmo estado (janela principal, referências) dos hooks.

static SDL_CreateWindow_t realSdlCreateWindow = NULL;
static SDL_CreateWindowWithProperties_t realSdlCreateWindowWithProperties = NULL;
static SDL_DestroyWindow_t realSdlDestroyWindow = NULL;
static SDL_GetWindowFromEvent_t realSdlGetWindowFromEvent = NULL;
static SDL_GetWindowFromID_t realSdlGetWindowFromID = NULL;
static SDL_LoadObject_t realSdlLoadObject = NULL;
static SDL_LoadFunction_t realSdlLoadFunction = NULL;
static SDL_UnloadObject_t realSdlUnloadObject = NULL;

static SDL_Window *proxy_SDL_CreateWindow(const char *title, int w, int h, uint64_t flags) {
    forceEglProfileEs();
    if (shouldReusePrimaryWindow() && sPrimaryWindow != NULL) return reusePrimaryWindow();
    SDL_Window *window = realSdlCreateWindow(title, w, h, sdlWindowFlagsFor(flags));
    if (window != NULL && shouldReusePrimaryWindow()) {
        sPrimaryWindow = window;
        sPrimaryWindowRefs = 1;
    }
    return window;
}

static SDL_Window *proxy_SDL_CreateWindowWithProperties(uint32_t props) {
    forceEglProfileEs();
    if (shouldReusePrimaryWindow() && sPrimaryWindow != NULL) return reusePrimaryWindow();
    sdlWindowPropsFor(props);
    SDL_Window *window = realSdlCreateWindowWithProperties(props);
    if (window != NULL && shouldReusePrimaryWindow()) {
        sPrimaryWindow = window;
        sPrimaryWindowRefs = 1;
    }
    return window;
}

static void proxy_SDL_DestroyWindow(SDL_Window *window) {
    if (releasePrimaryWindow(window)) realSdlDestroyWindow(window);
}

static SDL_Window *proxy_SDL_GetWindowFromEvent(const void *event) {
    SDL_Window *window = realSdlGetWindowFromEvent(event);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    return window;
}

static SDL_Window *proxy_SDL_GetWindowFromID(uint32_t id) {
    SDL_Window *window = realSdlGetWindowFromID(id);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    return window;
}

static void *proxy_SDL_LoadObject(const char *path) {
    if (path != NULL && strstr(path, "libvulkan") != NULL) {
        void *handle = launcherVulkanHandle();
        if (handle != NULL) return handle;
    }
    return realSdlLoadObject(path);
}

static void *proxy_SDL_LoadFunction(void *handle, const char *name) {
    return injectEglProxy(name, realSdlLoadFunction(handle, name));
}

static void proxy_SDL_UnloadObject(void *handle) {
    void *vulkanHandle = launcherVulkanHandle();
    if (vulkanHandle != NULL && handle == vulkanHandle) return;
    realSdlUnloadObject(handle);
}


// ---------- Funções do SDL que chamam o Java do Android (JNI) ----------
// O jogo roda numa JVM própria e chama o SDL de threads dela. Várias funções do SDL no Android usam JNI do
// Android (NewStringUTF, CallStatic...) e o ART (CheckJNI) aborta o app se a thread não estiver anexada à VM do
// Android ("JNI DETECTED ERROR: a thread is making JNI calls without being attached"). Foi o que derrubou o
// jogo ao entrar no mundo (SDL_SetWindowTitle). Aqui essas funções garantem a thread anexada antes de rodar,
// e SDL_SetWindowTitle vira um no-op (o título da janela não existe no Android).

extern void *get_attached_env_for_sdl(void);
static void notifyLauncherFromSdl(int *action, int len);

typedef bool (*SDL_SetWindowTitle_t)(SDL_Window *window, const char *title);
typedef bool (*SDL_SetClipboardText_t)(const char *text);
typedef char *(*SDL_GetClipboardText_t)(void);
typedef bool (*SDL_HasClipboardText_t)(void);
typedef bool (*SDL_StartTextInput_t)(SDL_Window *window);
typedef bool (*SDL_StopTextInput_t)(SDL_Window *window);
typedef bool (*SDL_SetTextInputArea_t)(SDL_Window *window, const int *rect, int cursor);
typedef bool (*SDL_SetWindowRelativeMouseMode_t)(SDL_Window *window, bool enabled);

static SDL_SetClipboardText_t realSdlSetClipboardText = NULL;
static SDL_GetClipboardText_t realSdlGetClipboardText = NULL;
static SDL_HasClipboardText_t realSdlHasClipboardText = NULL;
static SDL_StartTextInput_t realSdlStartTextInput = NULL;
static SDL_StopTextInput_t realSdlStopTextInput = NULL;
static SDL_SetTextInputArea_t realSdlSetTextInputArea = NULL;
static SDL_SetWindowRelativeMouseMode_t realSdlSetWindowRelativeMouseMode = NULL;

static bool proxy_SDL_SetWindowTitle(SDL_Window *window, const char *title) {
    (void) window;
    (void) title;
    return true;
}

// Ícone e tela cheia não existem no Android (a superfície do jogo é sempre a tela inteira): o SDL respondia
// "That operation is not supported" e o Minecraft registrava "Failed to set window icon" / "Couldn't leave fullscreen"
// a cada abertura. Viram no-ops que dão certo.
static bool proxy_SDL_SetWindowIcon(SDL_Window *window, void *icon) {
    (void) window;
    (void) icon;
    return true;
}

static bool proxy_SDL_SetWindowFullscreen(SDL_Window *window, bool fullscreen) {
    (void) window;
    (void) fullscreen;
    return true;
}

static bool proxy_SDL_SetClipboardText(const char *text) {
    get_attached_env_for_sdl();
    return realSdlSetClipboardText(text);
}

static char *proxy_SDL_GetClipboardText(void) {
    get_attached_env_for_sdl();
    return realSdlGetClipboardText();
}

static bool proxy_SDL_HasClipboardText(void) {
    get_attached_env_for_sdl();
    return realSdlHasClipboardText();
}

// O launcher precisa saber quando há texto ativo e onde está o cursor de texto, para abrir o teclado virtual só quando
// o jogador toca na caixa (SDLActivity.onGameClick). O aviso vai antes da chamada real, que também posta no Java.
static bool proxy_SDL_StartTextInput(SDL_Window *window) {
    notifyLauncherFromSdl((int[]){ACTION_START_TEXT_INPUT}, 1);
    return realSdlStartTextInput(window);
}

static bool proxy_SDL_StopTextInput(SDL_Window *window) {
    notifyLauncherFromSdl((int[]){ACTION_STOP_TEXT_INPUT}, 1);
    return realSdlStopTextInput(window);
}

// rect é um SDL_Rect: {x, y, w, h}, só do cursor de texto
static bool proxy_SDL_SetTextInputArea(SDL_Window *window, const int *rect, int cursor) {
    if (rect != NULL) {
        notifyLauncherFromSdl((int[]){ACTION_SEND_TEXTBOX_RECT, rect[0], rect[1], rect[2], rect[3]}, 5);
    }
    return realSdlSetTextInputArea(window, rect, cursor);
}

static bool proxy_SDL_SetWindowRelativeMouseMode(SDL_Window *window, bool enabled) {
    get_attached_env_for_sdl();
    return realSdlSetWindowRelativeMouseMode(window, enabled);
}

void create_sdl_window_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    // callee_path_name precisa ser NULL, senão o bytehook não acha o símbolo
    bytehook_stub_t stubs[9];
    stubs[0] = bytehook_hook_all_p(NULL, "SDL_GetWindowFromEvent", &custom_SDL_GetWindowFromEvent_Func, NULL, NULL);
    stubs[1] = bytehook_hook_all_p(NULL, "SDL_GetWindowFromID", &custom_SDL_GetWindowFromID_Func, NULL, NULL);
    stubs[2] = bytehook_hook_all_p(NULL, "SDL_CreateWindow", &custom_SDL_CreateWindow_Func, NULL, NULL);
    stubs[3] = bytehook_hook_all_p(NULL, "SDL_CreateWindowWithProperties", &custom_SDL_CreateWindowWithProperties_Func, NULL, NULL);
    stubs[4] = bytehook_hook_all_p(NULL, "SDL_LoadFunction", &custom_SDL_LoadFunction_Func, NULL, NULL);
    stubs[5] = bytehook_hook_all_p(NULL, "SDL_EGL_GetProcAddress", &custom_SDL_EGLGetProcAddress_Func, NULL, NULL);
    stubs[6] = bytehook_hook_all_p(NULL, "SDL_LoadObject", &custom_SDL_LoadObject_Func, NULL, NULL);
    stubs[7] = bytehook_hook_all_p(NULL, "SDL_UnloadObject", &custom_SDL_UnloadObject_Func, NULL, NULL);
    stubs[8] = bytehook_hook_all_p(NULL, "SDL_DestroyWindow", &custom_SDL_DestroyWindow_Func, NULL, NULL);
    LOG_TO_I("SDL window hooks installed (single-window reuse, EGL compat, Vulkan loader): %p %p %p %p %p %p %p %p %p",
             stubs[0], stubs[1], stubs[2], stubs[3], stubs[4], stubs[5], stubs[6], stubs[7], stubs[8]);
}

/** Saída do custom_dlsym: troca o resultado pelo proxy; NULL = não intercepta esse símbolo */
void *sdlDlsymProxy(const char *symbol, void *real) {
    if (symbol == NULL || real == NULL || strncmp(symbol, "SDL_", 4) != 0) return NULL;
    void *glProxy = sdlOsmesaGlProxy(symbol); // VulkanZink: OpenGL do SDL vai para o OSMesa
    if (glProxy != NULL) {
        LOG_TO_I("dlsym proxy for %s (OSMesa)", symbol);
        return glProxy;
    }
    void *proxy = NULL;
    if (strcmp(symbol, "SDL_CreateWindow") == 0) {
        if (realSdlCreateWindow == NULL) realSdlCreateWindow = (SDL_CreateWindow_t) real;
        proxy = (void *) proxy_SDL_CreateWindow;
    } else if (strcmp(symbol, "SDL_CreateWindowWithProperties") == 0) {
        if (realSdlCreateWindowWithProperties == NULL) realSdlCreateWindowWithProperties = (SDL_CreateWindowWithProperties_t) real;
        proxy = (void *) proxy_SDL_CreateWindowWithProperties;
    } else if (strcmp(symbol, "SDL_DestroyWindow") == 0) {
        if (realSdlDestroyWindow == NULL) realSdlDestroyWindow = (SDL_DestroyWindow_t) real;
        proxy = (void *) proxy_SDL_DestroyWindow;
    } else if (strcmp(symbol, "SDL_GetWindowFromEvent") == 0) {
        if (realSdlGetWindowFromEvent == NULL) realSdlGetWindowFromEvent = (SDL_GetWindowFromEvent_t) real;
        proxy = (void *) proxy_SDL_GetWindowFromEvent;
    } else if (strcmp(symbol, "SDL_GetWindowFromID") == 0) {
        if (realSdlGetWindowFromID == NULL) realSdlGetWindowFromID = (SDL_GetWindowFromID_t) real;
        proxy = (void *) proxy_SDL_GetWindowFromID;
    } else if (strcmp(symbol, "SDL_LoadObject") == 0) {
        if (realSdlLoadObject == NULL) realSdlLoadObject = (SDL_LoadObject_t) real;
        proxy = (void *) proxy_SDL_LoadObject;
    } else if (strcmp(symbol, "SDL_LoadFunction") == 0) {
        if (realSdlLoadFunction == NULL) realSdlLoadFunction = (SDL_LoadFunction_t) real;
        proxy = (void *) proxy_SDL_LoadFunction;
    } else if (strcmp(symbol, "SDL_UnloadObject") == 0) {
        if (realSdlUnloadObject == NULL) realSdlUnloadObject = (SDL_UnloadObject_t) real;
        proxy = (void *) proxy_SDL_UnloadObject;
    } else if (strcmp(symbol, "SDL_SetWindowTitle") == 0) {
        proxy = (void *) proxy_SDL_SetWindowTitle; // no-op: o título não existe no Android e o JNI dele derrubava o jogo
    } else if (strcmp(symbol, "SDL_SetWindowIcon") == 0) {
        proxy = (void *) proxy_SDL_SetWindowIcon;
    } else if (strcmp(symbol, "SDL_SetWindowFullscreen") == 0) {
        proxy = (void *) proxy_SDL_SetWindowFullscreen;
    } else if (strcmp(symbol, "SDL_SetClipboardText") == 0) {
        if (realSdlSetClipboardText == NULL) realSdlSetClipboardText = (SDL_SetClipboardText_t) real;
        proxy = (void *) proxy_SDL_SetClipboardText;
    } else if (strcmp(symbol, "SDL_GetClipboardText") == 0) {
        if (realSdlGetClipboardText == NULL) realSdlGetClipboardText = (SDL_GetClipboardText_t) real;
        proxy = (void *) proxy_SDL_GetClipboardText;
    } else if (strcmp(symbol, "SDL_HasClipboardText") == 0) {
        if (realSdlHasClipboardText == NULL) realSdlHasClipboardText = (SDL_HasClipboardText_t) real;
        proxy = (void *) proxy_SDL_HasClipboardText;
    } else if (strcmp(symbol, "SDL_StartTextInput") == 0) {
        if (realSdlStartTextInput == NULL) realSdlStartTextInput = (SDL_StartTextInput_t) real;
        proxy = (void *) proxy_SDL_StartTextInput;
    } else if (strcmp(symbol, "SDL_StopTextInput") == 0) {
        if (realSdlStopTextInput == NULL) realSdlStopTextInput = (SDL_StopTextInput_t) real;
        proxy = (void *) proxy_SDL_StopTextInput;
    } else if (strcmp(symbol, "SDL_SetTextInputArea") == 0) {
        if (realSdlSetTextInputArea == NULL) realSdlSetTextInputArea = (SDL_SetTextInputArea_t) real;
        proxy = (void *) proxy_SDL_SetTextInputArea;
    } else if (strcmp(symbol, "SDL_SetWindowRelativeMouseMode") == 0) {
        if (realSdlSetWindowRelativeMouseMode == NULL) realSdlSetWindowRelativeMouseMode = (SDL_SetWindowRelativeMouseMode_t) real;
        proxy = (void *) proxy_SDL_SetWindowRelativeMouseMode;
    }
    if (proxy != NULL) LOG_TO_I("dlsym proxy for %s", symbol);
    return proxy;
}

#include <jni.h>
#include "environ/environ.h"

JNIEnv *get_attached_env(JavaVM *jvm);

/** Anexa a thread atual à VM do Android (Dalvik/ART) se ainda não estiver. */
void *get_attached_env_for_sdl(void) {
    if (pojav_environ == NULL || pojav_environ->dalvikJavaVMPtr == NULL) return NULL;
    return get_attached_env(pojav_environ->dalvikJavaVMPtr);
}

/** Avisa o CallbackBridge.notifyLauncher do launcher, a partir da thread do jogo. */
static void notifyLauncherFromSdl(int *action, int len) {
    JNIEnv *env = get_attached_env_for_sdl();
    if (env != NULL) notifyLauncher(env, NOTIF_TYPE_SDL, action, len);
}
