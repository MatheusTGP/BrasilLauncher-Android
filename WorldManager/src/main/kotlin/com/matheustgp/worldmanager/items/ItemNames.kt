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

import com.matheustgp.worldmanager.items.Prettify
import com.matheustgp.worldmanager.items.Translations

/**
 * Ids numéricos de itens e blocos das versões antigas (até a 1.12), antes de o jogo passar a usar só nomes.
 * Os nomes são os do registro dessas versões (`planks`, `log`, `wool`...); o "dano" do item escolhe a variante
 * (madeira, cor da lã...), veja [ItemNames].
 */
object LegacyItems {
    private val NAMES: Map<Int, String> by lazy {
        val out = HashMap<Int, String>()
        fun add(table: String) = table.split(';').forEach { entry ->
            val e = entry.trim()
            if (e.isNotEmpty()) out[e.substringBefore(' ').toInt()] = e.substringAfter(' ')
        }
        // Blocos
        add("1 stone;2 grass;3 dirt;4 cobblestone;5 planks;6 sapling;7 bedrock;8 flowing_water;9 water;10 flowing_lava;11 lava;12 sand;13 gravel;" +
            "14 gold_ore;15 iron_ore;16 coal_ore;17 log;18 leaves;19 sponge;20 glass;21 lapis_ore;22 lapis_block;23 dispenser;24 sandstone;25 noteblock;" +
            "26 bed;27 golden_rail;28 detector_rail;29 sticky_piston;30 web;31 tallgrass;32 deadbush;33 piston;34 piston_head;35 wool;37 yellow_flower;" +
            "38 red_flower;39 brown_mushroom;40 red_mushroom;41 gold_block;42 iron_block;43 double_stone_slab;44 stone_slab;45 brick_block;46 tnt;" +
            "47 bookshelf;48 mossy_cobblestone;49 obsidian;50 torch;51 fire;52 mob_spawner;53 oak_stairs;54 chest;55 redstone_wire;56 diamond_ore;" +
            "57 diamond_block;58 crafting_table;59 wheat;60 farmland;61 furnace;62 lit_furnace;63 standing_sign;64 wooden_door;65 ladder;66 rail;" +
            "67 stone_stairs;68 wall_sign;69 lever;70 stone_pressure_plate;71 iron_door;72 wooden_pressure_plate;73 redstone_ore;74 lit_redstone_ore;" +
            "75 unlit_redstone_torch;76 redstone_torch;77 stone_button;78 snow_layer;79 ice;80 snow;81 cactus;82 clay;83 reeds;84 jukebox;85 fence;" +
            "86 pumpkin;87 netherrack;88 soul_sand;89 glowstone;90 portal;91 lit_pumpkin;92 cake;93 unpowered_repeater;94 powered_repeater;" +
            "95 stained_glass;96 trapdoor;97 monster_egg;98 stonebrick;99 brown_mushroom_block;100 red_mushroom_block;101 iron_bars;102 glass_pane;" +
            "103 melon_block;104 pumpkin_stem;105 melon_stem;106 vine;107 fence_gate;108 brick_stairs;109 stone_brick_stairs;110 mycelium;111 waterlily;" +
            "112 nether_brick;113 nether_brick_fence;114 nether_brick_stairs;115 nether_wart;116 enchanting_table;117 brewing_stand;118 cauldron;" +
            "119 end_portal;120 end_portal_frame;121 end_stone;122 dragon_egg;123 redstone_lamp;124 lit_redstone_lamp;125 double_wooden_slab;" +
            "126 wooden_slab;127 cocoa;128 sandstone_stairs;129 emerald_ore;130 ender_chest;131 tripwire_hook;132 tripwire;133 emerald_block;" +
            "134 spruce_stairs;135 birch_stairs;136 jungle_stairs;137 command_block;138 beacon;139 cobblestone_wall;140 flower_pot;141 carrots;" +
            "142 potatoes;143 wooden_button;144 skull;145 anvil;146 trapped_chest;147 light_weighted_pressure_plate;148 heavy_weighted_pressure_plate;" +
            "149 unpowered_comparator;150 powered_comparator;151 daylight_detector;152 redstone_block;153 quartz_ore;154 hopper;155 quartz_block;" +
            "156 quartz_stairs;157 activator_rail;158 dropper;159 stained_hardened_clay;160 stained_glass_pane;161 leaves2;162 log2;163 acacia_stairs;" +
            "164 dark_oak_stairs;165 slime;166 barrier;167 iron_trapdoor;168 prismarine;169 sea_lantern;170 hay_block;171 carpet;172 hardened_clay;" +
            "173 coal_block;174 packed_ice;175 double_plant;176 standing_banner;177 wall_banner;178 daylight_detector_inverted;179 red_sandstone;" +
            "180 red_sandstone_stairs;181 double_stone_slab2;182 stone_slab2;183 spruce_fence_gate;184 birch_fence_gate;185 jungle_fence_gate;" +
            "186 dark_oak_fence_gate;187 acacia_fence_gate;188 spruce_fence;189 birch_fence;190 jungle_fence;191 dark_oak_fence;192 acacia_fence;" +
            "193 spruce_door;194 birch_door;195 jungle_door;196 acacia_door;197 dark_oak_door;198 end_rod;199 chorus_plant;200 chorus_flower;" +
            "201 purpur_block;202 purpur_pillar;203 purpur_stairs;204 purpur_double_slab;205 purpur_slab;206 end_bricks;207 beetroots;208 grass_path;" +
            "209 end_gateway;210 repeating_command_block;211 chain_command_block;212 frosted_ice;213 magma;214 nether_wart_block;215 red_nether_brick;" +
            "216 bone_block;217 structure_void;218 observer;219 white_shulker_box;255 structure_block")
        // Itens
        add("256 iron_shovel;257 iron_pickaxe;258 iron_axe;259 flint_and_steel;260 apple;261 bow;262 arrow;263 coal;264 diamond;265 iron_ingot;" +
            "266 gold_ingot;267 iron_sword;268 wooden_sword;269 wooden_shovel;270 wooden_pickaxe;271 wooden_axe;272 stone_sword;273 stone_shovel;" +
            "274 stone_pickaxe;275 stone_axe;276 diamond_sword;277 diamond_shovel;278 diamond_pickaxe;279 diamond_axe;280 stick;281 bowl;" +
            "282 mushroom_stew;283 golden_sword;284 golden_shovel;285 golden_pickaxe;286 golden_axe;287 string;288 feather;289 gunpowder;" +
            "290 wooden_hoe;291 stone_hoe;292 iron_hoe;293 diamond_hoe;294 golden_hoe;295 wheat_seeds;296 wheat;297 bread;298 leather_helmet;" +
            "299 leather_chestplate;300 leather_leggings;301 leather_boots;302 chainmail_helmet;303 chainmail_chestplate;304 chainmail_leggings;" +
            "305 chainmail_boots;306 iron_helmet;307 iron_chestplate;308 iron_leggings;309 iron_boots;310 diamond_helmet;311 diamond_chestplate;" +
            "312 diamond_leggings;313 diamond_boots;314 golden_helmet;315 golden_chestplate;316 golden_leggings;317 golden_boots;318 flint;" +
            "319 porkchop;320 cooked_porkchop;321 painting;322 golden_apple;323 sign;324 wooden_door;325 bucket;326 water_bucket;327 lava_bucket;" +
            "328 minecart;329 saddle;330 iron_door;331 redstone;332 snowball;333 boat;334 leather;335 milk_bucket;336 brick;337 clay_ball;" +
            "338 reeds;339 paper;340 book;341 slime_ball;342 chest_minecart;343 furnace_minecart;344 egg;345 compass;346 fishing_rod;347 clock;" +
            "348 glowstone_dust;349 fish;350 cooked_fish;351 dye;352 bone;353 sugar;354 cake;355 bed;356 repeater;357 cookie;358 filled_map;" +
            "359 shears;360 melon;361 pumpkin_seeds;362 melon_seeds;363 beef;364 cooked_beef;365 chicken;366 cooked_chicken;367 rotten_flesh;" +
            "368 ender_pearl;369 blaze_rod;370 ghast_tear;371 gold_nugget;372 nether_wart;373 potion;374 glass_bottle;375 spider_eye;" +
            "376 fermented_spider_eye;377 blaze_powder;378 magma_cream;379 brewing_stand;380 cauldron;381 ender_eye;382 speckled_melon;" +
            "383 spawn_egg;384 experience_bottle;385 fire_charge;386 writable_book;387 written_book;388 emerald;389 item_frame;390 flower_pot;" +
            "391 carrot;392 potato;393 baked_potato;394 poisonous_potato;395 map;396 golden_carrot;397 skull;398 carrot_on_a_stick;399 nether_star;" +
            "400 pumpkin_pie;401 fireworks;402 firework_charge;403 enchanted_book;404 comparator;405 netherbrick;406 quartz;407 tnt_minecart;" +
            "408 hopper_minecart;409 prismarine_shard;410 prismarine_crystals;411 rabbit;412 cooked_rabbit;413 rabbit_stew;414 rabbit_foot;" +
            "415 rabbit_hide;416 armor_stand;417 iron_horse_armor;418 golden_horse_armor;419 diamond_horse_armor;420 lead;421 name_tag;" +
            "422 command_block_minecart;423 mutton;424 cooked_mutton;425 banner;426 end_crystal;427 spruce_door;428 birch_door;429 jungle_door;" +
            "430 acacia_door;431 dark_oak_door;432 chorus_fruit;433 chorus_fruit_popped;434 beetroot;435 beetroot_seeds;436 beetroot_soup;" +
            "437 dragon_breath;438 splash_potion;439 spectral_arrow;440 tipped_arrow;441 lingering_potion;442 shield;443 elytra;444 spruce_boat;" +
            "445 birch_boat;446 jungle_boat;447 acacia_boat;448 dark_oak_boat;449 totem_of_undying;450 shulker_shell;452 iron_nugget;" +
            "453 knowledge_book;2256 record_13;2257 record_cat;2258 record_blocks;2259 record_chirp;2260 record_far;2261 record_mall;" +
            "2262 record_mellohi;2263 record_stal;2264 record_strad;2265 record_ward;2266 record_11;2267 record_wait")
        out
    }

    /** Nome do registro (sem `minecraft:`) para o id numérico, ou `null` se não conhecemos. */
    @JvmStatic
    fun nameOf(numericId: Int): String? = NAMES[numericId]
}

/**
 * Nome para mostrar de um item. Usa a tradução do jogo quando houver ([Translations]); sem ela, formata o id em inglês.
 * Itens das versões antigas (até a 1.12) têm variantes pelo "dano" (lã vermelha, tábuas de abeto...), tratadas aqui.
 */
class ItemNames(private val translations: Translations = Translations.EMPTY) {
    /** Nome do item pelo id com nome (`minecraft:diamond_sword`) e o dano (só importa nas versões antigas). */
    fun nameOf(id: String, damage: Int = 0): String {
        val ns = if (id.contains(':')) id.substringBefore(':') else "minecraft"
        val path = id.substringAfter(':')
        legacyVariant(path, damage)?.let { return it }
        return translations["item.$ns.$path"] ?: translations["block.$ns.$path"] ?: legacyLang(path) ?: Prettify.name(path)
    }

    /** Idiomas das versões até a 1.12 usam chaves como `item.enderPearl.name` / `tile.stone.name` (nome interno em camelCase). */
    private fun legacyLang(path: String): String? {
        if (translations.size == 0) return null
        val internal = LEGACY_INTERNAL[path] ?: path.split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar { it.uppercase() } }.joinToString("")
        return translations["item.$internal.name"] ?: translations["tile.$internal.name"] ?: translations["item.$path.name"] ?: translations["tile.$path.name"]
    }

    companion object {
        /** Itens comuns cujo nome interno antigo não é o id com nome em camelCase. */
        private val LEGACY_INTERNAL = mapOf(
            "porkchop" to "porkchopRaw", "cooked_porkchop" to "porkchopCooked", "beef" to "beefRaw", "cooked_beef" to "beefCooked",
            "chicken" to "chickenRaw", "cooked_chicken" to "chickenCooked", "mutton" to "muttonRaw", "cooked_mutton" to "muttonCooked",
            "crafting_table" to "workbench", "planks" to "wood", "log" to "log", "iron_ingot" to "ingotIron", "gold_ingot" to "ingotGold",
            "wooden_sword" to "swordWood", "stone_sword" to "swordStone", "iron_sword" to "swordIron", "golden_sword" to "swordGold", "diamond_sword" to "swordDiamond",
            "wooden_pickaxe" to "pickaxeWood", "stone_pickaxe" to "pickaxeStone", "iron_pickaxe" to "pickaxeIron", "golden_pickaxe" to "pickaxeGold", "diamond_pickaxe" to "pickaxeDiamond",
            "wooden_axe" to "hatchetWood", "stone_axe" to "hatchetStone", "iron_axe" to "hatchetIron", "golden_axe" to "hatchetGold", "diamond_axe" to "hatchetDiamond",
            "wooden_shovel" to "shovelWood", "stone_shovel" to "shovelStone", "iron_shovel" to "shovelIron", "golden_shovel" to "shovelGold", "diamond_shovel" to "shovelDiamond",
            "wooden_hoe" to "hoeWood", "stone_hoe" to "hoeStone", "iron_hoe" to "hoeIron", "golden_hoe" to "hoeGold", "diamond_hoe" to "hoeDiamond",
            "leather_helmet" to "helmetCloth", "iron_helmet" to "helmetIron", "golden_helmet" to "helmetGold", "diamond_helmet" to "helmetDiamond", "chainmail_helmet" to "helmetChain",
            "leather_chestplate" to "chestplateCloth", "iron_chestplate" to "chestplateIron", "golden_chestplate" to "chestplateGold", "diamond_chestplate" to "chestplateDiamond", "chainmail_chestplate" to "chestplateChain",
            "leather_leggings" to "leggingsCloth", "iron_leggings" to "leggingsIron", "golden_leggings" to "leggingsGold", "diamond_leggings" to "leggingsDiamond", "chainmail_leggings" to "leggingsChain",
            "leather_boots" to "bootsCloth", "iron_boots" to "bootsIron", "golden_boots" to "bootsGold", "diamond_boots" to "bootsDiamond", "chainmail_boots" to "bootsChain",
            "redstone" to "redstone", "water_bucket" to "bucketWater", "lava_bucket" to "bucketLava", "bucket" to "bucket", "milk_bucket" to "milk",
            "golden_apple" to "appleGold", "wheat_seeds" to "seeds", "ender_pearl" to "enderPearl", "ender_eye" to "eyeOfEnder", "stick" to "stick",
            "brick" to "brick", "clay_ball" to "clay", "netherbrick" to "netherbrick", "furnace" to "furnace", "chest" to "chest"
        )

        private val COLORS = listOf("White", "Orange", "Magenta", "Light Blue", "Yellow", "Lime", "Pink", "Gray", "Light Gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black")
        private val WOODS = listOf("Oak", "Spruce", "Birch", "Jungle", "Acacia", "Dark Oak")
        private val DYES = listOf("Ink Sac", "Rose Red", "Cactus Green", "Cocoa Beans", "Lapis Lazuli", "Purple Dye", "Cyan Dye", "Light Gray Dye", "Gray Dye",
            "Pink Dye", "Lime Dye", "Dandelion Yellow", "Light Blue Dye", "Magenta Dye", "Orange Dye", "Bone Meal")

        /** Variante de itens do formato antigo (o "dano" escolhe a cor ou o tipo). `null` = não é um desses. */
        private fun legacyVariant(path: String, damage: Int): String? {
            val d = damage.coerceAtLeast(0)
            return when (path) {
                "wool" -> "${COLORS.getOrElse(d and 15) { "" }} Wool".trim()
                "carpet" -> "${COLORS.getOrElse(d and 15) { "" }} Carpet".trim()
                "stained_hardened_clay" -> "${COLORS.getOrElse(d and 15) { "" }} Terracotta".trim()
                "stained_glass" -> "${COLORS.getOrElse(d and 15) { "" }} Stained Glass".trim()
                "stained_glass_pane" -> "${COLORS.getOrElse(d and 15) { "" }} Stained Glass Pane".trim()
                "planks" -> "${WOODS.getOrElse(d and 7) { "Oak" }} Planks"
                "sapling" -> "${WOODS.getOrElse(d and 7) { "Oak" }} Sapling"
                "log" -> "${WOODS.getOrElse(d and 3) { "Oak" }} Log"
                "log2" -> "${WOODS.getOrElse(4 + (d and 1)) { "Acacia" }} Log"
                "leaves" -> "${WOODS.getOrElse(d and 3) { "Oak" }} Leaves"
                "leaves2" -> "${WOODS.getOrElse(4 + (d and 1)) { "Acacia" }} Leaves"
                "dye" -> DYES.getOrNull(d)
                "stone" -> listOf("Stone", "Granite", "Polished Granite", "Diorite", "Polished Diorite", "Andesite", "Polished Andesite").getOrNull(d)
                "sand" -> if (d == 1) "Red Sand" else "Sand"
                "coal" -> if (d == 1) "Charcoal" else "Coal"
                "fish" -> listOf("Raw Fish", "Raw Salmon", "Clownfish", "Pufferfish").getOrNull(d)
                "cooked_fish" -> listOf("Cooked Fish", "Cooked Salmon").getOrNull(d)
                "golden_apple" -> if (d == 1) "Enchanted Golden Apple" else "Golden Apple"
                "sandstone" -> listOf("Sandstone", "Chiseled Sandstone", "Smooth Sandstone").getOrNull(d)
                "stonebrick" -> listOf("Stone Bricks", "Mossy Stone Bricks", "Cracked Stone Bricks", "Chiseled Stone Bricks").getOrNull(d)
                "quartz_block" -> listOf("Block of Quartz", "Chiseled Quartz Block", "Pillar Quartz Block").getOrNull(d)
                "tallgrass" -> listOf("Dead Shrub", "Grass", "Fern").getOrNull(d)
                "yellow_flower" -> "Dandelion"
                "red_flower" -> listOf("Poppy", "Blue Orchid", "Allium", "Azure Bluet", "Red Tulip", "Orange Tulip", "White Tulip", "Pink Tulip", "Oxeye Daisy").getOrNull(d)
                "double_plant" -> listOf("Sunflower", "Lilac", "Double Tallgrass", "Large Fern", "Rose Bush", "Peony").getOrNull(d)
                "skull" -> listOf("Skeleton Skull", "Wither Skeleton Skull", "Zombie Head", "Head", "Creeper Head").getOrNull(d)
                "anvil" -> listOf("Anvil", "Slightly Damaged Anvil", "Very Damaged Anvil").getOrNull(d)
                "cobblestone_wall" -> if (d == 1) "Mossy Cobblestone Wall" else "Cobblestone Wall"
                "monster_egg" -> listOf("Stone Monster Egg", "Cobblestone Monster Egg", "Stone Brick Monster Egg").getOrNull(d)
                "prismarine" -> listOf("Prismarine", "Prismarine Bricks", "Dark Prismarine").getOrNull(d)
                else -> null
            }
        }
    }
}
