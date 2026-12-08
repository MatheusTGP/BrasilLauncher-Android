package com.matheustgp.brasillauncher.feature.mod.parser

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.moandjiezana.toml.Toml
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.utils.path.PathManager
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.jar.JarInputStream
import kotlin.jvm.Throws

class ModParser {
    companion object {
        @JvmStatic
        fun checkAllMods(minecraftVersion: Version, parserListener: ModParserListener) {
            File(minecraftVersion.getGameDir(), "mods").apply {
                if (exists() && isDirectory && (listFiles()?.isNotEmpty() == true)) {
                    ModParser().parseAllMods(this, parserListener)
                    return
                }
            }
            parserListener.onParseEnded(emptyList())
        }
    }

    @Volatile
    private var lastLoadedKeys: Set<String>? = null

    fun parseAllMods(modsFolder: File, listener: ModParserListener) {
        val gson = GsonBuilder().disableHtmlEscaping().create()
        val cacheFileName = "${modsFolder.absolutePath.replace(File.separator, "-")}.cache"
        val infoCacheFile = File(PathManager.DIR_ADDONS_INFO_CACHE, cacheFileName)
        val modInfoQueue = ConcurrentLinkedQueue<ModInfo>()
        val newCacheMap = ConcurrentHashMap<String, ModInfoCache>()

        Task.runTask {
            if (modsFolder.isDirectory) {
                val files = modsFolder.listFiles()
                    ?.filter { it.extension.equals("jar", true) }
                    ?.takeIf { it.isNotEmpty() }
                    ?: return@runTask

                val existingCache = loadCache(gson, infoCacheFile)
                lastLoadedKeys = existingCache.keys

                runBlocking {
                    val optimalThreads = calculateOptimalThreads(files.size)
                    val semaphore = Semaphore(optimalThreads)

                    files.chunked(calculateChunkSize(files.size)).forEach { batch ->
                        val deferredList = batch.map { file ->
                            async(Dispatchers.IO) {
                                semaphore.withPermit {
                                    parseModFile(file, files.size, existingCache, newCacheMap, modInfoQueue, listener)
                                }
                            }
                        }
                        deferredList.awaitAll()
                    }
                }
            }
        }.onThrowable { e ->
            Logging.e("ModParser", "An exception occurred while parsing all mods!", e)
        }.finallyTask {
            // Só regrava o cache se algum mod mudou (antes reescrevia o JSON inteiro a cada início de jogo)
            if (newCacheMap.keys != lastLoadedKeys) persistCache(gson, infoCacheFile, newCacheMap.values.toList())
            listener.onParseEnded(modInfoQueue.toList())
        }.execute()
    }

    private fun parseModFile(
        modFile: File,
        totalCount: Int,
        existingCache: Map<String, ModInfoCache>,
        newCache: MutableMap<String, ModInfoCache>,
        modQueue: ConcurrentLinkedQueue<ModInfo>,
        listener: ModParserListener
    ) {
        // Chave barata (nome, tamanho e data): antes era o SHA-256 do arquivo inteiro, ou seja, ler todos os mods do
        // disco a cada início de jogo só para consultar o cache. Um mod trocado ou atualizado muda o tamanho ou a data.
        val fileHash = cacheKey(modFile)

        existingCache[fileHash]?.let { cached ->
            val modInfo = cached.modInfo.apply { file = modFile }
            modQueue.add(modInfo)
            listener.onProgress(modInfo, totalCount)
            newCache[fileHash] = cached
            return
        }

        parseModContents(modFile)?.let { modInfo ->
            modQueue.add(modInfo)
            listener.onProgress(modInfo, totalCount)
            newCache[fileHash] = ModInfoCache(fileHash, modInfo)
        }
    }

    private fun cacheKey(modFile: File): String = "v2:${modFile.name}:${modFile.length()}:${modFile.lastModified()}"

    private fun parseModContents(modFile: File): ModInfo? {
        return try {
            JarInputStream(FileInputStream(modFile)).use { jarStream ->
                locateModDescriptor(jarStream)?.let { entry ->
                    parseDescriptorContent(modFile, jarStream, entry.name)
                }
            }
        } catch (e: Exception) {
            Logging.e("ModParser", "Error parsing ${modFile.name}", e)
            null
        }
    }

    private fun locateModDescriptor(jarStream: JarInputStream): java.util.jar.JarEntry? {
        val targetFiles = setOf(
            "fabric.mod.json",
            "quilt.mod.json",
            "META-INF/neoforge.mods.toml",
            "META-INF/mods.toml",
            "mcmod.info"
        )

        return generateSequence { jarStream.nextJarEntry }
            .firstOrNull { it.name in targetFiles }
    }

    private fun parseDescriptorContent(modFile: File, jarStream: JarInputStream, fileName: String): ModInfo? {
        return when (fileName) {
            "fabric.mod.json" -> parseFabricMod(modFile, jarStream)
            "quilt.mod.json" -> parseQuiltMod(modFile, jarStream)
            "META-INF/neoforge.mods.toml", "META-INF/mods.toml" -> parseForgeMod(modFile, jarStream)
            "mcmod.info" -> parseLegacyForgeMod(modFile, jarStream)
            else -> null
        }
    }

    /** Texto de um campo opcional do JSON: null se faltar, for null ou não for texto. */
    private fun JsonObject.optString(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    /** Autores do fabric.mod.json: lista de textos ou de objetos {"name": ...}; o campo é opcional. */
    private fun JsonObject.optAuthors(key: String): Array<String> {
        val element = get(key)
        if (element == null || !element.isJsonArray) return emptyArray()
        return element.asJsonArray.mapNotNull { author ->
            when {
                author.isJsonObject -> author.asJsonObject.optString("name")
                author.isJsonPrimitive -> author.asString
                else -> null
            }
        }.toTypedArray()
    }

    // No fabric.mod.json só "id" e "version" são obrigatórios; "name", "description" e "authors" podem faltar
    // (o nome, nesse caso, é o próprio id). Antes, faltar qualquer um deles escondia o mod da lista.
    @Throws(Exception::class)
    private fun parseFabricMod(modFile: File, jarStream: JarInputStream): ModInfo? {
        val content = jarStream.bufferedReader().use(BufferedReader::readText)
        val jsonObject = JsonParser.parseString(content).asJsonObject
        val id = jsonObject.optString("id") ?: return null
        return ModInfo(
            id,
            jsonObject.optString("version") ?: "",
            jsonObject.optString("name") ?: id,
            jsonObject.optString("description") ?: "",
            jsonObject.optAuthors("authors")
        ).apply { file = modFile }
    }

    @Throws(Exception::class)
    private fun parseQuiltMod(modFile: File, jarStream: JarInputStream): ModInfo? {
        val content = jarStream.bufferedReader().use(BufferedReader::readText)
        val quiltLoader = JsonParser.parseString(content).asJsonObject["quilt_loader"]?.asJsonObject ?: return null
        val id = quiltLoader.optString("id") ?: return null
        val metadata = quiltLoader["metadata"]?.takeIf { it.isJsonObject }?.asJsonObject
        return ModInfo(
            id,
            quiltLoader.optString("version") ?: "",
            metadata?.optString("name") ?: id,
            metadata?.optString("description") ?: "",
            metadata?.get("contributors")?.takeIf { it.isJsonObject }?.asJsonObject?.keySet()?.toTypedArray() ?: emptyArray()
        ).apply { file = modFile }
    }

    @Throws(Exception::class)
    private fun parseForgeMod(modFile: File, jarStream: JarInputStream): ModInfo? {
        val content = jarStream.bufferedReader().use(BufferedReader::readText)
        val toml = Toml().read(content)
        val modEntry = toml.getTables("mods").firstOrNull() ?: return null

        return ModInfo(
            modEntry.getString("modId") ?: return null,
            modEntry.getString("version") ?: return null,
            modEntry.getString("displayName") ?: return null,
            modEntry.getString("description") ?: "",
            parseForgeAuthors(modEntry)
        ).apply { file = modFile }
    }

    private fun parseForgeAuthors(modEntry: Toml): Array<String> {
        return when {
            modEntry.contains("authors") -> {
                modEntry.getString("authors")
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.toTypedArray() ?: emptyArray()
            }
            else -> emptyArray()
        }
    }

    @Throws(Exception::class)
    private fun parseLegacyForgeMod(modFile: File, jarStream: JarInputStream): ModInfo? {
        val content = jarStream.bufferedReader().use(BufferedReader::readText)
        val jsonArray = JsonParser.parseString(content).asJsonArray
        val mainEntry = jsonArray[0].asJsonObject

        return ModInfo(
            mainEntry["modid"].asString ?: return null,
            mainEntry["version"].asString ?: return null,
            mainEntry["name"].asString ?: return null,
            mainEntry["description"]?.asString ?: "",
            parseLegacyForgeAuthors(mainEntry)
        ).apply { file = modFile }
    }

    private fun parseLegacyForgeAuthors(entry: com.google.gson.JsonObject): Array<String> {
        return when {
            entry.has("authorList") -> entry["authorList"].asJsonArray.toStringArray()
            entry.has("authors") -> entry["authors"].asJsonArray.toStringArray()
            else -> emptyArray()
        }
    }

    private fun JsonArray.toStringArray(): Array<String> {
        return this.map { it.asString }.toTypedArray()
    }

    private fun loadCache(gson: Gson, cacheFile: File): Map<String, ModInfoCache> {
        return cacheFile.takeIf { it.exists() }?.let {
            runCatching {
                gson.fromJson<List<ModInfoCache>>(
                    Tools.read(it),
                    object : TypeToken<List<ModInfoCache>>() {}.type
                )?.associateBy { it.fileHash }
            }.getOrElse { e ->
                Logging.e("ModParser", "Cache load failed: ${it.absolutePath}", e)
                emptyMap()
            }
        } ?: emptyMap()
    }

    private fun persistCache(gson: Gson, cacheFile: File, data: List<ModInfoCache>) {
        Task.runTask {
            runCatching {
                cacheFile.parentFile?.mkdirs()
                FileUtils.write(cacheFile, gson.toJson(data), Charsets.UTF_8)
            }.onFailure { e ->
                Logging.e("ModParser", "Cache save failed", e)
            }
        }.execute()
    }

    private fun calculateOptimalThreads(fileCount: Int): Int {
        val coreCount = Runtime.getRuntime().availableProcessors()
        return (fileCount.coerceAtMost(coreCount * 8))
            .coerceAtLeast(4)
    }

    private fun calculateChunkSize(totalFiles: Int): Int {
        return when {
            totalFiles < 50 -> 4
            totalFiles < 200 -> 32
            else -> 64
        }
    }

    private suspend fun <T> Semaphore.withPermit(action: suspend () -> T): T {
        acquire()
        try {
            return action()
        } finally {
            release()
        }
    }
}
