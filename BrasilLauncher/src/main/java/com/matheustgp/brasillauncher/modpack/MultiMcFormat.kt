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

package com.matheustgp.brasillauncher.modpack

import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.modloader.ModLoader

/** Uma camada que entra no `minecraft.jar` da instância, na ordem em que o MultiMC a aplica. */
internal sealed interface MmcLayer {
    /** Um "jar mod": o arquivo [entryName] (caminho dentro do zip exportado) é aplicado por cima do jar. */
    data class JarMod(val entryName: String, val label: String) : MmcLayer

    /** O Forge antigo (Minecraft até a 1.6.x), que no MultiMC também é um jar mod; [version] é a do Forge. */
    data class LegacyForge(val version: String) : MmcLayer
}

/**
 * O que uma instância exportada do MultiMC 5 pede.
 * @param prefix pasta raiz dentro do zip (`"Minha instância/"`, ou vazio se os arquivos estão na raiz)
 * @param loader loader instalável de forma normal (Forge 1.7+, NeoForge, Fabric, Quilt); o Forge antigo vira [MmcLayer.LegacyForge]
 * @param ignored componentes que o launcher não sabe aplicar (ex.: LiteLoader)
 */
internal class MmcPlan(
    val prefix: String,
    val name: String,
    val minecraftVersion: String,
    val loader: ModLoader?,
    val loaderVersion: String?,
    val layers: List<MmcLayer>,
    val javaArgs: String?,
    val ignored: List<String>
)

/** Leitura (sem rede nem disco) dos arquivos de configuração de uma instância do MultiMC 5. */
internal object MultiMcFormat {
    /** O Minecraft é da época em que o Forge era um jar mod (1.0 a 1.6.x)? */
    fun isJarModEra(minecraftVersion: String): Boolean {
        val parts = minecraftVersion.split('.', '-').mapNotNull { it.toIntOrNull() }
        return parts.getOrNull(0) == 1 && (parts.getOrNull(1) ?: 99) <= 6
    }

    /** `chave=valor` por linha (o MultiMC grava um `.ini` simples; cabeçalhos `[General]` e comentários são ignorados). */
    fun parseCfg(text: String): Map<String, String> =
        text.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("[") && !it.startsWith("#") && !it.startsWith(";") && '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

    /** Pasta raiz (prefixo) do `instance.cfg` dentro do zip, ou `null` se o arquivo não está na raiz nem a um nível. */
    fun findPrefix(entryNames: Sequence<String>): String? =
        entryNames.firstOrNull { it == "instance.cfg" || (it.endsWith("/instance.cfg") && it.count { c -> c == '/' } == 1) }
            ?.removeSuffix("instance.cfg")

    /**
     * @param packJson conteúdo do `mmc-pack.json` (ou `null` em instâncias antigas, sem ele)
     * @param patchJson devolve o `patches/<uid>.json` de um componente, se existir
     * @param jarModsFallback jar mods encontrados em `jarmods/`, usados só quando não há `mmc-pack.json`
     */
    @Throws(ModpackException::class)
    fun plan(
        prefix: String,
        cfg: Map<String, String>,
        packJson: String?,
        patchJson: (String) -> String?,
        jarModsFallback: List<String>,
        fallbackName: String
    ): MmcPlan {
        var mc: String? = null
        var loader: ModLoader? = null
        var loaderVersion: String? = null
        var forgeLegacy: String? = null
        val layers = ArrayList<MmcLayer>()
        val ignored = ArrayList<String>()

        fun addLoader(uid: String, label: String, version: String?) {
            val v = version?.takeIf { it.isNotBlank() }
            when (uid) {
                "net.minecraftforge" -> if (mc != null && isJarModEra(mc!!)) {
                    forgeLegacy = v
                    if (v != null) layers += MmcLayer.LegacyForge(v)
                } else {
                    loader = ModLoader.FORGE; loaderVersion = v
                }
                "net.neoforged" -> { loader = ModLoader.NEOFORGE; loaderVersion = v }
                "net.fabricmc.fabric-loader" -> { loader = ModLoader.FABRIC; loaderVersion = v }
                "org.quiltmc.quilt-loader" -> { loader = ModLoader.QUILT; loaderVersion = v }
                else -> ignored += label
            }
        }

        if (packJson != null) {
            val components = runCatching { JsonParser.parseString(packJson).asJsonObject.getAsJsonArray("components") }.getOrNull()
                ?: throw ModpackException("mmc-pack.json inválido")
            for (element in components) {
                val c = element.asJsonObject
                val uid = c.get("uid")?.asString ?: continue
                val version = (c.get("version") ?: c.get("cachedVersion"))?.takeIf { !it.isJsonNull }?.asString
                val label = c.get("cachedName")?.asString ?: uid
                when {
                    uid == "net.minecraft" -> mc = version
                    uid.startsWith("org.multimc.jarmod.") -> {
                        val fileName = patchJson(uid)?.let { jarModFileName(it) } ?: (uid.removePrefix("org.multimc.jarmod.") + ".jar")
                        layers += MmcLayer.JarMod(prefix + "jarmods/" + fileName, label.removeSuffix(" (jar mod)"))
                    }
                    uid == "net.minecraftforge" || uid == "net.neoforged" || uid == "net.fabricmc.fabric-loader" ||
                        uid == "org.quiltmc.quilt-loader" -> addLoader(uid, label, version)
                    uid == "com.mumfrey.liteloader" || uid == "org.multimc.customjar" || uid.startsWith("org.multimc.customjar") ->
                        ignored += label
                    // Dependências implícitas (LWJGL, intermediários do Fabric...) não são escolhidas pelo jogador
                    else -> Unit
                }
            }
        } else {
            mc = cfg["IntendedVersion"]
            cfg["ForgeVersion"]?.takeIf { it.isNotBlank() }?.let { addLoader("net.minecraftforge", "Forge", it) }
            // Sem mmc-pack.json não há ordem registrada: segue a ordem alfabética dos arquivos
            jarModsFallback.sorted().forEach { layers += MmcLayer.JarMod(it, it.substringAfterLast('/')) }
        }

        val minecraft = mc?.takeIf { it.isNotBlank() } ?: throw ModpackException("sem versão do Minecraft")
        val javaArgs = cfg["JvmArgs"]?.takeIf { cfg["OverrideJavaArgs"] == "true" && it.isNotBlank() }
        return MmcPlan(
            prefix = prefix,
            name = cfg["name"]?.takeIf { it.isNotBlank() } ?: fallbackName,
            minecraftVersion = minecraft,
            loader = loader,
            loaderVersion = loaderVersion,
            layers = layers,
            javaArgs = javaArgs,
            ignored = ignored
        )
    }

    /** O `patches/org.multimc.jarmod.<uuid>.json` guarda o nome do arquivo em `jarMods[0].MMC-filename`. */
    private fun jarModFileName(patchJson: String): String? = runCatching {
        JsonParser.parseString(patchJson).asJsonObject.getAsJsonArray("jarMods")
            ?.firstOrNull()?.asJsonObject?.get("MMC-filename")?.asString
    }.getOrNull()
}
