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

package com.matheustgp.brasillauncher.mods

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.InfoDistributor
import com.matheustgp.brasillauncher.utils.path.UrlManager
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Cliente de uma plataforma de mods. As chamadas são bloqueantes: rode fora da thread principal. */
interface ModApi {
    val platform: ModPlatform

    @Throws(ModApiException::class)
    fun search(query: ModQuery): List<ModProject>

    @Throws(ModApiException::class)
    fun files(project: ModProject, kind: ModKind, mcVersion: String?, loader: ModLoaderFilter): List<ModFile>

    /** Capturas de tela do projeto (vazio se não houver). */
    @Throws(ModApiException::class)
    fun gallery(project: ModProject): List<ModImage>

    /** Categorias que dá para filtrar na busca de [kind], em ordem alfabética do nome traduzido. */
    @Throws(ModApiException::class)
    fun categories(kind: ModKind): List<ModCategory>

    /** Descrição completa, versões do Minecraft com arquivo, categorias e imagens (para a página do projeto). */
    @Throws(ModApiException::class)
    fun details(project: ModProject): ModDetails

    /** Novidades de [file] escritas pelo autor, em HTML (vazio se ele não escreveu nada). */
    @Throws(ModApiException::class)
    fun changelog(project: ModProject, file: ModFile): String

    /**
     * Dependências obrigatórias de [file], cada uma já com o arquivo compatível com [mcVersion] e [loader].
     * Dependências que não têm arquivo compatível ficam de fora (a lista é só do que dá para baixar).
     */
    @Throws(ModApiException::class)
    fun dependencies(file: ModFile, mcVersion: String?, loader: ModLoaderFilter): List<ResolvedDependency>

    companion object {
        const val PAGE_SIZE = 20

        fun of(platform: ModPlatform): ModApi = when (platform) {
            ModPlatform.MODRINTH -> ModrinthApi
            ModPlatform.CURSEFORGE -> CurseForgeApi
        }
    }
}

/**
 * Link do CDN público do CurseForge. O nome do arquivo vai com percent-encoding: nomes com espaço, acento ou "%" davam
 * link inválido (correção equivalente à do ZalithLauncher2, commit e2b8ba1).
 */
internal fun curseForgeCdnUrl(fileId: Long, fileName: String): String {
    val encoded = java.net.URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
    return "https://edge.forgecdn.net/files/${fileId / 1000}/${fileId % 1000}/$encoded"
}

/**
 * Consultas às APIs (Modrinth/CurseForge, respostas em JSON). O padrão do launcher (8 s para a chamada inteira) cortava
 * as consultas grandes do CurseForge (até 200 mods por pedido) em redes lentas.
 */
internal val modHttpClient: OkHttpClient by lazy {
    UrlManager.createOkHttpClientBuilder { it.callTimeout(30, java.util.concurrent.TimeUnit.SECONDS) }.build()
}

/**
 * Downloads de arquivos (mods, .zip de modpack). Sem limite para a chamada inteira: um modpack de centenas de MB leva
 * minutos, e o callTimeout de 8 s do cliente padrão derrubava qualquer download maior ("timeout"). Só desiste se não
 * conectar em 15 s ou se ficar 60 s sem receber nenhum byte (rede travada de verdade).
 */
internal val modDownloadClient: OkHttpClient by lazy {
    UrlManager.createOkHttpClientBuilder {
        it.callTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
    }.build()
}

internal fun httpGetJson(url: okhttp3.HttpUrl, headers: Map<String, String>): JsonElement {
    // Build sem a chave do CurseForge: explica em vez de mostrar um "HTTP 403" sem sentido para o jogador
    if (url.host == "api.curseforge.com" && headers["x-api-key"].isNullOrBlank()) {
        throw ModApiException(AppStrings.get(R.string.bl_curseforge_sem_chave))
    }
    val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
    try {
        modHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ModApiException(AppStrings.get(R.string.bl_http_em, response.code, url.host))
            return JsonParser.parseString(body)
        }
    } catch (e: IOException) {
        throw ModApiException(AppStrings.get(R.string.bl_falha_de_rede, e.message), e)
    } catch (e: RuntimeException) {
        throw ModApiException(AppStrings.get(R.string.bl_resposta_invalida_de, url.host), e)
    }
}

/** A descrição do Modrinth vem em Markdown (com HTML no meio); a página mostra HTML. */
internal fun markdownToHtml(markdown: String): String = runCatching {
    val document = org.commonmark.parser.Parser.builder().build().parse(markdown)
    org.commonmark.renderer.html.HtmlRenderer.builder().build().render(document)
}.getOrDefault(markdown)

private fun JsonObject.str(key: String): String =
    get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

private fun JsonObject.long(key: String): Long =
    get(key)?.takeIf { !it.isJsonNull }?.asLong ?: 0L

private fun JsonArray?.strings(): List<String> =
    this?.mapNotNull { it.takeIf { e -> !e.isJsonNull }?.asString } ?: emptyList()

/** https://docs.modrinth.com/api — API aberta, só exige um User-Agent identificando o aplicativo. */
object ModrinthApi : ModApi {
    override val platform = ModPlatform.MODRINTH

    private const val BASE = "https://api.modrinth.com/v2"
    private val headers = mapOf("User-Agent" to "MatheusTGP/BrasilLauncher (Android)")

    private fun projectType(kind: ModKind) = when (kind) {
        ModKind.MOD -> "mod"
        ModKind.RESOURCE_PACK -> "resourcepack"
        ModKind.SHADER -> "shader"
        ModKind.MODPACK -> "modpack"
    }

    override fun search(query: ModQuery): List<ModProject> {
        val facets = JsonArray().apply {
            add(JsonArray().apply { add("project_type:${projectType(query.kind)}") })
            query.mcVersion?.let { add(JsonArray().apply { add("versions:$it") }) }
            if (query.kind == ModKind.MOD && query.loader != ModLoaderFilter.ANY) {
                add(JsonArray().apply { add("categories:${query.loader.modrinth}") })
            }
            query.category?.let { add(JsonArray().apply { add("categories:${it.id}") }) }
        }
        val url = "$BASE/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query.text)
            .addQueryParameter("facets", facets.toString())
            .addQueryParameter("index", when (query.sort) {
                ModSort.RELEVANCE -> "relevance"
                ModSort.DOWNLOADS -> "downloads"
                ModSort.UPDATED -> "updated"
            })
            .addQueryParameter("limit", ModApi.PAGE_SIZE.toString())
            .addQueryParameter("offset", (query.page * ModApi.PAGE_SIZE).toString())
            .build()
        val hits = httpGetJson(url, headers).asJsonObject.getAsJsonArray("hits") ?: return emptyList()
        return hits.map { it.asJsonObject }.map { hit ->
            ModProject(
                platform = platform,
                id = hit.str("project_id"),
                title = hit.str("title"),
                author = hit.str("author"),
                description = hit.str("description"),
                iconUrl = hit.str("icon_url").ifEmpty { null },
                downloads = hit.long("downloads"),
                categories = ModCategories.cleanModrinth(
                    (hit.getAsJsonArray("display_categories") ?: hit.getAsJsonArray("categories")).strings()
                )
            )
        }
    }

    /** Lista de categorias do Modrinth (uma consulta só por sessão; vale para todos os tipos). */
    @Volatile private var categoryTags: List<JsonObject>? = null

    override fun categories(kind: ModKind): List<ModCategory> {
        val tags = categoryTags ?: httpGetJson("$BASE/tag/category".toHttpUrl(), headers).asJsonArray
            .map { it.asJsonObject }.also { categoryTags = it }
        val type = projectType(kind)
        // Só o grupo "categories" (resoluções, recursos e impacto no desempenho ficam de fora)
        return tags.filter { it.str("project_type") == type && it.str("header") == "categories" }
            .map { ModCategory(it.str("name"), it.str("name"), it.str("name")) }
            .distinctBy { it.id }
            .sortedBy { it.label.lowercase() }
    }

    /** Projeto pelo slug ou id (o id de um mod quase sempre é o slug dele); null se não existir ou não for um mod. */
    fun projectOrNull(slugOrId: String): ModProject? = runCatching {
        val info = httpGetJson("$BASE/project/${java.net.URLEncoder.encode(slugOrId, "UTF-8")}".toHttpUrl(), headers).asJsonObject
        if (info.str("project_type") != "mod") return@runCatching null
        ModProject(
            platform = platform,
            id = info.str("id"),
            title = info.str("title"),
            author = "",
            description = info.str("description"),
            iconUrl = info.str("icon_url").ifEmpty { null },
            downloads = info.long("downloads")
        )
    }.getOrNull()

    override fun gallery(project: ModProject): List<ModImage> =
        galleryOf(httpGetJson("$BASE/project/${project.id}".toHttpUrl(), headers).asJsonObject)

    override fun details(project: ModProject): ModDetails {
        val info = httpGetJson("$BASE/project/${project.id}".toHttpUrl(), headers).asJsonObject
        return ModDetails(
            bodyHtml = markdownToHtml(info.str("body")),
            gameVersions = sortMinecraftVersions(info.getAsJsonArray("game_versions").strings()),
            categories = ModCategories.cleanModrinth(info.getAsJsonArray("categories").strings()),
            images = galleryOf(info),
            updated = info.str("updated")
        )
    }

    private fun galleryOf(info: JsonObject): List<ModImage> {
        val images = info.getAsJsonArray("gallery") ?: return emptyList()
        return images.map { it.asJsonObject }
            // A imagem em destaque vem primeiro
            .sortedByDescending { it.get("featured")?.takeIf { f -> !f.isJsonNull }?.asBoolean == true }
            .mapNotNull { image ->
                val url = image.str("raw_url").ifEmpty { image.str("url") }
                if (url.isEmpty()) null else ModImage(url, image.str("title"))
            }
    }

    override fun files(project: ModProject, kind: ModKind, mcVersion: String?, loader: ModLoaderFilter): List<ModFile> {
        val builder = "$BASE/project/${project.id}/version".toHttpUrl().newBuilder()
        mcVersion?.let { builder.addQueryParameter("game_versions", JsonArray().apply { add(it) }.toString()) }
        if (kind == ModKind.MOD && loader != ModLoaderFilter.ANY) {
            builder.addQueryParameter("loaders", JsonArray().apply { add(loader.modrinth) }.toString())
        }
        val versions = httpGetJson(builder.build(), headers).asJsonArray
        return versions.map { it.asJsonObject }.mapNotNull { toModFile(it) }
    }

    override fun changelog(project: ModProject, file: ModFile): String =
        markdownToHtml(httpGetJson("$BASE/version/${file.id}".toHttpUrl(), headers).asJsonObject.str("changelog"))

    /** Converte uma "version" do Modrinth no arquivo principal dela, com as dependências obrigatórias. */
    private fun toModFile(version: JsonObject): ModFile? {
        val files = version.getAsJsonArray("files") ?: return null
        val file = files.map { it.asJsonObject }.firstOrNull { it.get("primary")?.asBoolean == true }
            ?: files.firstOrNull()?.asJsonObject
            ?: return null
        val dependencies = version.getAsJsonArray("dependencies")?.map { it.asJsonObject }
            ?.filter { it.str("dependency_type") == "required" }
            ?.map { ModDependency(it.str("project_id"), it.str("version_id").ifEmpty { null }) }
            ?.filter { it.projectId.isNotEmpty() || it.versionId != null }
            .orEmpty()
        return ModFile(
            id = version.str("id"),
            name = version.str("name").ifEmpty { version.str("version_number") },
            fileName = file.str("filename"),
            downloadUrl = file.str("url"),
            gameVersions = version.getAsJsonArray("game_versions").strings(),
            loaders = version.getAsJsonArray("loaders").strings(),
            channel = version.str("version_type").ifEmpty { "release" },
            size = file.long("size"),
            dependencies = dependencies
        )
    }

    override fun dependencies(file: ModFile, mcVersion: String?, loader: ModLoaderFilter): List<ResolvedDependency> =
        file.dependencies.mapNotNull { dep ->
            runCatching {
                var projectId = dep.projectId
                // Versão exata pedida pelo mod; senão, a mais recente compatível com a instância
                val resolved = dep.versionId?.let { versionId ->
                    val version = httpGetJson("$BASE/version/$versionId".toHttpUrl(), headers).asJsonObject
                    if (projectId.isEmpty()) projectId = version.str("project_id")
                    toModFile(version)
                } ?: files(ModProject(platform, projectId, "", "", "", null, 0), ModKind.MOD, mcVersion, loader).firstOrNull()
                resolved?.let { ResolvedDependency(projectTitle(projectId), it) }
            }.getOrNull()
        }

    private fun projectTitle(projectId: String): String = runCatching {
        httpGetJson("$BASE/project/$projectId".toHttpUrl(), headers).asJsonObject.str("title")
    }.getOrDefault("").ifEmpty { projectId }
}

/** https://docs.curseforge.com — exige a chave de API (`InfoDistributor.CURSEFORGE_API_KEY`). */
object CurseForgeApi : ModApi {
    override val platform = ModPlatform.CURSEFORGE

    private const val BASE = "https://api.curseforge.com/v1"
    private const val MINECRAFT_GAME_ID = 432
    private val headers get() = mapOf("x-api-key" to InfoDistributor.CURSEFORGE_API_KEY, "Accept" to "application/json")

    private fun classId(kind: ModKind) = when (kind) {
        ModKind.MOD -> 6
        ModKind.RESOURCE_PACK -> 12
        ModKind.SHADER -> 6552
        ModKind.MODPACK -> 4471
    }

    override fun search(query: ModQuery): List<ModProject> {
        val builder = "$BASE/mods/search".toHttpUrl().newBuilder()
            .addQueryParameter("gameId", MINECRAFT_GAME_ID.toString())
            .addQueryParameter("classId", classId(query.kind).toString())
            .addQueryParameter("searchFilter", query.text)
            // 1 relevância, 2 popularidade, 3 última atualização, 6 downloads
            .addQueryParameter("sortField", when (query.sort) {
                ModSort.RELEVANCE -> "1"
                ModSort.DOWNLOADS -> "6"
                ModSort.UPDATED -> "3"
            })
            .addQueryParameter("sortOrder", "desc")
            .addQueryParameter("pageSize", ModApi.PAGE_SIZE.toString())
            .addQueryParameter("index", (query.page * ModApi.PAGE_SIZE).toString())
        query.mcVersion?.let { builder.addQueryParameter("gameVersion", it) }
        if (query.kind == ModKind.MOD && query.loader != ModLoaderFilter.ANY) {
            builder.addQueryParameter("modLoaderType", query.loader.curseforge.toString())
        }
        query.category?.let { builder.addQueryParameter("categoryId", it.id) }
        val data = httpGetJson(builder.build(), headers).asJsonObject.getAsJsonArray("data") ?: return emptyList()
        val classId = classId(query.kind).toLong()
        return data.map { it.asJsonObject }.map { hit ->
            ModProject(
                platform = platform,
                id = hit.str("id"),
                title = hit.str("name"),
                author = hit.getAsJsonArray("authors")?.firstOrNull()?.asJsonObject?.str("name").orEmpty(),
                description = hit.str("summary"),
                iconUrl = hit.getAsJsonObject("logo")?.str("thumbnailUrl")?.ifEmpty { null },
                downloads = hit.long("downloadCount"),
                categories = categoryLabels(hit, classId)
            )
        }
    }

    /** Categorias de um projeto, traduzidas; a categoria principal (primaryCategoryId) vem primeiro. */
    private fun categoryLabels(project: JsonObject, classId: Long): List<String> {
        val primary = project.long("primaryCategoryId")
        return project.getAsJsonArray("categories")?.map { it.asJsonObject }
            ?.filter { it.long("id") != classId && it.get("isClass")?.takeIf { c -> !c.isJsonNull }?.asBoolean != true }
            ?.sortedByDescending { it.long("id") == primary }
            ?.map { ModCategories.label(it.str("slug"), it.str("name")) }
            ?.distinct()
            .orEmpty()
    }

    private val categoryCache = java.util.concurrent.ConcurrentHashMap<ModKind, List<ModCategory>>()

    override fun categories(kind: ModKind): List<ModCategory> = categoryCache[kind] ?: run {
        val classId = classId(kind)
        val url = "$BASE/categories".toHttpUrl().newBuilder()
            .addQueryParameter("gameId", MINECRAFT_GAME_ID.toString())
            .addQueryParameter("classId", classId.toString())
            .build()
        val data = httpGetJson(url, headers).asJsonObject.getAsJsonArray("data") ?: return emptyList()
        // Só as categorias de primeiro nível do tipo (as subcategorias, como "Energia" dentro de "Tecnologia", não)
        data.map { it.asJsonObject }
            .filter { it.long("parentCategoryId") == classId.toLong() && it.get("isClass")?.takeIf { c -> !c.isJsonNull }?.asBoolean != true }
            .map { ModCategory(it.long("id").toString(), it.str("slug"), it.str("name")) }
            .distinctBy { it.id }
            .sortedBy { it.label.lowercase() }
            .also { if (it.isNotEmpty()) categoryCache[kind] = it }
    }

    override fun gallery(project: ModProject): List<ModImage> {
        val data = httpGetJson("$BASE/mods/${project.id}".toHttpUrl(), headers).asJsonObject.getAsJsonObject("data")
            ?: return emptyList()
        return screenshotsOf(data)
    }

    override fun details(project: ModProject): ModDetails {
        val data = httpGetJson("$BASE/mods/${project.id}".toHttpUrl(), headers).asJsonObject.getAsJsonObject("data")
            ?: throw ModApiException(AppStrings.get(R.string.bl_resposta_invalida_de, "api.curseforge.com"))
        // A descrição longa (HTML) vem de outro endpoint; se falhar, a página fica com o resumo
        val body = runCatching {
            httpGetJson("$BASE/mods/${project.id}/description".toHttpUrl(), headers).asJsonObject.str("data")
        }.getOrDefault("")
        // latestFilesIndexes = o arquivo mais novo de cada versão do Minecraft (e loader): dá a lista de versões
        val versions = data.getAsJsonArray("latestFilesIndexes")?.map { it.asJsonObject.str("gameVersion") }.orEmpty()
        return ModDetails(
            bodyHtml = body,
            gameVersions = sortMinecraftVersions(versions),
            categories = categoryLabels(data, data.long("classId")).filter { it.isNotBlank() },
            images = screenshotsOf(data),
            updated = data.str("dateModified")
        )
    }

    private fun screenshotsOf(data: JsonObject): List<ModImage> {
        val images = data.getAsJsonArray("screenshots") ?: return emptyList()
        return images.map { it.asJsonObject }.mapNotNull { image ->
            val url = image.str("url")
            if (url.isEmpty()) null else ModImage(url, image.str("title"))
        }
    }

    override fun files(project: ModProject, kind: ModKind, mcVersion: String?, loader: ModLoaderFilter): List<ModFile> {
        val builder = "$BASE/mods/${project.id}/files".toHttpUrl().newBuilder()
            .addQueryParameter("pageSize", "50")
        mcVersion?.let { builder.addQueryParameter("gameVersion", it) }
        if (kind == ModKind.MOD && loader != ModLoaderFilter.ANY) {
            builder.addQueryParameter("modLoaderType", loader.curseforge.toString())
        }
        val data = httpGetJson(builder.build(), headers).asJsonObject.getAsJsonArray("data") ?: return emptyList()
        return data.map { it.asJsonObject }.map { file ->
            val id = file.long("id")
            val fileName = file.str("fileName")
            // Alguns autores bloqueiam o download pela API (downloadUrl nulo); o CDN público serve o mesmo arquivo.
            val url = file.str("downloadUrl").ifEmpty { curseForgeCdnUrl(id, fileName) }
            val gameVersions = file.getAsJsonArray("gameVersions").strings()
            ModFile(
                id = id.toString(),
                name = file.str("displayName").ifEmpty { fileName },
                fileName = fileName,
                downloadUrl = url,
                gameVersions = gameVersions.filter { it.firstOrNull()?.isDigit() == true },
                loaders = gameVersions.filter { it.firstOrNull()?.isDigit() != true }.map { it.lowercase() },
                channel = when (file.long("releaseType")) { 2L -> "beta"; 3L -> "alpha"; else -> "release" },
                size = file.long("fileLength"),
                // relationType 3 = dependência obrigatória
                dependencies = file.getAsJsonArray("dependencies")?.map { it.asJsonObject }
                    ?.filter { it.long("relationType") == 3L }
                    ?.map { ModDependency(it.long("modId").toString()) }
                    .orEmpty()
            )
        }
    }

    override fun changelog(project: ModProject, file: ModFile): String =
        httpGetJson("$BASE/mods/${project.id}/files/${file.id}/changelog".toHttpUrl(), headers).asJsonObject.str("data")

    override fun dependencies(file: ModFile, mcVersion: String?, loader: ModLoaderFilter): List<ResolvedDependency> =
        file.dependencies.mapNotNull { dep ->
            runCatching {
                val project = ModProject(platform, dep.projectId, "", "", "", null, 0)
                val resolved = files(project, ModKind.MOD, mcVersion, loader).firstOrNull() ?: return@runCatching null
                ResolvedDependency(projectName(dep.projectId), resolved)
            }.getOrNull()
        }

    private fun projectName(modId: String): String = runCatching {
        httpGetJson("$BASE/mods/$modId".toHttpUrl(), headers).asJsonObject.getAsJsonObject("data")?.str("name").orEmpty()
    }.getOrDefault("").ifEmpty { modId }
}
