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

package com.matheustgp.brasillauncher.cleaner

import java.io.File
import java.nio.file.Files

/**
 * Um lugar onde há coisas que o jogo recria sozinho: [root] é a pasta (nada fora dela é tocado) e [rules] diz o que dentro
 * dela pode sair:
 *  - `"logs/"` seguido de asterisco: tudo o que há DENTRO de `logs/` (a pasta fica);
 *  - `"hs_err_pid*.log"` ou `"*.hprof"`: arquivos da própria [root] cujo nome casa com o padrão (só o `*` vale);
 *  - `"crash-reports"` (sem `*`): essa pasta ou arquivo inteiro.
 */
class CleanEntry(val root: File, val rules: List<String>)

/** Um grupo que o usuário marca ou desmarca. [rebuilds] = o jogo leva um tempo para refazer isso na próxima abertura. */
class CleanCategory(val id: String, val rebuilds: Boolean, val entries: List<CleanEntry>)

class CategorySize(val id: String, val bytes: Long, val files: Int)

class CleanResult(val freedBytes: Long, val deletedFiles: Int, val failed: Int)

/**
 * Mede e apaga caches, logs e dumps. Pensado para nunca fazer estrago:
 *  - só apaga caminhos dentro da `root` da entrada (confere o caminho real, então um atalho que aponta para fora é ignorado);
 *  - não segue atalhos (symlinks): apaga o atalho, nunca o que há do outro lado;
 *  - nunca apaga a própria `root`;
 *  - não toca em arquivo mexido há menos de [minAgeMs] (o jogo ou o launcher podem estar escrevendo nele agora).
 */
object CacheCleaner {
    const val DEFAULT_MIN_AGE_MS = 30_000L

    /** Quanto cada categoria ocupa hoje (sem apagar nada). */
    @JvmStatic
    fun scan(categories: List<CleanCategory>, now: Long = System.currentTimeMillis(), minAgeMs: Long = DEFAULT_MIN_AGE_MS): List<CategorySize> =
        categories.map { cat ->
            var bytes = 0L
            var files = 0
            for (target in targets(cat)) walk(target, now, minAgeMs) { f -> bytes += sizeOf(f); files++ }
            CategorySize(cat.id, bytes, files)
        }

    /** Apaga as categorias dadas. */
    @JvmStatic
    fun clean(categories: List<CleanCategory>, now: Long = System.currentTimeMillis(), minAgeMs: Long = DEFAULT_MIN_AGE_MS): CleanResult {
        var freed = 0L
        var deleted = 0
        var failed = 0
        for (cat in categories) {
            for (target in targets(cat)) {
                val files = ArrayList<File>()
                walk(target, now, minAgeMs) { files += it }
                for (f in files) {
                    val size = sizeOf(f)
                    if (f.delete()) { freed += size; deleted++ } else failed++
                }
                pruneEmptyDirs(target)
            }
        }
        return CleanResult(freed, deleted, failed)
    }

    /** Tamanho sem seguir atalho (um atalho para um arquivo grande não conta como o arquivo grande). */
    private fun sizeOf(f: File): Long = runCatching {
        Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java, java.nio.file.LinkOption.NOFOLLOW_LINKS).size()
    }.getOrDefault(0L)

    /** Os caminhos concretos a apagar de uma categoria (já conferidos contra a `root`). */
    private fun targets(cat: CleanCategory): List<File> {
        val out = ArrayList<File>()
        for (entry in cat.entries) {
            val root = runCatching { entry.root.canonicalFile }.getOrNull() ?: continue
            if (!root.isDirectory) continue
            for (rule in entry.rules) {
                for (candidate in resolve(root, rule)) {
                    if (isInside(root, candidate)) out += candidate
                }
            }
        }
        return out
    }

    private fun resolve(root: File, rule: String): List<File> {
        val clean = rule.trim().trimStart('/')
        if (clean.isEmpty() || clean.split('/').any { it == ".." }) return emptyList()
        if (clean.endsWith("/*")) { // o conteúdo da pasta
            val dir = File(root, clean.removeSuffix("/*"))
            return if (dir.isDirectory) dir.listFiles()?.toList().orEmpty() else emptyList()
        }
        if ('*' in clean) { // padrão de nome na raiz
            val regex = Regex(clean.split('*').joinToString(".*") { Regex.escape(it) })
            return root.listFiles { f -> regex.matches(f.name) }?.toList().orEmpty()
        }
        val single = File(root, clean)
        return if (single.exists() || Files.isSymbolicLink(single.toPath())) listOf(single) else emptyList()
    }

    /** O pai do caminho (já resolvido) tem de estar dentro da raiz, e o caminho não pode ser a raiz. */
    private fun isInside(root: File, candidate: File): Boolean {
        val parent = runCatching { candidate.absoluteFile.parentFile?.canonicalFile }.getOrNull() ?: return false
        val rootPath = root.path
        val p = parent.path
        val parentInside = p == rootPath || p.startsWith(rootPath + File.separator)
        return parentInside && candidate.absoluteFile.canonicalPath != rootPath
    }

    /** Chama [onFile] para cada arquivo (não atalho, não pasta) apagável sob [target], sem seguir atalhos. */
    private fun walk(target: File, now: Long, minAgeMs: Long, onFile: (File) -> Unit) {
        val path = target.toPath()
        if (Files.isSymbolicLink(path)) { // o próprio atalho sai, o destino não
            if (now - target.lastModified() >= minAgeMs) onFile(target)
            return
        }
        if (target.isFile) {
            if (now - target.lastModified() >= minAgeMs) onFile(target)
            return
        }
        target.listFiles()?.forEach { walk(it, now, minAgeMs, onFile) }
    }

    /** Depois de apagar os arquivos, tira as pastas que ficaram vazias dentro de [target] (a pasta de nível de topo da regra também, se for ela). */
    private fun pruneEmptyDirs(target: File) {
        if (Files.isSymbolicLink(target.toPath()) || !target.isDirectory) return
        target.listFiles()?.forEach { pruneEmptyDirs(it) }
        if (target.listFiles()?.isEmpty() == true) target.delete()
    }
}
