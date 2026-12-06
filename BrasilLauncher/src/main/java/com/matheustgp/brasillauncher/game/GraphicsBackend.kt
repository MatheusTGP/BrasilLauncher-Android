package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.setting.AllSettings

/**
 * API gráfica do Minecraft 26.x em diante (que usa SDL e tem backends OpenGL e Vulkan).
 * O jogo aceita `--graphicsBackend default|opengl|vulkan`; aqui o argumento só é enviado quando o usuário
 * escolheu algo diferente de "default" e a versão realmente tem esse backend (versões antigas não conhecem
 * o argumento).
 */
object GraphicsBackend {
    val VALUES = listOf("default", "opengl", "vulkan")

    /** Minecraft com numeração nova (26.1, 26.2, ...). */
    fun supports(minecraftVersion: String?): Boolean {
        val major = minecraftVersion?.split('.', '-')?.firstOrNull()?.toIntOrNull() ?: return false
        return major >= 26
    }

    @JvmStatic
    fun args(version: Version): List<String> {
        val choice = AllSettings.graphicsBackend.getValue()
        if (choice !in VALUES || choice == "default") return emptyList() // "default": o próprio jogo escolhe
        val mc = version.getVersionInfo()?.minecraftVersion ?: version.getVersionName()
        return if (supports(mc)) listOf("--graphicsBackend", choice) else emptyList()
    }
}
