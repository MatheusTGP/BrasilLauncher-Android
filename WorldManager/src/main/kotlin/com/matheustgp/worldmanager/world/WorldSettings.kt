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

enum class Difficulty {
    PEACEFUL, EASY, NORMAL, HARD, UNKNOWN;

    companion object {
        fun fromId(id: Int?): Difficulty = when (id) {
            0 -> PEACEFUL
            1 -> EASY
            2 -> NORMAL
            3 -> HARD
            else -> UNKNOWN
        }

        fun fromName(name: String?): Difficulty = when (name?.removePrefix("minecraft:")?.lowercase()) {
            "peaceful" -> PEACEFUL
            "easy" -> EASY
            "normal" -> NORMAL
            "hard" -> HARD
            else -> UNKNOWN
        }
    }
}

/** Uma regra do jogo (`gamerule`). [defaultValue] é o padrão do jogo, quando conhecemos; assim dá para destacar o que foi mudado. */
data class GameRule(val name: String, val value: String, val defaultValue: String?) {
    val isDefault: Boolean get() = defaultValue == null || defaultValue == value
    val isBoolean: Boolean get() = value == "true" || value == "false"
}

/** Fase do dia no jogo. */
enum class DayPhase { DAY, SUNSET, NIGHT, SUNRISE }

/** Relógio do jogo: o dia tem 24000 ticks e o tick 0 é 6h da manhã. */
data class DayClock(val dayTimeTicks: Long) {
    private val timeOfDay: Int get() = Math.floorMod(dayTimeTicks, 24000L).toInt()

    /** Número do dia (o primeiro dia é 1). */
    val dayNumber: Long get() = Math.floorDiv(dayTimeTicks, 24000L) + 1

    /** Hora do relógio (0 a 23) e minuto (0 a 59). */
    val hour: Int get() = ((timeOfDay * 1440L / 24000L + 360) % 1440 / 60).toInt()
    val minute: Int get() = ((timeOfDay * 1440L / 24000L + 360) % 1440 % 60).toInt()

    /** Fase da lua de 0 (cheia) a 7, como o jogo conta. */
    val moonPhase: Int get() = Math.floorMod(Math.floorDiv(dayTimeTicks, 24000L), 8L).toInt()

    val phase: DayPhase
        get() = when {
            timeOfDay < 12000 -> DayPhase.DAY
            timeOfDay < 13000 -> DayPhase.SUNSET
            timeOfDay < 23000 -> DayPhase.NIGHT
            else -> DayPhase.SUNRISE
        }

    /** "14:35" */
    fun format(): String = "%02d:%02d".format(hour, minute)
}

/** O que o `level.dat` diz sobre as regras e o estado do mundo. Campo que a versão do jogo não tem fica `null`. */
data class WorldSettings(
    val difficulty: Difficulty,
    val difficultyLocked: Boolean?,
    val hardcore: Boolean,
    val allowCommands: Boolean?,
    /** Tempo total de jogo em ticks (20 ticks = 1 segundo). */
    val gameTimeTicks: Long?,
    val clock: DayClock?,
    val raining: Boolean,
    val thundering: Boolean,
    val gameRules: List<GameRule>,
    val enabledDataPacks: List<String>,
    val disabledDataPacks: List<String>,
    val wasModded: Boolean?
)

/** Lê regras e estado do mundo do `level.dat`. */
object WorldSettingsReader {
    @JvmStatic
    @Throws(IOException::class)
    fun read(levelDat: File): WorldSettings = parse(Nbt.readFile(levelDat, 64L * 1024 * 1024))

    @JvmStatic
    fun parse(root: Tag.CompoundTag): WorldSettings {
        val d = root.compound("Data") ?: root
        // Versões novas podem trazer a dificuldade num compound próprio
        val diffTag = d.compound("difficulty_settings")
        val difficulty = when {
            diffTag != null -> Difficulty.fromName(diffTag.string("difficulty"))
            d.string("difficulty") != null -> Difficulty.fromName(d.string("difficulty"))
            else -> Difficulty.fromId(d.int("Difficulty"))
        }
        val packs = d.compound("DataPacks")
        return WorldSettings(
            difficulty = difficulty,
            difficultyLocked = diffTag?.bool("locked") ?: d.bool("DifficultyLocked"),
            hardcore = d.bool("hardcore") ?: diffTag?.bool("hardcore") ?: false,
            allowCommands = d.bool("allowCommands"),
            gameTimeTicks = d.long("Time"),
            clock = (d.long("DayTime") ?: d.long("Time"))?.let { DayClock(it) }, // mundos muito antigos só têm Time
            raining = d.bool("raining") ?: false,
            thundering = d.bool("thundering") ?: false,
            gameRules = rules(d.compound("GameRules") ?: d.compound("game_rules")),
            enabledDataPacks = strings(packs?.list("Enabled")),
            disabledDataPacks = strings(packs?.list("Disabled")),
            wasModded = d.bool("WasModded")
        )
    }

    private fun strings(l: Tag.ListTag?) = l?.items?.mapNotNull { (it as? Tag.StringTag)?.value }.orEmpty()

    private fun rules(c: Tag.CompoundTag?): List<GameRule> =
        c?.entries.orEmpty().map { (name, tag) -> GameRule(name, valueOf(tag), DEFAULTS[name]) }.sortedBy { it.name.lowercase() }

    private fun valueOf(t: Tag): String = when (t) {
        is Tag.StringTag -> t.value
        is Tag.ByteTag -> if (t.value.toInt() == 0 || t.value.toInt() == 1) (t.value.toInt() == 1).toString() else t.value.toString()
        is Tag.IntTag -> t.value.toString()
        is Tag.LongTag -> t.value.toString()
        is Tag.ShortTag -> t.value.toString()
        else -> t.toString()
    }

    /** Valores padrão das regras conhecidas (todas as versões). */
    val DEFAULTS: Map<String, String> = mapOf(
        "announceAdvancements" to "true", "blockExplosionDropDecay" to "true", "commandBlockOutput" to "true",
        "commandModificationBlockLimit" to "32768", "disableElytraMovementCheck" to "false", "disableRaids" to "false",
        "doDaylightCycle" to "true", "doEntityDrops" to "true", "doFireTick" to "true", "doImmediateRespawn" to "false",
        "doInsomnia" to "true", "doLimitedCrafting" to "false", "doMobLoot" to "true", "doMobSpawning" to "true",
        "doPatrolSpawning" to "true", "doTileDrops" to "true", "doTraderSpawning" to "true", "doVinesSpread" to "true",
        "doWardenSpawning" to "true", "doWeatherCycle" to "true", "drowningDamage" to "true", "enderPearlsVanishOnDeath" to "true",
        "fallDamage" to "true", "fireDamage" to "true", "forgiveDeadPlayers" to "true", "freezeDamage" to "true",
        "globalSoundEvents" to "true", "keepInventory" to "false", "lavaSourceConversion" to "false", "logAdminCommands" to "true",
        "maxCommandChainLength" to "65536", "maxEntityCramming" to "24", "mobExplosionDropDecay" to "true", "mobGriefing" to "true",
        "naturalRegeneration" to "true", "playersNetherPortalCreativeDelay" to "0", "playersNetherPortalDefaultDelay" to "80",
        "playersSleepingPercentage" to "100", "projectilesCanBreakBlocks" to "true", "randomTickSpeed" to "3",
        "reducedDebugInfo" to "false", "sendCommandFeedback" to "true", "showDeathMessages" to "true", "snowAccumulationHeight" to "1",
        "spawnRadius" to "10", "spectatorsGenerateChunks" to "true", "tntExplodes" to "true", "tntExplosionDropDecay" to "false",
        "universalAnger" to "false", "waterSourceConversion" to "true"
    )
}
