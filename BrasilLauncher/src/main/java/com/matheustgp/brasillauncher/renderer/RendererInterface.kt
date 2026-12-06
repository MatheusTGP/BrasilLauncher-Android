package com.matheustgp.brasillauncher.renderer

interface RendererInterface {
    fun getRendererId(): String

    fun getUniqueIdentifier(): String

    fun getRendererName(): String

    fun getRendererEnv(): Lazy<Map<String, String>>

    fun getDlopenLibrary(): Lazy<List<String>>

    fun getRendererLibrary(): String

    fun getRendererEGL(): String? = null
}