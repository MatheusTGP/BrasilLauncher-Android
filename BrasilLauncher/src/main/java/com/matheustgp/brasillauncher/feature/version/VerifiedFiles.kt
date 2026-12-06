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

package com.matheustgp.brasillauncher.feature.version

import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Lembra quais arquivos do jogo (assets, bibliotecas, jar do cliente) já passaram na conferência de SHA-1.
 *
 * Sem isso, a cada "Jogar" o downloader refazia o SHA-1 de todos os arquivos da versão (milhares de assets, centenas de
 * MB) só para descobrir que está tudo certo, e bibliotecas sem hash no JSON ainda pediam o hash pela rede. Agora um
 * arquivo só é conferido de novo se mudou: o registro guarda tamanho, data de modificação e o SHA-1 contra o qual foi
 * conferido, e basta os três baterem para pular a leitura. Arquivo trocado, cortado ou com hash novo no manifesto
 * continua sendo conferido (e baixado de novo, se preciso) como antes. Apagar `verified_files.v1` força a conferência
 * completa na próxima vez.
 */
object VerifiedFiles {
    private const val TAG = "VerifiedFiles"
    private const val FILE_NAME = "verified_files.v1"
    private const val MAX_ENTRIES = 80_000

    private class Entry(val size: Long, val modified: Long, val sha1: String)

    private val entries = ConcurrentHashMap<String, Entry>()
    @Volatile private var loaded = false
    @Volatile private var dirty = false

    private fun storeFile() = File(PathManager.DIR_DATA, FILE_NAME)

    /** Lê o registro do disco (uma vez por processo). */
    @JvmStatic
    @Synchronized
    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val file = storeFile()
            if (!file.isFile) return
            file.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val p = line.split('\t')
                    if (p.size != 4) return@forEach
                    val size = p[1].toLongOrNull() ?: return@forEach
                    val modified = p[2].toLongOrNull() ?: return@forEach
                    entries[p[0]] = Entry(size, modified, p[3])
                }
            }
        }.onFailure { Logging.w(TAG, "Could not read $FILE_NAME: ${it.message}") }
    }

    /**
     * @param sha1 o hash esperado pelo manifesto; nulo/vazio quando não se sabe (basta o arquivo estar registrado).
     * @return `true` se o arquivo é o mesmo que já passou na conferência (mesmo tamanho, data e hash).
     */
    @JvmStatic
    fun isVerified(file: File, sha1: String?): Boolean {
        val entry = entries[file.absolutePath] ?: return false
        if (entry.size != file.length() || entry.modified != file.lastModified()) return false
        return sha1.isNullOrBlank() || entry.sha1.equals(sha1, ignoreCase = true)
    }

    /** Registra um arquivo que acabou de passar no SHA-1 (conferido ou baixado). Sem hash conhecido, não registra. */
    @JvmStatic
    fun markVerified(file: File, sha1: String?) {
        if (sha1.isNullOrBlank() || !file.isFile) return
        val path = file.absolutePath
        if ('\t' in path || '\n' in path) return
        entries[path] = Entry(file.length(), file.lastModified(), sha1)
        dirty = true
    }

    /** Grava o registro se algo mudou. Chamar ao fim do download/conferência. */
    @JvmStatic
    @Synchronized
    fun save() {
        if (!dirty) return
        runCatching {
            // Passou do teto (muitas versões já apagadas): recomeça, o custo é uma conferência completa
            if (entries.size > MAX_ENTRIES) entries.clear()
            val target = storeFile()
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            tmp.bufferedWriter().use { out ->
                entries.forEach { (path, e) ->
                    out.write("$path\t${e.size}\t${e.modified}\t${e.sha1}\n")
                }
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            dirty = false
        }.onFailure { Logging.w(TAG, "Could not save $FILE_NAME: ${it.message}") }
    }
}
