#include <jni.h>
#include <assert.h>
#include <dlfcn.h>

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/types.h>
#include <unistd.h>

#include <EGL/egl.h>
#include <GL/osmesa.h>
#include "ctxbridges/egl_loader.h"
#include "ctxbridges/osmesa_loader.h"
#include "ctxbridges/renderer_config.h"
#include "ctxbridges/virgl_bridge.h"
#include "driver_helper/nsbypass.h"

#ifdef GLES_TEST
#include <GLES2/gl2.h>
#endif

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/rect.h>
#include <string.h>
#include <environ/environ.h>
#include <android/dlext.h>
#include <time.h>
#include "utils.h"
#include "ctxbridges/bridge_tbl.h"
#include "ctxbridges/osm_bridge.h"
#include "bigcoreaffinity.h"

#define GLFW_CLIENT_API 0x22001
/* Consider GLFW_NO_API as Vulkan API */
#define GLFW_NO_API 0
#define GLFW_OPENGL_API 0x30001

// This means that the function is an external API and that it will be used
#define EXTERNAL_API __attribute__((used))
// This means that you are forced to have this function/variable for ABI compatibility
#define ABI_COMPAT __attribute__((unused))

EGLConfig config;
struct PotatoBridge potatoBridge;

void* loadTurnipVulkan();
void calculateFPS();

extern void updateMonitorSize(int width, int height);
extern jboolean ensureGlfwNativeBridgeInitialized(JNIEnv *env);

EXTERNAL_API void pojavTerminate() {
    printf("EGLBridge: Terminating\n");

    switch (pojav_environ->config_renderer) {
        case RENDERER_GL4ES: {
            eglMakeCurrent_p(potatoBridge.eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface_p(potatoBridge.eglDisplay, potatoBridge.eglSurface);
            eglDestroyContext_p(potatoBridge.eglDisplay, potatoBridge.eglContext);
            eglTerminate_p(potatoBridge.eglDisplay);
            eglReleaseThread_p();

            potatoBridge.eglContext = EGL_NO_CONTEXT;
            potatoBridge.eglDisplay = EGL_NO_DISPLAY;
            potatoBridge.eglSurface = EGL_NO_SURFACE;
        } break;

            //case RENDERER_VIRGL:
        case RENDERER_VK_ZINK: {
            // Nothing to do here
        } break;
    }
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_setupBridgeWindow(JNIEnv* env, ABI_COMPAT jclass clazz, jobject surface) {
    pojav_environ->pojavWindow = ANativeWindow_fromSurface(env, surface);
    if (br_setup_window) br_setup_window();
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_utils_JREUtils_releaseBridgeWindow(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass clazz) {
    ANativeWindow_release(pojav_environ->pojavWindow);
}

EXTERNAL_API void* pojavGetCurrentContext() {
    if (pojav_environ->config_renderer == RENDERER_VIRGL)
        return virglGetCurrentContext();

    return br_get_current();
}

static void set_vulkan_ptr(void* ptr) {
    char envval[64];
    sprintf(envval, "%"PRIxPTR, (uintptr_t)ptr);
    setenv("VULKAN_PTR", envval, 1);
}

void load_vulkan() {
    const char* zinkPreferSystemDriver = getenv("POJAV_ZINK_PREFER_SYSTEM_DRIVER");
    int deviceApiLevel = android_get_device_api_level();
    if (zinkPreferSystemDriver == NULL && deviceApiLevel >= 28) {
#ifdef ADRENO_POSSIBLE
        void* result = loadTurnipVulkan();
        if (result != NULL)
        {
            printf("AdrenoSupp: Loaded %s, loader address: %p\n", getenv("DRIVER_VK_LIB") ? getenv("DRIVER_VK_LIB") : "Turnip", result);
            set_vulkan_ptr(result);
            return;
        }
#endif
    }

    printf("OSMDroid: Loading Vulkan regularly...\n");
    void* vulkanPtr = dlopen("libvulkan.so", RTLD_LAZY | RTLD_LOCAL);
    printf("OSMDroid: Loaded Vulkan, ptr=%p\n", vulkanPtr);
    set_vulkan_ptr(vulkanPtr);
}

// From Amethist in 08/06/26
int pojavInitOpenGL() {
    // Opção "afinidade de núcleo grande": prende a thread de renderização (a que chama
    // pojavInitOpenGL, tanto pelo GLFW quanto pelo SDL) no núcleo mais rápido.
    if(getenv("POJAV_BIG_CORE_AFFINITY") != NULL) bigcore_set_affinity();

    // Only affects GL4ES as of now
    const char *forceVsync = getenv("FORCE_VSYNC");
    if (forceVsync != NULL && strcmp(forceVsync, "true") == 0)
        pojav_environ->force_vsync = true;

    // NOTE: Override for now.
    const char *renderer = getenv("POJAV_RENDERER");
    if (renderer == NULL) renderer = "";
    if (strncmp("opengles", renderer, 8) == 0) {
        pojav_environ->config_renderer = RENDERER_GL4ES;
        if (!strcmp(renderer, "opengles3_desktopgl_zink_kopper")) {
            load_vulkan();
            setenv("GALLIUM_DRIVER", "zink", 1);
            setenv("MESA_ANDROID_NO_KMS_SWRAST", "1", 1);
            setenv("MESA_LOADER_DRIVER_OVERRIDE", "zink", 1);
        }
        set_gl_bridge_tbl();
    } else if (strcmp(renderer, "vulkan_zink") == 0) {
        pojav_environ->config_renderer = RENDERER_VK_ZINK;
        load_vulkan();
        setenv("GALLIUM_DRIVER","zink",1);
        set_osm_bridge_tbl();
    } else if (strcmp(renderer, "gallium_virgl") == 0) {
        // VirGL não usa a tabela de pontes (br_*): o OSMesa fala com o servidor vtest, que desenha via EGL.
        // Sem este ramo br_init ficava NULL e a chamada abaixo pulava para o endereço 0 (SIGSEGV pc=0).
        pojav_environ->config_renderer = RENDERER_VIRGL;
        setenv("GALLIUM_DRIVER", "virpipe", 1);
        if (!loadSymbolsVirGL()) {
            printf("VirGL: failed to load symbols, renderer will not work\n");
            return 0;
        }
        virglInit();
        return 0;
    } else printf("EGLBridge: Renderer was not configured as a bridge. Consider adding \"opengles\" to the start of renderer name if it crashes\n");
    if (br_init == NULL) {
        printf("EGLBridge: no bridge for renderer \"%s\", skipping bridge init\n", renderer);
        return 0;
    }
    if(br_init()) {
        br_setup_window();
    }
    return 0;
}

// 获取当前线程的 JNIEnv（未附着则先 Attach，不 Detach，保留渲染线程的附着状态）
static JNIEnv *get_attached_env_for_renderer(JavaVM *jvm) {
    JNIEnv *jvm_env = NULL;
    jint env_result = (*jvm)->GetEnv(jvm, (void **) &jvm_env, JNI_VERSION_1_4);
    if (env_result == JNI_EDETACHED) {
        env_result = (*jvm)->AttachCurrentThread(jvm, &jvm_env, NULL);
    }
    if (env_result != JNI_OK) {
        printf("get_attached_env failed: %i\n", env_result);
        return NULL;
    }
    return jvm_env;
}

EXTERNAL_API int pojavInit() {
    if (pojav_environ == NULL) {
        fprintf(stderr, "pojavInit: pojav_environ is NULL\n");
        return 0;
    }

    if (pojav_environ->runtimeJavaVMPtr == NULL) {
        fprintf(stderr, "pojavInit: runtimeJavaVMPtr is NULL\n");
        return 0;
    }

    pojav_environ->glfwThreadVmEnv =
            get_attached_env_for_renderer(
                    pojav_environ->runtimeJavaVMPtr
            );

    if (pojav_environ->glfwThreadVmEnv == NULL) {
        fprintf(stderr, "pojavInit: failed to get JNIEnv\n");
        return 0;
    }

    if (!ensureGlfwNativeBridgeInitialized(
            pojav_environ->glfwThreadVmEnv)) {
        fprintf(stderr,
                "pojavInit: GLFW bridge is not initialized\n");
        return 0;
    }

    if (pojav_environ->pojavWindow == NULL) {
        fprintf(stderr, "pojavInit: pojavWindow is NULL\n");
        return 0;
    }

    ANativeWindow_acquire(pojav_environ->pojavWindow);

    pojav_environ->savedWidth =
            ANativeWindow_getWidth(pojav_environ->pojavWindow);

    pojav_environ->savedHeight =
            ANativeWindow_getHeight(pojav_environ->pojavWindow);

    ANativeWindow_setBuffersGeometry(
            pojav_environ->pojavWindow,
            pojav_environ->savedWidth,
            pojav_environ->savedHeight,
            AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM
    );

    updateMonitorSize(
            pojav_environ->savedWidth,
            pojav_environ->savedHeight
    );

    pojavInitOpenGL();
    return 1;
}

EXTERNAL_API void pojavSetWindowHint(int hint, int value) {
    if (hint != GLFW_CLIENT_API) return;
    switch (value) {
        case GLFW_NO_API:
            pojav_environ->config_renderer = RENDERER_VULKAN;
            /* Nothing to do: initialization is handled in Java-side */
            // pojavInitVulkan();
            break;
        case GLFW_OPENGL_API: {
            const char *renderer = getenv("POJAV_RENDERER");
            if (renderer == NULL) renderer = "";
            if (!strncmp("opengles", renderer, 8)) {
                pojav_environ->config_renderer = RENDERER_GL4ES;
            } else if (!strcmp(renderer, "vulkan_zink")) {
                pojav_environ->config_renderer = RENDERER_VK_ZINK;
            }
            break;
        }
        default:
            printf("GLFW: Unimplemented API 0x%x\n", value);
            abort();
    }
}

/*
 * Sem janela (app em segundo plano, tela desligada, troca de app), as pontes passam a desenhar num pbuffer 1x1 (GL)
 * ou num buffer falso (OSMesa/Zink). Ali não existe vsync, então o jogo rodava sem limite de FPS escondido: CPU e
 * GPU a 100%, celular esquentando e, ao voltar, o aparelho já estava com o clock reduzido (lag) ou o Android matava
 * o processo por consumo. Enquanto a janela principal não existe, segura cada quadro em ~10 FPS, como o próprio
 * Minecraft faz quando a janela está minimizada no PC.
 */
#define BACKGROUND_FRAME_US 100000

static void throttleWhenWindowless(void) {
    basic_render_window_t *current = br_get_current != NULL ? br_get_current() : NULL;
    if (current == NULL || current != pojav_environ->mainWindowBundle) return;
    if (current->nativeSurface != NULL || current->newNativeSurface != NULL) return;
    if (current->state == STATE_RENDERER_NEW_WINDOW) return;

    static struct timespec last = {0, 0};
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    long elapsedUs = (now.tv_sec - last.tv_sec) * 1000000L + (now.tv_nsec - last.tv_nsec) / 1000L;
    if (last.tv_sec != 0 && elapsedUs >= 0 && elapsedUs < BACKGROUND_FRAME_US) {
        usleep((useconds_t) (BACKGROUND_FRAME_US - elapsedUs));
        clock_gettime(CLOCK_MONOTONIC, &now);
    }
    last = now;
}

EXTERNAL_API void pojavSwapBuffers() {
    calculateFPS();

    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_swap_buffers();
        throttleWhenWindowless();
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglSwapBuffers();
    }

}

static void makeCurrentInternal(void* window);

// Minecraft 26.x (SDL) com OSMesa: o contexto é criado pelo SDL (native_hooks/sdl_window_hook.c). O LWJGL do Pojav
// chama glfwMakeContextCurrent(GLFW.mainContext) dentro de GL.createCapabilities (fixPojavGLContext); no 26.x o
// GLFW nunca criou janela, mainContext é 0 e isso tiraria de uso o contexto do SDL. Com o SDL dono do contexto, o
// "desativar" vindo do GLFW é ignorado; o SDL usa pojavSdlMakeCurrent.
static bool sdlOwnsContext = false;

EXTERNAL_API void pojavSetSdlOwnsContext(bool owns) {
    sdlOwnsContext = owns;
}

EXTERNAL_API void pojavSdlMakeCurrent(void* window) {
    makeCurrentInternal(window);
}

EXTERNAL_API void pojavMakeCurrent(void* window) {
    if (window == NULL && sdlOwnsContext) return;
    makeCurrentInternal(window);
}

static void makeCurrentInternal(void* window) {
    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_make_current((basic_render_window_t*)window);
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglMakeCurrent(window);
    }

}

EXTERNAL_API void* pojavCreateContext(void* contextSrc) {
    if (pojav_environ->config_renderer == RENDERER_VULKAN)
        return (void *) pojav_environ->pojavWindow;

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
        return virglCreateContext(contextSrc);

    return br_init_context((basic_render_window_t*)contextSrc);
}

void* maybe_load_vulkan() {
    // We use the env var because
    // 1. it's easier to do that
    // 2. it won't break if something will try to load vulkan and osmesa simultaneously
    if(getenv("VULKAN_PTR") == NULL) load_vulkan();
    return (void*) strtoul(getenv("VULKAN_PTR"), NULL, 0x10);
}

static int frameCount = 0;
static int fps = 0;
static time_t lastTime = 0;

void calculateFPS() {
    frameCount++;
    time_t currentTime = time(NULL);

    if (currentTime != lastTime) {
        lastTime = currentTime;
        fps = frameCount;
        frameCount = 0;
    }
}

EXTERNAL_API JNIEXPORT jint JNICALL
Java_org_lwjgl_glfw_CallbackBridge_getCurrentFps(JNIEnv *env, jclass clazz) {
    return fps;
}

EXTERNAL_API JNIEXPORT jlong JNICALL
Java_org_lwjgl_vulkan_VK_getVulkanDriverHandle(ABI_COMPAT JNIEnv *env, ABI_COMPAT jclass thiz) {
    printf("EGLBridge: LWJGL-side Vulkan loader requested the Vulkan handle\n");
    return (jlong) maybe_load_vulkan();
}

EXTERNAL_API void pojavSwapInterval(int interval) {
    if (pojav_environ->config_renderer == RENDERER_VK_ZINK
     || pojav_environ->config_renderer == RENDERER_GL4ES)
    {
        br_swap_interval(interval);
    }

    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        virglSwapInterval(interval);
    }

}

