package com.matheustgp.brasillauncher.modloader.install

import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Os instaladores do Forge e do NeoForge criam a pasta da versão com o nome que está no
 * `install_profile.json` de dentro do próprio `.jar`. Para o usuário escolher o nome da versão,
 * este objeto reescreve esse arquivo (e regrava o `.jar`) antes de o instalador ser executado.
 */
object InstallerProfile {
    private const val PROFILE_ENTRY = "install_profile.json"

    /**
     * Troca o nome da versão instalada por [customName] dentro do instalador [installer].
     * @param onProgress andamento de 0 a 100
     */
    @Throws(IOException::class)
    fun renameVersion(installer: File, customName: String, onProgress: (Int) -> Unit) {
        val tempJar = File(installer.parentFile, "${installer.nameWithoutExtension}_temp.jar")
        val profileJson = File(installer.parentFile, PROFILE_ENTRY)
        try {
            onProgress(0)
            tempJar.delete()
            extractProfile(installer, profileJson)
            onProgress(50)

            profileJson.writeText(withVersionName(profileJson.readText(), customName))
            rewriteJar(installer, tempJar, profileJson)
            onProgress(100)

            if (!installer.delete()) throw IOException("Could not delete the original installer file")
            if (!tempJar.renameTo(installer)) throw IOException("Could not rename the temporary installer file")
        } finally {
            profileJson.delete()
            tempJar.delete()
        }
    }

    private fun extractProfile(installer: File, target: File) {
        ZipFile(installer).use { zip ->
            val entry = zip.getEntry(PROFILE_ENTRY) ?: throw IOException("\"$PROFILE_ENTRY\" not found in the installer")
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
    }

    /** Instaladores novos têm a chave `spec` e usam `version`; os antigos usam `install.target`. */
    private fun withVersionName(profileJson: String, customName: String): String {
        val json = JsonParser.parseString(profileJson).asJsonObject
        if (json.has("spec")) {
            if (!json.has("version")) throw IOException("Unable to find the \"version\" key")
            json.addProperty("version", customName)
        } else {
            val install = json.getAsJsonObject("install") ?: throw IOException("Unable to find the \"install\" key")
            if (!install.has("target")) throw IOException("Unable to find the \"install.target\" key")
            install.addProperty("target", customName)
        }
        return json.toString()
    }

    /** Regrava o jar sem as assinaturas (`.SF`/`.RSA`), que deixariam de bater depois da edição. */
    private fun rewriteJar(source: File, target: File, profileJson: File) {
        fun isSignature(name: String) = name.startsWith("META-INF/") && (name.endsWith(".SF") || name.endsWith(".RSA"))

        ZipFile(source).use { zip ->
            ZipOutputStream(target.outputStream()).use { out ->
                for (entry in zip.entries()) {
                    out.putNextEntry(ZipEntry(entry.name))
                    when {
                        entry.name == PROFILE_ENTRY -> profileJson.inputStream().use { it.copyTo(out) }
                        !entry.isDirectory && !isSignature(entry.name) -> zip.getInputStream(entry).use { it.copyTo(out) }
                    }
                    out.closeEntry()
                }
            }
        }
    }
}
