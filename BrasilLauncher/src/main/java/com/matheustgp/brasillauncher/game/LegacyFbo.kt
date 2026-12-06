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

/**
 * Minecraft 1.6.x até 1.7.2 criam o framebuffer principal com chamadas diretas a `EXTFramebufferObject` (as versões
 * mais novas passam por outro caminho). Com o GL4ES, esse caminho derruba o jogo logo ao abrir: o driver gráfico dá
 * SIGSEGV em `glGenFramebuffers` (no emulador, o driver emulado encerra o processo por um `glGetRenderbufferParameteriv`
 * inválido). Com `fboEnable:false` o jogo não cria esse framebuffer e abre normalmente.
 *
 * Por isso, nessas versões a opção é desligada no `options.txt` antes de abrir o jogo.
 */
object LegacyFbo {
    private const val TAG = "LegacyFbo"

    /** `true` para o Minecraft 1.6 a 1.7.2 (ex.: "1.6.4", "1.7.2"). */
    @JvmStatic
    fun appliesTo(minecraftVersion: String?): Boolean {
        val parts = minecraftVersion?.trim()?.split('.') ?: return false
        if (parts.size < 2 || parts[0] != "1") return false
        val minor = parts[1].toIntOrNull() ?: return false
        val patch = parts.getOrNull(2)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
        return minor == 6 || (minor == 7 && patch <= 2)
    }

    /** Desliga `fboEnable` no options.txt carregado em [MCOptions] quando a versão precisa. Chamar antes do `save()`. */
    @JvmStatic
    fun applyToOptions() {
        runCatching {
            if (!appliesTo(MCOptions.minecraftVersion())) return
            if (MCOptions.get("fboEnable") != "false") {
                MCOptions.set("fboEnable", "false")
                Logging.i(TAG, "fboEnable=false (Minecraft ${MCOptions.minecraftVersion()}: framebuffer EXT trava com o GL4ES)")
            }
        }.onFailure { Logging.w(TAG, "Could not apply the legacy FBO workaround: ${it.message}") }
    }
}
