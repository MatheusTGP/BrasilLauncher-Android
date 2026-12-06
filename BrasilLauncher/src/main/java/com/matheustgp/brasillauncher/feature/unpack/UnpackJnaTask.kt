package com.matheustgp.brasillauncher.feature.unpack

import android.content.Context
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

// Classe que descompacta o JNA
class UnpackJnaTask(private val context: Context): AbstractUnpackTask() {
    override fun run() {
        listener?.onTaskStart()
        val outputDir = PathManager.DIR_JNA
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val files = context.assets.list("components/jna") ?: return
        files.forEach { assetName ->
            // Verifica se contem o arquivo zip do JNA
            if (!assetName.endsWith(".zip")) return@forEach

            context.assets.open("components/jna/$assetName").use { input ->
                ZipInputStream(input).use { zipInput ->
                    var entry = zipInput.nextEntry

                    while (entry != null) {
                        val outFile = File(outputDir, entry.name)
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { output ->
                                zipInput.copyTo(output)
                            }
                        }
                        zipInput.closeEntry()
                        entry = zipInput.nextEntry
                    }
                }
            }
        }
        runCatching {
            context.assets.open("components/jna/version").use { input ->
                File(outputDir, "version").outputStream().use { input.copyTo(it) }
            }
        }
        listener?.onTaskEnd()
    }

    override fun isNeedUnpack(): Boolean {
        val installed = File(PathManager.DIR_JNA, "version")
        if (!installed.isFile) return true

        return runCatching {
            val asset = context.assets.open("components/jna/version").use { it.readBytes() }
            !asset.contentEquals(installed.readBytes())
        }.getOrDefault(true)
    }
}