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

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.widget.Toast
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.InfoDistributor
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.modloader.ModLoaderInstaller
import com.matheustgp.brasillauncher.modloader.ModLoaderVersion
import com.matheustgp.brasillauncher.modloader.ModLoaders
import com.matheustgp.brasillauncher.modloader.source.InstallOutcome
import com.matheustgp.brasillauncher.mods.modHttpClient
import com.matheustgp.brasillauncher.mods.modDownloadClient
import com.matheustgp.brasillauncher.task.TaskExecutors
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

/**
 * Cria uma instância a partir de um modpack (Modrinth `.mrpack` ou CurseForge `.zip`):
 * 1. lê o manifesto e garante o Minecraft vanilla da versão pedida;
 * 2. cria a pasta da instância (isolada) e baixa os mods/arquivos do pacote, depois copia as `overrides` (configs, etc.);
 * 3. instala o mod loader do pacote com o nome da instância. Fabric/Quilt terminam sozinhos; Forge/NeoForge abrem a tela
 *    do instalador, como na instalação de loader comum (os arquivos do pacote já estão na pasta, só falta o loader).
 */
object ModpackInstaller {
    private const val TAG = "ModpackInstaller"
    private const val PROGRESS_KEY = ProgressLayout.INSTALL_RESOURCE
    private const val DOWNLOAD_THREADS = 4
    private const val CF_API = "https://api.curseforge.com/v1"
    private val USER_AGENT = "MatheusTGP/BrasilLauncher (Android)"

    /** Lê só o manifesto, para a tela poder mostrar o que será criado. */
    @Throws(ModpackException::class)
    fun inspect(archive: File): ModpackManifest = ModpackParser.parse(archive)

    /**
     * Instala o modpack [archive] em segundo plano; o andamento aparece na barra de progresso do launcher.
     * @param onFinished chamado na thread de UI no fim (com o nome da instância criada, ou `null` se falhou)
     */
    fun install(activity: Activity, archive: File, onFinished: (String?) -> Unit = {}) {
        TaskExecutors.getDefault().execute {
            // Instância exportada do MultiMC (instance.cfg + mmc-pack.json): tem importador próprio
            if (MultiMcImporter.isInstance(archive)) {
                MultiMcImporter.run(activity, archive, onFinished)
                return@execute
            }
            // Uma pasta .minecraft compactada (ZIP, 7z ou RAR), de um PC ou de outro launcher: importador próprio.
            // 7z e RAR só podem ser isso (modpacks são sempre ZIP).
            if (!ArchiveReader.isZip(archive) || DotMinecraftImporter.detect(archive)) {
                DotMinecraftImporter.run(activity, archive, onFinished)
                return@execute
            }
            var name = "Modpack"
            try {
                val manifest = ModpackParser.parse(archive)
                name = manifest.name
                val instanceName = ModLoaderInstaller.uniqueVersionName(sanitize(manifest.name))
                report(0, manifest.name)

                ModLoaderInstaller.ensureMinecraftInstalled(manifest.minecraftVersion)

                val instanceDir = File(ProfilePathHome.getVersionsHome(), instanceName).also { it.mkdirs() }
                VersionConfig.createIsolation(instanceDir).apply { setDescription("Modpack ${manifest.name}") }.saveWithThrowable()

                try {
                    downloadContent(manifest, instanceDir) { report(it, manifest.name) }
                    extractOverrides(archive, manifest, instanceDir)
                    val outcome = installLoader(manifest, instanceName)
                    ProgressLayout.clearProgress(PROGRESS_KEY)
                    finish(activity, outcome, instanceName, manifest.loader?.displayName, onFinished)
                } catch (t: Throwable) {
                    // Não deixa uma instância pela metade: sem o JSON da versão ela nem aparece, só ocupa espaço
                    if (!File(instanceDir, "$instanceName.json").exists()) instanceDir.deleteRecursively()
                    throw t
                }
            } catch (t: Throwable) {
                Logging.e(TAG, "Failed to install modpack $name: ${Tools.printToString(t)}")
                ProgressLayout.clearProgress(PROGRESS_KEY)
                Tools.showErrorRemote(t)
                TaskExecutors.runInUIThread { onFinished(null) }
            }
        }
    }

    internal fun finish(activity: Activity, outcome: InstallOutcome, instanceName: String, loaderName: String?, onFinished: (String?) -> Unit) {
        when (outcome) {
            InstallOutcome.Finished -> {
                VersionsManager.refresh("ModpackInstalled", true)
                TaskExecutors.runInUIThread {
                    Toast.makeText(activity, AppStrings.get(R.string.bl_modpack_instalado, instanceName), Toast.LENGTH_LONG).show()
                    onFinished(instanceName)
                }
            }
            is InstallOutcome.RunInstaller -> TaskExecutors.runInUIThread {
                Toast.makeText(
                    activity, AppStrings.get(R.string.bl_mods_baixados_conclua_o_instalador_do, loaderName), Toast.LENGTH_LONG
                ).show()
                ModLoaderInstaller.openGuiInstaller(activity, outcome)
                onFinished(instanceName)
            }
        }
    }

    internal fun report(percent: Int, name: String) =
        ProgressKeeper.submitProgress(PROGRESS_KEY, percent.coerceIn(0, 100), R.string.modpack_install_progress, name)

    /** Nome de pasta seguro, sem caracteres problemáticos nem espaços (o instalador do Forge recebe o nome em argumentos de linha de comando). */
    internal fun sanitize(name: String): String =
        name.trim().replace(Regex("[^A-Za-z0-9._+-]+"), "_").trim('.', '_').ifEmpty { "Modpack" }

    // ---- Loader ----

    private fun installLoader(manifest: ModpackManifest, instanceName: String): InstallOutcome {
        val loader = manifest.loader
        val loaderVersion = manifest.loaderVersion
        if (loader == null || loaderVersion == null) {
            copyVanilla(manifest.minecraftVersion, instanceName)
            return InstallOutcome.Finished
        }
        val source = ModLoaders.sourceFor(loader)
        val mc = manifest.minecraftVersion
        val candidates = source.versionsFor(mc)
        val version: ModLoaderVersion = candidates.firstOrNull { matches(it.id, mc, loaderVersion) }
            ?: throw ModpackException(AppStrings.get(R.string.bl_a_versao_do_nao_existe_para, loaderVersion, loader.displayName, mc))
        return source.download(version, instanceName) { }
    }

    private fun matches(id: String, mc: String, loaderVersion: String) =
        id == loaderVersion || id == "$mc-$loaderVersion" || id.startsWith("$mc-$loaderVersion-")

    /** Pacote sem loader: a instância é uma cópia da vanilla (mesmo JSON com o novo id, e o jar). */
    internal fun copyVanilla(minecraftVersion: String, instanceName: String) {
        val versions = File(ProfilePathHome.getVersionsHome())
        val vanillaDir = File(versions, minecraftVersion)
        val target = File(versions, instanceName)
        // "patches" (formato do HMCL): mantém a versão do Minecraft certa mesmo com o nome livre da instância
        val patches = org.json.JSONArray().put(org.json.JSONObject().put("id", "game").put("version", minecraftVersion).put("priority", 0))
        val json = org.json.JSONObject(File(vanillaDir, "$minecraftVersion.json").readText()).put("id", instanceName).put("patches", patches)
        File(target, "$instanceName.json").writeText(json.toString())
        File(vanillaDir, "$minecraftVersion.jar").copyTo(File(target, "$instanceName.jar"), overwrite = true)
    }

    // ---- Download dos arquivos do pacote ----

    private fun downloadContent(manifest: ModpackManifest, instanceDir: File, progress: (Int) -> Unit) {
        val files = manifest.files + resolveCurseFiles(manifest.curseFiles)
        if (files.isEmpty()) return

        val pool = Executors.newFixedThreadPool(DOWNLOAD_THREADS)
        val done = AtomicInteger()
        try {
            val futures = files.map { file ->
                pool.submit {
                    downloadFile(file, safeTarget(instanceDir, file.path))
                    progress(done.incrementAndGet() * 90 / files.size)
                }
            }
            futures.forEach {
                try {
                    it.get()
                } catch (e: java.util.concurrent.ExecutionException) {
                    throw e.cause ?: e
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    /** Destino dentro da instância; um caminho que tentasse sair da pasta (`../`) é recusado. */
    private fun safeTarget(root: File, relative: String): File {
        val target = File(root, relative).canonicalFile
        if (!target.path.startsWith(root.canonicalPath + File.separator)) {
            throw ModpackException(AppStrings.get(R.string.bl_caminho_inseguro_no_modpack, relative))
        }
        return target
    }

    private fun downloadFile(file: ModpackFile, target: File) {
        if (target.isFile && file.sha1 != null && sha1(target).equals(file.sha1, true)) return
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        var lastError: Exception? = null
        for (url in file.urls) {
            repeat(2) {
                try {
                    val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                    modDownloadClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body ?: throw IOException("resposta vazia")
                        body.byteStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
                    }
                    if (file.sha1 != null && !sha1(partial).equals(file.sha1, true)) throw IOException(AppStrings.get(R.string.bl_arquivo_corrompido_hash_diferente))
                    if (target.exists()) target.delete()
                    if (!partial.renameTo(target)) throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_salvar, target.name))
                    return
                } catch (e: IOException) {
                    lastError = e
                } finally {
                    if (partial.exists()) partial.delete()
                }
            }
        }
        throw ModpackException(AppStrings.get(R.string.bl_falha_ao_baixar, target.name, lastError?.message), lastError)
    }

    private fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // ---- CurseForge: resolve ids em URLs ----

    private fun cfHeaders() = mapOf("x-api-key" to InfoDistributor.CURSEFORGE_API_KEY, "Accept" to "application/json")

    private fun cfPost(path: String, body: JsonObject): JsonObject {
        val request = Request.Builder().url("$CF_API$path")
            .apply { cfHeaders().forEach { (k, v) -> header(k, v) } }
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        modHttpClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ModpackException("CurseForge respondeu HTTP ${response.code}.")
            return JsonParser.parseString(text).asJsonObject
        }
    }

    private fun resolveCurseFiles(refs: List<CurseFileRef>): List<ModpackFile> {
        if (refs.isEmpty()) return emptyList()
        if (InfoDistributor.CURSEFORGE_API_KEY.isBlank()) {
            throw ModpackException(AppStrings.get(R.string.bl_este_modpack_e_do_curseforge_e))
        }

        val classOf = HashMap<Long, Long>()
        refs.map { it.projectId }.distinct().chunked(200).forEach { chunk ->
            val body = JsonObject().apply { add("modIds", JsonArray().also { a -> chunk.forEach(a::add) }) }
            cfPost("/mods", body).getAsJsonArray("data")?.forEach {
                val mod = it.asJsonObject
                classOf[mod.get("id").asLong] = mod.get("classId")?.takeIf { c -> !c.isJsonNull }?.asLong ?: 6L
            }
        }

        val result = ArrayList<ModpackFile>()
        val missing = ArrayList<Long>()
        refs.map { it.fileId }.distinct().chunked(200).forEach { chunk ->
            val body = JsonObject().apply { add("fileIds", JsonArray().also { a -> chunk.forEach(a::add) }) }
            val data = cfPost("/mods/files", body).getAsJsonArray("data")?.map { it.asJsonObject }.orEmpty()
            val found = HashSet<Long>()
            data.forEach { file ->
                val id = file.get("id").asLong
                found += id
                val fileName = file.get("fileName").asString
                // Autores que bloqueiam o download por API deixam downloadUrl nulo; o CDN público serve o mesmo arquivo
                val url = file.get("downloadUrl")?.takeIf { !it.isJsonNull }?.asString?.ifEmpty { null }
                    ?: com.matheustgp.brasillauncher.mods.curseForgeCdnUrl(id, fileName)
                val sha1 = file.getAsJsonArray("hashes")?.map { it.asJsonObject }
                    ?.firstOrNull { it.get("algo")?.asInt == 1 }?.get("value")?.asString
                val folder = when (classOf[file.get("modId").asLong]) {
                    12L -> "resourcepacks"
                    6552L -> "shaderpacks"
                    else -> "mods"
                }
                result += ModpackFile("$folder/${File(fileName).name}", listOf(url), sha1)
            }
            chunk.filter { it !in found }.let(missing::addAll)
        }
        if (missing.isNotEmpty()) throw ModpackException(AppStrings.get(R.string.bl_arquivo_s_do_modpack_nao_foram, missing.size))
        return result
    }

    // ---- Overrides ----

    private fun extractOverrides(archive: File, manifest: ModpackManifest, instanceDir: File) {
        ZipFile(archive).use { zip ->
            // client-overrides vem depois de overrides para poder substituir o que ele trouxe
            manifest.overrides.forEach { prefix ->
                zip.entries().asSequence().filter { it.name.startsWith(prefix) && !it.isDirectory }.forEach { entry ->
                    val relative = entry.name.removePrefix(prefix)
                    if (relative.isEmpty()) return@forEach
                    val target = safeTarget(instanceDir, relative)
                    target.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
        }
    }
}
