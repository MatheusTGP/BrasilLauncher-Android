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

package com.matheustgp.worldmanager.map

/**
 * Cor de cada bloco no mapa (visto de cima). Tabela própria, aproximada: não usa texturas do jogo e não tem a cor exata
 * dos biomas (grama e folhas ficam num verde fixo).
 *
 * Duas respostas especiais: [SKIP] = o bloco "não conta" (ar, vidro, tocha...) e o mapa continua descendo até achar chão;
 * [WATER] = água (o mapa mede a profundidade e sombreia).
 */
object BlockColors {
    /** O bloco é transparente para o mapa: pula. */
    const val SKIP = 0

    /** Água (e plantas aquáticas): a cor depende da profundidade. */
    const val WATER = 1

    private const val UNKNOWN = 0xFF8A8A8A.toInt()

    private val GRASS = 0xFF7FB238.toInt()
    private val DIRT = 0xFF976D4D.toInt()
    private val STONE = 0xFF707070.toInt()
    private val DEEPSLATE = 0xFF4A4A50.toInt()
    private val SAND = 0xFFF0E0A0.toInt()
    private val RED_SAND = 0xFFB9692C.toInt()
    private val WOOD = 0xFF8F7748.toInt()
    private val LEAVES = 0xFF3F7A1F.toInt()
    private val SNOW = 0xFFFFFFFF.toInt()
    private val LAVA = 0xFFFF6A00.toInt()
    private val NETHERRACK = 0xFF6F2B2B.toInt()

    private val COLOR_WORDS = mapOf(
        "white" to 0xFFE6E6E6, "orange" to 0xFFD87F33, "magenta" to 0xFFB24CD8, "light_blue" to 0xFF6699D8,
        "yellow" to 0xFFE5E533, "lime" to 0xFF7FCC19, "pink" to 0xFFF27FA5, "gray" to 0xFF4C4C4C,
        "light_gray" to 0xFF999999, "cyan" to 0xFF4C7F99, "purple" to 0xFF7F3FB2, "blue" to 0xFF334CB2,
        "brown" to 0xFF664C33, "green" to 0xFF667F33, "red" to 0xFF993333, "black" to 0xFF191919
    ).mapValues { it.value.toInt() }

    private val EXACT: Map<String, Int> = buildMap {
        fun put(color: Int, vararg names: String) = names.forEach { put(it, color) }
        put(SKIP, "air", "cave_air", "void_air", "barrier", "light", "structure_void", "cobweb", "glass", "glass_pane", "tinted_glass",
            "torch", "wall_torch", "soul_torch", "soul_wall_torch", "redstone_torch", "redstone_wall_torch", "redstone_wire", "rail",
            "powered_rail", "detector_rail", "activator_rail", "ladder", "vine", "lever", "tripwire", "tripwire_hook", "string",
            "iron_bars", "chain", "end_rod", "fire", "soul_fire", "moving_piston", "scaffolding", "sugar_cane_placeholder")
        put(WATER, "water", "seagrass", "tall_seagrass", "kelp", "kelp_plant", "bubble_column")
        put(GRASS, "grass_block", "grass", "short_grass", "tall_grass", "fern", "large_fern", "dandelion", "poppy", "sugar_cane",
            "sweet_berry_bush", "bush", "azure_bluet", "cornflower", "oxeye_daisy", "lily_of_the_valley", "allium", "red_tulip",
            "orange_tulip", "white_tulip", "pink_tulip", "sunflower", "lilac", "rose_bush", "peony", "lily_pad", "bamboo", "moss_block",
            "moss_carpet", "azalea", "flowering_azalea", "hanging_roots", "wheat", "carrots", "potatoes", "beetroots", "melon_stem")
        put(DIRT, "dirt", "coarse_dirt", "rooted_dirt", "farmland", "dirt_path", "grass_path", "mud", "muddy_mangrove_roots", "podzol", "dead_bush")
        put(0xFF6F6369.toInt(), "mycelium")
        put(SAND, "sand", "sandstone", "smooth_sandstone", "cut_sandstone", "chiseled_sandstone", "suspicious_sand")
        put(RED_SAND, "red_sand", "red_sandstone", "smooth_red_sandstone", "cut_red_sandstone", "chiseled_red_sandstone", "terracotta_placeholder")
        put(0xFF8E8A89.toInt(), "gravel", "suspicious_gravel", "clay_placeholder")
        put(0xFFA4A8B8.toInt(), "clay")
        put(SNOW, "snow", "snow_block", "powder_snow")
        put(0xFFA0A0FF.toInt(), "ice", "frosted_ice")
        put(0xFF8CA8F0.toInt(), "packed_ice")
        put(0xFF6EA0F0.toInt(), "blue_ice")
        put(0xFF3A3A3A.toInt(), "bedrock")
        put(LAVA, "lava")
        put(0xFF8F2A10.toInt(), "magma_block")
        put(NETHERRACK, "netherrack", "nether_gold_ore", "nether_quartz_ore")
        put(0xFF5C4033.toInt(), "soul_sand", "soul_soil")
        put(0xFF2F2F36.toInt(), "basalt", "smooth_basalt", "polished_basalt", "blackstone", "gilded_blackstone", "polished_blackstone", "obsidian_placeholder")
        put(0xFF1A1030.toInt(), "obsidian", "crying_obsidian")
        put(0xFF8E2D3A.toInt(), "crimson_nylium", "nether_wart_block")
        put(0xFF2C7D7B.toInt(), "warped_nylium", "warped_wart_block")
        put(0xFFD9C27A.toInt(), "glowstone", "shroomlight")
        put(0xFFF5F2E8.toInt(), "quartz_block", "smooth_quartz", "quartz_pillar", "chiseled_quartz_block", "quartz_bricks")
        put(0xFFD8D5A0.toInt(), "end_stone", "end_stone_bricks")
        put(0xFFA878B0.toInt(), "purpur_block", "purpur_pillar", "chorus_plant", "chorus_flower")
        put(0xFF7A5230.toInt(), "bricks_placeholder")
        put(0xFFA0553A.toInt(), "bricks", "brick_wall", "brick_stairs", "brick_slab")
        put(0xFFE8C94A.toInt(), "gold_block", "raw_gold_block")
        put(0xFFDDDDDD.toInt(), "iron_block", "raw_iron_block")
        put(0xFF4ADBC9.toInt(), "diamond_block")
        put(0xFF3FD060.toInt(), "emerald_block")
        put(0xFF2A4BAE.toInt(), "lapis_block")
        put(0xFFB02A2A.toInt(), "redstone_block", "tnt")
        put(0xFFE0A030.toInt(), "pumpkin", "carved_pumpkin", "jack_o_lantern")
        put(0xFF6A9B30.toInt(), "melon", "cactus", "slime_block")
        put(0xFFC9A66B.toInt(), "hay_block", "bookshelf_placeholder")
        put(DEEPSLATE, "deepslate", "cobbled_deepslate", "polished_deepslate", "deepslate_bricks", "deepslate_tiles", "chiseled_deepslate", "tuff", "calcite_placeholder")
        put(0xFFD8D8D0.toInt(), "calcite")
        put(0xFF6B8A3A.toInt(), "mossy_cobblestone", "mossy_stone_bricks")
        put(STONE, "stone", "cobblestone", "granite", "diorite", "andesite", "polished_granite", "polished_diorite", "polished_andesite", "stone_bricks",
            "cracked_stone_bricks", "chiseled_stone_bricks", "smooth_stone", "infested_stone", "dripstone_block", "pointed_dripstone", "furnace", "dispenser", "dropper")
    }

    /** Cor do bloco pelo nome (com ou sem `minecraft:`); [SKIP], [WATER] ou uma cor ARGB opaca. */
    @JvmStatic
    fun forName(rawName: String): Int {
        val name = rawName.removePrefix("minecraft:")
        EXACT[name]?.let { return it }
        // Variantes por cor: "red_wool", "light_blue_concrete", "orange_terracotta"...
        for ((word, color) in COLOR_WORDS) {
            if (name.startsWith(word + "_") && (name.endsWith("wool") || name.endsWith("concrete") || name.endsWith("carpet") ||
                    name.endsWith("concrete_powder") || name.endsWith("terracotta") || name.endsWith("banner") || name.endsWith("bed") || name.endsWith("candle"))) {
                return if (name.endsWith("terracotta")) darken(color, 0.75f) else color
            }
            if (name.startsWith(word + "_") && name.contains("stained_glass")) return SKIP
        }
        return when {
            name == "terracotta" || name.endsWith("_terracotta") -> 0xFF9E5B3F.toInt()
            name.contains("glass") -> SKIP
            name.contains("torch") || name.contains("button") || name.contains("pressure_plate") || name.contains("sign") ||
                name.contains("rail") || name.contains("vine") || name.contains("carpet_placeholder") -> SKIP
            name.endsWith("_leaves") || name == "azalea_leaves" || name.endsWith("_roots") -> LEAVES
            name.endsWith("_log") || name.endsWith("_wood") || name.endsWith("_planks") || name.endsWith("_stem") || name.endsWith("_hyphae") ||
                name.contains("plank") || name.endsWith("_fence") || name.endsWith("_fence_gate") || name.endsWith("_door") || name.endsWith("_trapdoor") ||
                name == "chest" || name == "crafting_table" || name == "barrel" || name == "bookshelf" -> WOOD
            name.endsWith("deepslate_ore") || name.contains("deepslate_") -> DEEPSLATE
            name.endsWith("_ore") -> STONE
            name.endsWith("_slab") || name.endsWith("_stairs") || name.endsWith("_wall") -> STONE
            name.contains("sapling") || name.contains("flower") || name.contains("mushroom_placeholder") -> GRASS
            name.contains("mushroom") -> 0xFFB04040.toInt()
            name.contains("coral") -> 0xFFC060A0.toInt()
            name.contains("sandstone") -> SAND
            name.contains("snow") -> SNOW
            name.contains("ice") -> 0xFFA0A0FF.toInt()
            name.contains("nether_brick") -> 0xFF30181C.toInt()
            name.contains("copper") -> 0xFFC0704A.toInt()
            name.contains("amethyst") -> 0xFF8A5CC0.toInt()
            name.contains("prismarine") -> 0xFF4F9F8F.toInt()
            else -> UNKNOWN
        }
    }

    /**
     * Cor pelo id numérico (mundos de 1.2.1 a 1.12, antes dos nomes) e o "data" do bloco (lã e argila tingida usam).
     */
    @JvmStatic
    fun forLegacyId(id: Int, data: Int): Int = when (id) {
        0, 20, 27, 28, 30, 37, 38, 39, 40, 50, 51, 55, 63, 65, 66, 68, 69, 75, 76, 77, 83, 95, 101, 102, 106, 111, 131, 132, 144, 160, 166 -> legacySkipOrPlant(id)
        1, 14, 15, 16, 21, 29, 33, 34, 43, 44, 52, 56, 61, 62, 67, 70, 73, 74, 97, 98, 109, 117, 129, 130, 139, 145, 153 -> STONE
        2, 6, 31, 32, 59, 104, 105, 141, 142, 175 -> if (id == 32) DIRT else GRASS
        3, 60 -> DIRT
        4, 48 -> if (id == 48) 0xFF6B8A3A.toInt() else STONE
        5, 17, 25, 47, 53, 54, 58, 64, 72, 84, 85, 96, 107, 125, 126, 134, 135, 136, 162, 163, 164, 183, 184, 185, 186, 187 -> WOOD
        7 -> 0xFF3A3A3A.toInt()
        8, 9 -> WATER
        10, 11 -> LAVA
        12 -> if (data == 1) RED_SAND else SAND
        13 -> 0xFF8E8A89.toInt()
        18, 161 -> LEAVES
        19 -> 0xFFD0D060.toInt()
        22, 23 -> 0xFF2A4BAE.toInt()
        24, 128 -> SAND
        35 -> woolColor(data)
        41 -> 0xFFE8C94A.toInt()
        42 -> 0xFFDDDDDD.toInt()
        45, 108 -> 0xFFA0553A.toInt()
        46, 152 -> 0xFFB02A2A.toInt()
        49 -> 0xFF1A1030.toInt()
        57 -> 0xFF4ADBC9.toInt()
        78, 80 -> SNOW
        79 -> 0xFFA0A0FF.toInt()
        81 -> 0xFF6A9B30.toInt()
        82 -> 0xFFA4A8B8.toInt()
        86, 91 -> 0xFFE0A030.toInt()
        87 -> NETHERRACK
        88 -> 0xFF5C4033.toInt()
        89, 169 -> 0xFFD9C27A.toInt()
        90 -> 0xFF7A3FB2.toInt()
        103 -> 0xFF6A9B30.toInt()
        110 -> 0xFF6F6369.toInt()
        112, 113, 114, 115 -> 0xFF30181C.toInt()
        121 -> 0xFFD8D5A0.toInt()
        133 -> 0xFF3FD060.toInt()
        155, 156 -> 0xFFF5F2E8.toInt()
        159, 172 -> darken(woolColor(data), 0.75f)
        165 -> 0xFF60C060.toInt()
        170 -> 0xFFC9A66B.toInt()
        171 -> woolColor(data)
        173 -> 0xFF202020.toInt()
        174 -> 0xFF8CA8F0.toInt()
        else -> UNKNOWN
    }

    private fun legacySkipOrPlant(id: Int): Int = when (id) {
        37, 38, 39, 40, 83, 111 -> GRASS // flores, cogumelos, cana, vitória-régia
        else -> SKIP
    }

    private fun woolColor(data: Int): Int = listOf(
        "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"
    ).getOrNull(data and 15)?.let { COLOR_WORDS[it] } ?: UNKNOWN

    private fun darken(color: Int, factor: Float): Int {
        val r = ((color shr 16 and 0xFF) * factor).toInt()
        val g = ((color shr 8 and 0xFF) * factor).toInt()
        val b = ((color and 0xFF) * factor).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
