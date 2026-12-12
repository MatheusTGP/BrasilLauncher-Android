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
/** Onde os mods são buscados. */
enum class ModPlatform(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge")
}

/** Tipo de conteúdo; define a pasta da instância em que o arquivo é salvo. */
enum class ModKind(val displayName: String, val folder: String) {
    MOD(AppStrings.get(R.string.bl_mods), "mods"),
    RESOURCE_PACK(AppStrings.get(R.string.bl_texturas), "resourcepacks"),
    SHADER("Shaders", "shaderpacks"),
    /** Modpack: não vai para uma pasta, vira uma instância nova (veja [com.matheustgp.brasillauncher.modpack.ModpackInstaller]). */
    MODPACK("Modpacks", "")
}

enum class ModSort(val displayName: String) {
    RELEVANCE(AppStrings.get(R.string.bl_relevancia)),
    DOWNLOADS(AppStrings.get(R.string.bl_mais_baixados)),
    UPDATED(AppStrings.get(R.string.bl_atualizados))
}

/** Loader usado para filtrar mods (texturas e shaders não usam). */
enum class ModLoaderFilter(val displayName: String, val modrinth: String, val curseforge: Int) {
    ANY(AppStrings.get(R.string.bl_qualquer), "", 0),
    FABRIC("Fabric", "fabric", 4),
    FORGE("Forge", "forge", 1),
    NEOFORGE("NeoForge", "neoforge", 6),
    QUILT("Quilt", "quilt", 5);

    companion object {
        /** Converte o nome de um loader do `VersionInfo` ("Fabric", "NeoForge"...) para o filtro. */
        fun fromName(name: String?): ModLoaderFilter =
            entries.firstOrNull { it != ANY && it.displayName.equals(name, ignoreCase = true) } ?: ANY
    }
}

data class ModQuery(
    val text: String,
    val kind: ModKind,
    val mcVersion: String?,
    val loader: ModLoaderFilter,
    val sort: ModSort,
    val page: Int,
    /** Só projetos desta categoria (null = todas). */
    val category: ModCategory? = null
)

data class ModProject(
    val platform: ModPlatform,
    val id: String,
    val title: String,
    val author: String,
    val description: String,
    val iconUrl: String?,
    val downloads: Long,
    /** Categorias já traduzidas, para mostrar no resultado da busca. */
    val categories: List<String> = emptyList()
)

data class ModFile(
    val id: String,
    val name: String,
    val fileName: String,
    val downloadUrl: String,
    val gameVersions: List<String>,
    val loaders: List<String>,
    /** "release", "beta" ou "alpha" */
    val channel: String,
    val size: Long,
    /** Mods que este arquivo exige para funcionar (só as dependências obrigatórias). */
    val dependencies: List<ModDependency> = emptyList()
)

/** Dependência obrigatória de um mod: o projeto e, quando a plataforma informa, a versão exata. */
data class ModDependency(val projectId: String, val versionId: String? = null)

/** Dependência já resolvida para o arquivo que deve ser baixado. */
data class ResolvedDependency(val title: String, val file: ModFile)

class ModApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Imagem da galeria de um projeto (capturas de tela). */
data class ModImage(val url: String, val title: String)

/**
 * O que a página do mod mostra além da busca: a descrição completa (já em HTML), as versões do Minecraft que têm arquivo
 * (da mais nova para a mais antiga, só lançamentos), as categorias e as imagens.
 */
data class ModDetails(
    val bodyHtml: String,
    val gameVersions: List<String>,
    val categories: List<String>,
    val images: List<ModImage>,
    /** Data da última atualização (ISO 8601), vazia se a plataforma não informar. */
    val updated: String = ""
)

private val RELEASE_VERSION = Regex("""^\d+\.\d+(\.\d+)?$""")

/** Só versões de lançamento ("1.12.2", "26.3"), sem repetição, da mais nova para a mais antiga. */
fun sortMinecraftVersions(versions: Collection<String>): List<String> {
    fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
    val comparator = Comparator<String> { a, b ->
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
            if (d != 0) return@Comparator d
        }
        0
    }
    return versions.filter { RELEASE_VERSION.matches(it) }.distinct().sortedWith(comparator.reversed())
}

/**
 * Versão da lista [available] que melhor serve à instância [instanceVersion]: a mesma, ou a da mesma linha (ex.: a
 * instância é 1.12.2 e o projeto só marca "1.12"). `null` = nenhuma (mostra todas).
 */
fun bestMatchingVersion(instanceVersion: String?, available: List<String>): String? {
    if (instanceVersion.isNullOrBlank()) return null
    if (instanceVersion in available) return instanceVersion
    val line = instanceVersion.split('.').take(2).joinToString(".")
    return available.firstOrNull { it == line || it.startsWith("$line.") }
}
