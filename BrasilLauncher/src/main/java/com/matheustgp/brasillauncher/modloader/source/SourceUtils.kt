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

package com.matheustgp.brasillauncher.modloader.source

import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.utils.DownloadUtils
import java.io.File

/** Funções compartilhadas pelas [ModLoaderSource]. */
internal object SourceUtils {
    private val MAVEN_VERSION = Regex("<version>([^<]+)</version>")

    /** Versões listadas em um `maven-metadata.xml` (com cache em disco do próprio [DownloadUtils]). */
    @Throws(Exception::class)
    fun mavenVersions(metadataUrl: String, cacheName: String): List<String> =
        DownloadUtils.downloadStringCached(metadataUrl, cacheName, false) { xml ->
            MAVEN_VERSION.findAll(xml).map { it.groupValues[1].trim() }.toList()
        }

    /** Baixa [url] para a pasta de cache do launcher, informando o andamento de 0 a 100. */
    @Throws(Exception::class)
    fun downloadToCache(url: String, fileName: String, progress: (Int) -> Unit): File {
        val file = File(PathManager.DIR_CACHE, fileName)
        progress(-1) // desconhecido até o servidor informar o tamanho
        DownloadUtils.downloadFileMonitored(url, file, ByteArray(8192)) { current, max ->
            if (max > 0) progress(((current.toFloat() / max) * 100).toInt())
        }
        return file
    }

    /** Números de uma versão como `47.2.0` ou `10.13.4.1614-1.7.10`, para ordenar do mais novo ao mais antigo. */
    fun buildNumbers(version: String): List<Int> = version.split('.', '-').mapNotNull { it.toIntOrNull() }

    val NEWEST_FIRST: Comparator<List<Int>> = Comparator { a, b ->
        for (i in 0 until maxOf(a.size, b.size)) {
            val result = b.getOrElse(i) { 0 }.compareTo(a.getOrElse(i) { 0 })
            if (result != 0) return@Comparator result
        }
        0
    }
}
