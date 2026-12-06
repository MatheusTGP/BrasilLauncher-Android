package com.matheustgp.brasillauncher.renderer.renderers

import com.matheustgp.brasillauncher.renderer.RendererInterface

/**
 * Kopper Zink com o Mesa 26.3.
 *
 * O Zink traduz o OpenGL para Vulkan e o Kopper apresenta cada quadro direto num swapchain Vulkan da ANativeWindow,
 * sem a cópia pela CPU do VulkanZink (OSMesa). O Mesa oficial não tem o Kopper no Android: o patch do launcher
 * (`tools/mesa/patches/kopper-26.3.1.py`) porta para o 26.3 o suporte que o Swung0x48 fez no Mesa 23.
 *
 * Id nativo (`opengles3_desktopgl_zink_kopper`): o código nativo (egl_bridge.c, sdl_window_hook.c) e a tela
 * de jogo reconhecem o Kopper por ele. Os dois diferem pelo UUID e pelo EGL ([LIBRARY], o EGL do Mesa 26.3, que já traz
 * o Zink linkado). O libglxshim.so (do Amethyst-Android) só repassa glXGetProcAddress para o EGL escolhido.
 */
class KopperZinkModernRenderer : RendererInterface {
    override fun getRendererId(): String = "opengles3_desktopgl_zink_kopper"

    override fun getUniqueIdentifier(): String = UNIQUE_ID

    override fun getRendererName(): String = "Kopper Zink (Mesa 26.3)"

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "MESA_GL_VERSION_OVERRIDE" to "4.6COMPAT",
            "MESA_GLSL_VERSION_OVERRIDE" to "460",
            // Também no ambiente: o Minecraft 26.x usa o SDL, que não passa pelo pojavInitOpenGL
            "GALLIUM_DRIVER" to "zink",
            "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
            // Sem dispositivo DRM (KGSL): o EGL do Mesa vai direto para o Zink com Kopper (patch do launcher)
            "MESA_ANDROID_NO_KMS_SWRAST" to "1"
        )
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = "libglxshim.so"

    override fun getRendererEGL(): String = LIBRARY

    companion object {
        const val UNIQUE_ID = "8c3f2a71-4d5e-4b9a-9e1c-6f2d7a3b5c48"
        const val LIBRARY = "libEGL_mesa26.so"
    }
}
