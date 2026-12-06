//
// Created by Vera-Firefly on 20.08.2024.
//

#include <android/native_window.h>
#include <stdio.h>
#include <unistd.h>
#include <pthread.h>
#include <dlfcn.h>
#include <assert.h>
#include <malloc.h>
#include <stdlib.h>
#include "environ/environ.h"
#include "virgl_bridge.h"
#include "egl_loader.h"
#include "osmesa_loader.h"
#include "renderer_config.h"

int (*vtest_main_p)(int argc, char **argv);
void (*vtest_swap_buffers_p)(void);

static OSMesaContext virgl_context;

void *egl_make_current(void *window) {
    if (pojav_environ->config_renderer == RENDERER_VIRGL)
    {
        EGLBoolean success = eglMakeCurrent_p(
                potatoBridge.eglDisplay,
                window==0 ? (EGLSurface *) 0 : potatoBridge.eglSurface,
                window==0 ? (EGLSurface *) 0 : potatoBridge.eglSurface,
                /* window==0 ? EGL_NO_CONTEXT : */ (EGLContext *) window
        );

        // eglGetError() devolve um EGLint: imprimir com %p lia 64 bits de um registrador de 32.
        if (success == EGL_FALSE)
            printf("EGLBridge: Error: eglMakeCurrent() failed: 0x%x\n", (unsigned) eglGetError_p());
        else printf("EGLBridge: eglMakeCurrent() succeed!\n");

        printf("VirGL: vtest_main = %p\n", vtest_main_p);
        printf("VirGL: Calling VTest server's main function\n");
        vtest_main_p(3, (char*[]){"vtest", "--no-loop-or-fork", "--use-gles", NULL, NULL});
    }
    // Antes só o `else` retornava: o ramo principal terminava a função sem return (comportamento indefinido).
    return NULL;
}

bool loadSymbolsVirGL() {
    dlsym_OSMesa();
    dlsym_EGL();

    // Buffer na pilha: o calloc() anterior vazava 1 KB quando o dlopen falhava (retorno antecipado sem free) e o
    // sprintf() sem limite com getenv() nulo derrubava o processo.
    const char *nativeDir = getenv("POJAV_NATIVEDIR");
    if (nativeDir == NULL) {
        printf("VirGL: POJAV_NATIVEDIR nao definido\n");
        return false;
    }
    char fileName[1024];
    snprintf(fileName, sizeof(fileName), "%s/libvirgl_test_server.so", nativeDir);
    void *handle = dlopen(fileName, RTLD_LAZY);
    printf("VirGL: libvirgl_test_server = %p\n", handle);
    if (!handle) {
        printf("VirGL: %s\n", dlerror());
        return false;
    }
    vtest_main_p = dlsym(handle, "vtest_main");
    vtest_swap_buffers_p = dlsym(handle, "vtest_swap_buffers");

    return vtest_main_p != NULL && vtest_swap_buffers_p != NULL;
}

int virglInit() {
    if (pojav_environ->config_renderer != RENDERER_VIRGL)
        return 0;

    if (potatoBridge.eglDisplay == NULL || potatoBridge.eglDisplay == EGL_NO_DISPLAY)
    {
        potatoBridge.eglDisplay = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
        if (potatoBridge.eglDisplay == EGL_NO_DISPLAY)
        {
            printf("EGLBridge: Error eglGetDefaultDisplay() failed: 0x%x\n", (unsigned) eglGetError_p());
            return 0;
        }
    }

    printf("EGLBridge: Initializing\n");
    if (!eglInitialize_p(potatoBridge.eglDisplay, NULL, NULL))
    {
        printf("EGLBridge: Error eglInitialize() failed: 0x%x\n", (unsigned) eglGetError_p());
        return 0;
    }

    static const EGLint attribs[] = {
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            // Minecraft required on initial 24
            EGL_DEPTH_SIZE, 24,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_NONE
    };

    EGLint num_configs;
    EGLint vid;

    if (!eglChooseConfig_p(potatoBridge.eglDisplay, attribs, &config, 1, &num_configs))
    {
        printf("EGLBridge: Error couldn't get an EGL visual config: 0x%x\n", (unsigned) eglGetError_p());
        return 0;
    }

    assert(config);
    assert(num_configs > 0);

    if (!eglGetConfigAttrib_p(potatoBridge.eglDisplay, config, EGL_NATIVE_VISUAL_ID, &vid))
    {
        printf("EGLBridge: Error eglGetConfigAttrib() failed: 0x%x\n", (unsigned) eglGetError_p());
        return 0;
    }

    ANativeWindow_setBuffersGeometry(pojav_environ->pojavWindow, 0, 0, vid);

    eglBindAPI_p(EGL_OPENGL_ES_API);

    potatoBridge.eglSurface = eglCreateWindowSurface_p(potatoBridge.eglDisplay, config, pojav_environ->pojavWindow, NULL);

    if (!potatoBridge.eglSurface)
    {
        printf("EGLBridge: Error eglCreateWindowSurface failed: 0x%x\n", (unsigned) eglGetError_p());
        return 0;
    }

    {
        // A chamada fica fora do assert(): com NDEBUG (release) o assert some inteiro e `val` ficava sem inicializar.
        EGLint val = 0;
        EGLBoolean gotSurfaceType = eglGetConfigAttrib_p(potatoBridge.eglDisplay, config, EGL_SURFACE_TYPE, &val);
        assert(gotSurfaceType);
        (void) gotSurfaceType;
        assert(val & EGL_WINDOW_BIT);
    }

    printf("EGLBridge: Initialized!\n");
    printf("EGLBridge: ThreadID=%d\n", gettid());
    printf("EGLBridge: EGLDisplay=%p, EGLSurface=%p\n",
           potatoBridge.eglDisplay,
           potatoBridge.eglSurface
    );

    // Init EGL context and vtest server
    const EGLint ctx_attribs[] = {
            EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL_NONE
    };

    EGLContext* ctx = eglCreateContext_p(potatoBridge.eglDisplay, config, NULL, ctx_attribs);
    printf("VirGL: created EGL context %p\n", ctx);

    pthread_t t;
    if (pthread_create(&t, NULL, egl_make_current, (void *)ctx) == 0)
        pthread_detach(t); // ninguém dá join: sem detach os recursos da thread nunca eram devolvidos
    usleep(100*1000); // need enough time for the server to init

    if (OSMesaCreateContext_p == NULL)
    {
        printf("OSMDroid: %s\n",dlerror());
        return 0;
    }

    return 0;
}

void *virglCreateContext(void *contextSrc) {
    printf("OSMDroid: generating context\n");

    OSMesaContext osmesa_share = NULL;
    if (contextSrc != NULL) osmesa_share = contextSrc;

    OSMesaContext context = OSMesaCreateContext_p(OSMESA_RGBA, osmesa_share);
    if (context == NULL) {
        printf("[ VirGL Bridge ] OSMesaContext is Null!!!\n");
        return NULL;
    }

    virgl_context = context;
    printf("[ VirGL Bridge ] context = %p\n", context);

    return context;
}

void *virglGetCurrentContext() {
    return virgl_context;
}

static bool onMakeCurrent = false;

// O OSMesa exige um buffer de usuario gravavel como buffer de cor (largura * altura * 4 bytes). A apresentacao em si sai
// pelo servidor vtest, com o EGL dele, e nao passa por essa memoria, mas ela precisa ser gravavel de verdade: antes aqui
// ia o endereco da funcao libc setbuffer(), uma area somente leitura, e o primeiro flush derrubava o jogo com SIGSEGV.
// (Correcao equivalente a do ZalithLauncher2, commit 0bb6ea8.)
static void *virgl_framebuffer = NULL;
static int virgl_fb_width = 0;
static int virgl_fb_height = 0;

// Se a alocacao falhar, o buffer antigo fica como estava (retorna NULL) e quem chamou pula esta ligacao
static void *virgl_ensure_framebuffer(int width, int height) {
    if (width <= 0 || height <= 0) return NULL;
    if (virgl_framebuffer != NULL && virgl_fb_width == width && virgl_fb_height == height) {
        return virgl_framebuffer;
    }
    void *buffer = calloc((size_t) width * (size_t) height, 4);
    if (buffer == NULL) {
        printf("VirGL: allocate %dx%d OSMesa color buffer failed\n", width, height);
        return NULL;
    }
    free(virgl_framebuffer);
    virgl_framebuffer = buffer;
    virgl_fb_width = width;
    virgl_fb_height = height;
    return virgl_framebuffer;
}

void virglMakeCurrent(void *window) {
    if (!onMakeCurrent)
        printf("OSMDroid: making current\n");

    void *framebuffer = virgl_ensure_framebuffer(pojav_environ->savedWidth, pojav_environ->savedHeight);
    if (framebuffer == NULL) return;

    OSMesaMakeCurrent_p(virgl_context, framebuffer, GL_UNSIGNED_BYTE, pojav_environ->savedWidth, pojav_environ->savedHeight);

    glClear_p(GL_COLOR_BUFFER_BIT);
    glClearColor_p(0.4f, 0.4f, 0.4f, 1.0f);

    int pixelsArr[4];
    glReadPixels_p(0, 0, 1, 1, GL_RGB, GL_INT, &pixelsArr);

    if (!onMakeCurrent)
    {
        onMakeCurrent = true;
        printf("OSMDroid: vendor: %s\n",glGetString_p(GL_VENDOR));
        printf("OSMDroid: renderer: %s\n",glGetString_p(GL_RENDERER));

        virglSwapBuffers();
    }
}

void virglSwapBuffers() {
    glFinish_p();
    vtest_swap_buffers_p();
}

void virglSwapInterval(int interval) {
    eglSwapInterval_p(potatoBridge.eglDisplay, interval);
}
