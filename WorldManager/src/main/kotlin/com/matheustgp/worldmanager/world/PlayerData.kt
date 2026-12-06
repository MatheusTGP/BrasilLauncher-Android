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

import com.matheustgp.worldmanager.items.LegacyItems
import com.matheustgp.worldmanager.world.Dimension
import com.matheustgp.worldmanager.world.GameMode
import com.matheustgp.worldmanager.world.LevelDatReader
import com.matheustgp.worldmanager.world.Location
import com.matheustgp.worldmanager.format.Nbt
import com.matheustgp.worldmanager.format.Tag
import com.matheustgp.worldmanager.items.Prettify
import java.io.File
import java.io.IOException

/** Um encantamento: [id] com nome (`minecraft:sharpness`) e o [level]. */
data class Enchantment(val id: String, val level: Int)

/**
 * Um item no inventário. [id] sempre com nome (`minecraft:diamond_sword`); itens das versões antigas com id numérico são
 * convertidos pela tabela [LegacyItems] (id desconhecido vira `legacy:<número>`).
 */
data class ItemStack(
    /** Posição: 0 a 8 barra de atalhos, 9 a 35 mochila, 100 a 103 armadura (botas, calças, peitoral, capacete), -106 mão secundária. */
    val slot: Int,
    val id: String,
    val count: Int,
    /** Dano (itens antigos: também escolhe a variante, como a cor da lã) ou durabilidade gasta (1.13+). */
    val damage: Int,
    val customName: String?,
    val lore: List<String>,
    val enchantments: List<Enchantment>
)

/** Dados do jogador: o que o jogo salvou no arquivo dele. Campos que a versão não tem ficam `null`. */
data class PlayerData(
    val gameMode: GameMode,
    val health: Float?,
    val maxHealth: Float?,
    val food: Int?,
    val saturation: Float?,
    val xpLevel: Int?,
    /** Progresso até o próximo nível, de 0 a 1. */
    val xpProgress: Float?,
    val xpTotal: Int?,
    val location: Location?,
    /** Cama ou âncora de reaparecimento. */
    val spawn: Location?,
    /** Onde o jogador morreu pela última vez (a partir da 1.19). */
    val lastDeath: Location?,
    val selectedSlot: Int?,
    val inventory: List<ItemStack>,
    val enderItems: List<ItemStack>
) {
    val hotbar: List<ItemStack> get() = inventory.filter { it.slot in 0..8 }
    val mainSlots: List<ItemStack> get() = inventory.filter { it.slot in 9..35 }
    fun armor(): Map<Int, ItemStack> = inventory.filter { it.slot in 100..103 }.associateBy { it.slot }
    val offhand: ItemStack? get() = inventory.firstOrNull { it.slot == -106 }
}

/** Um jogador que tem arquivo no mundo (`playerdata/<uuid>.dat`). */
data class PlayerEntry(val uuid: String, val file: File)

/** Lê os dados do jogador de um mundo. Só leitura. */
object PlayerReader {
    /**
     * O jogador do mundo: o do `level.dat` (mundo de um jogador) ou, sem ele, o de [uuid] em `playerdata/`, ou o arquivo salvo
     * por último. `null` se o mundo ainda não tem dados de jogador (nunca foi aberto, por exemplo).
     */
    @JvmStatic
    @JvmOverloads
    fun read(worldDir: File, uuid: String? = null): PlayerData? {
        if (uuid == null) {
            val fromLevel = runCatching { Nbt.readFile(File(worldDir, "level.dat"), 64L * 1024 * 1024) }.getOrNull()
            (fromLevel?.compound("Data") ?: fromLevel)?.compound("Player")?.let { return parse(it) }
        }
        val target = uuid?.let { id -> listPlayers(worldDir).firstOrNull { it.uuid == id } } ?: listPlayers(worldDir).firstOrNull() ?: return null
        return try {
            parse(Nbt.readFile(target.file, 16L * 1024 * 1024))
        } catch (_: IOException) {
            null
        }
    }

    /** Jogadores com arquivo no mundo, o salvo por último primeiro (servidores têm vários). */
    @JvmStatic
    fun listPlayers(worldDir: File): List<PlayerEntry> =
        listOf("playerdata", "players/data")
            .flatMap { File(worldDir, it).listFiles { f -> f.isFile && f.name.endsWith(".dat") }?.toList().orEmpty() }
            .sortedByDescending { it.lastModified() }
            .map { PlayerEntry(it.nameWithoutExtension, it) }

    @JvmStatic
    fun parse(p: Tag.CompoundTag): PlayerData = PlayerData(
        gameMode = GameMode.fromId(p.int("playerGameType")),
        health = p.double("Health")?.toFloat(),
        maxHealth = maxHealth(p),
        food = p.int("foodLevel"),
        saturation = p.double("foodSaturationLevel")?.toFloat(),
        xpLevel = p.int("XpLevel"),
        xpProgress = p.double("XpP")?.toFloat(),
        xpTotal = p.int("XpTotal"),
        location = LevelDatReader.playerLocation(p),
        spawn = spawnOf(p),
        lastDeath = lastDeathOf(p),
        selectedSlot = p.int("SelectedItemSlot"),
        inventory = items(p.list("Inventory")),
        enderItems = items(p.list("EnderItems"))
    )

    private fun maxHealth(p: Tag.CompoundTag): Float? {
        // Atributos: lista com Name/Base (antes da 1.21: "generic.maxHealth"; depois: "minecraft:max_health")
        val list = p.list("Attributes")?.items ?: p.list("attributes")?.items ?: return null
        for (t in list) {
            val a = t as? Tag.CompoundTag ?: continue
            val name = a.string("Name") ?: a.string("id") ?: continue
            if (name.endsWith("maxHealth") || name.endsWith("max_health")) return (a.double("Base") ?: a.double("base"))?.toFloat()
        }
        return null
    }

    private fun spawnOf(p: Tag.CompoundTag): Location? {
        // 1.21.5+: compound "respawn" (pos + dimensão); antes: SpawnX/SpawnY/SpawnZ (+ SpawnDimension)
        p.compound("respawn")?.intArray("pos")?.takeIf { it.size >= 3 }?.let {
            return Location(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), Dimension.parse(p.compound("respawn")?.get("dimension")))
        }
        val x = p.int("SpawnX") ?: return null
        val y = p.int("SpawnY") ?: return null
        val z = p.int("SpawnZ") ?: return null
        return Location(x.toDouble(), y.toDouble(), z.toDouble(), Dimension.parse(p["SpawnDimension"]))
    }

    private fun lastDeathOf(p: Tag.CompoundTag): Location? {
        val d = p.compound("LastDeathLocation") ?: p.compound("last_death_location") ?: return null
        val pos = d.intArray("pos")?.takeIf { it.size >= 3 } ?: return null
        return Location(pos[0].toDouble(), pos[1].toDouble(), pos[2].toDouble(), Dimension.parse(d["dimension"]))
    }

    private fun items(list: Tag.ListTag?): List<ItemStack> =
        list?.items?.mapNotNull { (it as? Tag.CompoundTag)?.let(::item) }.orEmpty()

    /** Lê um item nos três formatos: antigo (`Count`, `tag`), 1.13 a 1.20.4 (`tag`) e 1.20.5+ (`count`, `components`). */
    @JvmStatic
    fun item(c: Tag.CompoundTag): ItemStack? {
        val id = itemId(c["id"]) ?: return null
        val tag = c.compound("tag")
        val components = c.compound("components")
        val count = c.int("count") ?: c.int("Count") ?: 1
        val damage = c.int("Damage") ?: tag?.int("Damage") ?: components?.int("minecraft:damage") ?: 0
        return ItemStack(
            slot = c.int("Slot") ?: c.int("slot") ?: 0,
            id = id,
            count = count,
            damage = damage,
            customName = customName(tag, components),
            lore = lore(tag, components),
            enchantments = enchantments(tag, components)
        )
    }

    private fun itemId(t: Tag?): String? = when (t) {
        is Tag.StringTag -> if (t.value.contains(':')) t.value else "minecraft:${t.value}"
        is Tag.ShortTag -> numeric(t.value.toInt())
        is Tag.IntTag -> numeric(t.value)
        else -> null
    }

    private fun numeric(n: Int): String = LegacyItems.nameOf(n)?.let { "minecraft:$it" } ?: "legacy:$n"

    private fun customName(tag: Tag.CompoundTag?, components: Tag.CompoundTag?): String? {
        val display = tag?.compound("display")
        val raw = display?.get("Name") ?: components?.get("minecraft:custom_name")
        return textOf(raw)?.takeIf { it.isNotBlank() }
    }

    private fun lore(tag: Tag.CompoundTag?, components: Tag.CompoundTag?): List<String> {
        val list = tag?.compound("display")?.list("Lore") ?: components?.list("minecraft:lore") ?: return emptyList()
        return list.items.mapNotNull { textOf(it)?.takeIf { s -> s.isNotBlank() } }
    }

    /** Texto de um nome: antigo (texto simples com códigos de cor), JSON em texto (1.13+) ou componente em NBT (1.21.5+). */
    private fun textOf(t: Tag?): String? = when (t) {
        is Tag.StringTag -> {
            val s = t.value.trim()
            if (s.startsWith("{") || s.startsWith("\"") || s.startsWith("[")) jsonText(s) else Prettify.stripColors(s)
        }
        is Tag.CompoundTag -> (t.string("text") ?: t.string("translate"))?.let { Prettify.stripColors(it) }
        else -> null
    }

    private fun jsonText(s: String): String? = try {
        fun walk(v: Any?): String = when (v) {
            is String -> v
            is Map<*, *> -> ((v["text"] as? String) ?: "") + ((v["extra"] as? List<*>)?.joinToString("") { walk(it) } ?: "")
            is List<*> -> v.joinToString("") { walk(it) }
            else -> ""
        }
        Prettify.stripColors(walk(com.matheustgp.worldmanager.format.Json.parse(s)))
    } catch (_: IOException) {
        Prettify.stripColors(s)
    }

    private fun enchantments(tag: Tag.CompoundTag?, components: Tag.CompoundTag?): List<Enchantment> {
        val out = ArrayList<Enchantment>()
        // Antigo: tag.ench [{id: short, lvl: short}]; 1.13+: tag.Enchantments / StoredEnchantments [{id: "minecraft:x", lvl}]
        for (key in listOf("ench", "Enchantments", "StoredEnchantments")) {
            tag?.list(key)?.items?.forEach { e ->
                val c = e as? Tag.CompoundTag ?: return@forEach
                val id = when (val t = c["id"]) {
                    is Tag.StringTag -> t.value
                    is Tag.ShortTag, is Tag.IntTag -> LEGACY_ENCHANTS[c.int("id")]?.let { "minecraft:$it" } ?: "legacy:${c.int("id")}"
                    else -> null
                }
                if (id != null) out.add(Enchantment(id, c.int("lvl") ?: 1))
            }
        }
        // 1.20.5+: components."minecraft:enchantments" = { levels: {"minecraft:sharpness": 5} } (ou direto o mapa)
        for (key in listOf("minecraft:enchantments", "minecraft:stored_enchantments")) {
            val comp = components?.compound(key) ?: continue
            val levels = comp.compound("levels") ?: comp
            levels.entries.forEach { (name, v) -> (v as? Tag.IntTag)?.let { out.add(Enchantment(name, it.value)) } ?: ((v as? Tag.ShortTag)?.let { out.add(Enchantment(name, it.value.toInt())) }) }
        }
        return out
    }

    private val LEGACY_ENCHANTS = mapOf(
        0 to "protection", 1 to "fire_protection", 2 to "feather_falling", 3 to "blast_protection", 4 to "projectile_protection", 5 to "respiration",
        6 to "aqua_affinity", 7 to "thorns", 8 to "depth_strider", 9 to "frost_walker", 16 to "sharpness", 17 to "smite", 18 to "bane_of_arthropods",
        19 to "knockback", 20 to "fire_aspect", 21 to "looting", 32 to "efficiency", 33 to "silk_touch", 34 to "unbreaking", 35 to "fortune",
        48 to "power", 49 to "punch", 50 to "flame", 51 to "infinity", 61 to "luck_of_the_sea", 62 to "lure", 70 to "mending"
    )
}
