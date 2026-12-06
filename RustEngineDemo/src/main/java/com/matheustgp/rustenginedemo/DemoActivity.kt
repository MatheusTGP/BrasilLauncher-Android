package com.matheustgp.rustenginedemo

import android.app.Activity
import android.os.Bundle
import com.matheustgp.rustengine.RustEngine
import java.io.File

/** Abre o Minecraft 1.0 do motor próprio com o jar e os sons de `<pasta externa do app>/mcr/` e fecha esta tela. */
class DemoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = File(getExternalFilesDir(null), "mcr").also { it.mkdirs() } // criada pelo app: o adb push depois cai numa pasta que o app lê
        // os sons: a pasta do app, ou /data/local/tmp/mcr-assets (adb push como shell, legível por qualquer app) para testes
        val assets = File("/data/local/tmp/mcr-assets").takeIf { it.isDirectory } ?: File(dir, "assets")
        RustEngine.launchOwnEngine(this, "1.0", File(dir, "client.jar"), assets = assets, assetIndex = "pre-1.6")
        finish()
    }
}
