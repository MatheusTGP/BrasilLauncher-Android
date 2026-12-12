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

import org.json.JSONObject
import java.io.File
import java.util.jar.Manifest
import java.util.zip.ZipFile

/** O que um arquivo de `mods/` declara: ids, nome e versão (de `mods.toml`, `neoforge.mods.toml`, `fabric.mod.json` ou `quilt.mod.json`). */
data class ModJarInfo(
    val file: File,
    val ids: List<String>,
    val name: String?,
    val version: String?,
    val isOptiFine: Boolean
) {
    val fileName: String get() = file.name
    /** Nome para mostrar ao jogador: o do mod, senão o id, senão o arquivo. */
    val label: String get() = name ?: ids.firstOrNull() ?: fileName
}

/** O mesmo mod (id [modId]) em mais de um arquivo; [files] vem do mais novo para o mais antigo. */
data class DuplicateMod(val modId: String, val label: String, val files: List<ModJarInfo>) {
    val newest: ModJarInfo get() = files.first()
    val older: List<ModJarInfo> get() = files.drop(1)
}

/** Lê os metadados dos jars de `mods/`. Bloqueante: abre cada arquivo (use uma thread). */
object ModJarReader {
    private val TOML_KEY = Regex("""^\s*(\w+)\s*=\s*["']([^"']*)["']""")
    private val TOML_TABLE = Regex("""^\s*\[\[?\s*([\w.\-]+)\s*]]?""")

    /** Lê todos os `.jar` ativos da pasta (os `.jar.disabled` ficam de fora). */
    fun readDir(modsDir: File): List<ModJarInfo> =
        modsDir.listFiles { f -> f.isFile && f.name.endsWith(".jar", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.mapNotNull { runCatching { read(it) }.getOrNull() }
            .orEmpty()

    fun read(jar: File): ModJarInfo = ZipFile(jar).use { zip ->
        fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
        val manifestVersion by lazy {
            runCatching {
                zip.getEntry("META-INF/MANIFEST.MF")?.let { e ->
                    zip.getInputStream(e).use { Manifest(it).mainAttributes.getValue("Implementation-Version") }
                }
            }.getOrNull()
        }
        val isOptiFine = jar.name.contains("optifine", ignoreCase = true) ||
            zip.getEntry("optifine/Installer.class") != null || zip.getEntry("net/optifine/Config.class") != null

        val toml = text("META-INF/mods.toml") ?: text("META-INF/neoforge.mods.toml")
        if (toml != null) {
            val mods = parseTomlMods(toml)
            val first = mods.firstOrNull()
            val version = first?.get("version")?.takeUnless { it.contains("\${") } ?: manifestVersion
            return@use ModJarInfo(jar, mods.mapNotNull { it["modId"] }, first?.get("displayName"), version, isOptiFine)
        }
        val fabric = text("fabric.mod.json")
        if (fabric != null) {
            val json = JSONObject(fabric)
            val id = json.optString("id").ifBlank { null }
            return@use ModJarInfo(jar, listOfNotNull(id), json.optString("name").ifBlank { null }, json.optString("version").ifBlank { null }, isOptiFine)
        }
        val quilt = text("quilt.mod.json")?.let { JSONObject(it).optJSONObject("quilt_loader") }
        if (quilt != null) {
            val meta = quilt.optJSONObject("metadata")
            return@use ModJarInfo(jar, listOfNotNull(quilt.optString("id").ifBlank { null }), meta?.optString("name")?.ifBlank { null }, quilt.optString("version").ifBlank { null }, isOptiFine)
        }
        ModJarInfo(jar, if (isOptiFine) listOf("optifine") else emptyList(), if (isOptiFine) "OptiFine" else null, manifestVersion, isOptiFine)
    }

    /** As tabelas `[[mods]]` do TOML, cada uma como chave -> valor (só as chaves de texto simples). */
    private fun parseTomlMods(toml: String): List<Map<String, String>> {
        val mods = ArrayList<MutableMap<String, String>>()
        var inMods = false
        for (line in toml.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#")) continue
            val table = TOML_TABLE.find(trimmed)?.takeIf { trimmed.startsWith("[") }
            if (table != null) {
                inMods = trimmed.startsWith("[[") && table.groupValues[1] == "mods"
                if (inMods) mods += HashMap()
                continue
            }
            if (!inMods) continue
            val kv = TOML_KEY.find(trimmed) ?: continue
            mods.last().putIfAbsent(kv.groupValues[1], kv.groupValues[2])
        }
        return mods
    }

    /** Ids que mais de um arquivo declara (o jogo trava ou usa a versão errada). */
    fun duplicates(mods: List<ModJarInfo>): List<DuplicateMod> {
        val byId = LinkedHashMap<String, MutableList<ModJarInfo>>()
        for (mod in mods) for (id in mod.ids.distinct()) byId.getOrPut(id.lowercase()) { ArrayList() } += mod
        val seen = HashSet<Set<String>>()
        return byId.filterValues { it.size > 1 }.mapNotNull { (id, files) ->
            // Um mod com vários ids ([[mods]] repetido) não deve virar várias linhas para os mesmos arquivos
            if (!seen.add(files.map { it.fileName }.toSet())) return@mapNotNull null
            val sorted = files.sortedWith { a, b ->
                val byVersion = compareVersions(b.version, a.version)
                if (byVersion != 0) byVersion else b.file.lastModified().compareTo(a.file.lastModified())
            }
            DuplicateMod(id, sorted.first().label, sorted)
        }
    }

    /** Os jars de `mods/` que trazem a configuração de mixins [config] (ex.: `changed.mixins.json`) na raiz. */
    fun findJarsWithMixinConfig(modsDir: File, config: String): List<File> {
        val name = config.removePrefix("/")
        val jars = modsDir.listFiles { f -> f.isFile && f.name.endsWith(".jar", ignoreCase = true) } ?: return emptyList()
        return jars.sortedBy { it.name }.filter { jar -> runCatching { ZipFile(jar).use { it.getEntry(name) != null } }.getOrDefault(false) }
    }

    /**
     * Compara versões tipo `v0.15.7`, `1.20.1-0.15.0` ou `2.1.0+mc1.20`: os números um a um, como números.
     * Null (ou sem número) fica atrás de qualquer versão. Iguais = 0.
     */
    fun compareVersions(a: String?, b: String?): Int {
        val pa = a?.let(::numbers).orEmpty()
        val pb = b?.let(::numbers).orEmpty()
        if (pa.isEmpty() || pb.isEmpty()) return pa.size.compareTo(pb.size).coerceIn(-1, 1)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = (pa.getOrNull(i) ?: 0L).compareTo(pb.getOrNull(i) ?: 0L)
            if (c != 0) return c
        }
        return 0
    }

    private fun numbers(v: String): List<Long> =
        Regex("""\d+""").findAll(v).mapNotNull { it.value.take(18).toLongOrNull() }.toList()
}
