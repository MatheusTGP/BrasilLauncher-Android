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

package com.matheustgp.worldmanager.world

import com.matheustgp.worldmanager.format.Nbt
import com.matheustgp.worldmanager.format.Tag
import java.io.File
import java.io.IOException

/** Modo de jogo do mundo. */
enum class GameMode {
    SURVIVAL, CREATIVE, ADVENTURE, SPECTATOR, UNKNOWN;

    companion object {
        fun fromId(id: Int?): GameMode = when (id) {
            0 -> SURVIVAL
            1 -> CREATIVE
            2 -> ADVENTURE
            3 -> SPECTATOR
            else -> UNKNOWN
        }
    }
}

/** Dimensão em que algo está. O jogo antigo usava números (0, -1, 1); o novo usa nomes (`minecraft:the_nether`). */
sealed class Dimension {
    object Overworld : Dimension() { override fun toString() = "Overworld" }
    object Nether : Dimension() { override fun toString() = "Nether" }
    object End : Dimension() { override fun toString() = "End" }
    data class Other(val id: String) : Dimension()

    companion object {
        fun parse(tag: Tag?): Dimension = when (tag) {
            is Tag.IntTag -> fromNumber(tag.value)
            is Tag.ByteTag -> fromNumber(tag.value.toInt())
            is Tag.StringTag -> fromName(tag.value)
            else -> Overworld
        }

        private fun fromNumber(n: Int) = when (n) {
            -1 -> Nether
            1 -> End
            else -> Overworld
        }

        private fun fromName(name: String) = when (name.removePrefix("minecraft:")) {
            "overworld" -> Overworld
            "the_nether" -> Nether
            "the_end" -> End
            else -> Other(name)
        }
    }
}

/** Ponto no mundo (coordenadas de bloco, decimais como o jogo guarda). */
data class Location(val x: Double, val y: Double, val z: Double, val dimension: Dimension = Dimension.Overworld) {
    val blockX get() = Math.floor(x).toInt()
    val blockY get() = Math.floor(y).toInt()
    val blockZ get() = Math.floor(z).toInt()
}

/** O que o `level.dat` diz sobre o mundo. Campos que a versão do jogo não tem ficam `null`. */
data class LevelInfo(
    val name: String?,
    val lastPlayedMillis: Long?,
    val gameMode: GameMode,
    val hardcore: Boolean,
    val allowCommands: Boolean?,
    val versionName: String?,
    val dataVersion: Int?,
    val seed: Long?,
    val spawn: Location?,
    /** Onde o jogador estava na última vez que o jogo salvou (só em mundos de um jogador). */
    val player: Location?
)

/** Lê `level.dat` e extras do mundo. Tolera versões antigas e novas: campo ausente vira `null`, nunca erro. */
object LevelDatReader {
    /** @throws IOException se o arquivo não existir ou não for um NBT válido */
    @JvmStatic
    @Throws(IOException::class)
    fun read(levelDat: File): LevelInfo {
        val root = Nbt.readFile(levelDat, maxBytes = 64L * 1024 * 1024)
        return parse(root, levelDat.parentFile)
    }

    @JvmStatic
    fun parse(root: Tag.CompoundTag, worldDir: File? = null): LevelInfo {
        val data = root.compound("Data") ?: root
        val version = data.compound("Version")
        val player = data.compound("Player")?.let(::playerLocation) ?: worldDir?.let(::latestPlayerData)
        return LevelInfo(
            name = data.string("LevelName"),
            lastPlayedMillis = data.long("LastPlayed"),
            gameMode = GameMode.fromId(data.int("GameType")),
            hardcore = data.bool("hardcore") ?: false,
            allowCommands = data.bool("allowCommands"),
            versionName = version?.string("Name"),
            dataVersion = data.int("DataVersion"),
            seed = data.long("RandomSeed") ?: data.compound("WorldGenSettings")?.long("seed"),
            spawn = spawnLocation(data),
            player = player
        )
    }

    private fun spawnLocation(data: Tag.CompoundTag): Location? {
        // Versões novas guardam o spawn num compound (pos + dimensão); as antigas em SpawnX/Y/Z
        data.compound("spawn")?.intArray("pos")?.takeIf { it.size >= 3 }?.let {
            return Location(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), Dimension.parse(data.compound("spawn")?.get("dimension")))
        }
        val x = data.int("SpawnX") ?: return null
        val y = data.int("SpawnY") ?: return null
        val z = data.int("SpawnZ") ?: return null
        return Location(x.toDouble(), y.toDouble(), z.toDouble())
    }

    internal fun playerLocation(player: Tag.CompoundTag): Location? {
        val pos = player.list("Pos")?.items ?: return null
        if (pos.size < 3) return null
        val n = pos.map { (it as? Tag.DoubleTag)?.value ?: (it as? Tag.FloatTag)?.value?.toDouble() ?: return null }
        return Location(n[0], n[1], n[2], Dimension.parse(player["Dimension"]))
    }

    /**
     * Mundos novos (e servidores) guardam o jogador em `playerdata/<uuid>.dat`; pega o arquivo salvo por último.
     * (As versões mais novas também usam `players/data/`.)
     */
    private fun latestPlayerData(worldDir: File): Location? {
        val candidates = listOf("playerdata", "players/data")
            .flatMap { File(worldDir, it).listFiles { f -> f.isFile && f.name.endsWith(".dat") }?.toList().orEmpty() }
        val newest = candidates.maxByOrNull { it.lastModified() } ?: return null
        return try {
            playerLocation(Nbt.readFile(newest, maxBytes = 16L * 1024 * 1024))
        } catch (_: IOException) {
            null
        }
    }
}
