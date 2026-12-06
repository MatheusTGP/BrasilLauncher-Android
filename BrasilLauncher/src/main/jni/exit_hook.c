//
// Created by maks on 15.01.2025.
//
#include "native_hooks/native_hooks.h"

#include <jni.h>
#include <stdbool.h>
#include <bytehook.h>
#include <dlfcn.h>
#include <stdlib.h>
#include "stdio_is.h"
#include "environ/environ.h"
#include <stdatomic.h>
#include <stdio.h>
#include <unistd.h>

JNIEnv *get_attached_env(JavaVM *jvm);

#include <log.h>

static _Atomic bool exit_tripped = false;

static int exit_code = 0;

typedef void (*exit_func)(int);
// Use the exit hook *only* to store the exit code.
static void custom_exit(int code) {
    exit_code = code;
    // Encerra a GameActivity antes de o processo morrer; sem isso o Android recria a Activity ("app died")
    // e o jogo reabre sozinho. Só uma vez (o System.exit do nominal_exit passa por aqui de novo).
    static _Atomic bool finishing = false;
    if (!atomic_exchange(&finishing, true) && pojav_environ->dalvikJavaVMPtr != NULL
        && pojav_environ->bridgeClazz != NULL && pojav_environ->method_onJvmExit != NULL) {
        JNIEnv *dvm_env = get_attached_env(pojav_environ->dalvikJavaVMPtr);
        if (dvm_env != NULL) {
            // Saída com erro (crash do jogo): abre a tela de erro ANTES de fechar a GameActivity (depois disso o
            // app fica sem janela em primeiro plano e o Android bloquearia a abertura da tela).
            if (code != 0) show_exit_message(code, false);
            (*dvm_env)->CallStaticVoidMethod(dvm_env, pojav_environ->bridgeClazz, pojav_environ->method_onJvmExit);
            if ((*dvm_env)->ExceptionCheck(dvm_env)) (*dvm_env)->ExceptionClear(dvm_env);
            // Com a Activity já removida, encerra o processo sem rodar o exit() completo: ele destrói mutexes
            // estáticos (OpenAL, EGL...) enquanto a thread principal ainda desmonta a Activity, e ela abortava com
            // "FORTIFY: pthread_mutex_lock called on a destroyed mutex" ao sair do jogo.
            fflush(NULL);
            _exit(code);
        }
    }
    BYTEHOOK_CALL_PREV(custom_exit, exit_func, code);
    BYTEHOOK_POP_STACK();
}

static void custom_atexit() {
    if(exit_tripped) {
        return;
    }
    exit_tripped = true;
    nominal_exit(exit_code, false);
}

static void create_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    bytehook_stub_t stub_exit = bytehook_hook_all_p(NULL, "exit", &custom_exit, NULL, NULL);
    LOGI("Successfully initialized exit hook, stub: %p", stub_exit);
    // Only apply chmod hooks on devices where the game directory is in games/PojavLauncher
    // which is below API 29
    if(android_get_device_api_level() < 29) {
        create_chmod_hooks(bytehook_hook_all_p);
    }
    create_dlopen_hooks(bytehook_hook_all_p);
    create_sdl_hooks(bytehook_hook_all_p);
    create_sdl_window_hooks(bytehook_hook_all_p);
}

static bool init_hooks() {
    void* bytehook_handle = dlopen("libbytehook.so", RTLD_NOW);
    if(bytehook_handle == NULL) {
        goto dlerror;
    }

    bytehook_hook_all_t bytehook_hook_all_p;
    int (*bytehook_init_p)(int mode, bool debug);

    bytehook_hook_all_p = dlsym(bytehook_handle, "bytehook_hook_all");
    bytehook_init_p = dlsym(bytehook_handle, "bytehook_init");

    if(bytehook_hook_all_p == NULL || bytehook_init_p == NULL) {
        goto dlerror;
    }
    int bhook_status = bytehook_init_p(BYTEHOOK_MODE_AUTOMATIC, false);
    if(bhook_status == BYTEHOOK_STATUS_CODE_OK) {
        create_hooks(bytehook_hook_all_p);
        return true;
    } else {
        LOGE("bytehook_init failed (%i)", bhook_status);
        dlclose(bytehook_handle);
        return false;
    }

    dlerror:
    if(bytehook_handle != NULL) dlclose(bytehook_handle);
    LOGE("Failed to load hook library: %s", dlerror());
    return false;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_utils_JREUtils_initializeGameExitHook(JNIEnv *env, jclass clazz) {
    // init_hooks() instala o hook de exit e também os de SDL/dlsym (como o Amethyst faz); antes só o de exit
    // era instalado e os hooks nativos de SDL nunca ficavam ativos.
    bool hookReady = init_hooks();
    if(!hookReady){
        // If we can't hook, register atexit(). This won't report a proper error code,
        // but it will prevent a SIGSEGV or a SIGABRT from the depths of Dalvik that happens
        // on exit().
        atexit(custom_atexit);
    }
}