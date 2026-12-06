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

package com.matheustgp.brasillauncher.crash

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** O que um arquivo de `mods/` declara: os ids dos mods que ele traz e os ids de que depende (obrigatórios). */
data class JarModInfo(val ids: Set<String>, val requires: Set<String>)

/**
 * Dependências entre os mods de `mods/`, lidas de `neoforge.mods.toml` / `mods.toml` / `fabric.mod.json`, inclusive dos
 * mods embutidos (jar-in-jar, `META-INF/jarjar/` (arquivos .jar)): um "bundle" como o Create Aeronautics declara a dependência
 * nos mods de dentro dele, não no arquivo de fora. Usado para desativar junto o que quebraria sem o mod desativado.
 */
object ModDependencies {
    private val MODS_BLOCK = Regex("""\[\[mods]]([\s\S]*?)(?=\n\s*\[\[|\z)""")
    private val DEPS_BLOCK = Regex("""\[\[dependencies\.[^\]]+]]([\s\S]*?)(?=\n\s*\[\[|\z)""")
    private val MOD_ID = Regex("""(?m)^\s*modId\s*=\s*["']([^"']+)["']""")
    private val TYPE = Regex("""(?m)^\s*type\s*=\s*["']([^"']+)["']""")
    private val MANDATORY = Regex("""(?m)^\s*mandatory\s*=\s*(true|false)""")
    private val FABRIC_ID = Regex(""""id"\s*:\s*"([^"]+)"""")
    private val FABRIC_DEPENDS = Regex(""""depends"\s*:\s*\{([^}]*)}""")
    private val FABRIC_KEY = Regex(""""([^"]+)"\s*:""")

    /** Ids dos mods declarados e dependências obrigatórias de um `mods.toml`/`neoforge.mods.toml`. */
    fun parseToml(text: String): JarModInfo {
        val ids = MODS_BLOCK.findAll(text).mapNotNull { MOD_ID.find(it.groupValues[1])?.groupValues?.get(1) }.toSet()
        val requires = HashSet<String>()
        for (block in DEPS_BLOCK.findAll(text)) {
            val body = block.groupValues[1]
            val id = MOD_ID.find(body)?.groupValues?.get(1) ?: continue
            val type = TYPE.find(body)?.groupValues?.get(1)
            val mandatory = MANDATORY.find(body)?.groupValues?.get(1)
            // Forge 1.18 e anterior: mandatory = true; NeoForge/Forge novo: type = "required"
            if (type.equals("required", ignoreCase = true) || (type == null && mandatory == "true")) requires += id
        }
        return JarModInfo(ids, requires - ids)
    }

    /** Fabric/Quilt: o `id` do mod e as chaves de `depends`. */
    fun parseFabric(text: String): JarModInfo {
        val id = FABRIC_ID.find(text)?.groupValues?.get(1)
        val keys = FABRIC_DEPENDS.find(text)?.groupValues?.get(1)?.let { b -> FABRIC_KEY.findAll(b).map { it.groupValues[1] }.toSet() }.orEmpty()
        return JarModInfo(setOfNotNull(id), keys - setOfNotNull(id))
    }

    private val BASE_IDS = setOf("minecraft", "neoforge", "forge", "fabricloader", "fabric-loader", "fabric", "java", "quilt_loader")

    /** Lê o jar [stream] (e, recursivamente, os jars de `META-INF/jarjar/`). */
    private fun read(stream: InputStream, depth: Int): JarModInfo {
        var info = JarModInfo(emptySet(), emptySet())
        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                val isMeta = name == "META-INF/neoforge.mods.toml" || name == "META-INF/mods.toml" || name == "fabric.mod.json"
                val isNested = depth < 2 && name.startsWith("META-INF/jarjar/") && name.endsWith(".jar")
                if (!isMeta && !isNested) continue
                val bytes = zip.readBytes()
                info = merge(info, when {
                    isNested -> runCatching { read(ByteArrayInputStream(bytes), depth + 1) }.getOrDefault(JarModInfo(emptySet(), emptySet()))
                    name == "fabric.mod.json" -> parseFabric(bytes.toString(Charsets.UTF_8))
                    else -> parseToml(bytes.toString(Charsets.UTF_8))
                })
            }
        }
        return info
    }

    private fun merge(a: JarModInfo, b: JarModInfo) = JarModInfo(a.ids + b.ids, a.requires + b.requires)

    /**
     * Lê um arquivo de mod do disco; vazio se não der para ler. O nível de fora usa o índice do zip (vai direto aos
     * arquivos de metadados, sem ler o jar inteiro); só os jars embutidos são lidos em sequência.
     */
    fun readJar(file: File): JarModInfo = runCatching {
        ZipFile(file).use { zip ->
            var info = JarModInfo(emptySet(), emptySet())
            fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
            (text("META-INF/neoforge.mods.toml") ?: text("META-INF/mods.toml"))?.let { info = merge(info, parseToml(it)) }
            text("fabric.mod.json")?.let { info = merge(info, parseFabric(it)) }
            for (e in zip.entries()) {
                if (!e.name.startsWith("META-INF/jarjar/") || !e.name.endsWith(".jar")) continue
                val nested = runCatching { read(ByteArrayInputStream(zip.getInputStream(e).use { it.readBytes() }), 1) }.getOrNull() ?: continue
                info = merge(info, nested)
            }
            info
        }
    }.getOrDefault(JarModInfo(emptySet(), emptySet()))

    /**
     * Os arquivos (nomes) de [infos] que dependem, direta ou indiretamente, do mod do arquivo [root] e, por isso, não
     * funcionam sem ele. Não inclui o próprio [root]. A dependência vale só para ids obrigatórios (os opcionais não contam).
     */
    fun dependentsOf(root: String, infos: Map<String, JarModInfo>): List<String> {
        val rootInfo = infos[root] ?: return emptyList()
        val provided = HashSet(rootInfo.ids)
        if (provided.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        var changed = true
        while (changed) {
            changed = false
            for ((name, info) in infos) {
                if (name == root || name in result) continue
                if (info.requires.any { it in provided && it !in BASE_IDS }) {
                    result += name
                    provided += info.ids
                    changed = true
                }
            }
        }
        return result.toList()
    }

    /** [dependentsOf] lendo os jars de [modsDir] (pode demorar alguns segundos; rode fora da thread principal). */
    fun dependentsInDir(modsDir: File, rootJar: String): List<String> {
        val jars = modsDir.listFiles { f -> f.isFile && f.name.endsWith(".jar") } ?: return emptyList()
        return dependentsOf(rootJar, jars.associate { it.name to readJar(it) })
    }
}
