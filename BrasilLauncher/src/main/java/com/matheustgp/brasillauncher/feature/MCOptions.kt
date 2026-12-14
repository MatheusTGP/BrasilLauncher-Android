package com.matheustgp.brasillauncher.feature

import android.content.Context
import android.os.Build
import android.os.FileObserver
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.game.optimizer.DeviceProfile
import com.matheustgp.brasillauncher.game.optimizer.InstanceOptimizer
import com.matheustgp.brasillauncher.event.MCOptionChangeEvent
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.Version
import net.kdt.pojavlaunch.Tools
import org.greenrobot.eventbus.EventBus
import org.lwjgl.glfw.CallbackBridge.windowHeight
import org.lwjgl.glfw.CallbackBridge.windowWidth
import java.io.File
import java.io.IOException

object MCOptions {
    private val parameterMap = mutableMapOf<String, String>()
    private var fileObserver: FileObserver? = null
    private lateinit var versionGetter: MinecraftVersionGetter

    /** Se o options.txt não existir, copia o padrão. */
    fun setup(context: Context, versionGetter: MinecraftVersionGetter) {
        this.versionGetter = versionGetter
        parameterMap.clear()
        fileObserver?.stopWatching()
        fileObserver = null

        getOptionsFile().apply {
            if (!exists()) {
                try {
                    Tools.copyAssetFile(
                        context,
                        "options.txt",
                        versionGetter.getVersion().getGameDir().absolutePath,
                        false
                    )
                    // Instância nova: o otimizador ajusta renderizador, RAM e opções para o aparelho. Se ele estiver
                    // desligado (ou falhar), celular fraco ainda recebe as opções leves: o padrão (4 chunks, gráficos
                    // detalhados, iluminação suave no máximo) derrubava o FPS
                    val version = versionGetter.getVersion()
                    if (InstanceOptimizer.autoApplyForNewInstance(context, version)) {
                        val tier = DeviceProfile.get(context).tier.label
                        Toast.makeText(context, context.getString(R.string.bl_otimizador_aplicado_auto, tier), Toast.LENGTH_LONG).show()
                    } else if (isLowEndDevice(context)) applyLightDefaults(this)
                } catch (e: Exception) {
                    Logging.e("MCOptions", "Failed to copy the default options.txt file.", e)
                }
            } else {
                migrateHeavyDefaults(context, this)
            }
        }

        load()
    }

    /**
     * Valores leves (os da 1.0.0) para o options.txt recém-copiado em aparelho fraco. Na 1.0.1 o padrão passou a
     * 4 chunks, gráficos detalhados e iluminação suave no máximo: ótimo nos celulares fortes, mas em aparelhos de
     * entrada (Moto G04s, Redmi 12...) o FPS caía de 60-90 para 5-20. Só vale para instância nova; quem já tem
     * options.txt não é mexido.
     */
    private fun applyLightDefaults(file: File) {
        runCatching {
            val light = mapOf(
                "renderDistance" to "2",
                "fancyGraphics" to "false",
                "graphicsMode" to "0",
                "ao" to "0"
            )
            val lines = file.readLines().map { line ->
                val key = line.substringBefore(':', "")
                light[key]?.let { "$key:$it" } ?: line
            }
            file.writeText(lines.joinToString("\n", postfix = "\n"))
            Logging.i("MCOptions", "Low-end device: light default options applied")
        }.onFailure { Logging.w("MCOptions", "Could not apply light default options", it) }
    }

    /**
     * Instâncias criadas pela 1.0.1 num celular fraco ficaram com o padrão pesado (4 chunks + gráficos detalhados) e
     * o [applyLightDefaults] só vale para instância nova: quem atualizou continuava com 5-20 FPS (issue #41). Uma vez
     * por instância, se o options.txt ainda tem exatamente a "assinatura" do padrão da 1.0.1 (4 chunks e gráficos
     * detalhados), troca pelos valores leves. Quem mudou qualquer um dos dois não é mexido; um arquivo marcador evita
     * repetir, mesmo que o usuário volte depois para 4 chunks de propósito.
     */
    private fun migrateHeavyDefaults(context: Context, file: File) {
        val marker = File(file.parentFile, ".bl_opcoes_leves_verificadas")
        if (marker.exists()) return
        runCatching {
            if (isLowEndDevice(context)) {
                val values = file.readLines().mapNotNull { line ->
                    line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1).trim() }
                }.toMap()
                // MC 1.16+ grava graphicsMode (1 = detalhado); os antigos só fancyGraphics
                val fancy = values["graphicsMode"]?.let { it == "1" } ?: (values["fancyGraphics"] == "true")
                if (values["renderDistance"] == "4" && fancy) {
                    applyLightDefaults(file)
                    Logging.i("MCOptions", "Low-end device: heavy 1.0.1 defaults replaced in ${file.parent}")
                }
            }
            marker.createNewFile()
        }.onFailure { Logging.w("MCOptions", "Could not check the 1.0.1 default options", it) }
    }

    /**
     * Aparelho de entrada: até ~4 GB de RAM, sistema "low RAM" (Android Go) ou nenhum núcleo acima de 2,2 GHz
     * (Helio G85/G88, Unisoc T606, Snapdragon 680 e parecidos).
     */
    fun isLowEndDevice(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return false
        if (am.isLowRamDevice) return true
        val memInfo = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        // 4 GB anunciados aparecem como 3,5 a 3,8 GB; 6 GB como ~5,5
        if (memInfo.totalMem in 1 until 5L * 1024 * 1024 * 1024) return true
        // Todos os núcleos possíveis: um núcleo grande desligado na hora (hotplug) também conta
        val maxKhz = (0 until 16).maxOfOrNull { cpu ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrDefault(0L)
        } ?: 0L
        return maxKhz in 1 until 2_200_000L
    }

    private fun load() {
        val optionFile = getOptionsFile().apply {
            if (!exists()) {
                try {
                    createNewFile()
                } catch (e: IOException) {
                    Logging.e("MCOptions", Tools.printToString(e))
                }
            }
        }

        if (fileObserver == null) {
            setupFileObserver()
        }

        parameterMap.clear()

        try {
            optionFile.forEachLine { line ->
                line.indexOf(':').takeIf { it >= 0 }?.let { colonIndex ->
                    parameterMap[line.substring(0, colonIndex)] = line.substring(colonIndex + 1)
                } ?: Logging.w("MCOptions", "Invalid line format: $line")
            }
        } catch (e: IOException) {
            Logging.w("MCOptions", "Could not load options.txt", e)
        }
    }

    fun set(key: String, value: String) {
        parameterMap[key] = value
    }

    fun get(key: String): String? = parameterMap[key]

    /** Pasta do jogo da instância em execução. */
    fun gameDir(): File = versionGetter.getVersion().getGameDir()

    /** Versão do Minecraft (ex.: "1.7.2") da instância em execução, se conhecida. */
    /** Versão e loaders (Forge, NeoForge...) da instância em execução, se conhecidos. */
    fun versionInfo(): com.matheustgp.brasillauncher.feature.version.VersionInfo? = versionGetter.getVersion().getVersionInfo()

    fun minecraftVersion(): String? = versionGetter.getVersion().getVersionInfo()?.minecraftVersion?.takeIf { it.isNotBlank() }

    fun containsKey(key: String): Boolean = key in parameterMap

    fun save() {
        getOptionsFile().takeIf { it.exists() }?.let { optionsFile ->
            val optionsString = parameterMap.entries.joinToString("\n") { "${it.key}:${it.value}" }
            try {
                fileObserver?.stopWatching()
                optionsFile.writeText(optionsString)
            } catch (e: IOException) {
                Logging.w("MCOptions", "Could not save options.txt", e)
            } finally {
                fileObserver?.startWatching()
            }
        }
    }

    val mcScale: Int
        get() {
            val guiScale = get("guiScale")?.toIntOrNull() ?: 0
            val scale = minOf(windowWidth / 320, windowHeight / 240).coerceAtLeast(1)
            return if (guiScale == 0 || scale < guiScale) scale else guiScale
        }

    private fun getOptionsFile() = File(versionGetter.getVersion().getGameDir(), "options.txt")

    private fun setupFileObserver() {
        fileObserver = createFileObserver(getOptionsFile()).apply {
            startWatching()
        }
    }

    private fun createFileObserver(file: File): FileObserver {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(file, MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    handleFileChange()
                }
            }
        } else {
            object : FileObserver(file.absolutePath, MODIFY) {
                override fun onEvent(event: Int, path: String?) {
                    handleFileChange()
                }
            }
        }
    }

    private fun handleFileChange() {
        load()
        EventBus.getDefault().post(MCOptionChangeEvent())
    }

    fun interface MinecraftVersionGetter {
        fun getVersion(): Version
    }
}