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

package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/** Níveis de desempenho: de "Baixa" (mais FPS) a "Alta" (mais qualidade). */
enum class PerfLevel(val id: String, val label: String, val summary: String) {
    LOW("low", AppStrings.get(R.string.bl_baixa), AppStrings.get(R.string.bl_desempenho_maximo_distancia_curta_graficos_r)),
    MEDIUM("medium", AppStrings.get(R.string.bl_media_2), AppStrings.get(R.string.bl_equilibrio_distancia_media_nuvens_rapidas_e)),
    HIGH("high", AppStrings.get(R.string.bl_alta), AppStrings.get(R.string.bl_qualidade_maxima_distancia_longa_graficos_de))
}

class ApplyResult(val optionsApplied: Boolean, val optionsCount: Int, val optifineApplied: Boolean, val note: String?)

/**
 * Presets de desempenho/qualidade das instâncias. Os valores ficam no arquivo `OptionsModes.json` (na pasta do app),
 * que é criado com os padrões na primeira vez e pode ser editado à mão. Cada nível tem as chaves do `options.txt`
 * (escritas no formato do Minecraft mais novo; as versões antigas são adaptadas aqui) e, se a instância usa
 * OptiFine, as chaves do `optionsof.txt`.
 */
object OptionsModes {
    fun file() = File(PathManager.DIR_GAME_HOME, "OptionsModes.json")

    private class Mode(val options: Map<String, String>, val optifine: Map<String, String>)

    // ---------------------------------------------------------------- padrões

    private fun defaults(): Map<PerfLevel, Mode> = mapOf(
        PerfLevel.LOW to Mode(
            options = linkedMapOf(
                "renderDistance" to "6", "simulationDistance" to "5", "graphicsMode" to "0", "particles" to "2",
                "renderClouds" to "false", "ao" to "0", "maxFps" to "60", "enableVsync" to "false",
                "mipmapLevels" to "0", "entityShadows" to "false", "biomeBlendRadius" to "0", "entityDistanceScaling" to "0.5"
            ),
            optifine = linkedMapOf(
                "ofFastRender" to "true", "ofRenderRegions" to "true", "ofSmoothWorld" to "true", "ofFastMath" to "true",
                "ofLazyChunkLoading" to "true", "ofSmoothFps" to "false", "ofClouds" to "3", "ofTrees" to "1",
                "ofStars" to "false", "ofFogType" to "3", "ofAnimatedWater" to "2", "ofAnimatedLava" to "2",
                "ofAnimatedFire" to "false", "ofAnimatedPortal" to "false", "ofAnimatedRedstone" to "false",
                "ofAnimatedExplosion" to "false", "ofAnimatedFlame" to "false", "ofAnimatedSmoke" to "false",
                "ofAnimatedTerrain" to "false", "ofAnimatedTextures" to "false", "ofRainSplash" to "false",
                "ofDroppedItems" to "1", "ofVignette" to "1", "ofAoLevel" to "0.0", "ofBetterGrass" to "3",
                "ofConnectedTextures" to "3", "ofNaturalTextures" to "false", "ofCustomSky" to "false",
                "ofSwampColors" to "false", "ofSmoothBiomes" to "false", "ofDynamicLights" to "3",
                "ofChunkUpdates" to "1", "ofMipmapType" to "0", "ofLagometer" to "false"
            )
        ),
        PerfLevel.MEDIUM to Mode(
            options = linkedMapOf(
                "renderDistance" to "10", "simulationDistance" to "8", "graphicsMode" to "1", "particles" to "1",
                "renderClouds" to "fast", "ao" to "1", "maxFps" to "60", "enableVsync" to "false",
                "mipmapLevels" to "2", "entityShadows" to "true", "biomeBlendRadius" to "2", "entityDistanceScaling" to "0.75"
            ),
            optifine = linkedMapOf(
                "ofFastRender" to "true", "ofRenderRegions" to "true", "ofSmoothWorld" to "true", "ofFastMath" to "true",
                "ofLazyChunkLoading" to "false", "ofSmoothFps" to "false", "ofClouds" to "1", "ofTrees" to "3",
                "ofStars" to "true", "ofFogType" to "1", "ofAnimatedWater" to "0", "ofAnimatedLava" to "0",
                "ofAnimatedFire" to "true", "ofAnimatedPortal" to "true", "ofAnimatedRedstone" to "false",
                "ofAnimatedExplosion" to "true", "ofAnimatedFlame" to "true", "ofAnimatedSmoke" to "true",
                "ofAnimatedTerrain" to "true", "ofAnimatedTextures" to "true", "ofRainSplash" to "true",
                "ofDroppedItems" to "1", "ofVignette" to "1", "ofAoLevel" to "0.5", "ofBetterGrass" to "1",
                "ofConnectedTextures" to "1", "ofNaturalTextures" to "false", "ofCustomSky" to "true",
                "ofSwampColors" to "true", "ofSmoothBiomes" to "true", "ofDynamicLights" to "3",
                "ofChunkUpdates" to "1", "ofMipmapType" to "1", "ofLagometer" to "false"
            )
        ),
        PerfLevel.HIGH to Mode(
            options = linkedMapOf(
                "renderDistance" to "16", "simulationDistance" to "12", "graphicsMode" to "1", "particles" to "0",
                "renderClouds" to "true", "ao" to "2", "maxFps" to "120", "enableVsync" to "false",
                "mipmapLevels" to "4", "entityShadows" to "true", "biomeBlendRadius" to "5", "entityDistanceScaling" to "1.0"
            ),
            optifine = linkedMapOf(
                "ofFastRender" to "false", "ofRenderRegions" to "true", "ofSmoothWorld" to "true", "ofFastMath" to "false",
                "ofLazyChunkLoading" to "false", "ofSmoothFps" to "false", "ofClouds" to "2", "ofTrees" to "2",
                "ofStars" to "true", "ofFogType" to "2", "ofAnimatedWater" to "0", "ofAnimatedLava" to "0",
                "ofAnimatedFire" to "true", "ofAnimatedPortal" to "true", "ofAnimatedRedstone" to "true",
                "ofAnimatedExplosion" to "true", "ofAnimatedFlame" to "true", "ofAnimatedSmoke" to "true",
                "ofAnimatedTerrain" to "true", "ofAnimatedTextures" to "true", "ofRainSplash" to "true",
                "ofDroppedItems" to "2", "ofVignette" to "2", "ofAoLevel" to "1.0", "ofBetterGrass" to "2",
                "ofConnectedTextures" to "2", "ofNaturalTextures" to "true", "ofCustomSky" to "true",
                "ofSwampColors" to "true", "ofSmoothBiomes" to "true", "ofDynamicLights" to "2",
                "ofChunkUpdates" to "1", "ofMipmapType" to "3", "ofLagometer" to "false"
            )
        )
    )

    // ---------------------------------------------------------------- arquivo de presets

    /** Grava o arquivo de presets com os padrões (se ainda não existir, ou se [force]). */
    fun ensureFile(force: Boolean = false): File {
        val target = file()
        if (target.exists() && !force) return target
        val root = JsonObject()
        root.addProperty(
            "_info",
            "Presets de desempenho do BrasilLauncher. Edite os valores à vontade. 'options' vai para o options.txt " +
                    "(formato do Minecraft mais novo; versões antigas são adaptadas) e 'optifine' para o optionsof.txt."
        )
        defaults().forEach { (level, mode) ->
            val node = JsonObject()
            node.addProperty("label", level.label)
            node.add("options", mapToJson(mode.options))
            node.add("optifine", mapToJson(mode.optifine))
            root.add(level.id, node)
        }
        runCatching {
            target.parentFile?.mkdirs()
            target.writeText(GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root))
        }
        return target
    }

    private fun mapToJson(map: Map<String, String>) = JsonObject().also { o -> map.forEach { (k, v) -> o.addProperty(k, v) } }

    /** Lê o arquivo; qualquer problema nele volta aos padrões embutidos. */
    private fun load(): Map<PerfLevel, Mode> {
        val fallback = defaults()
        val source = ensureFile()
        val root = runCatching { JsonParser.parseString(source.readText()).asJsonObject }.getOrNull() ?: return fallback
        fun read(node: JsonObject?, key: String): Map<String, String> =
            node?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()
                ?.mapNotNull { (k, v) -> v.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.let { k to it } }
                ?.toMap(LinkedHashMap()) ?: emptyMap()
        return PerfLevel.entries.associateWith { level ->
            val node = root.get(level.id)?.takeIf { it.isJsonObject }?.asJsonObject
            val options = read(node, "options")
            Mode(
                if (options.isEmpty()) fallback.getValue(level).options else options,
                read(node, "optifine").ifEmpty { fallback.getValue(level).optifine }
            )
        }
    }

    /** Chaves do optionsof.txt do [level] (do arquivo de presets editável). */
    internal fun optifineKeys(level: PerfLevel): Map<String, String> = load().getValue(level).optifine

    // ---------------------------------------------------------------- aplicar

    fun minecraftVersion(version: Version): String? = version.getVersionInfo()?.minecraftVersion?.takeIf { it.isNotBlank() }

    fun usesOptiFine(version: Version): Boolean =
        version.getVersionInfo()?.loaderInfo?.any { it.name.equals("optifine", ignoreCase = true) } == true ||
                // Forge + OptiFine: o OptiFine é um mod na pasta "mods"
                File(version.getGameDir(), "mods").listFiles()?.any { it.name.startsWith("OptiFine", ignoreCase = true) && it.name.endsWith(".jar") } == true

    /** `true` se o Minecraft [mc] é igual ou mais novo que [major].[minor] (versões que não dá para ler contam como novas). */
    internal fun atLeast(mc: String?, major: Int, minor: Int): Boolean {
        val parts = mc?.split('.', '-')?.mapNotNull { it.toIntOrNull() } ?: return true
        val a = parts.getOrNull(0) ?: return true
        val b = parts.getOrNull(1) ?: 0
        return a > major || (a == major && b >= minor)
    }

    /** Ajusta as chaves (formato novo) para o que a versão [mc] do Minecraft entende. */
    internal fun adapt(options: Map<String, String>, mc: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        options.forEach { (key, value) ->
            when (key) {
                "simulationDistance" -> if (atLeast(mc, 1, 18)) out[key] = value
                "biomeBlendRadius" -> if (atLeast(mc, 1, 15)) out[key] = value
                "entityDistanceScaling" -> if (atLeast(mc, 1, 16)) out[key] = value
                "entityShadows" -> if (atLeast(mc, 1, 14)) out[key] = value
                "graphicsMode" -> if (atLeast(mc, 1, 16)) out[key] = value else out["fancyGraphics"] = (value != "0").toString()
                "ao" -> if (atLeast(mc, 1, 16)) out[key] = value else out[key] = (value != "0").toString()
                "renderClouds" -> if (atLeast(mc, 1, 9)) out[key] = value else out["clouds"] = (value != "false").toString()
                else -> out[key] = value
            }
        }
        return out
    }

    /**
     * Aplica o [level] na instância. O options.txt só é mexido se já existir (o Minecraft cria o arquivo na primeira vez
     * que abre; criar um antes disso numa versão nova faria o jogo tratá-lo como muito antigo). O optionsof.txt do
     * OptiFine é criado se faltar.
     */
    fun apply(version: Version, level: PerfLevel): ApplyResult {
        val mode = load().getValue(level)
        val gameDir = version.getGameDir().also { it.mkdirs() }
        val mc = minecraftVersion(version)

        var optionsApplied = false
        var count = 0
        var note: String? = null
        val optionsFile = File(gameDir, "options.txt")
        val legacy = !atLeast(mc, 1, 13)
        if (optionsFile.exists() || legacy) {
            val values = adapt(mode.options, mc)
            writeKeys(optionsFile, values)
            optionsApplied = true
            count = values.size
        } else {
            note = AppStrings.get(R.string.bl_o_options_txt_ainda_nao_existe)
        }

        var optifineApplied = false
        if (usesOptiFine(version)) {
            writeKeys(File(gameDir, "optionsof.txt"), mode.optifine)
            optifineApplied = true
        }
        return ApplyResult(optionsApplied, count, optifineApplied, note)
    }

    /** Atualiza as chaves no arquivo `chave:valor`, mantendo as outras linhas; as chaves novas vão no fim. */
    internal fun writeKeys(target: File, values: Map<String, String>) {
        val lines = if (target.exists()) target.readLines().toMutableList() else mutableListOf()
        val pending = LinkedHashMap(values)
        for (i in lines.indices) {
            val split = lines[i].indexOf(':')
            if (split <= 0) continue
            val key = lines[i].substring(0, split)
            pending.remove(key)?.let { lines[i] = "$key:$it" }
        }
        pending.forEach { (key, value) -> lines += "$key:$value" }
        target.writeText(lines.joinToString("\n") + "\n")
    }

    // ---------------------------------------------------------------- nível atual

    /** Qual nível combina com o options.txt da instância; `null` = personalizado ou arquivo inexistente. */
    fun detect(version: Version): PerfLevel? {
        val optionsFile = File(version.getGameDir(), "options.txt")
        if (!optionsFile.exists()) return null
        val current = optionsFile.readLines().mapNotNull { line ->
            val split = line.indexOf(':')
            if (split > 0) line.substring(0, split) to line.substring(split + 1) else null
        }.toMap()
        val mc = minecraftVersion(version)
        val modes = load()
        return PerfLevel.entries.firstOrNull { level ->
            val expected = adapt(modes.getValue(level).options, mc)
            listOf("renderDistance", "particles").all { key -> expected[key] == null || current[key] == expected[key] }
        }
    }
}
