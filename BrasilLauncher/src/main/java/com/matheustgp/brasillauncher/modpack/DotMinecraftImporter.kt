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
import android.util.TypedValue
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.modloader.ModLoader
import com.matheustgp.brasillauncher.modloader.ModLoaderInstaller
import com.matheustgp.brasillauncher.modloader.ModLoaders
import com.matheustgp.brasillauncher.modloader.source.InstallOutcome
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

/**
 * Importa uma pasta `.minecraft` (de um PC, de outro launcher...) compactada em ZIP, 7z ou RAR4:
 * 1. acha a raiz do jogo dentro do arquivo (pode estar em subpastas) e extrai **só o conteúdo do jogo**: mods, configs,
 *    mundos, packs, opções. Fica de fora o que é do computador de origem: `libraries/` (LWJGL e nativos do Windows/Mac),
 *    `versions/` (só os JSONs são lidos), `assets/`, nativos, logs, relatórios de crash, Java embutido e arquivos de
 *    launcher (contas, perfis). O launcher baixa o Minecraft e o loader limpos, nas versões que rodam no Android;
 * 2. descobre a versão e o loader: pelos JSONs de `versions/` (bibliotecas e argumentos de Fabric, Quilt, Forge,
 *    NeoForge), escolhendo a última usada no `launcher_profiles.json`; sem eles, pelos mods (`fabric.mod.json`,
 *    `quilt.mod.json`, `mods.toml`, `neoforge.mods.toml`, `mcmod.info`); sem mods, pela versão gravada nos mundos;
 * 3. mostra um resumo (versão, loader, quantos mods e mundos) e deixa trocar a versão e o nome antes de instalar;
 * 4. cria a instância isolada, garante o Minecraft, leva o conteúdo e instala o loader como o importador de modpacks.
 */
object DotMinecraftImporter {
    private const val TAG = "DotMinecraftImporter"
    private const val PROGRESS_KEY = ProgressLayout.INSTALL_RESOURCE

    /** Pastas (no primeiro nível da `.minecraft`) que são do computador de origem ou só ocupam espaço. */
    private val SKIP_DIRS = setOf(
        "libraries", "assets", "versions", "natives", "bin", "logs", "crash-reports", "webcache", "webcache2",
        "runtime", "jre", "java", "cache", ".cache", ".fabric", ".quilt", ".mixin.out", "debug", "installer-logs",
        "launcher", "tlauncher", "tlauncheradditional", "skins", "__macosx"
    )

    /** Arquivos do primeiro nível que não entram: dados de launcher (contas, tokens, perfis) e caches de nomes. */
    private val SKIP_FILES = setOf("usercache.json", "usernamecache.json", "tlauncherprofiles.json", ".ds_store", "desktop.ini", "thumbs.db")

    /** Extensões que nunca entram (nativos e executáveis do PC). */
    private val SKIP_EXT = setOf("exe", "dll", "so", "dylib", "jnilib", "log", "bat", "sh", "command", "lnk")

    /** Pastas que denunciam uma `.minecraft` (basta uma). */
    private val MARKERS = listOf("mods/", "saves/", "versions/", "config/", "resourcepacks/", "shaderpacks/")

    // ---------------------------------------------------------------------------------------------- detecção

    /**
     * A pasta raiz do jogo dentro do arquivo (`""` = a própria raiz, ou algo como `"backup/.minecraft/"`), ou null se
     * não parecer uma `.minecraft`. Modpacks (Modrinth/CurseForge) e instâncias do MultiMC são de outros importadores.
     */
    fun findRoot(names: List<String>): String? {
        if (names.any { it == "modrinth.index.json" || it == "manifest.json" }) return null
        if (MultiMcFormat.findPrefix(names.asSequence()) != null) return null
        val candidates = HashMap<String, Int>()
        for (name in names) {
            val lower = name.lowercase()
            if (lower.endsWith("options.txt") && !lower.removeSuffix("options.txt").contains("/config/")) {
                val prefix = name.substring(0, name.length - "options.txt".length)
                if (prefix.isEmpty() || prefix.endsWith("/")) candidates.merge(prefix, 2, Int::plus)
            }
            for (m in MARKERS) {
                val i = lower.indexOf(m)
                if (i < 0 || (i > 0 && lower[i - 1] != '/')) continue
                candidates.merge(name.substring(0, i), 1, Int::plus)
            }
        }
        // A raiz certa é a que junta mais sinais; empate: a mais rasa (uma pasta "mods" dentro de um mod é rara)
        return candidates.entries.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { -it.key.length })?.key
    }

    /** O caminho de [name] na instância, ou null se não deve ser levado. */
    internal fun keep(name: String, root: String): String? {
        if (!name.startsWith(root)) return null
        val rel = name.substring(root.length)
        if (rel.isEmpty()) return null
        val parts = rel.split('/')
        val first = parts.first().lowercase()
        if (parts.size > 1 && first in SKIP_DIRS) return null
        if (parts.size == 1) {
            if (first in SKIP_FILES) return null
            if (first.startsWith("launcher_") || first.startsWith("tlauncher") || first.startsWith("hs_err_pid")) return null
        }
        if (rel.substringAfterLast('.', "").lowercase() in SKIP_EXT) return null
        return rel
    }

    /** O que é lido para descobrir a versão, mesmo sem ir para a instância. */
    private fun readOnly(name: String, root: String): String? {
        if (!name.startsWith(root)) return null
        val rel = name.substring(root.length)
        val lower = rel.lowercase()
        if (lower == "launcher_profiles.json") return ".import-meta/launcher_profiles.json"
        // versions/<id>/<id>.json (o resto de versions/ não serve no Android)
        val p = rel.split('/')
        if (p.size == 3 && p[0].equals("versions", true) && p[2] == "${p[1]}.json") return ".import-meta/versions/${p[1]}.json"
        return null
    }

    // ---------------------------------------------------------------------------------------------- plano

    /** Uma forma possível de montar a instância (uma versão de `versions/`, ou o que os mods indicam). */
    class Choice(
        val label: String,
        val minecraftVersion: String,
        val loader: ModLoader?,
        val loaderVersion: String?,
        val source: String
    )

    class Plan(
        val root: String,
        val choices: List<Choice>,
        val defaultIndex: Int,
        val mods: Int,
        val worlds: Int,
        val resourcePacks: Int,
        val shaderPacks: Int,
        val hasOptiFine: Boolean
    )

    /** Lê os JSONs de `versions/` extraídos em [meta]. */
    private fun versionChoices(meta: File): List<Choice> {
        val files = File(meta, "versions").listFiles { f -> f.extension == "json" }.orEmpty()
        val byId = files.associate { it.nameWithoutExtension to runCatching { JsonParser.parseString(it.readText()).asJsonObject }.getOrNull() }
        return byId.mapNotNull { (id, json) -> json?.let { parseVersion(id, it, byId) } }
            // Vanilla puro com o mesmo número de outra com loader é só a base dela: some da lista
            .let { list -> list.filter { c -> c.loader != null || list.none { it.loader != null && it.minecraftVersion == c.minecraftVersion } } }
    }

    internal fun parseVersion(id: String, json: JsonObject, all: Map<String, JsonObject?>): Choice? {
        val libs = json.getAsJsonArray("libraries")?.mapNotNull { it.asJsonObject?.get("name")?.asString }.orEmpty()
        val args = json.getAsJsonObject("arguments")?.getAsJsonArray("game")?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString }.orEmpty() +
            (json.get("minecraftArguments")?.asString?.split(' ').orEmpty())
        fun arg(key: String) = args.indexOf(key).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        fun lib(group: String) = libs.firstOrNull { it.startsWith("$group:") }?.split(':')?.getOrNull(2)?.substringBefore('@')

        val mc = json.str("inheritsFrom") ?: json.str("jar") ?: Regex("""^\d+\.\d+(\.\d+)?$""").find(id)?.value
            ?: Regex("""\d+\.\d+(\.\d+)?""").find(id)?.value ?: return null

        var loader: ModLoader? = null
        var version: String? = null
        lib("net.fabricmc:fabric-loader")?.let { loader = ModLoader.FABRIC; version = it }
        lib("org.quiltmc:quilt-loader")?.let { loader = ModLoader.QUILT; version = it }
        (arg("--fml.neoForgeVersion") ?: lib("net.neoforged:neoforge"))?.let { loader = ModLoader.NEOFORGE; version = it }
        if (loader == null) lib("net.neoforged:forge")?.let { loader = ModLoader.NEOFORGE; version = it.removePrefix("$mc-") }
        if (loader == null) {
            (arg("--fml.forgeVersion") ?: lib("net.minecraftforge:fmlloader")?.removePrefix("$mc-")
                ?: lib("net.minecraftforge:forge")?.removePrefix("$mc-")?.removeSuffix("-$mc")
                ?: lib("net.minecraftforge:minecraftforge"))?.let { loader = ModLoader.FORGE; version = it }
        }
        // Forge antigo às vezes só deixa o nome: "1.7.10-Forge10.13.4.1614-1.7.10"
        if (loader == null) Regex("""[Ff]orge[-_]?(\d+\.\d+\.\d+\.\d+)""").find(id)?.let { loader = ModLoader.FORGE; version = it.groupValues[1] }
        // Herança em cadeia (OptiFine sobre Forge, por exemplo): o pai diz o loader
        if (loader == null) json.str("inheritsFrom")?.let { parent -> all[parent]?.let { p -> parseVersion(parent, p, all) } }
            ?.takeIf { it.loader != null }?.let { loader = it.loader; version = it.loaderVersion }

        val label = buildString {
            append("Minecraft ").append(mc)
            loader?.let { append(" · ").append(it.displayName); version?.let { v -> append(' ').append(v) } }
            append("  (").append(id).append(')')
        }
        return Choice(label, mc, loader, version, id)
    }

    /** Sem `versions/`: o que os mods pedem (loader pela maioria, versão do Minecraft pela mais citada). */
    private fun modsChoice(mods: File): Choice? {
        val jars = mods.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("jar", "zip") }.orEmpty()
        if (jars.isEmpty()) return null
        val loaders = HashMap<ModLoader, Int>()
        val versions = HashMap<String, Int>()
        val legacyCharset = runCatching { charset("IBM437") }.getOrDefault(Charsets.ISO_8859_1)
        for (jar in jars) runCatching {
            ZipFile(jar, legacyCharset).use { zip ->
                fun text(path: String) = zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
                fun count(v: String?, weight: Int = 1) {
                    v ?: return
                    Regex("""\d+\.\d+(\.\d+)?""").find(v)?.value?.let { versions.merge(it, weight * (if (it.count { c -> c == '.' } == 2) 2 else 1), Int::plus) }
                }
                when {
                    text("quilt.mod.json") != null -> {
                        loaders.merge(ModLoader.QUILT, 1, Int::plus)
                        runCatching {
                            JsonParser.parseString(text("quilt.mod.json")).asJsonObject.getAsJsonObject("quilt_loader")
                                ?.getAsJsonArray("depends")?.firstOrNull { it.isJsonObject && it.asJsonObject.str("id") == "minecraft" }
                                ?.asJsonObject?.get("versions")?.let { count(it.flatText()) }
                        }
                    }
                    text("fabric.mod.json") != null -> {
                        loaders.merge(ModLoader.FABRIC, 1, Int::plus)
                        runCatching {
                            JsonParser.parseString(text("fabric.mod.json")).asJsonObject.getAsJsonObject("depends")
                                ?.get("minecraft")?.let { count(it.flatText()) }
                        }
                    }
                    text("META-INF/neoforge.mods.toml") != null -> {
                        loaders.merge(ModLoader.NEOFORGE, 1, Int::plus)
                        count(tomlMinecraftRange(text("META-INF/neoforge.mods.toml")!!))
                    }
                    text("META-INF/mods.toml") != null -> {
                        val toml = text("META-INF/mods.toml")!!
                        // Mods da NeoForge 1.20.1 ainda usam mods.toml; o loaderVersion "[1," / "[2," é o da NeoForge
                        loaders.merge(if (toml.contains("neoforge", true)) ModLoader.NEOFORGE else ModLoader.FORGE, 1, Int::plus)
                        count(tomlMinecraftRange(toml))
                    }
                    text("mcmod.info") != null -> {
                        loaders.merge(ModLoader.FORGE, 1, Int::plus)
                        Regex("\"mcversion\"\\s*:\\s*\"([^\"]+)\"").find(text("mcmod.info")!!)?.let { count(it.groupValues[1]) }
                    }
                }
            }
        }
        val loader = loaders.maxByOrNull { it.value }?.key
        val mc = versions.maxByOrNull { it.value }?.key ?: return null
        val label = "Minecraft $mc" + (loader?.let { " · ${it.displayName}" } ?: "") + "  (${AppStrings.get(R.string.bl_minecraft_pelos_mods)})"
        return Choice(label, mc, loader, null, "mods")
    }

    /** A faixa de versão do Minecraft num `mods.toml` (`modId="minecraft" ... versionRange="[1.20.1,1.21)"`). */
    private fun tomlMinecraftRange(toml: String): String? {
        val block = Regex("""modId\s*=\s*"minecraft"[\s\S]*?versionRange\s*=\s*"([^"]+)"""").find(toml)
        return block?.groupValues?.get(1)
    }

    /** Sem mods: a versão gravada no mundo mais recente (`level.dat` → `Data.Version.Name`, do 1.9 em diante). */
    private fun worldChoice(saves: File): Choice? {
        val levels = saves.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { File(it, "level.dat").takeIf { l -> l.isFile } }
            .sortedByDescending { it.lastModified() }
        for (level in levels) {
            val name = runCatching { levelVersionName(GZIPInputStream(level.inputStream()).use { it.readBytes() }) }.getOrNull() ?: continue
            return Choice("Minecraft $name  (${AppStrings.get(R.string.bl_minecraft_pelos_mundos)})", name, null, null, "level.dat")
        }
        return null
    }

    /** Acha `Version` (TAG_Compound) e dentro dele `Name` (TAG_String) no NBT descompactado. */
    private fun levelVersionName(nbt: ByteArray): String? {
        fun find(pattern: ByteArray, from: Int): Int {
            outer@ for (i in from..nbt.size - pattern.size) {
                for (j in pattern.indices) if (nbt[i + j] != pattern[j]) continue@outer
                return i
            }
            return -1
        }
        val version = find(byteArrayOf(0x0A, 0x00, 0x07) + "Version".toByteArray(), 0).takeIf { it >= 0 } ?: return null
        val name = find(byteArrayOf(0x08, 0x00, 0x04) + "Name".toByteArray(), version).takeIf { it >= 0 } ?: return null
        val at = name + 7
        if (at + 2 > nbt.size) return null
        val len = ((nbt[at].toInt() and 0xFF) shl 8) or (nbt[at + 1].toInt() and 0xFF)
        if (at + 2 + len > nbt.size || len == 0 || len > 32) return null
        return String(nbt, at + 2, len, Charsets.UTF_8)
    }

    /** A versão usada por último no launcher de origem (`launcher_profiles.json`), se houver. */
    private fun lastUsedVersion(meta: File): String? = runCatching {
        val profiles = JsonParser.parseString(File(meta, "launcher_profiles.json").readText()).asJsonObject.getAsJsonObject("profiles")
        profiles.entrySet().map { it.value.asJsonObject }
            .filter { it.str("lastVersionId") != null }
            .maxByOrNull { it.str("lastUsed").orEmpty() }?.str("lastVersionId")
    }.getOrNull()

    private fun buildPlan(work: File, root: String): Plan {
        val meta = File(work, ".import-meta")
        val fromVersions = versionChoices(meta)
        val fromMods = modsChoice(File(work, "mods"))
        val fromWorlds = if (fromVersions.isEmpty() && fromMods == null) worldChoice(File(work, "saves")) else null
        val choices = (fromVersions + listOfNotNull(fromMods, fromWorlds)).ifEmpty {
            throw ModpackException(AppStrings.get(R.string.bl_minecraft_sem_versao))
        }
        // Padrão: a última usada no PC; senão a que tem o mesmo loader dos mods; senão uma com loader; senão a primeira
        val last = lastUsedVersion(meta)
        val modLoader = fromMods?.loader
        val default = choices.indexOfFirst { it.source == last }.takeIf { it >= 0 }
            ?: choices.indexOfFirst { modLoader != null && it.loader == modLoader && it.source != "mods" }.takeIf { it >= 0 }
            ?: choices.indexOfFirst { it.loader != null }.takeIf { it >= 0 }
            ?: 0
        fun count(dir: String, filter: (File) -> Boolean) = File(work, dir).listFiles()?.count(filter) ?: 0
        val optifine = File(meta, "versions").listFiles().orEmpty().any { it.name.contains("optifine", true) } ||
            File(work, "mods").listFiles().orEmpty().any { it.name.contains("optifine", true) }
        return Plan(
            root, choices, default,
            mods = count("mods") { it.isFile && it.extension.lowercase() in setOf("jar", "zip") },
            worlds = count("saves") { File(it, "level.dat").isFile },
            resourcePacks = count("resourcepacks") { true },
            shaderPacks = count("shaderpacks") { it.isDirectory || it.extension.lowercase() == "zip" },
            hasOptiFine = optifine
        )
    }

    // ---------------------------------------------------------------------------------------------- execução

    /**
     * O arquivo é uma `.minecraft` (e não um modpack ou instância do MultiMC)? Chame de uma thread de trabalho:
     * lista o arquivo inteiro.
     */
    fun detect(archive: File): Boolean = runCatching {
        val reader = ArchiveReader.open(archive) ?: return@runCatching false
        findRoot(reader.names()) != null
    }.getOrElse { it is ModpackException }

    /** Importa em segundo plano (chame de uma thread de trabalho); pede confirmação na tela antes de criar a instância. */
    fun run(activity: Activity, archive: File, onFinished: (String?) -> Unit) {
        val versionsHome = File(ProfilePathHome.getVersionsHome()).also { it.mkdirs() }
        // Sobras de uma importação interrompida (app fechado no meio)
        versionsHome.listFiles { f -> f.isDirectory && f.name.startsWith(".mc-import-") }?.forEach { it.deleteRecursively() }
        val work = File(versionsHome, ".mc-import-${System.currentTimeMillis()}")
        val label = ".minecraft"
        try {
            val reader = ArchiveReader.open(archive) ?: throw ModpackException(AppStrings.get(R.string.bl_minecraft_formato))
            ModpackInstaller.report(0, label)
            val root = findRoot(reader.names()) ?: throw ModpackException(AppStrings.get(R.string.bl_minecraft_nao_encontrada))
            // Espaço: o arquivo extraído ocupa pelo menos o tamanho dele
            if (versionsHome.usableSpace in 1 until archive.length() * 2) {
                throw ModpackException(AppStrings.get(R.string.bl_minecraft_sem_espaco))
            }
            reader.extract(work, { name -> keep(name, root) ?: readOnly(name, root) }) { ModpackInstaller.report(it * 60 / 100, label) }
            val plan = buildPlan(work, root)
            ProgressLayout.clearProgress(PROGRESS_KEY)
            TaskExecutors.runInUIThread {
                confirm(activity, plan, archive, onCancel = { work.deleteRecursively(); onFinished(null) }) { choice, name ->
                    TaskExecutors.getDefault().execute { install(activity, work, plan, choice, name, onFinished) }
                }
            }
        } catch (t: Throwable) {
            work.deleteRecursively()
            fail(t, onFinished)
        }
    }

    private fun fail(t: Throwable, onFinished: (String?) -> Unit) {
        Logging.e(TAG, "Failed to import .minecraft: ${Tools.printToString(t)}")
        ProgressLayout.clearProgress(PROGRESS_KEY)
        Tools.showErrorRemote(t)
        TaskExecutors.runInUIThread { onFinished(null) }
    }

    /** O resumo antes de criar a instância: versão (dá para trocar quando há mais de uma) e nome. */
    private fun confirm(activity: Activity, plan: Plan, archive: File, onCancel: () -> Unit, onOk: (Choice, String) -> Unit) {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, activity.resources.displayMetrics).toInt()
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(8f), dp(22f), 0)
        }
        column.addView(TextView(activity).apply {
            text = AppStrings.get(R.string.bl_minecraft_resumo, plan.mods, plan.worlds, plan.resourcePacks, plan.shaderPacks)
            setPadding(0, 0, 0, dp(8f))
        })
        column.addView(TextView(activity).apply { text = AppStrings.get(R.string.bl_minecraft_versao); alpha = 0.75f })
        val spinner = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, plan.choices.map { it.label })
            setSelection(plan.defaultIndex)
        }
        column.addView(spinner)
        column.addView(TextView(activity).apply { text = AppStrings.get(R.string.bl_minecraft_nome); alpha = 0.75f; setPadding(0, dp(10f), 0, 0) })
        val nameEdit = EditText(activity).apply {
            setSingleLine()
            setText(ModpackInstaller.sanitize(archive.nameWithoutExtension.takeUnless { it.startsWith("modpack-") } ?: "Minecraft-PC"))
        }
        column.addView(nameEdit)
        column.addView(TextView(activity).apply {
            text = AppStrings.get(R.string.bl_minecraft_ignorados) + if (plan.hasOptiFine) "\n" + AppStrings.get(R.string.bl_minecraft_optifine) else ""
            alpha = 0.7f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(10f), 0, 0)
        })
        AlertDialog.Builder(activity)
            .setTitle(AppStrings.get(R.string.bl_minecraft_titulo))
            .setView(column)
            .setCancelable(false)
            .setPositiveButton(AppStrings.get(R.string.bl_minecraft_importar)) { _, _ ->
                onOk(plan.choices[spinner.selectedItemPosition], nameEdit.text.toString())
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onCancel() }
            .show()
    }

    private fun install(activity: Activity, work: File, plan: Plan, choice: Choice, wantedName: String, onFinished: (String?) -> Unit) {
        val label = wantedName.ifBlank { ".minecraft" }
        var instanceDir: File? = null
        try {
            val instanceName = ModLoaderInstaller.uniqueVersionName(ModpackInstaller.sanitize(wantedName.ifBlank { "Minecraft-PC" }))
            ModpackInstaller.report(62, label)
            ModLoaderInstaller.ensureMinecraftInstalled(choice.minecraftVersion)

            val dir = File(ProfilePathHome.getVersionsHome(), instanceName).also { it.mkdirs() }
            instanceDir = dir
            VersionConfig.createIsolation(dir).apply { setDescription(".minecraft · ${choice.label.substringBefore("  (")}") }.saveWithThrowable()

            // Leva o conteúdo (mesmo volume: renomear; senão copiar). A pasta de leitura (.import-meta) fica para trás.
            work.listFiles().orEmpty().filter { it.name != ".import-meta" }.forEach { child ->
                val target = File(dir, child.name)
                if (target.exists()) target.deleteRecursively()
                if (!child.renameTo(target)) child.copyRecursively(target, overwrite = true)
            }
            ModpackInstaller.report(75, label)

            val notes = ArrayList<String>()
            val outcome = installLoader(choice, instanceName, notes) { if (it >= 0) ModpackInstaller.report(75 + it * 24 / 100, label) }
            ProgressLayout.clearProgress(PROGRESS_KEY)
            ModpackInstaller.finish(activity, outcome, instanceName, choice.loader?.displayName, onFinished)
            if (notes.isNotEmpty()) TaskExecutors.runInUIThread {
                Toast.makeText(activity, notes.joinToString("\n"), Toast.LENGTH_LONG).show()
            }
        } catch (t: Throwable) {
            // Sem o JSON da versão a instância nem aparece: não deixa uma pela metade
            instanceDir?.let { d -> if (!File(d, "${d.name}.json").exists()) d.deleteRecursively() }
            fail(t, onFinished)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun installLoader(choice: Choice, instanceName: String, notes: MutableList<String>, progress: (Int) -> Unit): InstallOutcome {
        val loader = choice.loader
        val mc = choice.minecraftVersion
        if (loader == null || loader == ModLoader.OPTIFINE) {
            ModpackInstaller.copyVanilla(mc, instanceName)
            return InstallOutcome.Finished
        }
        val source = ModLoaders.sourceFor(loader)
        val candidates = source.versionsFor(mc)
        val wanted = choice.loaderVersion
        val exact = wanted?.let { w -> candidates.firstOrNull { it.id == w || it.id == "$mc-$w" || it.id.startsWith("$mc-$w-") } }
        // A versão do PC pode não estar nas listas (ou nem ter sido informada): usa a mais nova para esse Minecraft
        val version = exact ?: candidates.firstOrNull()
            ?: throw ModpackException(AppStrings.get(R.string.bl_a_versao_do_nao_existe_para, wanted ?: "?", loader.displayName, mc))
        if (exact == null && wanted != null) notes += AppStrings.get(R.string.bl_minecraft_loader_trocado, loader.displayName, wanted, version.id)
        return source.download(version, instanceName, progress)
    }

    private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString?.ifEmpty { null }

    /** Uma restrição de versão em JSON (texto ou lista de textos) como um texto só. */
    private fun JsonElement.flatText(): String = when {
        isJsonPrimitive -> asString
        isJsonArray -> asJsonArray.joinToString(" ") { it.flatText() }
        isJsonObject -> asJsonObject.entrySet().joinToString(" ") { it.value.flatText() }
        else -> ""
    }
}
