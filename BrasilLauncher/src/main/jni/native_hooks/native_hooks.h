//
// Created by maks on 23.01.2025.
//

#ifndef POJAVLAUNCHER_NATIVE_HOOKS_H
#define POJAVLAUNCHER_NATIVE_HOOKS_H

#include <bytehook.h>

typedef bytehook_stub_t (*bytehook_hook_all_t)(const char *callee_path_name, const char *sym_name, void *new_func,
                                               bytehook_hooked_t hooked, void *hooked_arg);

void create_chmod_hooks(bytehook_hook_all_t bytehook_hook_all_p);
void create_sdl_hooks(bytehook_hook_all_t bytehook_hook_all_p);
void create_dlopen_hooks(bytehook_hook_all_t bytehook_hook_all_p);

/* sdl_window_hook.c: janela única, EGL/ES e carregador Vulkan do SDL (portado do ZalithLauncher2) */
void create_sdl_window_hooks(bytehook_hook_all_t bytehook_hook_all_p);
/* Troca o resultado do dlsym de símbolos SDL_* pelo proxy; NULL = não intercepta */
void *sdlDlsymProxy(const char *symbol, void *real);

#endif //POJAVLAUNCHER_NATIVE_HOOKS_H
