//
// Created by maks on 21.09.2022.
//
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <dlfcn.h>
#include <string.h>
#include "br_loader.h"
#include "egl_loader.h"

EGLBoolean (*eglMakeCurrent_p) (EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx);
EGLBoolean (*eglDestroyContext_p) (EGLDisplay dpy, EGLContext ctx);
EGLBoolean (*eglDestroySurface_p) (EGLDisplay dpy, EGLSurface surface);
EGLBoolean (*eglTerminate_p) (EGLDisplay dpy);
EGLBoolean (*eglReleaseThread_p) (void);
EGLContext (*eglGetCurrentContext_p) (void);
EGLDisplay (*eglGetDisplay_p) (NativeDisplayType display);
EGLBoolean (*eglInitialize_p) (EGLDisplay dpy, EGLint *major, EGLint *minor);
EGLBoolean (*eglChooseConfig_p) (EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config);
EGLBoolean (*eglGetConfigAttrib_p) (EGLDisplay dpy, EGLConfig config, EGLint attribute, EGLint *value);
EGLBoolean (*eglBindAPI_p) (EGLenum api);
EGLSurface (*eglCreatePbufferSurface_p) (EGLDisplay dpy, EGLConfig config, const EGLint *attrib_list);
EGLSurface (*eglCreateWindowSurface_p) (EGLDisplay dpy, EGLConfig config, NativeWindowType window, const EGLint *attrib_list);
EGLBoolean (*eglSwapBuffers_p) (EGLDisplay dpy, EGLSurface draw);
EGLint (*eglGetError_p) (void);
EGLContext (*eglCreateContext_p) (EGLDisplay dpy, EGLConfig config, EGLContext share_list, const EGLint *attrib_list);
EGLBoolean (*eglSwapInterval_p) (EGLDisplay dpy, EGLint interval);
EGLSurface (*eglGetCurrentSurface_p) (EGLint readdraw);
EGLBoolean (*eglQuerySurface_p)(EGLDisplay display, EGLSurface surface, EGLint attribute, EGLint * value);

void dlsym_EGL() {
    void* dl_handle = NULL;
    char* eglName = NULL;
    char* gles = getenv("LIBGL_GLES");

    if (gles && !strncmp(gles, "libGLESv2_angle.so", 18))
    {
        eglName = "libEGL_angle.so";
    } else {
        eglName = getenv("POJAVEXEC_EGL");
    }

    // O EGL do Mesa (Kopper Zink Legado e o do Mesa 26.3) precisa do libcutils já carregado de forma global
    if (eglName && (!strcmp(eglName, "libEGL_mesa.so") || !strcmp(eglName, "libEGL_mesa26.so"))) {
        if (dlopen("libcutils.so", RTLD_GLOBAL | RTLD_NOW) == NULL) {
            fprintf(stderr, "EGLBridge: could not preload libcutils.so: %s\n", dlerror());
        }
    }

    if (eglName)
        dl_handle = dlopen(eglName, RTLD_LOCAL | RTLD_LAZY);

    if (dl_handle == NULL)
        dl_handle = dlopen("libEGL.so", RTLD_LOCAL | RTLD_LAZY);

    if (dl_handle == NULL) abort();

    eglBindAPI_p = GLGetProcAddress(dl_handle, "eglBindAPI");
    eglChooseConfig_p = GLGetProcAddress(dl_handle, "eglChooseConfig");
    eglCreateContext_p = GLGetProcAddress(dl_handle, "eglCreateContext");
    eglCreatePbufferSurface_p = GLGetProcAddress(dl_handle, "eglCreatePbufferSurface");
    eglCreateWindowSurface_p = GLGetProcAddress(dl_handle, "eglCreateWindowSurface");
    eglDestroyContext_p = GLGetProcAddress(dl_handle, "eglDestroyContext");
    eglDestroySurface_p = GLGetProcAddress(dl_handle, "eglDestroySurface");
    eglGetConfigAttrib_p = GLGetProcAddress(dl_handle, "eglGetConfigAttrib");
    eglGetCurrentContext_p = GLGetProcAddress(dl_handle, "eglGetCurrentContext");
    eglGetDisplay_p = GLGetProcAddress(dl_handle, "eglGetDisplay");
    eglGetError_p = GLGetProcAddress(dl_handle, "eglGetError");
    eglInitialize_p = GLGetProcAddress(dl_handle, "eglInitialize");
    eglMakeCurrent_p = GLGetProcAddress(dl_handle, "eglMakeCurrent");
    eglSwapBuffers_p = GLGetProcAddress(dl_handle, "eglSwapBuffers");
    eglReleaseThread_p = GLGetProcAddress(dl_handle, "eglReleaseThread");
    eglSwapInterval_p = GLGetProcAddress(dl_handle, "eglSwapInterval");
    eglTerminate_p = GLGetProcAddress(dl_handle, "eglTerminate");
    eglGetCurrentSurface_p = GLGetProcAddress(dl_handle,"eglGetCurrentSurface");
    eglQuerySurface_p = GLGetProcAddress(dl_handle, "eglQuerySurface");

    // SimpleFPEWrapper (SFPEW_LAYER=1, ligado pelo Java no MobileGlues): a camada que completa o OpenGL antigo (pipeline
    // fixo: glBegin, matrizes, luz...) por cima do MobileGlues, para ele rodar as versões antigas do jogo. Como no
    // FoldCraftLauncher, criar/trocar/destruir o contexto e mostrar o quadro passam pela camada (ela guarda o contexto de
    // cada thread e esvazia o lote do modo imediato antes do swap). O EGL "de verdade" ela acha por SFPEW_EGL.
    // Faltando a camada ou uma das funções, tudo continua no EGL de baixo.
    if (getenv("SFPEW_LAYER") != NULL) {
        void* wrapper = dlopen("libSimpleFPEWrapper.so", RTLD_NOW | RTLD_LOCAL);
        void* (*sfpew_get_proc)(const char*) = wrapper != NULL ? (void* (*)(const char*)) dlsym(wrapper, "eglGetProcAddress") : NULL;
        void* make_current = sfpew_get_proc != NULL ? sfpew_get_proc("eglMakeCurrent") : NULL;
        void* swap_buffers = sfpew_get_proc != NULL ? sfpew_get_proc("eglSwapBuffers") : NULL;
        if (make_current != NULL && swap_buffers != NULL) {
            eglMakeCurrent_p = make_current;
            eglSwapBuffers_p = swap_buffers;
            // Criar e destruir andam juntos: a camada não pode criar um contexto que o EGL de baixo vai destruir
            void* create_context = sfpew_get_proc("eglCreateContext");
            void* destroy_context = sfpew_get_proc("eglDestroyContext");
            if (create_context != NULL && destroy_context != NULL) {
                eglCreateContext_p = create_context;
                eglDestroyContext_p = destroy_context;
            } else {
                printf("EGLLoader: SFPEW sem eglCreateContext/eglDestroyContext; os contextos ficam no EGL de baixo\n");
            }
            printf("EGLLoader: SimpleFPEWrapper ligado (SFPEW_EGL=%s)\n", getenv("SFPEW_EGL") ? getenv("SFPEW_EGL") : "(nulo)");
        } else {
            printf("EGLLoader: SimpleFPEWrapper não carregou (%s); seguindo sem a camada\n", wrapper == NULL ? dlerror() : "funções ausentes");
        }
    }
}
