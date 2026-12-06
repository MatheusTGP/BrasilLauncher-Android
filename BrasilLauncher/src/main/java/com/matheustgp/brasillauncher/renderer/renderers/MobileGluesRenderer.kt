package com.matheustgp.brasillauncher.renderer.renderers

import com.matheustgp.brasillauncher.renderer.RendererInterface

// Adiciona o Renderizador com OpenGL 4.0 (melhor para shaders e menos bugs)
class MobileGluesRenderer : RendererInterface {
    override fun getRendererId(): String = "opengles_mobileglues"

    override fun getUniqueIdentifier(): String = "com.fcl.plugin.mobileglues"

    override fun getRendererName(): String = "MobileGlues (OpenGL 4.0, all versions) (Built-in)"

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { emptyMap() }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = "libmobileglues.so"
}