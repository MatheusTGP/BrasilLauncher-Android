package com.matheustgp.brasillauncher.utils

import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.Logging
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.IOException

class LauncherProfiles {
    companion object {
        /** Grava um launcher_profiles.json padrão: sem ele, o instalador do Forge/NeoForge falha. */
        @JvmStatic
        fun generateLauncherProfiles() {
            runCatching {
                File(ProfilePathHome.getGameHome(), "launcher_profiles.json").apply {
                    if (!exists()) {
                        if (parentFile?.exists() == false) parentFile?.mkdirs()
                        if (!createNewFile()) throw IOException("Failed to create launcher_profiles.json file!")
                        val profilesJsonString = """{"profiles":{"default":{"lastVersionId":"latest-release"}},"selectedProfile":"default"}""".trimIndent()
                        FileUtils.write(this, profilesJsonString)
                        Logging.i(
                            "Write launcher_profiles.json",
                            "The content has already been written! \r\nFile Location: $absolutePath\r\nContents: $profilesJsonString"
                        )
                    }
                }
            }.getOrElse { e ->
                Logging.e("Write launcher_profiles.json", "Unable to generate launcher_profiles.json file!", e)
            }
        }
    }
}