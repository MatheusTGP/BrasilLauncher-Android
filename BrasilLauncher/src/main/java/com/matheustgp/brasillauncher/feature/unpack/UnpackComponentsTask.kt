
package com.matheustgp.brasillauncher.feature.unpack

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.matheustgp.brasillauncher.utils.Logging.i
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Architecture.getDeviceArchitecture
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.FileInputStream
import java.io.IOException

// Descompacta componentes Caciocavallo, LWJGL...
class UnpackComponentsTask(
    private val context: Context,
    private val component: Components
) : AbstractUnpackTask() {

    private lateinit var am: AssetManager
    private lateinit var rootDir: String
    private lateinit var versionFile: File

    private var isCheckFailed = false

    companion object {
        private const val TAG = "UnpackLwjgl"
        private val LWJGL_VERSIONS = arrayOf("3.3.3", "3.4.1")
    }

    init {
        try {
            am = context.assets
            rootDir = if (component.privateDirectory) {
                PathManager.DIR_DATA
            } else {
                PathManager.DIR_GAME_HOME
            }
            versionFile = File("$rootDir/${component.component}/version")

        } catch (e: Exception) {
            isCheckFailed = true
            Log.e(TAG, "Falha ao inicializar ${component.component}", e)
        }
    }

    fun isCheckFailed() = isCheckFailed

    /**
     * Extrai os natives para o diretório que o JREUtils configura
     * em -Dorg.lwjgl.librarypath e LD_LIBRARY_PATH.
     */
    @Throws(IOException::class)
    fun unpackLwjglNatives() {
        val arch = getDeviceArchitecture()
        val nativeArch = Architecture.archAsString(arch)

        val assetArch = when (arch) {
            Architecture.ARCH_ARM64 -> "arm64-v8a"
            Architecture.ARCH_ARM -> "armeabi-v7a"
            Architecture.ARCH_X86_64 -> "x86_64"
            Architecture.ARCH_X86 -> "x86"
            else -> throw IOException(AppStrings.get(R.string.bl_arquitetura_nao_suportada, arch))
        }

        Log.i(TAG, "Arquitetura do dispositivo: $nativeArch ($assetArch)")
        Log.i(TAG, "DIR_GAME_HOME: ${PathManager.DIR_GAME_HOME}")

        for (version in LWJGL_VERSIONS) {
            val nativeDir = File(
                PathManager.DIR_DATA,
                "lwjgl-$version-natives/$nativeArch"
            )

            // Confere o marcador antes de procurar nos assets: am.list() é lento e, com os natives já em dia (o normal),
            // não há o que extrair. O resultado é o mesmo de antes, só sem 4 a 6 listagens de assets a cada abertura.
            // Usa a versão do componente Java como marcador da extração.
            val componentVersionAsset = "components/lwjgl3/$version/version"
            val assetVersion = try {
                am.open(componentVersionAsset).use { it.readBytes() }
            } catch (e: IOException) {
                Log.e(
                    TAG,
                    AppStrings.get(R.string.bl_nao_foi_possivel_ler, componentVersionAsset),
                    e
                )
                continue
            }

            val installedVersionFile = File(nativeDir, "version")
            val isUpToDate = try {
                installedVersionFile.isFile &&
                        installedVersionFile.readBytes().contentEquals(assetVersion) &&
                        File(nativeDir, "liblwjgl.so").isFile
            } catch (_: IOException) {
                false
            }

            if (isUpToDate) {
                Log.i(TAG, "LWJGL $version natives já estão atualizados: $nativeDir")
                continue
            }

            // Os assets podem usar "native" ou "natives".
            val possibleAssetDirs = listOf(
                "components/lwjgl-$version-native/$assetArch",
                "components/lwjgl-$version-natives/$assetArch",
                "components/lwjgl-$version-natives/$nativeArch"
            )

            val assetDir = possibleAssetDirs.firstOrNull { path ->
                try {
                    am.list(path)?.isNotEmpty() == true
                } catch (_: Exception) {
                    false
                }
            }

            if (assetDir == null) {
                Log.w(
                    TAG,
                    AppStrings.get(R.string.bl_assets_de_natives_nao_encontrados_para, version) +
                            "Caminhos verificados: $possibleAssetDirs"
                )
                continue
            }

            Log.i(TAG, "Extraindo natives LWJGL $version")
            Log.i(TAG, "Origem: assets/$assetDir")
            Log.i(TAG, "Destino: $nativeDir")

            // Apaga somente a pasta dos natives desta versão/arquitetura.
            if (nativeDir.exists()) {
                FileUtils.deleteDirectory(nativeDir)
            }

            if (!nativeDir.mkdirs() && !nativeDir.isDirectory) {
                throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_criar, nativeDir))
            }

            try {
                copyAssetDirectory(
                    assetManager = am,
                    assetPath = assetDir,
                    destination = nativeDir
                )

                // Grava o marcador somente após copiar os arquivos.
                installedVersionFile.writeBytes(assetVersion)

                val lwjglFile = File(nativeDir, "liblwjgl.so")
                if (!lwjglFile.isFile) {
                    throw IOException(
                        AppStrings.get(R.string.bl_extracao_incompleta_liblwjgl_so_nao_foi, nativeDir)
                    )
                }

                Log.i(
                    TAG,
                    AppStrings.get(R.string.bl_lwjgl_extraido_com_sucesso, version) +
                            "liblwjgl.so: ${lwjglFile.absolutePath}"
                )
            } catch (e: Exception) {
                // Não deixa um marcador de versão válido após uma extração incompleta.
                installedVersionFile.delete()
                Log.e(TAG, "Falha ao extrair LWJGL $version", e)
                throw e
            }
        }
    }

    /**
     * Copia arquivos e subdiretórios de assets recursivamente.
     */
    @Throws(IOException::class)
    private fun copyAssetDirectory(
        assetManager: AssetManager,
        assetPath: String,
        destination: File
    ) {
        val entries = assetManager.list(assetPath)
            ?: throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_listar_assets, assetPath))

        if (entries.isEmpty()) {
            throw IOException(AppStrings.get(R.string.bl_diretorio_de_assets_vazio, assetPath))
        }

        if (!destination.exists() &&
            !destination.mkdirs() &&
            !destination.isDirectory
        ) {
            throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_criar, destination))
        }

        for (entry in entries) {
            val childAssetPath = "$assetPath/$entry"
            val childDestination = File(destination, entry)
            val children = assetManager.list(childAssetPath)

            if (!children.isNullOrEmpty()) {
                copyAssetDirectory(
                    assetManager,
                    childAssetPath,
                    childDestination
                )
            } else {
                assetManager.open(childAssetPath).use { source ->
                    childDestination.outputStream().use { output ->
                        source.copyTo(output)
                    }
                }
            }
        }
    }


    override fun isNeedUnpack(): Boolean {
        if (isCheckFailed) return false

        if (!versionFile.isFile) {
            requestEmptyParentDir(versionFile)
            return true
        }

        return try {
            val releaseAsset = am.open(
                "components/${component.component}/version"
            ).use { Tools.read(it) }

            val releaseInstalled = FileInputStream(versionFile).use {
                Tools.read(it)
            }

            if (!releaseAsset.contentEquals(releaseInstalled)) {
                requestEmptyParentDir(versionFile)
                true
            } else {
                i(
                    "UnpackPrep",
                    "${component.component}: Pack atualizado."
                )
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao verificar ${component.component}", e)
            true
        }
    }


    override fun run() {
        listener?.onTaskStart()

        try {
            val assetPath = "components/${component.component}"
            val fileList = am.list(assetPath)
                ?: throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_listar_assets, assetPath))

            for (fileName in fileList) {
                // A versão é gerenciada pela verificação do componente.
                if (fileName == "version") continue

                Tools.copyAssetFile(
                    context,
                    "$assetPath/$fileName",
                    "$rootDir/${component.component}",
                    true
                )
            }

            // Grava o marcador de versão só após a extração completa.
            am.open("$assetPath/version").use { input ->
                versionFile.parentFile?.mkdirs()
                versionFile.outputStream().use { input.copyTo(it) }
            }
        } catch (e: Exception) {
            versionFile.delete()
            Log.e(TAG, "Falha ao extrair ${component.component}", e)
            throw e
        } finally {
            listener?.onTaskEnd()
        }
    }

    private fun requestEmptyParentDir(file: File) {
        file.parentFile?.let { parent ->
            if (parent.exists() && parent.isDirectory) {
                FileUtils.deleteDirectory(parent)
            }

            if (!parent.exists()) {
                parent.mkdirs()
            }
        }
    }
}
