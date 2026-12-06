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

import com.github.junrar.Archive
import com.github.junrar.exception.UnsupportedRarV5Exception
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/**
 * Lê um arquivo compactado escolhido pelo jogador, seja qual for a extensão: o formato sai dos primeiros bytes
 * (o arquivo chega ao launcher como cópia em cache, com nome qualquer).
 *
 * - ZIP: lido em fluxo com [ZipInputStream] e nomes sem UTF-8 na página OEM do Windows (CP850), como no MultiMcImporter;
 * - 7z: `SevenZFile` do Apache Commons Compress (já no app);
 * - RAR: `junrar`, que só abre o RAR antigo (RAR4). O RAR5 (padrão do WinRAR 5+) não tem leitor em Java: vira uma
 *   mensagem pedindo para converter em ZIP ou 7z.
 *
 * Os nomes são devolvidos sempre com `/`.
 */
sealed class ArchiveReader(protected val file: File) {

    /** Todos os nomes de arquivo (sem as pastas), na ordem do arquivo. */
    abstract fun names(): List<String>

    /**
     * Extrai as entradas que [accept] aceitar para [dest], cada uma em `dest/<caminho que [accept] devolver>`
     * (null = pular). [progress] recebe 0..100 conforme o arquivo é lido.
     */
    abstract fun extract(dest: File, accept: (String) -> String?, progress: (Int) -> Unit)

    class Zip(file: File) : ArchiveReader(file) {
        private fun open(counter: ((Long) -> Unit)? = null): ZipInputStream {
            val input: InputStream = FileInputStream(file)
            val counted = if (counter == null) input else object : FilterInputStream(input) {
                private var total = 0L
                override fun read(): Int = super.read().also { if (it >= 0) counter(++total) }
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) { total += it; counter(total) } }
            }
            return ZipInputStream(BufferedInputStream(counted, 256 * 1024), LEGACY_CHARSET)
        }

        override fun names(): List<String> = open().use { zip ->
            val out = ArrayList<String>()
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) out += e.name.replace('\\', '/')
            }
            out
        }

        override fun extract(dest: File, accept: (String) -> String?, progress: (Int) -> Unit) {
            val total = file.length().coerceAtLeast(1)
            var last = -1
            open { read -> val p = (read * 100 / total).toInt(); if (p != last) { last = p; progress(p) } }.use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val rel = accept(e.name.replace('\\', '/')) ?: continue
                    val target = safeTarget(dest, rel)
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
        }
    }

    class SevenZ(file: File) : ArchiveReader(file) {
        override fun names(): List<String> = SevenZFile(file).use { z ->
            z.entries.filter { !it.isDirectory }.map { it.name.replace('\\', '/') }
        }

        override fun extract(dest: File, accept: (String) -> String?, progress: (Int) -> Unit) {
            SevenZFile(file).use { z ->
                val all = z.entries.count { !it.isDirectory }.coerceAtLeast(1)
                var done = 0
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    progress(++done * 100 / all)
                    // Entradas puladas são lidas mesmo assim pelo SevenZFile (blocos sólidos): só não são gravadas
                    val rel = accept(e.name.replace('\\', '/')) ?: continue
                    val target = safeTarget(dest, rel)
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out ->
                        while (true) {
                            val n = z.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
    }

    class Rar(file: File) : ArchiveReader(file) {
        private fun <T> open(block: (Archive) -> T): T = try {
            Archive(file).use(block)
        } catch (e: UnsupportedRarV5Exception) {
            throw ModpackException(AppStrings.get(R.string.bl_minecraft_rar5), e)
        }

        override fun names(): List<String> = open { a ->
            a.fileHeaders.filter { !it.isDirectory }.map { it.fileName.replace('\\', '/') }
        }

        override fun extract(dest: File, accept: (String) -> String?, progress: (Int) -> Unit) {
            open { a ->
                val headers = a.fileHeaders.filter { !it.isDirectory }
                headers.forEachIndexed { i, h ->
                    progress((i + 1) * 100 / headers.size.coerceAtLeast(1))
                    val rel = accept(h.fileName.replace('\\', '/')) ?: return@forEachIndexed
                    val target = safeTarget(dest, rel)
                    target.parentFile?.mkdirs()
                    target.outputStream().use { a.extractFile(h, it) }
                }
            }
        }
    }

    companion object {
        /** Codificação dos nomes de ZIP sem a marca de UTF-8: a página OEM do Windows (CP850 no Brasil). */
        private val LEGACY_CHARSET: Charset =
            listOf("IBM850", "IBM437", "windows-1252").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }
                ?: Charsets.ISO_8859_1

        /** O leitor certo para [file] (pelos primeiros bytes), ou null se não for ZIP, 7z nem RAR. */
        fun open(file: File): ArchiveReader? {
            val head = ByteArray(8)
            val n = FileInputStream(file).use { it.read(head) }
            if (n < 4) return null
            fun starts(vararg b: Int) = b.indices.all { i -> i < n && head[i] == b[i].toByte() }
            return when {
                starts(0x50, 0x4B, 0x03, 0x04) || starts(0x50, 0x4B, 0x05, 0x06) -> Zip(file)
                starts(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> SevenZ(file)
                starts(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) -> Rar(file) // "Rar!": RAR4 ou RAR5 (este cai na mensagem)
                else -> null
            }
        }

        fun isZip(file: File): Boolean = open(file) is Zip

        /** Destino dentro de [root]; um caminho que tentasse sair da pasta (`../`) é recusado. */
        fun safeTarget(root: File, relative: String): File {
            val target = File(root, relative).canonicalFile
            if (target.path != root.canonicalPath && !target.path.startsWith(root.canonicalPath + File.separator)) {
                throw ModpackException(AppStrings.get(R.string.bl_caminho_inseguro_no_modpack, relative))
            }
            return target
        }
    }
}
