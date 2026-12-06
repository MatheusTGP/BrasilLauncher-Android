/*
 * TextureViewer - Minecraft: Java Edition texture viewer library (resource packs, models, 3D preview meshes)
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

package com.matheustgp.textureviewer.pack

import com.matheustgp.textureviewer.MiniJson
import com.matheustgp.textureviewer.asInt
import com.matheustgp.textureviewer.asList
import com.matheustgp.textureviewer.asObject
import com.matheustgp.textureviewer.asString
import com.matheustgp.textureviewer.model.ResourceId
import com.matheustgp.textureviewer.pack.PackSource

/** Grupo de uma textura, pela pasta em `textures/`. O formato antigo (`blocks`, `items`) cai nos mesmos grupos. */
enum class TextureCategory { BLOCK, ITEM, ENTITY, GUI, ENVIRONMENT, PARTICLE, OTHER;

    companion object {
        fun fromFolder(folder: String): TextureCategory = when (folder) {
            "block", "blocks" -> BLOCK
            "item", "items" -> ITEM
            "entity" -> ENTITY
            "gui" -> GUI
            "environment" -> ENVIRONMENT
            "particle" -> PARTICLE
            else -> OTHER
        }
    }
}

/** Uma textura do pack. [id] não leva `textures/` nem `.png` (ex.: `minecraft:block/stone`). */
class TextureEntry(val id: ResourceId, val path: String, val category: TextureCategory, val bytes: Long, val animated: Boolean)

/** O que o `pack.mcmeta` conta sobre o pack. */
class PackInfo(val packFormat: Int?, val description: String, val hasIcon: Boolean)

/** Um resource pack aberto: informações, ícone e lista de texturas. Só leitura; quem abre decide quando fechar a [source]. */
class ResourcePack(val source: PackSource) {
    val info: PackInfo by lazy { readInfo() }

    /** Os namespaces com `assets/<ns>/` (quase sempre `minecraft`; mods e packs completos trazem outros). */
    fun namespaces(): List<String> =
        source.list("assets/").mapNotNull { it.removePrefix("assets/").substringBefore('/', "").takeIf { ns -> ns.isNotEmpty() } }.distinct().sorted()

    fun icon(): ByteArray? = source.read("pack.png")

    /** Todas as texturas (`.png`) de [namespace], em ordem de nome. */
    fun textures(namespace: String = "minecraft"): List<TextureEntry> {
        val base = "assets/$namespace/textures/"
        return source.list(base).asSequence().filter { it.endsWith(".png") }.map { path ->
            val rel = path.removePrefix(base).removeSuffix(".png")
            val folder = rel.substringBefore('/', "")
            TextureEntry(
                ResourceId(namespace, rel), path, TextureCategory.fromFolder(folder),
                source.size(path), source.exists("$path.mcmeta")
            )
        }.sortedBy { sortKey(it.id.path) }.toList()
    }

    /** Ordem da lista: por caminho, tratando as pastas antigas (`blocks/`, `items/`) como as novas (`block/`, `item/`), para ficarem juntas. */
    private fun sortKey(path: String) = path.replaceFirst(Regex("^(block|item)s/"), "$1/")

    fun textures(category: TextureCategory, namespace: String = "minecraft") = textures(namespace).filter { it.category == category }

    /** A resolução típica do pack (largura mais comum das texturas de blocos, ex.: 16, 32, 64...). */
    fun resolution(namespace: String = "minecraft"): Int? =
        textures(TextureCategory.BLOCK, namespace).mapNotNull { widthOfPng(it.path) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    /** Lê só o cabeçalho (IHDR) do PNG: largura nos bytes 16 a 19. Barato: não decodifica a imagem. */
    private fun widthOfPng(path: String): Int? {
        val b = source.read(path) ?: return null
        if (b.size < 24 || b[1] != 'P'.code.toByte() || b[2] != 'N'.code.toByte()) return null
        return ((b[16].toInt() and 0xFF) shl 24) or ((b[17].toInt() and 0xFF) shl 16) or ((b[18].toInt() and 0xFF) shl 8) or (b[19].toInt() and 0xFF)
    }

    private fun readInfo(): PackInfo {
        val json = source.read("pack.mcmeta")?.toString(Charsets.UTF_8)?.let { MiniJson.parseOrNull(it) }.asObject()
        val pack = json?.get("pack").asObject()
        return PackInfo(pack?.get("pack_format").asInt(), plainText(pack?.get("description")), source.exists("pack.png"))
    }

    companion object {
        /** A descrição pode ser texto, um componente `{"text":..,"extra":[..]}` ou uma lista deles; devolve texto sem códigos de cor. */
        fun plainText(node: Any?): String {
            val sb = StringBuilder()
            fun walk(n: Any?) {
                when (n) {
                    is String -> sb.append(n)
                    is Map<*, *> -> { sb.append(n["text"].asString().orEmpty()); n["extra"].asList()?.forEach { walk(it) } }
                    is List<*> -> n.forEach { walk(it) }
                }
            }
            walk(node)
            return sb.toString().replace(Regex("§."), "").trim()
        }
    }
}
