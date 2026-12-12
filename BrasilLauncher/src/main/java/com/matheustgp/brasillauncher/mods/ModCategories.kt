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

package com.matheustgp.brasillauncher.mods

import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings

/**
 * Categoria de uma plataforma (filtro da busca).
 * @property id o que a busca usa: o nome no Modrinth ("technology"), o número no CurseForge ("412").
 * @property slug nome curto em inglês, usado para traduzir ("technology", "adventure-rpg").
 * @property name nome que a plataforma mostra (em inglês); aparece quando não há tradução.
 */
data class ModCategory(val id: String, val slug: String, val name: String) {
    val label: String get() = ModCategories.label(slug, name)
}

/** Tradução das categorias do Modrinth e do CurseForge (as duas plataformas só mandam o nome em inglês). */
object ModCategories {
    /** Chave canônica -> texto traduzido. */
    private val strings: Map<String, Int> = mapOf(
        "adventure" to R.string.bl_cat_adventure,
        "cursed" to R.string.bl_cat_cursed,
        "decoration" to R.string.bl_cat_decoration,
        "economy" to R.string.bl_cat_economy,
        "equipment" to R.string.bl_cat_equipment,
        "food" to R.string.bl_cat_food,
        "game_mechanics" to R.string.bl_cat_game_mechanics,
        "library" to R.string.bl_cat_library,
        "magic" to R.string.bl_cat_magic,
        "management" to R.string.bl_cat_management,
        "minigame" to R.string.bl_cat_minigame,
        "mobs" to R.string.bl_cat_mobs,
        "optimization" to R.string.bl_cat_optimization,
        "social" to R.string.bl_cat_social,
        "storage" to R.string.bl_cat_storage,
        "technology" to R.string.bl_cat_technology,
        "transportation" to R.string.bl_cat_transportation,
        "utility" to R.string.bl_cat_utility,
        "worldgen" to R.string.bl_cat_worldgen,
        "challenging" to R.string.bl_cat_challenging,
        "combat" to R.string.bl_cat_combat,
        "kitchen_sink" to R.string.bl_cat_kitchen_sink,
        "lightweight" to R.string.bl_cat_lightweight,
        "multiplayer" to R.string.bl_cat_multiplayer,
        "quests" to R.string.bl_cat_quests,
        "modded" to R.string.bl_cat_modded,
        "realistic" to R.string.bl_cat_realistic,
        "simplistic" to R.string.bl_cat_simplistic,
        "themed" to R.string.bl_cat_themed,
        "tweaks" to R.string.bl_cat_tweaks,
        "vanilla_like" to R.string.bl_cat_vanilla_like,
        "cartoon" to R.string.bl_cat_cartoon,
        "fantasy" to R.string.bl_cat_fantasy,
        "semi_realistic" to R.string.bl_cat_semi_realistic,
        "survival" to R.string.bl_cat_survival,
        "armor_weapons" to R.string.bl_cat_armor_weapons,
        "cosmetic" to R.string.bl_cat_cosmetic,
        "bug_fixes" to R.string.bl_cat_bug_fixes,
        "education" to R.string.bl_cat_education,
        "map_info" to R.string.bl_cat_map_info,
        "redstone" to R.string.bl_cat_redstone,
        "server_utility" to R.string.bl_cat_server_utility,
        "miscellaneous" to R.string.bl_cat_miscellaneous,
        "addons" to R.string.bl_cat_addons,
        "exploration" to R.string.bl_cat_exploration,
        "hardcore" to R.string.bl_cat_hardcore,
        "skyblock" to R.string.bl_cat_skyblock,
        "sci_fi" to R.string.bl_cat_sci_fi,
        "medieval" to R.string.bl_cat_medieval,
        "modern" to R.string.bl_cat_modern,
        "steampunk" to R.string.bl_cat_steampunk,
        "traditional" to R.string.bl_cat_traditional,
        "animated" to R.string.bl_cat_animated,
        "data_packs" to R.string.bl_cat_data_packs,
        "energy" to R.string.bl_cat_energy,
        "ores_resources" to R.string.bl_cat_ores_resources,
        "biomes" to R.string.bl_cat_biomes,
        "dimensions" to R.string.bl_cat_dimensions,
        "structures" to R.string.bl_cat_structures,
        "processing" to R.string.bl_cat_processing,
        "automation" to R.string.bl_cat_automation,
        "farming" to R.string.bl_cat_farming,
        "genetics" to R.string.bl_cat_genetics,
        "player_transport" to R.string.bl_cat_player_transport,
        "item_fluid_energy" to R.string.bl_cat_item_fluid_energy

    )

    /** Slugs do CurseForge (e variações do Modrinth) que são a mesma coisa de uma chave canônica. */
    private val aliases: Map<String, String> = mapOf(
        "adventure-rpg" to "adventure",
        "adventure-and-rpg" to "adventure",
        "armor-weapons-tools" to "armor_weapons",
        "armor-tools-weapons" to "armor_weapons",
        "api-and-library" to "library",
        "library-api" to "library",
        "utility-qol" to "utility",
        "mc-miscellaneous" to "miscellaneous",
        "mc-addons" to "addons",
        "map-information" to "map_info",
        "world-gen" to "worldgen",
        "performance" to "optimization",
        "tech" to "technology",
        "small-light" to "lightweight",
        "combat-pvp" to "combat",
        "pvp" to "combat",
        "mini-game" to "minigame",
        "mini-games" to "minigame",
        "map-based" to "adventure",
        "photo-realistic" to "realistic",
        "mod-support" to "modded",
        "vanilla" to "vanilla_like",
        "vanilla-plus" to "vanilla_like",
        "data-packs" to "data_packs",
        "ores-resources" to "ores_resources",
        "player-transport" to "player_transport",
        "item-fluid-energy-transport" to "item_fluid_energy",
        "mc-creatures" to "mobs",
        "creatures" to "mobs",
        "farming" to "farming",
        "agriculture" to "farming",
        "magic-and-sorcery" to "magic",
        "quests-and-missions" to "quests",
        "multiplayer-servers" to "multiplayer",
        "sci-fi" to "sci_fi",
        "bug-fixes" to "bug_fixes",
        "server-utility" to "server_utility"
    )

    /** Loaders e plataformas que o Modrinth mistura nas categorias de um resultado: não são categorias. */
    private val notCategories = setOf(
        "fabric", "forge", "neoforge", "quilt", "liteloader", "modloader", "rift", "risugami", "legacy-fabric",
        "babric", "bta-babric", "java-agent", "nilloader", "ornithe", "minecraft", "datapack", "iris", "optifine",
        "canvas", "vanilla-shader", "bukkit", "spigot", "paper", "purpur", "folia", "sponge", "bungeecord",
        "velocity", "waterfall", "geyser"
    )

    private val resolution = Regex("""^\d+x[+-]?$""")

    fun label(slug: String, fallback: String = slug): String {
        val key = slug.lowercase()
        val canonical = aliases[key] ?: key.replace('-', '_')
        strings[canonical]?.let { return AppStrings.get(it) }
        // Sem tradução: o nome da plataforma, ou o slug apresentável ("game-mechanics" -> "Game mechanics")
        val text = fallback.ifBlank { slug }.replace('-', ' ')
        return text.replaceFirstChar { it.uppercase() }
    }

    /** Categorias de um resultado do Modrinth, sem os loaders, resoluções e repetidas. */
    fun cleanModrinth(names: List<String>): List<String> =
        names.filter { it !in notCategories && !resolution.matches(it) }.map { label(it) }.distinct()
}
