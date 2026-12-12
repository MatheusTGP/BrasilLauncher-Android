#ifndef BL_SHADER_SOURCE_FIX_H
#define BL_SHADER_SOURCE_FIX_H

#include <stddef.h>

/*
 * Devolve uma cópia (malloc) do código do shader com as correções para GLSL ES aplicadas, ou NULL
 * quando não há nada a mudar (aí vale o código original).
 */
char *bl_fix_shader_source(const char *src, size_t len);

#endif
