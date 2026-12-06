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

package com.matheustgp.brasillauncher.gamefiles

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.ZipFile

/** Para onde um arquivo vai dentro da pasta do jogo. */
enum class ImportKind(val folder: String) {
    RESOURCE_PACK("resourcepacks"),
    SHADER_PACK("shaderpacks"),
    MOD("mods"),
    WORLD("saves"),

    /** Data pack: vai para "datapacks" do mundo usado por último (data packs são por mundo). */
    DATA_PACK("datapacks"),

    /** Litematica (.litematic). */
    SCHEMATIC("schematics"),

    /** WorldEdit (.schem / .schematic). */
    WORLDEDIT_SCHEMATIC("config/worldedit/schematics"),

    /** Modpack (.mrpack, ou .zip do CurseForge/Modrinth): não entra aqui, é instalado como instância. */
    MODPACK("")
}

/** Resultado de uma importação: [name] é o nome final (já sem conflito); [world] só para data pack (o mundo que recebeu). */
class ImportResult(val kind: ImportKind, val name: String, val world: String? = null)

/** Falha com mensagem que pode ser mostrada ao usuário. */
class ImportException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Falha "o tipo não foi reconhecido". */
class UnknownKindException(val fileName: String) : IOException("unknown kind: $fileName")

/** O arquivo é um modpack: deve ser importado em Instâncias, não dentro do jogo. */
class ModpackException(val fileName: String) : IOException("modpack: $fileName")

/** Data pack precisa de um mundo, e a pasta "saves" está vazia. */
class NoWorldException : IOException("no world")

/**
 * Coloca arquivos dentro da pasta do jogo: resource packs, shaders, mods (.jar) e mundos (.zip).
 *
 * Segurança e desempenho:
 *  - o nome do arquivo é limpo (sem caminho, sem `..`, sem caracteres proibidos) e nunca sobrescreve outro arquivo;
 *  - a cópia é por streaming (64 KB por vez) para um arquivo temporário na mesma pasta e só depois renomeada
 *    (nunca fica um arquivo pela metade com o nome final); o tipo do .zip é lido só pela lista de nomes (diretório central);
 *  - mundo (.zip) é extraído com proteção contra "zip slip" (entrada fora da pasta) e limites de quantidade e tamanho;
 *  - confere o espaço livre antes de copiar.
 * Tudo aqui é bloqueante: chame fora da thread principal.
 */
object GameFileImporter {
    private const val BUFFER = 64 * 1024
    private const val MAX_ENTRIES = 200_000
    private const val MAX_UNPACKED_BYTES = 16L * 1024 * 1024 * 1024
    private const val FREE_SPACE_MARGIN = 32L * 1024 * 1024
    private const val STAGING_DIR = ".brasil_import"

    /** Decide o tipo pelo nome e, para .zip, pela lista de entradas. `null` = não reconhecido. */
    @JvmStatic
    fun detectKind(fileName: String, zipEntryNames: Collection<String>?): ImportKind? {
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "jar" -> return ImportKind.MOD
            "litematic" -> return ImportKind.SCHEMATIC
            "schem", "schematic" -> return ImportKind.WORLDEDIT_SCHEMATIC
            "mrpack" -> return ImportKind.MODPACK
            "zip" -> Unit
            else -> return null
        }
        if (zipEntryNames == null) return null
        val names = zipEntryNames.map { it.replace('\\', '/').trimStart('/') }
        // Modpack: índice do Modrinth, ou manifesto do CurseForge com "overrides"
        if (names.any { it == "modrinth.index.json" || (it == "manifest.json" && names.any { n -> n.startsWith("overrides/") }) }) return ImportKind.MODPACK
        // Mundo: level.dat na raiz ou dentro de uma única pasta
        if (names.any { it == "level.dat" || (it.endsWith("/level.dat") && it.count { c -> c == '/' } == 1) }) return ImportKind.WORLD
        // Uma .minecraft inteira (mods/, saves/, config/...) vira instância nova, como um modpack: vai para a importação de instâncias
        if (com.matheustgp.brasillauncher.modpack.DotMinecraftImporter.findRoot(names) != null && names.any { it.contains("mods/") || it.contains("versions/") || it.endsWith("options.txt") }) return ImportKind.MODPACK
        if (names.any { it == "pack.mcmeta" }) {
            // Só "data/" (sem "assets/") é data pack; com texturas é resource pack
            val hasData = names.any { it.startsWith("data/") }
            val hasAssets = names.any { it.startsWith("assets/") }
            return if (hasData && !hasAssets) ImportKind.DATA_PACK else ImportKind.RESOURCE_PACK
        }
        if (names.any { it.startsWith("shaders/") }) return ImportKind.SHADER_PACK
        return null
    }

    /** Nome seguro para gravar em disco: sem pasta, sem `..` e sem caracteres que o Android/Windows recusam. */
    @JvmStatic
    fun safeName(raw: String?): String {
        var name = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
        name = name.filter { it >= ' ' && it !in "<>:\"|?*" }.trim().trim('.')
        if (name.length > 120) {
            val ext = name.substringAfterLast('.', "")
            name = if (ext.isNotEmpty() && ext.length <= 8) name.take(120 - ext.length - 1) + "." + ext else name.take(120)
        }
        return name.ifBlank { "arquivo" }
    }

    /** Se já existe, vira "nome (1).ext", "nome (2).ext"... */
    @JvmStatic
    fun uniqueFile(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
        var i = 1
        while (target.exists()) {
            target = File(dir, "$base ($i)$ext")
            i++
        }
        return target
    }

    /** O jogo tem a recarga de recursos F3+T? (existe desde a 1.7; versões novas e snapshots sim) */
    @JvmStatic
    fun supportsResourceReload(minecraftVersion: String?): Boolean {
        val m = Regex("""^1\.(\d+)""").find(minecraftVersion?.trim().orEmpty()) ?: return true
        return m.groupValues[1].toInt() >= 7
    }

    /** Tipo de uma PASTA solta: mundo (level.dat), resource/data pack (pack.mcmeta) ou shader (shaders/). */
    @JvmStatic
    fun detectFolderKind(dir: File): ImportKind? = when {
        File(dir, "level.dat").isFile -> ImportKind.WORLD
        File(dir, "pack.mcmeta").isFile ->
            if (File(dir, "data").isDirectory && !File(dir, "assets").isDirectory) ImportKind.DATA_PACK else ImportKind.RESOURCE_PACK
        File(dir, "shaders").isDirectory -> ImportKind.SHADER_PACK
        else -> null
    }

    /** Importa um arquivo ou pasta do armazenamento (já visível como [File]). */
    @JvmStatic
    @Throws(IOException::class)
    fun importFile(source: File, gameDir: File): ImportResult {
        if (source.isDirectory) return importFolder(source, gameDir)
        if (!source.isFile) throw ImportException("not a file: ${source.name}")
        val name = safeName(source.name)
        val kind = detectKind(name, readEntryNames(source, name)) ?: throw UnknownKindException(name)
        if (kind == ImportKind.MODPACK) throw ModpackException(name)
        return place(source, name, kind, gameDir, move = false)
    }

    /** Importa algo que veio de fora (URI de outro app): copia para uma área temporária na pasta do jogo e depois processa. */
    @JvmStatic
    @Throws(IOException::class)
    fun importStream(open: () -> InputStream?, displayName: String?, gameDir: File): ImportResult {
        val name = safeName(displayName)
        val staging = File(gameDir, STAGING_DIR).also { it.mkdirs() }
        val temp = File(staging, UUID.randomUUID().toString() + ".part")
        try {
            val input = open() ?: throw ImportException("cannot open $name")
            input.use { copyStream(it, temp, staging) }
            val kind = detectKind(name, readEntryNames(temp, name)) ?: throw UnknownKindException(name)
            if (kind == ImportKind.MODPACK) throw ModpackException(name)
            return place(temp, name, kind, gameDir, move = true)
        } finally {
            temp.delete()
            staging.delete() // só apaga se estiver vazia
        }
    }

    private fun readEntryNames(file: File, name: String): List<String>? {
        if (!name.endsWith(".zip", ignoreCase = true)) return null
        return openZip(file).use { zip ->
            val out = ArrayList<String>()
            val en = zip.entries()
            while (en.hasMoreElements() && out.size < MAX_ENTRIES) out.add(en.nextElement().name)
            out
        }
    }

    /** Abre o zip; alguns têm nomes fora de UTF-8, então tenta mais um charset. */
    private fun openZip(file: File): ZipFile = try {
        ZipFile(file, Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        ZipFile(file, Charset.forName("ISO-8859-1"))
    } catch (_: java.util.zip.ZipException) {
        ZipFile(file, Charset.forName("ISO-8859-1"))
    }

    /** [move]: o [source] é um temporário nosso, na mesma pasta do jogo: renomear é instantâneo (senão copia). */
    private fun place(source: File, name: String, kind: ImportKind, gameDir: File, move: Boolean): ImportResult {
        val world = if (kind == ImportKind.DATA_PACK) latestWorld(gameDir) else null
        val targetDir = (if (world != null) File(world, kind.folder) else File(gameDir, kind.folder))
            .also { if (!it.isDirectory && !it.mkdirs()) throw ImportException("cannot create ${kind.folder}") }
        return if (kind == ImportKind.WORLD) extractWorld(source, name, targetDir)
        else {
            val target = uniqueFile(targetDir, name)
            if (move && source.renameTo(target)) return ImportResult(kind, target.name)
            checkFreeSpace(targetDir, source.length())
            val part = File(targetDir, ".${target.name}.part")
            try {
                source.inputStream().use { copyStream(it, part, targetDir) }
                if (!part.renameTo(target)) throw ImportException("cannot save ${target.name}")
            } finally {
                part.delete()
            }
            ImportResult(kind, target.name, world?.name)
        }
    }

    /** O mundo jogado por último (pelo level.dat, via módulo WorldManager): é onde o data pack entra. */
    private fun latestWorld(gameDir: File): File =
        com.matheustgp.worldmanager.WorldRepository.latestWorld(gameDir)?.folder ?: throw NoWorldException()

    /** Pasta solta (resource pack, shader, mundo ou data pack): copia a árvore inteira, sem seguir links simbólicos. */
    private fun importFolder(source: File, gameDir: File): ImportResult {
        val name = safeName(source.name)
        val kind = detectFolderKind(source) ?: throw UnknownKindException(name)
        val world = if (kind == ImportKind.DATA_PACK) latestWorld(gameDir) else null
        val targetDir = (if (world != null) File(world, kind.folder) else File(gameDir, kind.folder))
            .also { if (!it.isDirectory && !it.mkdirs()) throw ImportException("cannot create ${kind.folder}") }
        val target = uniqueFile(targetDir, name)
        val part = File(targetDir, ".${target.name}.part").also { it.deleteRecursively() }
        try {
            copyTree(source, part, targetDir)
            if (!part.renameTo(target)) throw ImportException("cannot save ${target.name}")
        } catch (e: Throwable) {
            part.deleteRecursively()
            throw e
        }
        return ImportResult(kind, target.name, world?.name)
    }

    private fun copyTree(src: File, dst: File, spaceDir: File) {
        val all = src.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
            .filter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }.toList()
        if (all.size > MAX_ENTRIES) throw ImportException("too many entries")
        val bytes = all.sumOf { if (it.isFile) it.length() else 0L }
        if (bytes > MAX_UNPACKED_BYTES) throw ImportException("folder too big")
        checkFreeSpace(spaceDir, bytes)
        dst.mkdirs()
        for (f in all) {
            val out = File(dst, f.relativeTo(src).path)
            if (f.isDirectory) out.mkdirs()
            else {
                out.parentFile?.mkdirs()
                f.inputStream().use { input -> out.outputStream().use { input.copyTo(it, BUFFER) } }
            }
        }
    }

    private fun copyStream(input: InputStream, target: File, spaceDir: File) {
        checkFreeSpace(spaceDir, 0)
        target.outputStream().use { out ->
            val buf = ByteArray(BUFFER)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                total += n
                // Confere o espaço de tempos em tempos (a cada ~64 MB) para não encher o armazenamento
                if (total % (64L * 1024 * 1024) < BUFFER) checkFreeSpace(spaceDir, 0)
            }
        }
    }

    private fun checkFreeSpace(dir: File, needed: Long) {
        val free = runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (free < needed + FREE_SPACE_MARGIN) throw ImportException("no space")
    }

    /** Extrai um mundo (.zip) para `saves/<nome>/`, tirando a pasta de cima se o zip tiver uma, com proteção contra zip slip. */
    private fun extractWorld(zipFile: File, fileName: String, savesDir: File): ImportResult {
        openZip(zipFile).use { zip ->
            val entries = zip.entries().toList()
            if (entries.size > MAX_ENTRIES) throw ImportException("too many entries")
            val unpacked = entries.sumOf { if (it.size > 0) it.size else 0L }
            if (unpacked > MAX_UNPACKED_BYTES) throw ImportException("world too big")
            checkFreeSpace(savesDir, unpacked)

            val names = entries.map { it.name.replace('\\', '/').trimStart('/') }
            val rootFolder = names.firstOrNull { it.endsWith("/level.dat") && it.count { c -> c == '/' } == 1 }?.substringBefore('/')
            val worldName = safeName(rootFolder ?: fileName.substringBeforeLast('.'))
            val worldDir = uniqueFile(savesDir, worldName)
            val stagingDir = File(savesDir, ".${worldDir.name}.part")
            val canonicalBase = stagingDir.apply { deleteRecursively(); mkdirs() }.canonicalPath
            try {
                for (entry in entries) {
                    var rel = entry.name.replace('\\', '/').trimStart('/')
                    if (rootFolder != null) {
                        if (!rel.startsWith("$rootFolder/")) continue // lixo fora da pasta do mundo (ex.: __MACOSX)
                        rel = rel.removePrefix("$rootFolder/")
                    }
                    if (rel.isEmpty() || rel.startsWith("__MACOSX/")) continue
                    val out = File(stagingDir, rel)
                    // zip slip: o destino real tem que ficar DENTRO da pasta do mundo
                    if (!out.canonicalPath.startsWith(canonicalBase + File.separator)) throw ImportException("unsafe path in zip")
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it, BUFFER) } }
                    }
                }
                if (!File(stagingDir, "level.dat").isFile) throw ImportException("level.dat not found")
                if (!stagingDir.renameTo(worldDir)) throw ImportException("cannot save world")
            } catch (e: Throwable) {
                stagingDir.deleteRecursively()
                throw e
            }
            return ImportResult(ImportKind.WORLD, worldDir.name)
        }
    }
}
