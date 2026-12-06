package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.utils.path.LibPath
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/**
 * Utilitários de caminhos para a camada Brasil Launcher.
 * Wrapper sobre os paths do core para manter independência da camada customizada.
 */
object PathUtils {

    // Diretórios base (delegam para PathManager do core)
    val DIR_NATIVE_LIB: File = File(PathManager.DIR_NATIVE_LIB)
    val DIR_CACHE: File = PathManager.DIR_CACHE
    val DIR_CTRLMAP_PATH: File = File(PathManager.DIR_CTRLMAP_PATH)

    // Bibliotecas nativas e agentes (delegam para LibPath do core)
    val LIB_CACIO_8: File = LibPath.CACIO_8
    val LIB_CACIO_17: File = LibPath.CACIO_17
    val LIB_CACIO_17_AGENT: File = LibPath.CACIO_17_AGENT
    val LIB_AUTHLIB_INJECTOR: File = LibPath.AUTHLIB_INJECTOR
    val LIB_NIDE_8_AUTH: File = LibPath.NIDE_8_AUTH
    val LIB_LOG4J_XML_1_7: File = LibPath.LOG4J_XML_1_7
    val LIB_LOG4J_XML_1_12: File = LibPath.LOG4J_XML_1_12

    /**
     * Verifica se todos os paths críticos existem.
     * Útil para validação antes do launch.
     */
    fun validateCriticalPaths(): Boolean {
        return DIR_NATIVE_LIB.exists() &&
               DIR_CACHE.exists() &&
               LIB_CACIO_8.exists() &&
               LIB_CACIO_17.exists() &&
               LIB_CACIO_17_AGENT.exists() &&
               LIB_AUTHLIB_INJECTOR.exists() &&
               LIB_NIDE_8_AUTH.exists() &&
               LIB_LOG4J_XML_1_7.exists() &&
               LIB_LOG4J_XML_1_12.exists()
    }

    /**
     * Retorna lista de paths que não existem (para debug).
     */
    fun getMissingPaths(): List<String> {
        val missing = mutableListOf<String>()
        val paths = mapOf(
            "DIR_NATIVE_LIB" to DIR_NATIVE_LIB,
            "DIR_CACHE" to DIR_CACHE,
            "DIR_CTRLMAP_PATH" to DIR_CTRLMAP_PATH,
            "LIB_CACIO_8" to LIB_CACIO_8,
            "LIB_CACIO_17" to LIB_CACIO_17,
            "LIB_CACIO_17_AGENT" to LIB_CACIO_17_AGENT,
            "LIB_AUTHLIB_INJECTOR" to LIB_AUTHLIB_INJECTOR,
            "LIB_NIDE_8_AUTH" to LIB_NIDE_8_AUTH,
            "LIB_LOG4J_XML_1_7" to LIB_LOG4J_XML_1_7,
            "LIB_LOG4J_XML_1_12" to LIB_LOG4J_XML_1_12
        )
        paths.forEach { (name, file) ->
            if (!file.exists()) missing.add("$name: ${file.absolutePath}")
        }
        return missing
    }
}