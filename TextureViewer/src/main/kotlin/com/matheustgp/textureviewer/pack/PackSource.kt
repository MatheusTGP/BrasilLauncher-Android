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

import java.io.File
import java.util.zip.ZipFile

/**
 * De onde vêm os arquivos de um pack: um `.zip`, uma pasta, a memória (testes) ou várias fontes empilhadas. Os caminhos são
 * sempre relativos à raiz do pack, com `/` (ex.: `assets/minecraft/textures/block/stone.png`). Só leitura.
 */
interface PackSource : AutoCloseable {
    fun exists(path: String): Boolean

    /** O conteúdo do arquivo, ou null se não existe ou é grande demais ([MAX_ENTRY_BYTES]). */
    fun read(path: String): ByteArray?

    /** Todos os arquivos (não pastas) cujo caminho começa com [prefix]. */
    fun list(prefix: String = ""): List<String>

    /** Tamanho do arquivo em bytes, ou -1 se não existe. */
    fun size(path: String): Long

    override fun close() {}

    companion object {
        /** Um arquivo maior que isto não é lido (zip bomba): nenhuma textura ou modelo de resource pack chega perto. */
        const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
    }
}

/** Um `.zip` (ou `.jar`). Se o conteúdo estiver dentro de uma única pasta (zip feito errado), a raiz é ajustada sozinha. */
class ZipPackSource(file: File) : PackSource {
    private val zip = ZipFile(file)
    private val entries: Map<String, java.util.zip.ZipEntry>
    private val prefix: String

    init {
        val all = LinkedHashMap<String, java.util.zip.ZipEntry>()
        for (e in zip.entries()) if (!e.isDirectory) all[e.name.replace('\\', '/')] = e
        // pack.mcmeta/assets na raiz: normal. Dentro de "Pasta/": usa "Pasta/" como raiz.
        val rooted = all.keys.any { it == "pack.mcmeta" || it.startsWith("assets/") }
        prefix = if (rooted) "" else {
            val tops = all.keys.mapNotNull { it.substringBefore('/', "").takeIf { top -> top.isNotEmpty() } }.toSet()
            val one = tops.singleOrNull()
            if (one != null && all.keys.any { it == "$one/pack.mcmeta" || it.startsWith("$one/assets/") }) "$one/" else ""
        }
        entries = all.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
    }

    override fun exists(path: String) = entries.containsKey(path)

    override fun read(path: String): ByteArray? {
        val e = entries[path] ?: return null
        if (e.size > PackSource.MAX_ENTRY_BYTES) return null
        return runCatching { zip.getInputStream(e).use { it.readBytes() } }.getOrNull()?.takeIf { it.size <= PackSource.MAX_ENTRY_BYTES }
    }

    override fun list(prefix: String) = entries.keys.filter { it.startsWith(prefix) }
    override fun size(path: String) = entries[path]?.size ?: -1L
    override fun close() = zip.close()
}

/** Uma pasta no disco. Nada fora da pasta é lido (um `..` ou atalho que escape é ignorado). */
class DirectoryPackSource(root: File) : PackSource {
    private val root: File = root.canonicalFile

    private fun resolve(path: String): File? {
        if (path.split('/').any { it == ".." }) return null
        val f = File(root, path)
        val canonical = runCatching { f.canonicalFile }.getOrNull() ?: return null
        return canonical.takeIf { it.path == root.path || it.path.startsWith(root.path + File.separator) }
    }

    override fun exists(path: String) = resolve(path)?.isFile == true

    override fun read(path: String): ByteArray? {
        val f = resolve(path)?.takeIf { it.isFile && it.length() <= PackSource.MAX_ENTRY_BYTES } ?: return null
        return runCatching { f.readBytes() }.getOrNull()
    }

    override fun list(prefix: String): List<String> =
        root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path.replace(File.separatorChar, '/') }.filter { it.startsWith(prefix) }.toList()

    override fun size(path: String) = resolve(path)?.takeIf { it.isFile }?.length() ?: -1L
}

/** Arquivos na memória (testes e packs montados por código). */
class MemoryPackSource(private val files: Map<String, ByteArray>) : PackSource {
    override fun exists(path: String) = files.containsKey(path)
    override fun read(path: String) = files[path]?.takeIf { it.size <= PackSource.MAX_ENTRY_BYTES }
    override fun list(prefix: String) = files.keys.filter { it.startsWith(prefix) }
    override fun size(path: String) = files[path]?.size?.toLong() ?: -1L
}

/**
 * Várias fontes em camadas: a primeira que tiver o arquivo ganha. É assim que um pack "sobrepõe" o jogo: coloque o pack do
 * usuário antes e o jar do Minecraft depois, e o que o pack não traz cai no original.
 */
class LayeredSource(private val layers: List<PackSource>) : PackSource {
    override fun exists(path: String) = layers.any { it.exists(path) }
    override fun read(path: String): ByteArray? = layers.firstNotNullOfOrNull { if (it.exists(path)) it.read(path) else null }
    override fun list(prefix: String) = layers.flatMap { it.list(prefix) }.distinct()
    override fun size(path: String) = layers.firstOrNull { it.exists(path) }?.size(path) ?: -1L

    /** Fecha todas as camadas. */
    override fun close() = layers.forEach { runCatching { it.close() } }
}
