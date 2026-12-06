package com.matheustgp.brasillauncher.plugins

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.matheustgp.brasillauncher.plugins.driver.DriverPluginManager
import com.matheustgp.brasillauncher.plugins.renderer.RendererPlugin
import com.matheustgp.brasillauncher.plugins.renderer.RendererPluginManager
import com.matheustgp.brasillauncher.renderer.RendererInterface
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.apache.commons.io.FileUtils

/** Carrega todos os plugins lendo a lista de apps instalados uma vez só. */
// Isso é pra rodar outros Renderers de outros APKs
object PluginLoader {
    private var isInitialized: Boolean = false
    private const val PACKAGE_FLAGS = PackageManager.GET_META_DATA or PackageManager.GET_SHARED_LIBRARY_FILES

    @JvmStatic
    @SuppressLint("QueryPermissionsNeeded")
    fun loadAllPlugins(context: Context, force: Boolean = false) {
        if (isInitialized && !force) return
        isInitialized = true

        DriverPluginManager.initDriver(context, force)
        if (force) RendererPluginManager.clearPlugin()

        // Desligado (padrão): só o driver embutido (Turnip), que o jogo precisa, fica disponível. Pular a busca poupa o
        // tempo de listar todos os apps do aparelho, na thread principal, a cada abertura do launcher.
        if (!AllSettings.loadPlugins.getValue()) {
            Logging.i("PluginLoader", "Plugin loading is off; skipping the scan for APK/local renderer and driver plugins")
            return
        }

        val queryIntentActivities =
            context.packageManager.queryIntentActivities(
                Intent("android.intent.action.MAIN"),
                PACKAGE_FLAGS
            )
        queryIntentActivities.forEach {
            val applicationInfo = it.activityInfo.applicationInfo
            DriverPluginManager.parsePlugin(applicationInfo)
            RendererPluginManager.parseApkPlugin(context, applicationInfo)
        }

        PathManager.DIR_INSTALLED_RENDERER_PLUGIN.listFiles()?.let { files ->
            files.forEach { file ->
                if (!(file.isDirectory && RendererPluginManager.parseLocalPlugin(context, file))) {
                    // Plugin de renderer inválido é apagado
                    FileUtils.deleteQuietly(file)
                }
            }
        }

        if (RendererPluginManager.isAvailable()) {
            val failedToLoadList: MutableList<RendererPlugin> = mutableListOf()
            RendererPluginManager.getRendererList().forEach { rendererPlugin ->
                val isSuccess = Renderers.addRenderer(
                    object : RendererInterface {
                        override fun getRendererId(): String = rendererPlugin.id

                        override fun getUniqueIdentifier(): String = rendererPlugin.uniqueIdentifier

                        override fun getRendererName(): String = rendererPlugin.displayName

                        override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { rendererPlugin.env }

                        override fun getDlopenLibrary(): Lazy<List<String>> = lazy { rendererPlugin.dlopen }

                        override fun getRendererLibrary(): String = rendererPlugin.glName

                        override fun getRendererEGL(): String = rendererPlugin.eglName
                    }
                )
                if (!isSuccess) failedToLoadList.add(rendererPlugin)
            }
            if (failedToLoadList.isNotEmpty()) RendererPluginManager.removeRenderer(failedToLoadList)
        }
    }
}