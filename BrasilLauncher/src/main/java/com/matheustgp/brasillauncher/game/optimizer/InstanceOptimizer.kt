/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.matheustgp.brasillauncher.game.optimizer

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.game.OptionsModes
import com.matheustgp.brasillauncher.game.PerfLevel
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.renderer.renderers.AutoRenderer
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import net.kdt.pojavlaunch.Tools
import java.io.File

/**
 * Otimizador de instâncias: a partir do [DeviceProfile] escolhe renderizador, RAM do Java e as opções do jogo
 * (options.txt e, com OptiFine, optionsof.txt) de uma instância.
 *
 * - Instância nova (ainda sem options.txt) é otimizada sozinha na primeira vez que abre ([autoApplyForNewInstance]).
 * - Instância existente só pelo botão "Otimizar para este aparelho" (tela da instância, aba Desempenho).
 * - Antes de mexer, guarda o valor antigo de cada coisa em `Optimizer.json` (pasta de metadados da instância).
 *   [undo] volta só o que ainda está com o valor que o otimizador pôs: o que a pessoa mudou depois fica como está.
 */
object InstanceOptimizer {
    private const val BACKUP_NAME = "Optimizer.json"
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /** Uma mudança: [key] é a chave interna (opção do jogo, "renderer" ou "ram"). `null` em [before] = não existia. */
    class Change(val key: String, val label: String, val before: String?, val after: String, val beforeText: String, val afterText: String)

    class Plan(
        val device: DeviceProfile,
        val renderer: Change?,
        val ram: Change?,
        val options: List<Change>,
        val optifine: List<Change>,
        /** O options.txt não existe e vai ser criado a partir do padrão do launcher */
        val createsOptions: Boolean
    ) {
        val all: List<Change> get() = listOfNotNull(renderer, ram) + options + optifine
        val isEmpty: Boolean get() = all.isEmpty()
    }

    class Applied(val tier: String, val appliedAt: Long, val auto: Boolean)

    // ------------------------------------------------------------------ valores por perfil

    /** Opções do jogo por perfil, no formato do Minecraft novo ([OptionsModes.adapt] traduz para as versões antigas). */
    private fun optionsFor(tier: DeviceTier, device: DeviceProfile): LinkedHashMap<String, String> {
        val fps = if (tier == DeviceTier.LOW) 60 else device.maxRefreshRate.coerceIn(60, 120)
        val map = when (tier) {
            DeviceTier.LOW -> linkedMapOf(
                "renderDistance" to "3", "simulationDistance" to "5", "graphicsMode" to "0", "ao" to "0",
                "particles" to "2", "renderClouds" to "false", "mipmapLevels" to "0", "entityShadows" to "false",
                "biomeBlendRadius" to "0", "entityDistanceScaling" to "0.5"
            )
            DeviceTier.MEDIUM -> linkedMapOf(
                "renderDistance" to "4", "simulationDistance" to "5", "graphicsMode" to "0", "ao" to "1",
                "particles" to "1", "renderClouds" to "false", "mipmapLevels" to "2", "entityShadows" to "false",
                "biomeBlendRadius" to "1", "entityDistanceScaling" to "0.75"
            )
            DeviceTier.HIGH -> linkedMapOf(
                "renderDistance" to "6", "simulationDistance" to "6", "graphicsMode" to "1", "ao" to "2",
                "particles" to "0", "renderClouds" to "fast", "mipmapLevels" to "4", "entityShadows" to "true",
                "biomeBlendRadius" to "2", "entityDistanceScaling" to "1.0"
            )
            DeviceTier.VERY_HIGH -> linkedMapOf(
                "renderDistance" to "8", "simulationDistance" to "8", "graphicsMode" to "1", "ao" to "2",
                "particles" to "0", "renderClouds" to "true", "mipmapLevels" to "4", "entityShadows" to "true",
                "biomeBlendRadius" to "3", "entityDistanceScaling" to "1.0"
            )
        }
        map["maxFps"] = fps.toString()
        // MC 26.3+: o OIT ("Transparência melhorada") quebra os shaders no Mali com MobileGlues; versões antigas ignoram a chave
        if (device.gpuVendor == DeviceProfile.GpuVendor.MALI) map["improvedTransparency"] = "false"
        return map
    }

    private fun optifineLevel(tier: DeviceTier) = if (tier <= DeviceTier.MEDIUM) PerfLevel.LOW else PerfLevel.MEDIUM

    /**
     * RAM do Java em MB. Precisa: 1 GB até a 1.12, 1,5 GB até a 1.17, 2 GB depois; com carregador de mods, +16 MB por mod.
     * Teto: 40% da RAM total (35% abaixo de 6 GB). O resto fica para o Android, o driver de vídeo e a memória nativa do
     * Java (Metaspace, buffers do Sodium...). Ex.: 7,5 GB com 200 mods tinha -Xmx 3468M e o aparelho ficou com 348 MB
     * livres e 3 GB em swap até cair no driver; aqui seria 3072 MB.
     */
    internal fun recommendedRam(device: DeviceProfile, mc: String?, hasLoader: Boolean, modCount: Int): Int {
        if (device.is32Bit) return minOf(696, device.totalRamMb / 3).coerceAtLeast(296)
        val base = when {
            !OptionsModes.atLeast(mc, 1, 13) -> 1024
            !OptionsModes.atLeast(mc, 1, 18) -> 1536
            else -> 2048
        }
        val need = base + if (hasLoader) modCount * 16 else 0
        val cap = (device.totalRamMb * (if (device.totalRamMb >= 6 * 1024) 0.40 else 0.35)).toInt()
        val ram = minOf(need, cap)
        return (ram / 128 * 128).coerceIn(512, maxOf(512, cap))
    }

    private fun renderTarget(context: Context, mc: String?): Pair<String, String>? = runCatching {
        Renderers.init()
        val compatible = Renderers.getCompatibleRenderers(context).second
        val chosenId = AutoRenderer.choose(mc)
        val chosen = compatible.find { it.getUniqueIdentifier() == chosenId } ?: compatible.firstOrNull { it !is AutoRenderer }
        chosen?.let { it.getUniqueIdentifier() to it.getRendererName() }
    }.getOrNull()

    private fun rendererName(context: Context, id: String): String = runCatching {
        Renderers.getCompatibleRenderers(context).second.find { it.getUniqueIdentifier() == id }?.getRendererName()
    }.getOrNull() ?: id

    /** A pessoa escolheu um renderizador nas configurações do launcher (não o padrão "Auto")? */
    private fun hasGlobalRendererChoice(context: Context): Boolean = runCatching {
        val global = AllSettings.renderer.getValue()
        val compatible = Renderers.getCompatibleRenderers(context).second
        compatible.any { it.getUniqueIdentifier() == global && it !is AutoRenderer }
    }.getOrDefault(false)

    // ------------------------------------------------------------------ plano

    private fun modCount(version: Version): Int =
        File(version.getGameDir(), "mods").listFiles()?.count { it.isFile && it.name.endsWith(".jar", ignoreCase = true) } ?: 0

    private fun hasLoader(version: Version): Boolean =
        version.getVersionInfo()?.loaderInfo?.any { !it.name.equals("optifine", ignoreCase = true) && it.name.isNotBlank() } == true

    private fun readKeys(file: File): Map<String, String> = if (!file.exists()) emptyMap() else runCatching {
        file.readLines().mapNotNull { line ->
            val split = line.indexOf(':')
            if (split > 0) line.substring(0, split) to line.substring(split + 1) else null
        }.toMap()
    }.getOrDefault(emptyMap())

    /** Os jogos mais novos gravam `ao:true/false`; os antigos `ao:0/1/2`. Escreve no formato que o arquivo já usa. */
    private fun fixAoFormat(values: MutableMap<String, String>, current: Map<String, String>) {
        val ao = values["ao"] ?: return
        val existing = current["ao"] ?: return
        if (existing == "true" || existing == "false") values["ao"] = (ao != "0" && ao != "false").toString()
    }

    /**
     * Calcula o que seria mudado, sem mexer em nada. [auto] = instância nova: o renderizador só é definido se nem a
     * instância nem o launcher tiverem um escolhido.
     */
    fun plan(context: Context, version: Version, auto: Boolean = false): Plan {
        val device = DeviceProfile.get(context)
        val tier = device.tier
        val config = version.getVersionConfig()
        val mc = OptionsModes.minecraftVersion(version)

        val renderer = renderTarget(context, mc)?.let { (id, name) ->
            val current = config.getRenderer()
            val skip = auto && (current.isNotEmpty() || hasGlobalRendererChoice(context))
            if (skip || current == id) null
            else Change("renderer", AppStrings.get(R.string.bl_renderizador), current,
                id, if (current.isEmpty()) AppStrings.get(R.string.bl_padrao_do_launcher) else rendererName(context, current), name)
        }

        val ramTarget = recommendedRam(device, mc, hasLoader(version), modCount(version))
        val ramCurrent = config.getRamAllocation()
        val ram = if (ramCurrent == ramTarget) null else Change(
            "ram", AppStrings.get(R.string.bl_otimizador_ram), ramCurrent.toString(), ramTarget.toString(),
            if (ramCurrent > 0) "$ramCurrent MB" else AppStrings.get(R.string.bl_otimizador_ram_global, AllSettings.ramAllocation.value.getValue()),
            "$ramTarget MB"
        )

        val optionsFile = File(version.getGameDir(), "options.txt")
        val current = readKeys(optionsFile)
        val wanted = LinkedHashMap(OptionsModes.adapt(optionsFor(tier, device), mc))
        fixAoFormat(wanted, current)
        val options = wanted.mapNotNull { (key, value) ->
            val before = current[key]
            if (before == value) null else Change(key, optionLabel(key), before, value, before ?: "—", value)
        }

        val optifine = if (!OptionsModes.usesOptiFine(version)) emptyList() else {
            val ofCurrent = readKeys(File(version.getGameDir(), "optionsof.txt"))
            OptionsModes.optifineKeys(optifineLevel(tier)).mapNotNull { (key, value) ->
                val before = ofCurrent[key]
                if (before == value) null else Change(key, key, before, value, before ?: "—", value)
            }
        }
        return Plan(device, renderer, ram, options, optifine, !optionsFile.exists())
    }

    private fun optionLabel(key: String): String = when (key) {
        "renderDistance" -> AppStrings.get(R.string.bl_distancia_de_renderizacao)
        "simulationDistance" -> AppStrings.get(R.string.bl_distancia_de_simulacao)
        "maxFps" -> AppStrings.get(R.string.bl_fps_maximo)
        "particles" -> AppStrings.get(R.string.bl_particulas_0_todas_1_menos_2)
        "graphicsMode" -> AppStrings.get(R.string.bl_graficos_0_rapido_1_detalhado_2)
        "fancyGraphics" -> AppStrings.get(R.string.bl_graficos_detalhados)
        else -> key
    }

    // ------------------------------------------------------------------ aplicar / desfazer

    private fun backupFile(version: Version) = File(VersionsManager.getBrasilVersionPath(version), BACKUP_NAME)

    /** Aplica o [plan]. Salva a [com.matheustgp.brasillauncher.feature.version.VersionConfig] da instância. */
    fun apply(context: Context, version: Version, plan: Plan, auto: Boolean = false) {
        val gameDir = version.getGameDir().also { it.mkdirs() }
        val optionsFile = File(gameDir, "options.txt")
        if (!optionsFile.exists() && plan.options.isNotEmpty()) {
            // Igual ao MCOptions.setup: parte do options.txt padrão do launcher
            runCatching { Tools.copyAssetFile(context, "options.txt", gameDir.absolutePath, false) }
        }
        if (plan.options.isNotEmpty()) OptionsModes.writeKeys(optionsFile, plan.options.associate { it.key to it.after })
        if (plan.optifine.isNotEmpty()) OptionsModes.writeKeys(File(gameDir, "optionsof.txt"), plan.optifine.associate { it.key to it.after })

        val config = version.getVersionConfig()
        plan.renderer?.let { config.setRenderer(it.after) }
        plan.ram?.let { config.setRamAllocation(it.after.toInt()) }
        config.save()

        saveBackup(version, plan, auto)
        Logging.i("Optimizer", "${version.getVersionName()}: profile ${plan.device.tier} applied (auto=$auto, ${plan.all.size} changes)")
    }

    /**
     * Junta com o backup anterior: o valor "antigo" guardado é sempre o de antes da primeira otimização, para o
     * Desfazer voltar ao estado original mesmo depois de otimizar duas vezes.
     */
    private fun saveBackup(version: Version, plan: Plan, auto: Boolean) {
        val file = backupFile(version)
        val root = runCatching { JsonParser.parseString(file.readText()).asJsonObject }.getOrNull() ?: JsonObject()
        fun section(name: String, changes: List<Change>) {
            val node = root.getAsJsonObject(name) ?: JsonObject().also { root.add(name, it) }
            changes.forEach { change ->
                val entry = node.getAsJsonObject(change.key) ?: JsonObject().also {
                    it.addProperty("before", change.before)
                    node.add(change.key, it)
                }
                entry.addProperty("after", change.after)
            }
        }
        section("config", listOfNotNull(plan.renderer, plan.ram))
        section("options", plan.options)
        section("optifine", plan.optifine)
        root.addProperty("tier", plan.device.tier.name)
        root.addProperty("appliedAt", System.currentTimeMillis())
        root.addProperty("auto", auto)
        root.addProperty("device", plan.device.summary())
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(gson.toJson(root))
        }.onFailure { Logging.e("Optimizer", "Could not save the optimizer backup", it) }
    }

    /** Última otimização desta instância, ou `null` se nunca foi otimizada (ou foi desfeita). */
    fun lastApplied(version: Version): Applied? {
        val file = backupFile(version)
        if (!file.exists()) return null
        val root = runCatching { JsonParser.parseString(file.readText()).asJsonObject }.getOrNull() ?: return null
        return Applied(
            root.get("tier")?.asString ?: return null,
            root.get("appliedAt")?.asLong ?: 0L,
            root.get("auto")?.asBoolean ?: false
        )
    }

    /** Desfaz a otimização. Devolve quantas coisas voltaram ao valor antigo. */
    fun undo(version: Version): Int {
        val file = backupFile(version)
        val root = runCatching { JsonParser.parseString(file.readText()).asJsonObject }.getOrNull() ?: return 0
        var restored = 0

        fun restoreKeys(target: File, node: JsonObject?) {
            if (node == null || !target.exists()) return
            val current = readKeys(target)
            val lines = target.readLines().toMutableList()
            val toRemove = mutableSetOf<String>()
            val toSet = mutableMapOf<String, String>()
            node.entrySet().forEach { (key, value) ->
                val entry = value.asJsonObject
                val after = entry.get("after")?.takeIf { !it.isJsonNull }?.asString
                val before = entry.get("before")?.takeIf { !it.isJsonNull }?.asString
                // A pessoa mudou depois: fica como ela deixou
                if (current[key] != after) return@forEach
                if (before == null) toRemove += key else toSet[key] = before
                restored++
            }
            lines.removeAll { line -> line.indexOf(':').let { it > 0 && line.substring(0, it) in toRemove } }
            target.writeText(lines.joinToString("\n") + "\n")
            if (toSet.isNotEmpty()) OptionsModes.writeKeys(target, toSet)
        }

        val gameDir = version.getGameDir()
        restoreKeys(File(gameDir, "options.txt"), root.getAsJsonObject("options"))
        restoreKeys(File(gameDir, "optionsof.txt"), root.getAsJsonObject("optifine"))

        val config = version.getVersionConfig()
        root.getAsJsonObject("config")?.entrySet()?.forEach { (key, value) ->
            val entry = value.asJsonObject
            val after = entry.get("after")?.takeIf { !it.isJsonNull }?.asString
            val before = entry.get("before")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            when (key) {
                "renderer" -> if (config.getRenderer() == after) { config.setRenderer(before); restored++ }
                "ram" -> if (config.getRamAllocation().toString() == after) { config.setRamAllocation(before.toIntOrNull() ?: 0); restored++ }
            }
        }
        config.save()
        file.delete()
        Logging.i("Optimizer", "${version.getVersionName()}: optimization undone ($restored values restored)")
        return restored
    }

    /**
     * Instância nova: chamado pelo [com.matheustgp.brasillauncher.feature.MCOptions.setup] logo depois de copiar o
     * options.txt padrão (ou seja, só na primeira vez que a instância abre). Devolve `true` se otimizou.
     */
    @JvmStatic
    fun autoApplyForNewInstance(context: Context, version: Version): Boolean {
        if (!AllSettings.autoOptimizeInstances.getValue()) return false
        if (lastApplied(version) != null) return false
        return runCatching {
            val plan = plan(context, version, auto = true)
            if (!plan.isEmpty) apply(context, version, plan, auto = true)
            true
        }.onFailure { Logging.e("Optimizer", "Automatic optimization failed", it) }.getOrDefault(false)
    }
}
