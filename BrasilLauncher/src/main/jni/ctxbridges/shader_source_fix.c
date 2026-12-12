/*
 * BrasilLauncher - correções de código de shader antes de chegar ao renderizador.
 *
 * Minecraft 26.3 (OIT, "Improved Transparency") grava as saídas do fragment shader em um laço:
 *
 *     layout(location = 0) out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT];
 *     for (int attachmentIndex = 0; attachmentIndex < OIT_COEFF_ATTACHMENT_COUNT; attachmentIndex++) {
 *         for (int i = 0; i < 4; i++) {
 *             coeff[attachmentIndex][i] = coefficients[attachmentIndex * 4 + i];
 *         }
 *     }
 *
 * O GLSL de desktop aceita, mas o GLSL ES 3.x só deixa indexar um array de SAÍDA com expressão
 * constante. O MobileGlues traduz o shader para GLSL ES mantendo o laço e o compilador do Mali
 * recusa ("S0015: Outputs declared as arrays may only be indexed by a constant integral
 * expression"); o do Adreno é mais tolerante. Sem isso as pipelines terrain/clouds/entity/text com
 * OIT não compilam e o jogo cai quando a "Transparência aprimorada" está ligada.
 *
 * Aqui o laço é trocado pela mesma conta desenrolada, com índices constantes, antes do
 * glShaderSource de verdade. Só esse trecho exato é mexido; qualquer outro shader passa intacto.
 */

#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <ctype.h>
#include <stdatomic.h>
#include <stdint.h>

#include "shader_source_fix.h"

typedef unsigned int bl_GLuint;
typedef int bl_GLsizei;
typedef int bl_GLint;
typedef char bl_GLchar;
typedef void (*bl_glShaderSource_t)(bl_GLuint, bl_GLsizei, const bl_GLchar *const *, const bl_GLint *);

static bl_glShaderSource_t g_real_glShaderSource = NULL;
static atomic_int g_logged = 0;

/* Copia s sem espaços em branco (para comparar trechos de código ignorando a formatação). */
static char *strip_spaces(const char *s, size_t len) {
    char *out = malloc(len + 1);
    if (out == NULL) return NULL;
    size_t j = 0;
    for (size_t i = 0; i < len; i++) {
        if (!isspace((unsigned char) s[i])) out[j++] = s[i];
    }
    out[j] = '\0';
    return out;
}

static int is_ident(char c) {
    return isalnum((unsigned char) c) || c == '_';
}

/* Posição do '}' que fecha o '{' em open (ou -1). */
static long match_brace(const char *src, size_t len, size_t open) {
    int depth = 0;
    for (size_t i = open; i < len; i++) {
        if (src[i] == '{') depth++;
        else if (src[i] == '}') {
            depth--;
            if (depth == 0) return (long) i;
        }
    }
    return -1;
}

static const char *const kOitLoopHeader =
        "for(intattachmentIndex=0;attachmentIndex<OIT_COEFF_ATTACHMENT_COUNT;attachmentIndex++)";
static const char *const kOitLoopBody =
        "{for(inti=0;i<4;i++){coeff[attachmentIndex][i]=coefficients[attachmentIndex*4+i];}}";

/*
 * Mesmo resultado do laço, com índices constantes. Até 4 alvos (16 coeficientes, o máximo que o
 * oit_sample.glsl lê: Coeff0..Coeff3). Acima disso fica o laço original (não existe hoje).
 */
static const char *const kOitUnrolled =
        "\n#if OIT_COEFF_ATTACHMENT_COUNT <= 4\n"
        "    coeff[0] = vec4(coefficients[0], coefficients[1], coefficients[2], coefficients[3]);\n"
        "#if OIT_COEFF_ATTACHMENT_COUNT > 1\n"
        "    coeff[1] = vec4(coefficients[4], coefficients[5], coefficients[6], coefficients[7]);\n"
        "#endif\n"
        "#if OIT_COEFF_ATTACHMENT_COUNT > 2\n"
        "    coeff[2] = vec4(coefficients[8], coefficients[9], coefficients[10], coefficients[11]);\n"
        "#endif\n"
        "#if OIT_COEFF_ATTACHMENT_COUNT > 3\n"
        "    coeff[3] = vec4(coefficients[12], coefficients[13], coefficients[14], coefficients[15]);\n"
        "#endif\n"
        "#else\n";
static const char *const kOitUnrolledEnd = "\n#endif\n";

char *bl_fix_shader_source(const char *src, size_t len) {
    if (src == NULL || len == 0) return NULL;
    // Filtro barato: quase todo shader para aqui
    if (memmem(src, len, "OIT_COEFF_ATTACHMENT_COUNT", 26) == NULL) return NULL;

    char *out = NULL;
    size_t out_len = 0, copied = 0, pos = 0;
    int replaced = 0;

    while (pos < len) {
        const char *hit = memmem(src + pos, len - pos, "attachmentIndex", 15);
        if (hit == NULL) break;
        size_t idx = (size_t) (hit - src);

        // Volta até o "for" que abre este cabeçalho (no máximo algumas dezenas de caracteres)
        size_t for_pos = (size_t) -1;
        size_t lim = idx > 64 ? idx - 64 : 0;
        for (size_t k = idx; k-- > lim;) {
            if (k + 3 <= len && memcmp(src + k, "for", 3) == 0 &&
                (k == 0 || !is_ident(src[k - 1])) && !is_ident(src[k + 3])) {
                for_pos = k;
                break;
            }
        }
        if (for_pos == (size_t) -1 || for_pos < copied) {
            pos = idx + 15;
            continue;
        }

        // Cabeçalho "for (...)" e o bloco "{ ... }" que vem em seguida
        const char *close_paren = memchr(src + for_pos, ')', len - for_pos);
        if (close_paren == NULL) break;
        size_t brace = (size_t) (close_paren - src) + 1;
        while (brace < len && isspace((unsigned char) src[brace])) brace++;
        if (brace >= len || src[brace] != '{') {
            pos = idx + 15;
            continue;
        }
        long end = match_brace(src, len, brace);
        if (end < 0) break;

        char *header = strip_spaces(src + for_pos, brace - for_pos);
        char *body = strip_spaces(src + brace, (size_t) end + 1 - brace);
        int match = header != NULL && body != NULL &&
                    strcmp(header, kOitLoopHeader) == 0 && strcmp(body, kOitLoopBody) == 0;
        free(header);
        free(body);
        if (!match) {
            pos = idx + 15;
            continue;
        }

        // Monta: [até o for] + desenrolado + [laço original como queda] + #endif
        size_t loop_len = (size_t) end + 1 - for_pos;
        size_t need = out_len + (for_pos - copied) + strlen(kOitUnrolled) + loop_len + strlen(kOitUnrolledEnd);
        char *grown = realloc(out, need + 1);
        if (grown == NULL) {
            free(out);
            return NULL;
        }
        out = grown;
        memcpy(out + out_len, src + copied, for_pos - copied);
        out_len += for_pos - copied;
        memcpy(out + out_len, kOitUnrolled, strlen(kOitUnrolled));
        out_len += strlen(kOitUnrolled);
        memcpy(out + out_len, src + for_pos, loop_len);
        out_len += loop_len;
        memcpy(out + out_len, kOitUnrolledEnd, strlen(kOitUnrolledEnd));
        out_len += strlen(kOitUnrolledEnd);
        copied = (size_t) end + 1;
        pos = copied;
        replaced = 1;
    }

    if (!replaced) {
        free(out);
        return NULL;
    }
    char *grown = realloc(out, out_len + (len - copied) + 1);
    if (grown == NULL) {
        free(out);
        return NULL;
    }
    out = grown;
    memcpy(out + out_len, src + copied, len - copied);
    out_len += len - copied;
    out[out_len] = '\0';
    return out;
}

static void bl_glShaderSource(bl_GLuint shader, bl_GLsizei count, const bl_GLchar *const *strings,
                              const bl_GLint *lengths) {
    bl_glShaderSource_t real = g_real_glShaderSource;
    if (count <= 0 || strings == NULL) {
        real(shader, count, strings, lengths);
        return;
    }

    // Junta as partes (o Minecraft manda uma só, mas o GL permite várias)
    size_t total = 0;
    for (bl_GLsizei i = 0; i < count; i++) {
        if (strings[i] == NULL) continue;
        total += (lengths != NULL && lengths[i] >= 0) ? (size_t) lengths[i] : strlen(strings[i]);
    }
    const char *joined = NULL;
    char *joined_buf = NULL;
    if (count == 1 && strings[0] != NULL && (lengths == NULL || lengths[0] < 0)) {
        joined = strings[0];
    } else {
        joined_buf = malloc(total + 1);
        if (joined_buf == NULL) {
            real(shader, count, strings, lengths);
            return;
        }
        size_t at = 0;
        for (bl_GLsizei i = 0; i < count; i++) {
            if (strings[i] == NULL) continue;
            size_t l = (lengths != NULL && lengths[i] >= 0) ? (size_t) lengths[i] : strlen(strings[i]);
            memcpy(joined_buf + at, strings[i], l);
            at += l;
        }
        joined_buf[at] = '\0';
        joined = joined_buf;
    }

    char *fixed = bl_fix_shader_source(joined, total);
    free(joined_buf);
    if (fixed == NULL) {
        real(shader, count, strings, lengths);
        return;
    }
    if (atomic_exchange(&g_logged, 1) == 0) {
        printf("BrasilLauncher: shader OIT reescrito com índices constantes (GLSL ES / Mali)\n");
        fflush(stdout);
    }
    const bl_GLchar *one[1] = {fixed};
    real(shader, 1, one, NULL);
    free(fixed);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_PojavRendererInit_nativeWrapShaderSource(JNIEnv *env, jclass clazz, jlong real) {
    (void) env;
    (void) clazz;
    if (real == 0) return 0;
    // O mesmo endereço pode chegar de novo (outro contexto): não embrulha o próprio wrapper
    if ((bl_glShaderSource_t) (intptr_t) real == bl_glShaderSource) return real;
    g_real_glShaderSource = (bl_glShaderSource_t) (intptr_t) real;
    return (jlong) (intptr_t) bl_glShaderSource;
}
