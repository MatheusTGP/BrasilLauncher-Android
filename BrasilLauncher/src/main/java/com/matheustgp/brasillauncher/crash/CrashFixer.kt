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

import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.mods.ModApiException
import com.matheustgp.brasillauncher.mods.ModInstaller
import com.matheustgp.brasillauncher.mods.ModKind
import com.matheustgp.brasillauncher.mods.ModLoaderFilter
import com.matheustgp.brasillauncher.mods.ModProject
import com.matheustgp.brasillauncher.mods.ModQuery
import com.matheustgp.brasillauncher.mods.ModSort
import com.matheustgp.brasillauncher.mods.ModrinthApi
import com.matheustgp.brasillauncher.mods.ModFile
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.util.zip.ZipFile

/** As ações da tela de crash: desativar um mod e baixar uma dependência que faltava. Tudo bloqueante (use uma thread). */
object CrashFixer {
    private const val DISABLED = ".disabled"

    fun modsDir(gameDir: String): File = File(gameDir, "mods")

    fun modJarNames(gameDir: String?): Set<String> =
        gameDir?.let { modsDir(it).listFiles { f -> f.isFile && f.name.endsWith(".jar") }?.map { it.name }?.toSet() }.orEmpty()

    /** Renomeia `mods/x.jar` para `x.jar.disabled` (o jogo ignora). @return false se o arquivo não existe. */
    fun disable(gameDir: String, jarName: String): Boolean {
        val jar = File(modsDir(gameDir), File(jarName).name)
        if (!jar.isFile) return false
        return jar.renameTo(File(jar.parentFile, jar.name + DISABLED))
    }

    /** Desfaz [disable]. */
    fun enable(gameDir: String, jarName: String): Boolean {
        val off = File(modsDir(gameDir), File(jarName).name + DISABLED)
        if (!off.isFile) return false
        return off.renameTo(File(off.parentFile, File(jarName).name))
    }

    /** Acha o arquivo (em `mods/`) do mod com o id [modId], lendo `fabric.mod.json` / `mods.toml`. */
    fun findJarByModId(gameDir: String, modId: String): String? {
        val jars = modsDir(gameDir).listFiles { f -> f.isFile && f.name.endsWith(".jar") } ?: return null
        val tomlId = Regex("""modId\s*=\s*["']([^"']+)["']""")
        val fabricId = Regex(""""id"\s*:\s*"([^"]+)"""")
        for (jar in jars) {
            val found = runCatching {
                ZipFile(jar).use { zip ->
                    fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
                    val toml = text("META-INF/mods.toml") ?: text("META-INF/neoforge.mods.toml")
                    when {
                        toml != null -> tomlId.findAll(toml).any { it.groupValues[1] == modId }
                        else -> text("fabric.mod.json")?.let { fabricId.find(it)?.groupValues?.get(1) == modId } == true
                    }
                }
            }.getOrDefault(false)
            if (found) return jar.name
        }
        return null
    }

    /**
     * O arquivo (`.zip`/`.jar`) de `mods/` que traz a classe [className] (mods antigos: `mod_Foo`), ou `null` se ela não
     * está ali (ex.: o mod faz parte do jar principal da instância, um "jar mod").
     */
    fun findFileWithClass(gameDir: String, className: String): String? {
        val entry = className.replace('.', '/') + ".class"
        val files = modsDir(gameDir).listFiles { f -> f.isFile && (f.name.endsWith(".zip") || f.name.endsWith(".jar")) } ?: return null
        return files.firstOrNull { file ->
            runCatching {
                ZipFile(file).use { zip -> zip.getEntry(entry) != null || zip.entries().asSequence().any { it.name.endsWith("/$entry") } }
            }.getOrDefault(false)
        }?.name
    }

    /** O mod [depId] já está em `mods/` (mesmo id)? */
    fun isInstalled(gameDir: String, depId: String): Boolean = findJarByModId(gameDir, depId) != null

    /**
     * Procura [depId] no Modrinth (primeiro como slug/id do projeto, depois pela busca) e baixa o arquivo mais novo
     * compatível com o Minecraft e o loader. @return o nome do arquivo baixado, ou null se não achou.
     */
    @Throws(ModApiException::class)
    fun downloadDependency(
        gameDir: String,
        depId: String,
        minecraftVersion: String?,
        loaderName: String?,
        onProgress: (Int) -> Unit
    ): String? {
        val loader = ModLoaderFilter.fromName(loaderName)
        val project = findProject(depId, minecraftVersion, loader) ?: return null
        val file: ModFile = ModrinthApi.files(project, ModKind.MOD, minecraftVersion, loader).firstOrNull() ?: return null
        val dir = modsDir(gameDir).also { it.mkdirs() }
        val name = File(file.fileName).name.ifBlank { "${file.id}.jar" }
        ModInstaller.download(file, File(dir, name), onProgress)
        return name
    }

    /**
     * Palpites de slug do Modrinth para o mod dono de uma classe ausente, pelo pacote dela:
     * `buildcraft.energy.PneumaticPowerFramework` -> `buildcraft-energy`, depois `buildcraft`.
     * Classes do próprio Minecraft/JDK não têm palpite (é versão errada do mod, não um mod faltando).
     */
    fun slugCandidatesForClass(className: String): List<String> {
        if (className.startsWith("net.minecraft.") || className.startsWith("java.")) return emptyList()
        val parts = className.lowercase().split('.').dropWhile { it in setOf("com", "org", "net", "io", "dev", "me", "de") }
        val pkg = parts.dropLast(1)
        if (pkg.isEmpty()) return emptyList()
        return buildList {
            if (pkg.size >= 2) add("${pkg[0]}-${pkg[1]}")
            add(pkg[0])
        }
    }

    /** O projeto e o arquivo do Modrinth (compatível com o Minecraft/loader) que provavelmente têm a classe ausente. */
    fun findModForClass(className: String, minecraftVersion: String?, loaderName: String?): Pair<ModProject, ModFile>? {
        val loader = ModLoaderFilter.fromName(loaderName)
        for (slug in slugCandidatesForClass(className)) {
            val project = ModrinthApi.projectOrNull(slug) ?: continue
            val file = runCatching { ModrinthApi.files(project, ModKind.MOD, minecraftVersion, loader).firstOrNull() }.getOrNull() ?: continue
            return project to file
        }
        return null
    }

    /** O arquivo [fileName] (ou a cópia desativada) já está em `mods/`? */
    fun hasFile(gameDir: String, fileName: String): Boolean =
        File(modsDir(gameDir), fileName).isFile || File(modsDir(gameDir), fileName + DISABLED).isFile

    /** Baixa [file] para `mods/`. @return o nome gravado. */
    @Throws(ModApiException::class)
    fun downloadFile(gameDir: String, file: ModFile, onProgress: (Int) -> Unit): String {
        val dir = modsDir(gameDir).also { it.mkdirs() }
        val name = File(file.fileName).name.ifBlank { "${file.id}.jar" }
        ModInstaller.download(file, File(dir, name), onProgress)
        return name
    }

    /** Ids de mod que não são o "slug" do Modrinth (a busca por nome não os acharia). */
    private val SLUG_ALIASES = mapOf(
        "voicechat" to "simple-voice-chat",
        "fabric" to "fabric-api",
        "fabric-api-base" to "fabric-api",
        "forgeconfigapiport" to "forge-config-api-port",
        "puzzleslib" to "puzzles-lib",
        "kotlinforforge" to "kotlin-for-forge",
        "fabric-language-kotlin" to "fabric-language-kotlin",
        "cloth-config" to "cloth-config",
        "cloth_config" to "cloth-config",
        "architectury" to "architectury-api",
        "modmenu" to "modmenu"
    )

    private fun findProject(depId: String, mc: String?, loader: ModLoaderFilter): ModProject? {
        val key = depId.lowercase()
        ModrinthApi.projectOrNull(SLUG_ALIASES[key] ?: depId)?.let { return it }
        // Busca por nome: aceita o título igual ao id, ou que o contenha ("voicechat" ⊂ "Simple Voice Chat"), o mais baixado primeiro
        val wanted = normalize(depId)
        val queries = listOf(depId, depId.replace('-', ' ').replace('_', ' ')).distinct()
        val hits = queries.flatMap { q ->
            runCatching { ModrinthApi.search(ModQuery(q, ModKind.MOD, mc, loader, ModSort.RELEVANCE, 0)) }.getOrDefault(emptyList())
        }.distinctBy { it.id }
        return hits.firstOrNull { normalize(it.title) == wanted }
            ?: hits.filter { normalize(it.title).contains(wanted) }.maxByOrNull { it.downloads }
    }

    private fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** O menor Java instalado no launcher que seja pelo menos [minMajor] (e que esteja íntegro). */
    fun findRuntime(minMajor: Int): net.kdt.pojavlaunch.multirt.Runtime? = runCatching {
        net.kdt.pojavlaunch.multirt.MultiRTUtils.getRuntimes()
            .filter { it.versionString != null && it.javaVersion >= minMajor }
            .minByOrNull { it.javaVersion }
    }.getOrNull()

    /** Java configurado para a instância [versionName] ("" = automático). */
    fun getInstanceJavaDir(versionName: String): String =
        VersionConfig.parseConfig(VersionsManager.getVersionPath(versionName)).getJavaDir()

    /** Grava o Java da instância; [runtimeName] null volta para automático. */
    fun setInstanceJava(versionName: String, runtimeName: String?) {
        val config = VersionConfig.parseConfig(VersionsManager.getVersionPath(versionName))
        config.setJavaDir(if (runtimeName == null) "" else Tools.LAUNCHERPROFILES_RTPREFIX + runtimeName)
        config.saveWithThrowable()
    }
}
