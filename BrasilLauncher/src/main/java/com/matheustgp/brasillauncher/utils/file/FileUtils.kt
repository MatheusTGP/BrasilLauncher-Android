/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.matheustgp.brasillauncher.utils.file

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import org.apache.commons.codec.binary.Hex
import org.apache.commons.codec.digest.DigestUtils
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.io.IOUtils
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile as CompressZipFile

private const val TAG = "FileUtils"

fun compareSHA1(file: File, sourceSHA: String?, default: Boolean = false): Boolean {
    if (!file.exists()) return false

    val computedSHA = runCatching {
        FileInputStream(file).use { fis ->
            String(Hex.encodeHex(DigestUtils.sha1(fis)))
        }
    }.getOrElse { e ->
        return default
    }

    return sourceSHA?.equals(computedSHA, ignoreCase = true) ?: default
}

@SuppressLint("DefaultLocale")
fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"

    val units = arrayOf("B", "KB", "MB", "GB")
    var unitIndex = 0
    var value = bytes.toDouble()
    while (value >= 1024 && unitIndex < units.size - 1) {
        value /= 1024.0
        unitIndex++
    }
    return String.format("%.2f %s", value, units[unitIndex])
}

const val INVALID_CHARACTERS_REGEX = "[\\\\/:*?\"<>|\\t\\n]"

/**
 * Same as ensureDirectorySilently(), but throws an IOException telling why the check failed.
 * [Modified from PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher/blob/e492223/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/utils/FileUtils.java#L61-L71)
 * @throws IOException when the checks fail
 */
@Throws(IOException::class)
fun File.ensureDirectory(): File {
    if (isFile) throw IOException("Target directory is a file, path = $this")
    if (exists()) {
        if (!canWrite()) throw IOException("Target directory is not writable, path = $this")
    } else {
        if (!mkdirs()) throw IOException("Unable to create target directory, path = $this")
    }
    return this
}

/**
 * Same as ensureParentDirectorySilently(), but throws an IOException telling why the check failed.
 * [Modified from PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher/blob/e492223/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/utils/FileUtils.java#L73-L82)
 * @throws IOException when the checks fail
 */
@Throws(IOException::class)
fun File.ensureParentDirectory(): File {
    val parentDir: File = parentFile ?: throw IOException("targetFile does not have a parent, path = $this")
    parentDir.ensureDirectory()
    return this
}

fun File.ensureDirectorySilently(): Boolean {
    if (isFile) return false
    return if (exists()) canWrite()
    else mkdirs()
}

fun File.child(vararg paths: String): File {
    return paths.fold(this) { acc, path ->
        File(acc, path.trim().removeSurrounding("/").removeSurrounding("\\"))
    }
}

fun InputStream.readString(): String {
    return use {
        IOUtils.toString(this, StandardCharsets.UTF_8)
    }
}

fun shareFile(
    context: Context,
    file: File,
    cantProcess: () -> Unit = {}
) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "*/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val chooserIntent = Intent.createChooser(shareIntent, file.name)
    try {
        context.startActivity(chooserIntent)
    } catch (_: ActivityNotFoundException) {
        cantProcess()
    }
}

fun ZipFile.readText(
    entryPath: String,
    readSource: BufferedSource.() -> String = {
        readUtf8()
    }
): String = getEntry(entryPath)
    .readText(zip = this, readSource = readSource)

fun ZipEntry.readText(
    zip: ZipFile,
    readSource: BufferedSource.() -> String = {
        readUtf8()
    }
): String {
    return zip.getInputStream(this)
        .source()
        .buffer()
        .use { bufferedSource ->
            bufferedSource.readSource()
        }
}

/**
 * Extrai as entradas sob [internalPath] (vazio = o zip todo) para [outputDir], mantendo os caminhos relativos.
 * @throws SecurityException se uma entrada tentar sair de [outputDir] (path traversal)
 */
suspend fun ZipFile.extractFromZip(internalPath: String, outputDir: File) {
    val e = entries()
    val iterator = object : Iterator<JavaZipEntryAdapter> {
        override fun hasNext(): Boolean = e.hasMoreElements()
        override fun next(): JavaZipEntryAdapter =
            JavaZipEntryAdapter(e.nextElement())
    }

    extractZipEntries(
        entriesIter = iterator,
        inputStreamProvider = { entry -> getInputStream(entry.entry) },
        internalPath = internalPath,
        outputDir = outputDir
    )
}

/** Igual à versão de [ZipFile], para o CompressZipFile (commons-compress). */
suspend fun CompressZipFile.extractFromZip(internalPath: String, outputDir: File) {
    val entriesEnum = entries
    val iterator = object : Iterator<CompressZipEntryAdapter> {
        private val it = entriesEnum.iterator()
        override fun hasNext(): Boolean = it.hasNext()
        override fun next(): CompressZipEntryAdapter =
            CompressZipEntryAdapter(it.next() as ZipArchiveEntry)
    }

    extractZipEntries(
        entriesIter = iterator,
        inputStreamProvider = { entry -> getInputStream(entry.entry) },
        internalPath = internalPath,
        outputDir = outputDir
    )
}

private suspend fun <T : ZipEntryBase> extractZipEntries(
    entriesIter: Iterator<T>,
    inputStreamProvider: (T) -> InputStream,
    internalPath: String,
    outputDir: File
) {
    require(outputDir.isDirectory || outputDir.mkdirs()) {
        "Output directory does not exist and cannot be created: $outputDir"
    }

    val prefix = when {
        internalPath.isEmpty() -> ""
        internalPath.endsWith("/") -> internalPath
        else -> "$internalPath/"
    }

    val rootPath = outputDir.absoluteFile.toPath().normalize()

    val createdDirs = HashSet<String>()

    withContext(Dispatchers.IO) {
        while (entriesIter.hasNext()) {
            ensureActive()

            val entry = entriesIter.next()
            val name = entry.name

            if (!name.startsWith(prefix)) continue

            val relative = name.removePrefix(prefix)
            if (relative.isEmpty()) continue

            // Evita path traversal (zip slip)
            if (relative.contains("../") || relative.contains("..\\")) {
                throw SecurityException("Illegal path traversal detected: $name")
            }

            val targetFile = File(outputDir, relative)
            val targetPath = targetFile.toPath().normalize()

            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Illegal path outside output directory: $name")
            }

            if (entry.isDirectory) {
                val absDir = targetFile.absolutePath
                if (createdDirs.add(absDir)) {
                    targetFile.mkdirs()
                }
                continue
            }

            val parent = targetFile.parentFile!!
            val parentPath = parent.absolutePath
            if (createdDirs.add(parentPath)) {
                parent.mkdirs()
            }

            inputStreamProvider(entry).source().use { source ->
                targetFile.sink().buffer().use { sink ->
                    sink.writeAll(source)
                }
            }
        }
    }
}

fun ZipFile.extractEntryToFile(entryPath: String, outputFile: File) {
    val entry = getEntry(entryPath) ?: throw IllegalArgumentException("ZIP entry does not exist: $entryPath")
    this.extractEntryToFile(entry, outputFile)
}

fun ZipFile.extractEntryToFile(entry: ZipEntry, outputFile: File) {
    require(!entry.isDirectory) { "Cannot extract directory to file: ${entry.name}" }

    outputFile.ensureParentDirectory()

    getInputStream(entry).use { input ->
        outputFile.outputStream().use { output ->
            input.source().buffer().use { source ->
                output.sink().buffer().use { sink ->
                    sink.writeAll(source)
                    sink.flush()
                }
            }
        }
    }
}

suspend fun zipDirectory(
    sourceDir: File,
    outputZipFile: File,
    preserveFileTime: Boolean = true
) = withContext(Dispatchers.IO) {
    if (!sourceDir.exists() || !sourceDir.isDirectory) {
        throw IllegalArgumentException("Source path must be an existing directory")
    }

    ZipOutputStream(FileOutputStream(outputZipFile)).use { zipOut ->
        sourceDir.walkTopDown().filter { it.isFile }.forEach { file ->
            val entryName = file.relativeTo(sourceDir).path.replace("\\", "/")
            val zipEntry = ZipEntry(entryName)
            if (preserveFileTime) {
                zipEntry.time = file.lastModified()
            }
            zipOut.putNextEntry(zipEntry)
            file.inputStream().use { input ->
                input.copyTo(zipOut)
            }
            zipOut.closeEntry()
        }
    }
}

fun collectFiles(
    folder: File,
    summitFile: (File) -> Unit
) {
    if (!folder.exists()) return
    folder.listFiles()?.forEach { file ->
        if (file.isDirectory) {
            collectFiles(file, summitFile)
        } else if (file.isFile) {
            summitFile(file)
        }
    }
}

fun File.checkExtensionOrThrow(extensions: List<String>) {
    if (extension !in extensions) {
        throw IOException("File extension {$extension} is not supported")
    }
}

fun String.checkExtensionOrThrow(extensions: List<String>) {
    val extension = substringAfterLast(".")
    if (extension !in extensions) {
        throw IOException("File extension {$extension} is not supported")
    }
}