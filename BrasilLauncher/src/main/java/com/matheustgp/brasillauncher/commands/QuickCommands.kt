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

package com.matheustgp.brasillauncher.commands

import androidx.annotation.StringRes
import com.matheustgp.brasillauncher.R

/**
 * Comandos rápidos do menu do jogo. A sintaxe dos comandos muda entre versões do Minecraft
 * (ex.: `/gamemode 1` até a 1.12 e `/gamemode creative` a partir da 1.13), então cada comando
 * é escrito conforme a versão em execução.
 */
object QuickCommands {
    class Command(@StringRes val label: Int, val text: String)
    class Group(@StringRes val title: Int, val commands: List<Command>)

    /**
     * Número comparável da versão: 1.13.2 -> 11302. Versões novas (26.x), snapshots e as de brincadeira
     * contam como as mais recentes; alpha/beta/classic antigas devolvem 0 (sem comandos).
     */
    fun versionNumber(id: String?): Int {
        val v = id?.trim().orEmpty()
        if (v.isEmpty()) return LATEST
        Regex("""^1\.(\d+)(?:\.(\d+))?(?![\w.])""").find(v)?.let {
            return 10000 + it.groupValues[1].toInt() * 100 + (it.groupValues[2].toIntOrNull() ?: 0)
        }
        // Versões antigas de verdade: classic (c0.), indev/infdev (in-, inf-), alpha (a1.), beta (b1.), pre-classic (rd-)
        if (Regex("""^(c|a|b)\d|^(in|inf|rd)-""").containsMatchIn(v)) return 0
        // 1.0 a 1.2.5 caem no regex acima (10000..10205): sem comandos
        return LATEST
    }

    private const val LATEST = 99999
    private const val V1_3 = 10300
    private const val V1_8 = 10800
    private const val V1_13 = 11300

    /** Versões antes da 1.3 não têm comandos no chat. */
    fun hasCommands(number: Int) = number in V1_3..LATEST

    fun groups(number: Int): List<Group> {
        if (!hasCommands(number)) return emptyList()
        val modern = number >= V1_13
        val self = if (modern) "@s" else "@p"
        val gamemode = fun(numeric: Int, name: String) = if (modern) "/gamemode $name" else "/gamemode $numeric"
        val modeList = mutableListOf(
            Command(R.string.bl_cmd_criativo, gamemode(1, "creative")),
            Command(R.string.bl_cmd_sobrevivencia, gamemode(0, "survival"))
        )
        if (number >= V1_8) modeList += Command(R.string.bl_cmd_espectador, gamemode(3, "spectator"))

        val world = mutableListOf(
            Command(R.string.bl_cmd_dia, if (modern) "/time set day" else "/time set 0"),
            Command(R.string.bl_cmd_noite, if (modern) "/time set night" else "/time set 13000"),
            Command(R.string.bl_cmd_clima_limpo, if (number >= 10402) "/weather clear" else "/toggledownfall"),
            Command(R.string.bl_cmd_semente, "/seed")
        )
        if (number >= V1_8) {
            world += Command(R.string.bl_cmd_parar_ciclo_do_dia, "/gamerule doDaylightCycle false")
            world += Command(R.string.bl_cmd_pacifico, if (modern) "/difficulty peaceful" else "/difficulty 0")
            world += Command(R.string.bl_cmd_manter_inventario, "/gamerule keepInventory true")
            world += Command(R.string.bl_cmd_spawn_do_mundo, "/setworldspawn")
        }

        val player = mutableListOf(Command(R.string.bl_cmd_matar, "/kill"))
        if (number >= V1_8) {
            player += Command(R.string.bl_cmd_limpar_inventario, "/clear")
            player += Command(R.string.bl_cmd_velocidade, if (modern) "/effect give $self speed 600 2" else "/effect $self speed 600 2")
            player += Command(R.string.bl_cmd_visao_noturna, if (modern) "/effect give $self night_vision 1000" else "/effect $self night_vision 1000")
            player += Command(R.string.bl_cmd_30_niveis_de_xp, if (modern) "/experience add $self 30 levels" else "/xp 30L $self")
            player += Command(R.string.bl_cmd_subir_50, "/tp $self ~ ~50 ~")
        }
        return listOf(
            Group(R.string.bl_grupo_modo_de_jogo, modeList),
            Group(R.string.bl_grupo_tempo_e_mundo, world),
            Group(R.string.bl_grupo_jogador, player)
        )
    }
}
