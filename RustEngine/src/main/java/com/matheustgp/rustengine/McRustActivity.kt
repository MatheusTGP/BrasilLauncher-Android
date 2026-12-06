package com.matheustgp.rustengine

import android.app.NativeActivity
import android.os.Bundle
import android.system.Os

/**
 * Hospeda o motor próprio em Rust (engine/, biblioteca `libmcrust.so`). A configuração vai por variáveis de ambiente, lidas pelo
 * Rust em `Config::from_env`, e precisa ser definida ANTES de `super.onCreate`, que é quando o NativeActivity carrega a biblioteca.
 */
class McRustActivity : NativeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        intent?.let {
            mapOf(
                EXTRA_VERSION to "MCRUST_VERSION",
                EXTRA_JAR to "MCRUST_JAR",
                EXTRA_SEED to "MCRUST_SEED",
                EXTRA_RADIUS to "MCRUST_RADIUS",
                EXTRA_ASSETS to "MCRUST_ASSETS",
                EXTRA_ASSET_INDEX to "MCRUST_ASSET_INDEX",
            ).forEach { (extra, variable) ->
                it.getStringExtra(extra)?.takeIf { v -> v.isNotEmpty() }?.let { v -> Os.setenv(variable, v, true) }
            }
        }
        // onde o motor grava as opções (`options.txt`)
        Os.setenv("MCRUST_DIR", java.io.File(filesDir, "mcrust").absolutePath, true)
        super.onCreate(savedInstanceState)
    }

    companion object {
        const val EXTRA_VERSION = "com.matheustgp.rustengine.VERSION"
        const val EXTRA_JAR = "com.matheustgp.rustengine.JAR"
        const val EXTRA_SEED = "com.matheustgp.rustengine.SEED"
        const val EXTRA_RADIUS = "com.matheustgp.rustengine.RADIUS"
        const val EXTRA_ASSETS = "com.matheustgp.rustengine.ASSETS"
        const val EXTRA_ASSET_INDEX = "com.matheustgp.rustengine.ASSET_INDEX"
    }
}
