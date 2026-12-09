#include <jni.h>
#include <sys/types.h>
#include <stdbool.h>
#include <unistd.h>
#include <pthread.h>
#include <stdio.h>
#include <fcntl.h>
#include <string.h>
#include <errno.h>
#include <stdlib.h>
#include <environ/environ.h>

#include "stdio_is.h"

//
// Created by maks on 17.02.21.
//

static volatile jobject exitTrap_ctx;
static volatile jclass exitTrap_exitClass;
static volatile jmethodID exitTrap_staticMethod;
static JavaVM *exitTrap_jvm;

static int pfd[2];
static pthread_t logger;
static jmethodID logger_onEventLogged;
static volatile jobject logListener = NULL;
static int latestlog_fd = -1;

static bool recordBuffer(char* buf, ssize_t len) {
    if (strstr(buf, "Session ID is")) return false;
    if (latestlog_fd != -1)
    {
        // No fdatasync here: it used to run after EVERY chunk of output and made each log line wait for the flash storage
        // (thousands of times while mods load: I/O stalls and heat). write() already puts the data in the kernel page cache,
        // which survives the app process dying or being killed; only a power loss of the whole phone could lose it.
        write(latestlog_fd, buf, len);
    }
    return true;
}

/*
 * NewStringUTF só aceita "UTF-8 modificado". A saída do jogo chega em pedaços de até 2 KB que podem cortar um caractere
 * acentuado no meio, e pode trazer emoji (4 bytes) ou bytes que não são UTF-8. Com o CheckJNI ligado (todo APK debug)
 * isso abortava o processo do jogo ("input is not valid Modified UTF-8"); sem ele, o texto chegava quebrado.
 * Copia [in] para [out] só com sequências válidas de 1 a 3 bytes; o resto vira '?'. Uma sequência incompleta no fim
 * do pedaço não é copiada: devolve quantos bytes do fim ficaram para juntar com a próxima leitura.
 */
static size_t sanitize_modified_utf8(const unsigned char *in, size_t len, char *out, size_t *outLen) {
    size_t i = 0, o = 0;
    while (i < len) {
        unsigned char c = in[i];
        size_t need;
        if (c == 0) { i++; continue; }
        if (c < 0x80) { out[o++] = (char) c; i++; continue; }
        if (c >= 0xC2 && c <= 0xDF) need = 2;
        else if (c >= 0xE0 && c <= 0xEF) need = 3;
        else if (c >= 0xF0 && c <= 0xF4) need = 4;
        else { out[o++] = '?'; i++; continue; }
        if (i + need > len) {
            // Pode ser só o começo de um caractere que termina na próxima leitura
            bool prefixOk = true;
            for (size_t k = i + 1; k < len; k++) if ((in[k] & 0xC0) != 0x80) { prefixOk = false; break; }
            if (prefixOk) break;
            out[o++] = '?'; i++; continue;
        }
        bool ok = true;
        for (size_t k = 1; k < need; k++) if ((in[i + k] & 0xC0) != 0x80) { ok = false; break; }
        if (ok && need == 3) {
            unsigned char c1 = in[i + 1];
            if ((c == 0xE0 && c1 < 0xA0) || (c == 0xED && c1 >= 0xA0)) ok = false; // longa demais / surrogate
        }
        if (!ok) { out[o++] = '?'; i++; continue; }
        if (need == 4) { out[o++] = '?'; i += 4; continue; } // fora do BMP: o UTF-8 modificado não aceita 4 bytes
        memcpy(out + o, in + i, need);
        o += need;
        i += need;
    }
    *outLen = o;
    return len - i;
}

static void *logger_thread(void *unused) {
    (void) unused;
    JNIEnv *env;
    jstring writeString;

    JavaVM* dvm = pojav_environ->dalvikJavaVMPtr;
    (*dvm)->AttachCurrentThread(dvm, &env, NULL);

    ssize_t  rsize;
    char buf[2050];
    unsigned char raw[2050 + 4];
    size_t carry = 0;

    while ((rsize = read(pfd[0], raw + carry, sizeof(buf) - 1 - carry)) > 0)
    {
        size_t total = carry + (size_t) rsize;
        bool shouldRecordString = recordBuffer((char *) raw + carry, rsize); //record with newline int latestlog
        size_t clean = 0;
        size_t left = sanitize_modified_utf8(raw, total, buf, &clean);
        if (left > 0) memmove(raw, raw + total - left, left);
        carry = left;
        if (clean > 0 && buf[clean-1]=='\n')
        {
            clean=clean-1; //truncate
        }
        buf[clean]=0x00;
        if (shouldRecordString && logListener != NULL && clean > 0)
        {
            writeString = (*env)->NewStringUTF(env, buf); //send to app without newline
            if (writeString != NULL) {
                (*env)->CallVoidMethod(env, logListener, logger_onEventLogged, writeString);
                (*env)->DeleteLocalRef(env, writeString);
            }
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        }
    }
    (*dvm)->DetachCurrentThread(dvm);
    return NULL;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_Logger_begin(JNIEnv *env, __attribute((unused)) jclass clazz, jstring logPath) {
    if (latestlog_fd != -1)
    {
        int localfd = latestlog_fd;
        latestlog_fd = -1;
        close(localfd);
    }

    if (logger_onEventLogged == NULL)
    {
        jclass eventLogListener = (*env)->FindClass(env, "net/kdt/pojavlaunch/Logger$eventLogListener");
        logger_onEventLogged = (*env)->GetMethodID(env, eventLogListener, "onEventLogged", "(Ljava/lang/String;)V");
    }

    jclass ioeClass = (*env)->FindClass(env, "java/io/IOException");

    /* open latestlog.txt for writing (antes do pipe: se falhar, o stdout/stderr do processo ficam intactos) */
    const char* logFilePath = (*env)->GetStringUTFChars(env, logPath, NULL);
    latestlog_fd = open(logFilePath, O_WRONLY | O_TRUNC);
    int openErrno = errno;
    (*env)->ReleaseStringUTFChars(env, logPath, logFilePath);

    if (latestlog_fd == -1)
    {
        // Antes gravava 0 aqui (= stdin) e deixava a string JNI sem Release: recordBuffer() passava a escrever no fd 0.
        (*env)->ThrowNew(env, ioeClass, strerror(openErrno));
        return;
    }

    setvbuf(stdout, 0, _IOLBF, 0); // make stdout line-buffered
    setvbuf(stderr, 0, _IONBF, 0); // make stderr unbuffered

    /* create the pipe and redirect stdout and stderr */
    if (pipe(pfd) != 0)
    {
        int pipeErrno = errno;
        close(latestlog_fd);
        latestlog_fd = -1;
        (*env)->ThrowNew(env, ioeClass, strerror(pipeErrno));
        return;
    }
    dup2(pfd[1], 1);
    dup2(pfd[1], 2);

    /* spawn the logging thread */
    int result = pthread_create(&logger, 0, logger_thread, 0);

    if (result != 0)
    {
        close(latestlog_fd);
        latestlog_fd = -1;
        (*env)->ThrowNew(env, ioeClass, strerror(result));
        return; // o pthread_detach() abaixo usaria um pthread_t inválido
    }
    pthread_detach(logger);
}

void show_exit_message(int code, bool is_signal) {
    if (exitTrap_jvm == NULL || exitTrap_exitClass == NULL || exitTrap_ctx == NULL) return;
    JNIEnv *env;
    jint errorCode = (*exitTrap_jvm)->GetEnv(exitTrap_jvm, (void**)&env, JNI_VERSION_1_6);
    if (errorCode == JNI_EDETACHED)
        errorCode = (*exitTrap_jvm)->AttachCurrentThread(exitTrap_jvm, &env, NULL);
    if (errorCode != JNI_OK) return;
    (*env)->CallStaticVoidMethod(env, exitTrap_exitClass, exitTrap_staticMethod, exitTrap_ctx, code, is_signal);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
}

_Noreturn void nominal_exit(int code, bool is_signal) {
    JNIEnv *env;
    jint errorCode = (*exitTrap_jvm)->GetEnv(exitTrap_jvm, (void**)&env, JNI_VERSION_1_6);

    if (errorCode == JNI_EDETACHED)
        errorCode = (*exitTrap_jvm)->AttachCurrentThread(exitTrap_jvm, &env, NULL);

    if (errorCode != JNI_OK) {
        killpg(getpgrp(), SIGTERM);
        _exit(code); // o código abaixo usa `env`, que aqui é inválido
    }

    if (code != 0)
        (*env)->CallStaticVoidMethod(env, exitTrap_exitClass, exitTrap_staticMethod, exitTrap_ctx, code, is_signal);

    // Delete the reference, not gonna need 'em later anyway
    (*env)->DeleteGlobalRef(env, exitTrap_ctx);
    (*env)->DeleteGlobalRef(env, exitTrap_exitClass);
    exitTrap_ctx = NULL;
    exitTrap_exitClass = NULL;

    // A hat trick, if you will
    // Call the Android System.exit() to perform Android's shutdown hooks and do a
    // fully clean exit.
    // After doing this, either of these will happen:
    // 1. Runtime calls exit() for real and it will be handled by ByteHook's recurse handler
    // and redirected back to the OS
    // 2. Zygote sends SIGTERM (no handling necessary, the process perishes)
    // 3. A different thread calls exit() and the hook will go through the exit_tripped path
    jclass systemClass = (*env)->FindClass(env,"java/lang/System");
    jmethodID exitMethod = (*env)->GetStaticMethodID(env, systemClass, "exit", "(I)V");
    (*env)->CallStaticVoidMethod(env, systemClass, exitMethod, 0);
    // System.exit() should not ever return, but the compiler doesn't know about that
    // so put a while loop here
    for(;;) sleep(1); // never spin at 100% CPU if the process lingers (heat)
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_Logger_appendToLog(JNIEnv *env, __attribute((unused)) jclass clazz, jstring text) {
    if (text == NULL) return;
    jsize appendStringLength = (*env)->GetStringUTFLength(env, text);
    // Buffer pequeno na pilha; textos grandes (stack trace gigante, dump) vão para o heap em vez de estourar a pilha da thread.
    char stackChars[1024];
    char *newChars = stackChars;
    if ((size_t) appendStringLength + 2 > sizeof(stackChars)) {
        newChars = (char *) malloc((size_t) appendStringLength + 2);
        if (newChars == NULL) return;
    }
    (*env)->GetStringUTFRegion(env, text, 0, (*env)->GetStringLength(env, text), newChars);
    newChars[appendStringLength] = '\n';
    newChars[appendStringLength+1] = 0;
    if (recordBuffer(newChars, appendStringLength+1) && logListener != NULL)
        (*env)->CallVoidMethod(env, logListener, logger_onEventLogged, text);
    if (newChars != stackChars) free(newChars);
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_Logger_setLogListener(JNIEnv *env, __attribute((unused)) jclass clazz, jobject log_listener) {
    jobject logListenerLocal = logListener;

    if (log_listener == NULL) logListener = NULL;
    else logListener = (*env)->NewGlobalRef(env, log_listener);

    if (logListenerLocal != NULL && logListenerLocal != logListener)
        (*env)->DeleteGlobalRef(env, logListenerLocal);
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_utils_JREUtils_setupExitMethod(JNIEnv *env, jclass clazz,
                                                        jobject context) {
    // Chamado de novo (nova Activity de jogo no mesmo processo): solta as referências anteriores em vez de vazá-las.
    if (exitTrap_ctx != NULL) (*env)->DeleteGlobalRef(env, exitTrap_ctx);
    if (exitTrap_exitClass != NULL) (*env)->DeleteGlobalRef(env, exitTrap_exitClass);
    exitTrap_ctx = (*env)->NewGlobalRef(env,context);
    (*env)->GetJavaVM(env,&exitTrap_jvm);
    exitTrap_exitClass = (*env)->NewGlobalRef(env,(*env)->FindClass(env,"com/matheustgp/brasillauncher/ui/activity/ErrorActivity"));
    exitTrap_staticMethod = (*env)->GetStaticMethodID(env,exitTrap_exitClass,"showExitMessage","(Landroid/content/Context;IZ)V");
}