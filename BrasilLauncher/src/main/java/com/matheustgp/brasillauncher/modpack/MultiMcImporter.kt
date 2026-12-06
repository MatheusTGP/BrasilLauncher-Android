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

import android.app.Activity
import android.widget.Toast
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.modloader.ModLoader
import com.matheustgp.brasillauncher.modloader.ModLoaderInstaller
import com.matheustgp.brasillauncher.modloader.ModLoaders
import com.matheustgp.brasillauncher.modloader.source.InstallOutcome
import com.matheustgp.brasillauncher.modloader.source.SourceUtils
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.Tools
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/**
 * Importa uma instância exportada do MultiMC 5 (`.zip` com `instance.cfg`, `mmc-pack.json`, `jarmods/` e `minecraft/`):
 * 1. extrai o zip para uma pasta temporária e lê os componentes (versão do Minecraft, loader, jar mods);
 * 2. garante o Minecraft vanilla, cria a instância isolada e leva para ela a pasta do jogo (`minecraft/`: mods,
 *    configs, mundos, opções...);
 * 3. monta a versão: com jar mods / Forge antigo, um jar novo com todas as camadas aplicadas na ordem do MultiMC;
 *    com Forge 1.7+, NeoForge, Fabric ou Quilt, instala o loader como no importador de modpack.
 *
 * O zip é lido com [ZipInputStream] e não com `ZipFile`: zips feitos no Windows costumam ter nomes com acento na
 * codificação antiga (CP850), que o `ZipFile` do Android recusa por inteiro ("restricted zip entry name").
 */
object MultiMcImporter {
    private const val TAG = "MultiMcImporter"
    private const val PROGRESS_KEY = ProgressLayout.INSTALL_RESOURCE

    /** Quantas entradas do começo do zip são olhadas para achar o `instance.cfg` (o MultiMC o grava nas primeiras). */
    private const val DETECT_ENTRIES = 64

    /** Pastas da instância que não valem a pena levar (logs, relatórios e arquivos nativos do desktop). */
    private val SKIP_PREFIXES = listOf("logs", "crash-reports", "bin", "natives")

    /** Codificação dos nomes sem a marca de UTF-8: o Windows (Explorer/7-Zip antigos) usa a página OEM, CP850 no Brasil. */
    private val LEGACY_CHARSET: Charset =
        listOf("IBM850", "IBM437", "windows-1252").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.ISO_8859_1

    private fun openZip(archive: File, counter: ((Long) -> Unit)? = null): ZipInputStream {
        val file: InputStream = FileInputStream(archive)
        val counted = if (counter == null) file else object : FilterInputStream(file) {
            private var total = 0L
            override fun read(): Int = super.read().also { if (it >= 0) counter(++total) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { total += it; counter(total) } }
        }
        return ZipInputStream(BufferedInputStream(counted, 256 * 1024), LEGACY_CHARSET)
    }

    /** O arquivo é uma instância do MultiMC (tem um `instance.cfg` na raiz ou dentro de uma única pasta)? */
    fun isInstance(archive: File): Boolean = runCatching {
        openZip(archive).use { zip ->
            var seen = 0
            while (seen++ < DETECT_ENTRIES) {
                val entry = zip.nextEntry ?: break
                if (MultiMcFormat.findPrefix(sequenceOf(entry.name)) != null) return@runCatching true
            }
            false
        }
    }.getOrDefault(false)

    /** Importa em segundo plano (chame de uma thread de trabalho); o andamento sai na barra de progresso do launcher. */
    fun run(activity: Activity, archive: File, onFinished: (String?) -> Unit) {
        var name = "MultiMC"
        // Na mesma pasta das versões (mesmo volume): mover a pasta do jogo para a instância é só renomear, sem copiar de novo
        val versionsHome = File(ProfilePathHome.getVersionsHome()).also { it.mkdirs() }
        // Sobras de uma importação interrompida (app fechado no meio) ocupam centenas de MB
        versionsHome.listFiles { f -> f.isDirectory && f.name.startsWith(".mmc-import-") }?.forEach { it.deleteRecursively() }
        val temp = File(versionsHome, ".mmc-import-${System.currentTimeMillis()}")
        try {
            ModpackInstaller.report(0, name)
            val names = extractAll(archive, temp) { ModpackInstaller.report(it * 35 / 100, name) }
            val plan = readPlan(temp, names, archive)
            name = plan.name
            val instanceName = ModLoaderInstaller.uniqueVersionName(ModpackInstaller.sanitize(plan.name))
            ModpackInstaller.report(36, name)

            ModLoaderInstaller.ensureMinecraftInstalled(plan.minecraftVersion)

            val instanceDir = File(versionsHome, instanceName).also { it.mkdirs() }
            VersionConfig.createIsolation(instanceDir).apply {
                setDescription("MultiMC · ${plan.name}")
                plan.javaArgs?.let { setJavaArgs(it) }
            }.saveWithThrowable()

            val notes = ArrayList<String>(plan.ignored)
            try {
                moveGameFolder(temp, plan.prefix, instanceDir)
                ModpackInstaller.report(70, name)
                val outcome = installVersion(temp, plan, instanceName, notes) {
                    if (it >= 0) ModpackInstaller.report(70 + it * 29 / 100, name)
                }
                ProgressLayout.clearProgress(PROGRESS_KEY)
                ModpackInstaller.finish(activity, outcome, instanceName, plan.loader?.displayName, onFinished)
                if (notes.isNotEmpty()) TaskExecutors.runInUIThread {
                    Toast.makeText(activity, AppStrings.get(R.string.bl_multimc_ignorados, notes.joinToString(", ")), Toast.LENGTH_LONG).show()
                }
            } catch (t: Throwable) {
                // Não deixa uma instância pela metade: sem o JSON da versão ela nem aparece, só ocupa espaço
                if (!File(instanceDir, "$instanceName.json").exists()) instanceDir.deleteRecursively()
                throw t
            }
        } catch (t: Throwable) {
            Logging.e(TAG, "Failed to import MultiMC instance $name: ${Tools.printToString(t)}")
            ProgressLayout.clearProgress(PROGRESS_KEY)
            Tools.showErrorRemote(t)
            TaskExecutors.runInUIThread { onFinished(null) }
        } finally {
            temp.deleteRecursively()
        }
    }

    // ---- Extração e leitura ----

    /** Extrai tudo para [dest]. @return os nomes das entradas (com `/`), como estão no zip. */
    private fun extractAll(archive: File, dest: File, progress: (Int) -> Unit): List<String> {
        dest.mkdirs()
        val total = archive.length().coerceAtLeast(1)
        var lastPercent = -1
        val names = ArrayList<String>()
        openZip(archive) { read ->
            val percent = (read * 100 / total).toInt()
            if (percent != lastPercent) { lastPercent = percent; progress(percent) }
        }.use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                val target = safeTarget(dest, name)
                names += name
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        return names
    }

    @Throws(ModpackException::class)
    private fun readPlan(root: File, names: List<String>, archive: File): MmcPlan {
        val invalid = { cause: Throwable? -> ModpackException(AppStrings.get(R.string.bl_multimc_arquivo_invalido), cause) }
        val prefix = MultiMcFormat.findPrefix(names.asSequence()) ?: throw invalid(null)
        fun text(path: String) = File(root, path).takeIf { it.isFile }?.readText(Charsets.UTF_8)
        return try {
            MultiMcFormat.plan(
                prefix = prefix,
                cfg = MultiMcFormat.parseCfg(text(prefix + "instance.cfg").orEmpty()),
                packJson = text(prefix + "mmc-pack.json"),
                patchJson = { uid -> text("${prefix}patches/$uid.json") },
                jarModsFallback = names.filter { it.startsWith(prefix + "jarmods/") && (it.endsWith(".jar") || it.endsWith(".zip")) },
                fallbackName = prefix.trimEnd('/').ifEmpty { archive.nameWithoutExtension }
            )
        } catch (e: ModpackException) {
            throw invalid(e)
        }
    }

    /** Destino dentro de [root]; um caminho que tentasse sair da pasta (`../`) é recusado. */
    private fun safeTarget(root: File, relative: String): File {
        val target = File(root, relative).canonicalFile
        if (target.path != root.canonicalPath && !target.path.startsWith(root.canonicalPath + File.separator)) {
            throw ModpackException(AppStrings.get(R.string.bl_caminho_inseguro_no_modpack, relative))
        }
        return target
    }

    // ---- Pasta do jogo ----

    /** Leva o conteúdo de `minecraft/` (ou `.minecraft/`) para a instância: renomeia, e só copia se não der. */
    private fun moveGameFolder(temp: File, prefix: String, instanceDir: File) {
        val root = listOf("minecraft", ".minecraft").map { File(temp, prefix + it) }.firstOrNull { it.isDirectory } ?: return
        root.listFiles().orEmpty().forEach { child ->
            if (child.name in SKIP_PREFIXES || child.name.endsWith(".log")) return@forEach
            val target = File(instanceDir, child.name)
            if (target.exists()) target.deleteRecursively()
            if (!child.renameTo(target)) {
                child.copyRecursively(target, overwrite = true)
            }
        }
    }

    // ---- Versão (jar mods e loader) ----

    private fun installVersion(
        temp: File, plan: MmcPlan, instanceName: String, notes: MutableList<String>, progress: (Int) -> Unit
    ): InstallOutcome {
        val mc = plan.minecraftVersion
        val loader = plan.loader
        if (loader != null) {
            // Jar mods só existem para o jar antigo; num loader moderno não têm onde entrar
            plan.layers.filterIsInstance<MmcLayer.JarMod>().forEach { notes += it.label }
            val source = ModLoaders.sourceFor(loader)
            val wanted = plan.loaderVersion
            val candidates = source.versionsFor(mc)
            val version = (if (wanted == null) candidates.firstOrNull() else candidates.firstOrNull { matches(it.id, mc, wanted) })
                ?: throw ModpackException(AppStrings.get(R.string.bl_a_versao_do_nao_existe_para, wanted ?: "?", loader.displayName, mc))
            return source.download(version, instanceName, progress)
        }
        if (plan.layers.isEmpty()) {
            ModpackInstaller.copyVanilla(mc, instanceName)
            return InstallOutcome.Finished
        }

        // Jar mods + Forge antigo: uma pilha de zips, na ordem do MultiMC. Ficam guardados na instância (JarModStack)
        // para dar para desativar um deles depois, e o jar é montado a partir dessa pilha.
        val instanceDir = File(ProfilePathHome.getVersionsHome(), instanceName)
        val stackDir = JarModStack.dir(instanceDir).also { it.mkdirs() }
        val layers = ArrayList<JarModStack.Layer>()
        plan.layers.forEachIndexed { index, layer ->
            when (layer) {
                is MmcLayer.JarMod -> {
                    val file = File(temp, layer.entryName)
                    if (file.isFile) {
                        val stored = "%03d-%s".format(index, file.name)
                        file.copyTo(File(stackDir, stored), overwrite = true)
                        layers += JarModStack.Layer(stored, layer.label)
                    } else {
                        Logging.w(TAG, "jar mod missing in the archive: ${layer.entryName}")
                        notes += layer.label
                    }
                }
                is MmcLayer.LegacyForge -> {
                    val stored = "%03d-forge-%s.zip".format(index, layer.version)
                    forgeZip(temp, plan, layer.version, progress).copyTo(File(stackDir, stored), overwrite = true)
                    layers += JarModStack.Layer(stored, "Forge ${layer.version}", forge = true)
                }
            }
        }
        JarModStack.save(instanceDir, JarModStack.Stack(mc, layers))
        JarModStack.rebuild(instanceDir, instanceName)
        progress(100)
        return InstallOutcome.Finished
    }

    private fun matches(id: String, mc: String, loaderVersion: String) =
        id == loaderVersion || id == "$mc-$loaderVersion" || id.startsWith("$mc-$loaderVersion-")

    /**
     * O `.zip` do Forge antigo (`universal` ou `client`) da versão [forgeVersion]. Baixa do repositório do Forge; se não
     * der, usa um zip de Forge que veio dentro de `jarmods/` (algumas instâncias guardam uma cópia).
     */
    private fun forgeZip(temp: File, plan: MmcPlan, forgeVersion: String, progress: (Int) -> Unit): File {
        val mc = plan.minecraftVersion
        val match = runCatching { ModLoaders.sourceFor(ModLoader.FORGE).versionsFor(mc).firstOrNull { matches(it.id, mc, forgeVersion) } }.getOrNull()
        val id = match?.id ?: "$mc-$forgeVersion"
        val base = "https://maven.minecraftforge.net/net/minecraftforge/forge/$id/forge-$id"
        // O arquivo que a versão tem: client (1.0-1.2.5) ou universal (1.3-1.6); a lista do BMCLAPI diz qual
        val preferred = if (match?.legacyArchive == true) match.downloadUrl else null
        val urls = listOfNotNull(preferred, "$base-universal.zip", "$base-client.zip").distinct()
        var last: Exception? = null
        for ((i, url) in urls.withIndex()) {
            try {
                return SourceUtils.downloadToCache(url, "mmc-forge-$i.zip", progress)
            } catch (e: Exception) {
                last = e
            }
        }
        val local = File(temp, plan.prefix + "jarmods").listFiles()
            ?.firstOrNull { it.name.contains("forge", true) && it.name.endsWith(".zip") }
        if (local != null) return local
        throw ModpackException(AppStrings.get(R.string.bl_a_versao_do_nao_existe_para, forgeVersion, "Forge", mc), last)
    }
}
