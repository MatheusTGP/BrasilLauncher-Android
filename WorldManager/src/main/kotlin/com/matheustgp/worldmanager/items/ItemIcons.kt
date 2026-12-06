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

package com.matheustgp.worldmanager.items

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Ícones de itens e blocos tirados das texturas do `.jar` da versão do jogo que o usuário já tem (o módulo não traz nenhuma
 * textura da Mojang). Devolve os bytes do PNG (16x16 na maioria); quem usa decodifica como quiser.
 *
 * Itens como ferramentas e comida saem iguais aos do jogo; blocos saem como a textura plana de uma das faces (o jogo desenha
 * um cubo 3D). Sem textura, devolve `null` e o programa mostra um quadrado com a inicial do nome.
 */
class ItemIcons @JvmOverloads constructor(jar: File, private val mods: ModAssets? = null) : Closeable {
    private val zip: ZipFile? = try { ZipFile(jar) } catch (_: IOException) { null }
    private val cache = HashMap<String, ByteArray?>()

    /** O jar abriu? */
    val isAvailable: Boolean get() = zip != null

    /**
     * Ícone do item [id] (`minecraft:diamond_sword`). [damage] só importa nos itens antigos com variantes por cor
     * (lã, tinta...). Os resultados ficam em memória.
     */
    @Synchronized
    fun iconPng(id: String, damage: Int = 0): ByteArray? {
        // Itens de mods vêm dos jars dos mods; só os do Minecraft vêm do jar da versão
        if (id.contains(':') && !id.startsWith("minecraft:")) return mods?.iconPng(id)
        val path = id.substringAfter(':')
        val key = "$path#${if (usesDamageVariants(path)) damage else 0}"
        return cache.getOrPut(key) { lookup(path, damage) }
    }

    /** Bytes de um arquivo do jar (por exemplo, uma definição de conquista). `null` se não existe. */
    @Synchronized
    fun readEntry(name: String): ByteArray? = try {
        zip?.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
    } catch (_: IOException) {
        null
    }

    @Synchronized
    fun entryNames(prefix: String): List<String> =
        zip?.entries()?.asSequence()?.map { it.name }?.filter { it.startsWith(prefix) }?.toList().orEmpty()

    private fun lookup(path: String, damage: Int): ByteArray? {
        for (candidate in candidates(path, damage)) readEntry(candidate)?.let { return it }
        return null
    }

    private fun candidates(path: String, damage: Int): List<String> {
        val out = ArrayList<String>()
        val names = ArrayList<String>()
        variantTexture(path, damage)?.let { names.add(it) }
        ALIASES[path]?.let { names.add(it) }
        names.add(path)
        for (n in names) {
            for (folder in FOLDERS) {
                out.add("assets/minecraft/textures/$folder/$n.png")
                for (suffix in SUFFIXES) out.add("assets/minecraft/textures/$folder/${n}_$suffix.png")
            }
        }
        return out
    }

    private fun usesDamageVariants(path: String) = path in DAMAGE_TEXTURES.keys || path == "dye" || path == "wool"

    /** Textura da variante nos itens antigos (a cor ou o tipo vêm do dano). */
    private fun variantTexture(path: String, damage: Int): String? {
        val d = damage.coerceAtLeast(0)
        val color = LEGACY_COLORS.getOrNull(d and 15)
        return when (path) {
            "wool" -> color?.let { "wool_colored_$it" }
            "carpet" -> color?.let { "wool_colored_$it" }
            "stained_hardened_clay" -> color?.let { "hardened_clay_stained_$it" }
            "stained_glass" -> color?.let { "glass_$it" }
            "stained_glass_pane" -> color?.let { "glass_$it" }
            "planks" -> "planks_${LEGACY_WOODS.getOrElse(d and 7) { "oak" }}"
            "log" -> "log_${LEGACY_WOODS.getOrElse(d and 3) { "oak" }}"
            "log2" -> "log_${LEGACY_WOODS.getOrElse(4 + (d and 1)) { "acacia" }}"
            "leaves" -> "leaves_${LEGACY_WOODS.getOrElse(d and 3) { "oak" }}"
            "leaves2" -> "leaves_${LEGACY_WOODS.getOrElse(4 + (d and 1)) { "acacia" }}"
            "sapling" -> "sapling_${LEGACY_WOODS.getOrElse(d and 7) { "oak" }}"
            "dye" -> "dye_powder_${LEGACY_DYES.getOrElse(d and 15) { "black" }}"
            "sand" -> if (d == 1) "red_sand" else null
            "coal" -> if (d == 1) "charcoal" else null
            else -> null
        }
    }

    override fun close() {
        try { zip?.close() } catch (_: IOException) { }
    }

    private companion object {
        // 1.13+ (item/block) e antes (items/blocks)
        val FOLDERS = listOf("item", "block", "items", "blocks")

        // Blocos têm a face em arquivos como "<nome>_top"; itens com estados, "<nome>_00"
        val SUFFIXES = listOf("front", "top", "side", "off", "0", "00", "standby", "stage_0")

        val DAMAGE_TEXTURES = mapOf("wool" to 0, "carpet" to 0, "stained_hardened_clay" to 0, "stained_glass" to 0, "stained_glass_pane" to 0, "planks" to 0,
            "log" to 0, "log2" to 0, "leaves" to 0, "leaves2" to 0, "sapling" to 0, "sand" to 0, "coal" to 0)

        val LEGACY_COLORS = listOf("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "silver", "cyan", "purple", "blue", "brown", "green", "red", "black")
        val LEGACY_WOODS = listOf("oak", "spruce", "birch", "jungle", "acacia", "big_oak")
        val LEGACY_DYES = listOf("black", "red", "green", "brown", "blue", "purple", "cyan", "silver", "gray", "pink", "lime", "yellow", "light_blue", "magenta", "orange", "white")

        /** Nomes de textura que mudaram de nome em relação ao item (versões antigas). */
        val ALIASES = mapOf(
            "book" to "book_normal", "porkchop" to "porkchop_raw", "cooked_porkchop" to "porkchop_cooked", "beef" to "beef_raw", "cooked_beef" to "beef_cooked",
            "chicken" to "chicken_raw", "cooked_chicken" to "chicken_cooked", "fish" to "fish_cod_raw", "cooked_fish" to "fish_cod_cooked",
            "mutton" to "mutton_raw", "cooked_mutton" to "mutton_cooked", "rabbit" to "rabbit_raw", "cooked_rabbit" to "rabbit_cooked",
            "redstone" to "redstone_dust", "golden_apple" to "apple_golden", "bucket" to "bucket_empty", "water_bucket" to "bucket_water",
            "lava_bucket" to "bucket_lava", "milk_bucket" to "bucket_milk", "iron_door" to "door_iron", "wooden_door" to "door_wood",
            "wheat_seeds" to "seeds_wheat", "pumpkin_seeds" to "seeds_pumpkin", "melon_seeds" to "seeds_melon", "beetroot_seeds" to "beetroot_seeds",
            "map" to "map_empty", "filled_map" to "map_filled", "potion" to "potion_bottle_drinkable", "glass_bottle" to "potion_bottle_empty",
            "enchanted_book" to "book_enchanted", "writable_book" to "book_writable", "written_book" to "book_written", "netherbrick" to "netherbrick",
            "speckled_melon" to "melon_speckled", "fire_charge" to "fireball", "firework_charge" to "fireworks_charge", "experience_bottle" to "experience_bottle",
            "bed" to "bed", "cake" to "cake", "repeater" to "repeater", "comparator" to "comparator", "iron_horse_armor" to "iron_horse_armor",
            "golden_horse_armor" to "gold_horse_armor", "diamond_horse_armor" to "diamond_horse_armor", "chest_minecart" to "minecart_chest",
            "furnace_minecart" to "minecart_furnace", "tnt_minecart" to "minecart_tnt", "hopper_minecart" to "minecart_hopper", "minecart" to "minecart_normal",
            "spawn_egg" to "spawn_egg", "stone_slab" to "stone_slab_top", "wooden_slab" to "planks_oak", "grass" to "grass_top", "reeds" to "reeds",
            "crafting_table" to "crafting_table_front", "furnace" to "furnace_front_off", "lit_pumpkin" to "pumpkin_face_on", "pumpkin" to "pumpkin_side",
            "melon_block" to "melon_side", "tnt" to "tnt_side", "bookshelf" to "bookshelf", "mob_spawner" to "mob_spawner", "brick_block" to "brick",
            "stonebrick" to "stonebrick", "snow_layer" to "snow", "hay_block" to "hay_block_side", "quartz_block" to "quartz_block_side",
            "ender_chest" to "obsidian", "chest" to "planks_oak", "trapped_chest" to "planks_oak", "anvil" to "anvil_base", "waterlily" to "waterlily",
            "tallgrass" to "tallgrass", "double_plant" to "double_plant_grass_top", "yellow_flower" to "flower_dandelion", "red_flower" to "flower_rose",
            "deadbush" to "deadbush", "web" to "web", "glass_pane" to "glass", "iron_bars" to "iron_bars", "wheat" to "wheat_stage_7"
        )
    }
}
