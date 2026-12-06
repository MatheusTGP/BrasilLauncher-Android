package com.matheustgp.brasillauncher.renderer.renderers

import com.matheustgp.brasillauncher.renderer.RendererInterface

/**
 * Vulkan Zink com o Mesa 25.0.7 (o último Mesa que ainda tem o OSMesa). Compilado pelo próprio BrasilLauncher a partir
 * do código oficial do Mesa, com o patch do `VULKAN_PTR` (o Zink usa o Vulkan que o launcher já abriu: Turnip ou o do
 * sistema).
 *
 * Usa o id "vulkan_zink" de propósito: o código nativo (egl_bridge.c, sdl_window_hook.c) reconhece o
 * Zink por esse id, então os dois seguem exatamente o mesmo caminho e só a biblioteca muda.
 */
class VulkanZinkModernRenderer : RendererInterface {
    override fun getRendererId(): String = "vulkan_zink"

    override fun getUniqueIdentifier(): String = UNIQUE_ID

    override fun getRendererName(): String = "Vulkan Zink (Mesa 25)"

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "MESA_GL_VERSION_OVERRIDE" to "4.6",
            "MESA_GLSL_VERSION_OVERRIDE" to "460"
        )
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = LIBRARY

    companion object {
        const val UNIQUE_ID = "5b0e6c3a-9f2d-4e71-a8c4-2d6f1b9e7a30"
        const val LIBRARY = "libOSMesa_25.so"
    }
}
