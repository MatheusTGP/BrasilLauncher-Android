package com.matheustgp.brasillauncher.renderer

import android.content.Context
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.renderer.renderers.AutoRenderer
import com.matheustgp.brasillauncher.renderer.renderers.GL4ESRenderer
import com.matheustgp.brasillauncher.renderer.renderers.KopperZinkModernRenderer
import com.matheustgp.brasillauncher.renderer.renderers.LtwRenderer
import com.matheustgp.brasillauncher.renderer.renderers.MobileGluesRenderer
import com.matheustgp.brasillauncher.renderer.renderers.NGGL4ESRenderer
import com.matheustgp.brasillauncher.renderer.renderers.VirGLRenderer
import com.matheustgp.brasillauncher.renderer.renderers.VulkanZinkModernRenderer
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools

/** Todos os renderers: os embutidos e os carregados por plugins. */
object Renderers {
    private val renderers: MutableList<RendererInterface> = mutableListOf()
    private var compatibleRenderers: Pair<RenderersList, MutableList<RendererInterface>>? = null
    private var currentRenderer: RendererInterface? = null
    private var isInitialized: Boolean = false

    fun init(reset: Boolean = false) {
        if (isInitialized && !reset) return
        isInitialized = true

        if (reset) {
            renderers.clear()
            compatibleRenderers = null
            currentRenderer = null
        }

        addRenderers(
            AutoRenderer(),
            NGGL4ESRenderer(),
            MobileGluesRenderer(),
            GL4ESRenderer(),
            VulkanZinkModernRenderer(),
            KopperZinkModernRenderer(),
            LtwRenderer(),
            VirGLRenderer()
        )
    }

    fun getCompatibleRenderers(context: Context): Pair<RenderersList, List<RendererInterface>> = compatibleRenderers ?: run {
        val deviceHasVulkan = Tools.checkVulkanSupport(context.packageManager)
        // Currently, only 32-bit x86 does not have the Zink binary
        val deviceHasZinkBinary = !(Architecture.is32BitsDevice() && Architecture.isx86Device())

        val compatibleRenderers1: MutableList<RendererInterface> = mutableListOf()
        renderers.forEach { renderer ->
            if (renderer.getRendererId().contains("vulkan") && !deviceHasVulkan) return@forEach
            // No x86 32 bits faltam os Zink sobre OSMesa; o Kopper (EGL do Mesa) tem bibliotecas lá e só depende delas
            if (renderer.getRendererId().contains("zink") && !renderer.getRendererId().contains("kopper") && !deviceHasZinkBinary) return@forEach
            if (renderer is VulkanZinkModernRenderer && !java.io.File(com.matheustgp.brasillauncher.utils.path.PathManager.DIR_NATIVE_LIB, VulkanZinkModernRenderer.LIBRARY).exists()) return@forEach
            if (renderer is KopperZinkModernRenderer && !java.io.File(com.matheustgp.brasillauncher.utils.path.PathManager.DIR_NATIVE_LIB, KopperZinkModernRenderer.LIBRARY).exists()) return@forEach
            // O LTW só existe se a libltw.so foi compilada e posta no app (tools/ltw/build_ltw.sh); precisa de OpenGL ES 3
            if (renderer.getRendererId().contains("ltw") && !java.io.File(com.matheustgp.brasillauncher.utils.path.PathManager.DIR_NATIVE_LIB, LtwRenderer.LIBRARY).exists()) return@forEach
            // O Kopper Zink também roda sobre Vulkan
            if (renderer.getRendererId().contains("kopper") && !deviceHasVulkan) return@forEach
            compatibleRenderers1.add(renderer)
        }

        val rendererIdentifiers: MutableList<String> = mutableListOf()
        val rendererNames: MutableList<String> = mutableListOf()
        compatibleRenderers1.forEach { renderer ->
            rendererIdentifiers.add(renderer.getUniqueIdentifier())
            rendererNames.add(renderer.getRendererName())
        }

        val rendererPair = Pair(RenderersList(rendererIdentifiers, rendererNames), compatibleRenderers1)
        compatibleRenderers = rendererPair
        rendererPair
    }

    @JvmStatic
    fun addRenderers(vararg renderers: RendererInterface) {
        renderers.forEach { renderer ->
            addRenderer(renderer)
        }
    }

    @JvmStatic
    fun addRenderer(renderer: RendererInterface): Boolean {
        return if (this.renderers.any { it.getUniqueIdentifier() == renderer.getUniqueIdentifier() }) {
            Logging.w("Renderers", "The unique identifier of this renderer (${renderer.getRendererName()} - ${renderer.getUniqueIdentifier()}) conflicts with an already loaded renderer. " +
                    "Normally, this shouldn't happen. You deliberately caused this conflict, didn't you, user?")
            false
        } else {
            this.renderers.add(renderer)
            Logging.i("Renderers", "Renderer loaded: ${renderer.getRendererName()} (${renderer.getRendererId()} - ${renderer.getUniqueIdentifier()})")
            true
        }
    }

    /**
     * Escolhe o renderer atual.
     * @param uniqueIdentifier identificador único do renderer
     * @param retryToFirstOnFailure se não achar, usa o primeiro da lista
     */
    @JvmOverloads
    fun setCurrentRenderer(context: Context, uniqueIdentifier: String, retryToFirstOnFailure: Boolean = true, minecraftVersion: String? = null) {
        if (!isInitialized) throw IllegalStateException("Uninitialized renderer!")
        val compatibleRenderers = getCompatibleRenderers(context).second
        var found = compatibleRenderers.find { it.getUniqueIdentifier() == uniqueIdentifier } ?: run {
            if (retryToFirstOnFailure) {
                val renderer = compatibleRenderers[0]
                Logging.w("Renderers", "Incompatible renderer $uniqueIdentifier will be replaced with ${renderer.getUniqueIdentifier()} (${renderer.getRendererName()})")
                renderer
            } else null
        }
        // "Auto" vira o renderizador indicado para a versão do Minecraft; se ele não existir neste aparelho, cai no Krypton/primeiro
        if (found is AutoRenderer) {
            val chosenId = AutoRenderer.choose(minecraftVersion)
            val chosen = compatibleRenderers.find { it.getUniqueIdentifier() == chosenId }
                ?: compatibleRenderers.firstOrNull { it !is AutoRenderer }
            Logging.i("Renderers", "Auto (Minecraft ${minecraftVersion ?: "?"}) -> ${chosen?.getRendererName()}")
            found = chosen
        }
        currentRenderer = found
    }

    /** Define o renderizador de uma instância (o da instância, ou o global), resolvendo o "Auto" pela versão dela. */
    @JvmStatic
    @JvmOverloads
    fun setCurrentRendererFor(context: Context, version: Version, retryToFirstOnFailure: Boolean = true) {
        val mcVersion = version.getVersionInfo()?.minecraftVersion ?: version.getVersionName()
        setCurrentRenderer(context, version.getRenderer(), retryToFirstOnFailure, mcVersion)
    }

    fun getCurrentRenderer(): RendererInterface {
        if (!isInitialized) throw IllegalStateException("Uninitialized renderer!")
        return currentRenderer ?: throw IllegalStateException("Current renderer not set")
    }

    fun isCurrentRendererValid(): Boolean = isInitialized && this.currentRenderer != null
}