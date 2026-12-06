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
import com.matheustgp.brasillauncher.R
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.modloader.ModLoader
import java.io.File
import java.util.zip.ZipFile

/** Um arquivo que o modpack manda baixar (mod, textura, shader...). [path] é relativo à pasta do jogo da instância. */
data class ModpackFile(
    val path: String,
    val urls: List<String>,
    val sha1: String? = null,
    val size: Long = 0
)

/** Um arquivo do CurseForge: só traz os ids; as URLs são resolvidas pela API na hora de instalar. */
data class CurseFileRef(val projectId: Long, val fileId: Long)

/**
 * Conteúdo de um modpack já lido.
 * @param loaderVersion versão do loader na forma que o modpack informa (ex.: `47.2.0`, `0.15.11`)
 * @param overrides pastas do zip cujo conteúdo é copiado por cima da pasta do jogo (`overrides/`...)
 */
class ModpackManifest(
    val format: String,
    val name: String,
    val minecraftVersion: String,
    val loader: ModLoader?,
    val loaderVersion: String?,
    val files: List<ModpackFile>,
    val curseFiles: List<CurseFileRef>,
    val overrides: List<String>
)

class ModpackException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Lê os dois formatos de modpack: Modrinth (`.mrpack`) e CurseForge (`.zip` com `manifest.json`). */
object ModpackParser {

    @Throws(ModpackException::class)
    fun parse(archive: File): ModpackManifest {
        try {
            ZipFile(archive).use { zip ->
                zip.getEntry("modrinth.index.json")?.let { entry ->
                    return parseModrinth(readJson(zip.getInputStream(entry).readBytes()))
                }
                zip.getEntry("manifest.json")?.let { entry ->
                    return parseCurseForge(readJson(zip.getInputStream(entry).readBytes()))
                }
            }
        } catch (e: ModpackException) {
            throw e
        } catch (e: Exception) {
            throw ModpackException(AppStrings.get(R.string.bl_arquivo_de_modpack_invalido, e.message), e)
        }
        throw ModpackException(AppStrings.get(R.string.bl_isto_nao_parece_um_modpack_faltam))
    }

    private fun readJson(bytes: ByteArray): JsonObject = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject

    private fun JsonObject.str(key: String): String = get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    private fun parseModrinth(json: JsonObject): ModpackManifest {
        val dependencies = json.getAsJsonObject("dependencies") ?: JsonObject()
        val minecraft = dependencies.str("minecraft")
        if (minecraft.isEmpty()) throw ModpackException(AppStrings.get(R.string.bl_o_modpack_nao_informa_a_versao))

        val loaders = mapOf(
            "fabric-loader" to ModLoader.FABRIC,
            "quilt-loader" to ModLoader.QUILT,
            "neoforge" to ModLoader.NEOFORGE,
            "forge" to ModLoader.FORGE
        )
        val loaderEntry = loaders.entries.firstOrNull { dependencies.str(it.key).isNotEmpty() }

        val files = json.getAsJsonArray("files")?.mapNotNull { element ->
            val file = element.asJsonObject
            // Arquivos que só valem no servidor não entram no cliente
            if (file.getAsJsonObject("env")?.str("client") == "unsupported") return@mapNotNull null
            val urls = file.getAsJsonArray("downloads")?.map { it.asString }.orEmpty()
            val path = file.str("path")
            if (path.isEmpty() || urls.isEmpty()) return@mapNotNull null
            ModpackFile(
                path = path,
                urls = urls,
                sha1 = file.getAsJsonObject("hashes")?.str("sha1")?.ifEmpty { null },
                size = file.get("fileSize")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
            )
        }.orEmpty()

        return ModpackManifest(
            format = "Modrinth",
            name = json.str("name").ifEmpty { "Modpack" },
            minecraftVersion = minecraft,
            loader = loaderEntry?.value,
            loaderVersion = loaderEntry?.let { dependencies.str(it.key) },
            files = files,
            curseFiles = emptyList(),
            overrides = listOf("overrides/", "client-overrides/")
        )
    }

    private fun parseCurseForge(json: JsonObject): ModpackManifest {
        val minecraftObject = json.getAsJsonObject("minecraft") ?: throw ModpackException(AppStrings.get(R.string.bl_manifest_json_sem_a_secao_minecraft))
        val minecraft = minecraftObject.str("version")
        if (minecraft.isEmpty()) throw ModpackException(AppStrings.get(R.string.bl_o_modpack_nao_informa_a_versao))

        val loaderIds = minecraftObject.getAsJsonArray("modLoaders")?.map { it.asJsonObject }.orEmpty()
        val chosen = loaderIds.firstOrNull { it.get("primary")?.asBoolean == true } ?: loaderIds.firstOrNull()
        val loaderId = chosen?.str("id").orEmpty()           // "forge-47.2.0", "fabric-0.15.11", "neoforge-21.1.77"
        val loaderName = loaderId.substringBefore('-', "")
        val loader = when (loaderName) {
            "forge" -> ModLoader.FORGE
            "neoforge" -> ModLoader.NEOFORGE
            "fabric" -> ModLoader.FABRIC
            "quilt" -> ModLoader.QUILT
            else -> null
        }

        val files = json.getAsJsonArray("files")?.mapNotNull { element ->
            val file = element.asJsonObject
            if (file.get("required")?.takeIf { !it.isJsonNull }?.asBoolean == false) return@mapNotNull null
            val project = file.get("projectID")?.asLong ?: return@mapNotNull null
            val id = file.get("fileID")?.asLong ?: return@mapNotNull null
            CurseFileRef(project, id)
        }.orEmpty()

        return ModpackManifest(
            format = "CurseForge",
            name = json.str("name").ifEmpty { "Modpack" },
            minecraftVersion = minecraft,
            loader = loader,
            loaderVersion = loaderId.substringAfter('-', "").ifEmpty { null },
            files = emptyList(),
            curseFiles = files,
            overrides = listOf(json.str("overrides").ifEmpty { "overrides" }.trimEnd('/') + "/")
        )
    }
}
