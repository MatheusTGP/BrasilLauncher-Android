package com.matheustgp.brasillauncher.plugins.driver

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/**
 * Detecta se a GPU é uma Mali que o PanVK (driver Vulkan do Mesa para o kernel mali_kbase) suporta.
 *
 * Suportadas (release 26.3.1 do panvk-kbase-android): Bifrost v6/v7 (G71, G72, G31, G51, G52, G76), Valhall v9
 * (G57, G68, G77, G78), v10 a v14 (G310 a G720, G925, Immortalis, G1). Não suportadas: Midgard (Mali-T) e Utgard
 * (Mali-4xx), que não têm driver Vulkan no Mesa, e a geração v15 ("Mali-G2..."), ainda incompleta.
 * O nome vem do GL_RENDERER de um contexto EGL de 1x1 criado uma única vez.
 */
object MaliGpu {
    /** "Mali-G57 MC2", "Immortalis-G720 MC12", "Mali-G1-Ultra"... */
    private val MALI_G = Regex("""(?:Mali|Immortalis)-G(\d+)""")

    @JvmStatic
    val renderer: String? by lazy { runCatching { queryRenderer() }.onFailure {
        Logging.e("MaliGpu", "Could not read GL_RENDERER", it)
    }.getOrNull() }

    /** GPU Mali com PanVK, Android 10+ e o nó /dev/mali0 do kbase. */
    @JvmStatic
    val isPanVKSupported: Boolean by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@lazy false
        if (!Build.SUPPORTED_ABIS.contains("arm64-v8a")) return@lazy false
        val name = renderer ?: return@lazy false
        val model = MALI_G.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: return@lazy false
        // v15 (G2) ainda não é totalmente suportada pelo PanVK
        model != 2 && File("/dev/mali0").exists()
    }

    private fun queryRenderer(): String? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        try {
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
            val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            if (context == EGL14.EGL_NO_CONTEXT) return null
            val surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            try {
                if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
                return GLES20.glGetString(GLES20.GL_RENDERER)
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
            }
        } finally {
            // Não chamar eglTerminate: o display padrão é compartilhado com o resto do app
            EGL14.eglReleaseThread()
        }
    }
}
