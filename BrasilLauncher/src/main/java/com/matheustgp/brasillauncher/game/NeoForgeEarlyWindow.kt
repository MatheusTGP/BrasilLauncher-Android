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

package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.feature.MCOptions
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/**
 * Tela de carregamento própria do NeoForge (FML early window) no Minecraft 26.2 em diante.
 *
 * O NeoForge 12 não lê mais a propriedade -Dfml.earlyprogresswindow=false que o launcher passa; só o
 * config/fml.toml. Com o backend Vulkan essa janela fica alocando buffers durante a varredura de mods e trava a
 * interface até o Android dar "não responde". Como no ZalithLauncher2 (GameLauncher.disableFmlEarlyWindow, commits
 * c103183a e c0c519ff), grava `earlyWindowControl = false` no topo do fml.toml quando o jogo pode usar Vulkan (qualquer
 * escolha de backend que não seja OpenGL explícito no options.txt). As outras linhas do arquivo são mantidas.
 */
object NeoForgeEarlyWindow {
    private const val TAG = "NeoForgeEarlyWindow"
    private const val KEY = "earlyWindowControl"

    /** Chamar com o options.txt já carregado em [MCOptions], antes de o jogo iniciar. */
    @JvmStatic
    fun apply() {
        runCatching {
            val info = MCOptions.versionInfo() ?: return
            val isNeoForge = info.loaderInfo?.any { it.name.equals("NeoForge", ignoreCase = true) } == true
            if (!isNeoForge || !isAtLeast262(info.minecraftVersion)) return
            val backend = MCOptions.get("preferredGraphicsBackend")?.trim()?.trim('"')?.lowercase()
            if (backend == "opengl") return
            disable(File(MCOptions.gameDir(), "config"))
        }.onFailure { Logging.w(TAG, "Could not disable the NeoForge early window: ${it.message}") }
    }

    /** 26.2 ou mais novo (ex.: "26.2", "26.3.1", "27.1"). Snapshots com outro formato ficam de fora. */
    @JvmStatic
    fun isAtLeast262(version: String?): Boolean {
        val parts = version?.trim()?.split('.', '-', ' ') ?: return false
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val minor = parts.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
        return major > 26 || (major == 26 && minor >= 2)
    }

    private fun disable(configDir: File) {
        if (!configDir.isDirectory && !configDir.mkdirs()) return
        val fmlToml = File(configDir, "fml.toml")
        val old = if (fmlToml.isFile) fmlToml.readLines() else emptyList()
        // A chave fica no topo para não cair dentro de nenhuma tabela [..] do TOML
        val merged = buildString {
            append(KEY).append(" = false\n")
            old.filterNot { it.trim().startsWith(KEY) }.forEach { append(it).append('\n') }
        }
        if (old.isNotEmpty() && old.joinToString("\n", postfix = "\n") == merged) return
        val tmp = File(configDir, "fml.toml.tmp")
        tmp.writeText(merged)
        if (!tmp.renameTo(fmlToml)) {
            fmlToml.writeText(merged)
            tmp.delete()
        }
        Logging.i(TAG, "$KEY = false gravado em ${fmlToml.absolutePath}")
    }
}
