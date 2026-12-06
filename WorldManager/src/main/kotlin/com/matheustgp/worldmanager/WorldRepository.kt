/*
 * WorldManager - Minecraft: Java Edition world library (NBT, regions, maps, player data)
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

package com.matheustgp.worldmanager

import com.matheustgp.worldmanager.world.LevelDatReader
import com.matheustgp.worldmanager.world.LevelInfo
import java.io.File
import java.io.IOException

/**
 * Um mundo da pasta `saves`. [info] vem do `level.dat`; é `null` se o arquivo estiver ilegível (o mundo aparece mesmo assim,
 * pelo nome da pasta, para o usuário poder ao menos vê-lo ou apagá-lo).
 */
class WorldSummary(
    /** Pasta do mundo (`saves/<nome>`). */
    val folder: File,
    val info: LevelInfo?
) {
    /** Nome para mostrar: o do jogo (`LevelName`) ou, sem ele, o da pasta. */
    val displayName: String get() = info?.name?.takeIf { it.isNotBlank() } ?: folder.name

    /** Miniatura que o Minecraft salva na pasta do mundo, se existir. */
    val icon: File? get() = File(folder, ICON_NAME).takeIf { it.isFile }

    /** Quando foi jogado por último: o do `level.dat` ou, sem ele, a data do arquivo. */
    val lastPlayedMillis: Long
        get() = info?.lastPlayedMillis ?: File(folder, LEVEL_DAT).lastModified()

    /** Tamanho total em disco. Percorre a pasta inteira: chame fora da thread principal, e só quando for mostrar. */
    fun folderSizeBytes(): Long = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        const val LEVEL_DAT = "level.dat"
        const val ICON_NAME = "icon.png"
    }
}

/** Lista e procura mundos numa instância. Só leitura; nada aqui altera arquivos do mundo. */
object WorldRepository {
    private const val SAVES = "saves"

    /** Mundos da pasta do jogo (`<gameDir>/saves`), do mais recente para o mais antigo. Pasta sem `level.dat` não é mundo. */
    @JvmStatic
    fun listWorlds(gameDir: File): List<WorldSummary> =
        File(gameDir, SAVES).listFiles { f -> f.isDirectory && File(f, WorldSummary.LEVEL_DAT).isFile }.orEmpty()
            .map { folder -> WorldSummary(folder, readInfo(folder)) }
            .sortedByDescending { it.lastPlayedMillis }

    /** O mundo jogado por último, ou `null` se não há nenhum. */
    @JvmStatic
    fun latestWorld(gameDir: File): WorldSummary? = listWorlds(gameDir).firstOrNull()

    private fun readInfo(folder: File): LevelInfo? = try {
        LevelDatReader.read(File(folder, WorldSummary.LEVEL_DAT))
    } catch (_: IOException) {
        null
    }
}
