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

import com.matheustgp.worldmanager.items.ItemIcons
import com.matheustgp.worldmanager.format.Json
import com.matheustgp.worldmanager.format.Json.asBool
import com.matheustgp.worldmanager.format.Json.asList
import com.matheustgp.worldmanager.format.Json.asMap
import com.matheustgp.worldmanager.format.Json.asString
import com.matheustgp.worldmanager.items.Prettify
import com.matheustgp.worldmanager.items.Translations
import java.io.File
import java.io.IOException

/** Moldura da conquista no jogo: tarefa (cinza), meta (arredondada) ou desafio (roxa/dourada). */
enum class Frame {
    TASK, GOAL, CHALLENGE;

    companion object {
        fun parse(s: String?) = when (s) {
            "goal" -> GOAL
            "challenge" -> CHALLENGE
            else -> TASK
        }
    }
}

/** Como o jogo descreve uma conquista (vem dos dados do próprio jogo, no `.jar`). */
data class AdvancementDef(
    /** `minecraft:story/mine_stone` (ou, nas versões antigas, `achievement.mineWood`). */
    val id: String,
    /** Aba: `story`, `nether`, `end`, `adventure`, `husbandry`... */
    val tab: String,
    val iconItem: String?,
    /** Chave de tradução do título, ou `null` se o título é um texto direto. */
    val titleKey: String?,
    val titleText: String?,
    val descriptionKey: String?,
    val descriptionText: String?,
    val frame: Frame,
    val parent: String?
)

/** Uma conquista que o jogador tem (ou está fazendo). */
data class AdvancementProgress(val id: String, val done: Boolean, /** Quando a última etapa foi cumprida, como o jogo grava. */ val completedAt: String?)

/** O que o mundo tem de conquistas para um jogador. [legacy] = formato antigo (até a 1.11, vem das estatísticas). */
class AdvancementReport(val entries: List<AdvancementProgress>, val legacy: Boolean) {
    val doneCount: Int get() = entries.count { it.done }
}

/** Uma conquista pronta para mostrar: nome, descrição e ícone já resolvidos. */
data class AdvancementView(
    val id: String,
    val tab: String,
    val title: String,
    val description: String,
    val iconItem: String?,
    val frame: Frame,
    val completedAt: String?
)

object AdvancementReader {
    /**
     * Lê as conquistas do jogador [uuid] (ou do arquivo salvo por último). Procura `advancements/<uuid>.json` (1.12+) e, sem ele,
     * as conquistas antigas em `stats/<uuid>.json`. `null` se o mundo não tem nenhum dos dois.
     */
    @JvmStatic
    @JvmOverloads
    fun read(worldDir: File, uuid: String? = null): AdvancementReport? {
        pick(File(worldDir, "advancements"), uuid)?.let { f -> parseModern(f)?.let { return it } }
        pick(File(worldDir, "stats"), uuid)?.let { f -> parseLegacy(f)?.let { return it } }
        return null
    }

    private fun pick(dir: File, uuid: String?): File? {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.toList().orEmpty()
        return files.firstOrNull { uuid != null && it.nameWithoutExtension == uuid } ?: files.maxByOrNull { it.lastModified() }
    }

    @JvmStatic
    fun parseModern(file: File): AdvancementReport? {
        val root = try { Json.parse(file.readText(Charsets.UTF_8)).asMap() } catch (_: IOException) { null } ?: return null
        val out = ArrayList<AdvancementProgress>()
        for ((id, v) in root) {
            if (!id.contains(':') || id.contains("recipes/")) continue // "DataVersion" e receitas não são conquistas
            val m = v.asMap() ?: continue
            val dates = m["criteria"].asMap()?.values?.mapNotNull { it.asString() }.orEmpty()
            out.add(AdvancementProgress(id, m["done"].asBool() ?: false, dates.maxOrNull()))
        }
        return AdvancementReport(out, legacy = false)
    }

    /** Conquistas das versões 1.7 a 1.11: chaves `achievement.<nome>` no arquivo de estatísticas. */
    @JvmStatic
    fun parseLegacy(file: File): AdvancementReport? {
        val root = try { Json.parse(file.readText(Charsets.UTF_8)).asMap() } catch (_: IOException) { null } ?: return null
        val out = root.filterKeys { it.startsWith("achievement.") }.map { (k, v) ->
            val value = (v as? Number)?.toLong() ?: (v.asMap()?.get("value") as? Number)?.toLong() ?: 0L
            AdvancementProgress(k, value > 0, null)
        }
        return AdvancementReport(out, legacy = true)
    }
}

/**
 * Definições das conquistas (título, descrição, ícone, moldura e aba). Para as atuais vêm do `.jar` da versão; para as antigas
 * (até a 1.11), de uma tabela embutida.
 */
class AdvancementCatalog(val defs: Map<String, AdvancementDef>) {
    operator fun get(id: String): AdvancementDef? = defs[id]

    /** Abas na ordem em que o jogo mostra (história primeiro), depois as outras por nome. */
    fun tabs(): List<String> = defs.values.map { it.tab }.distinct().sortedWith(compareBy({ TAB_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }, { it }))

    /** Quantas conquistas a aba tem no jogo (para mostrar "12 de 30"). */
    fun totalInTab(tab: String): Int = defs.values.count { it.tab == tab }

    companion object {
        private val TAB_ORDER = listOf("story", "nether", "end", "adventure", "husbandry", "achievement")
        val EMPTY = AdvancementCatalog(emptyMap())

        /** Lê as definições do `.jar` do jogo (1.13+: `data/minecraft/advancements`; 1.12: `assets/minecraft/advancements`). */
        @JvmStatic
        fun fromJar(icons: ItemIcons): AdvancementCatalog {
            val out = HashMap<String, AdvancementDef>()
            for (prefix in listOf("data/minecraft/advancements/", "assets/minecraft/advancements/")) {
                for (name in icons.entryNames(prefix)) {
                    if (!name.endsWith(".json")) continue
                    val rel = name.removePrefix(prefix).removeSuffix(".json")
                    if (rel.startsWith("recipes/")) continue
                    val def = parseDef("minecraft:$rel", icons.readEntry(name) ?: continue) ?: continue
                    out[def.id] = def
                }
            }
            return AdvancementCatalog(out)
        }

        @JvmStatic
        fun parseDef(id: String, bytes: ByteArray): AdvancementDef? {
            val root = try { Json.parse(bytes.toString(Charsets.UTF_8)).asMap() } catch (_: IOException) { null } ?: return null
            val display = root["display"].asMap() ?: return null // sem "display" não aparece na tela de conquistas
            val (titleKey, titleText) = textOf(display["title"])
            val (descKey, descText) = textOf(display["description"])
            val icon = display["icon"].asMap()
            return AdvancementDef(
                id = id,
                tab = id.substringAfter(':').substringBefore('/'),
                iconItem = icon?.get("id").asString() ?: icon?.get("item").asString(),
                titleKey = titleKey, titleText = titleText,
                descriptionKey = descKey, descriptionText = descText,
                frame = Frame.parse(display["frame"].asString()),
                parent = root["parent"].asString()
            )
        }

        /** Texto de título/descrição: `{"translate": chave}`, `{"text": ...}` ou texto direto. */
        private fun textOf(v: Any?): Pair<String?, String?> = when (v) {
            is String -> null to v
            is Map<*, *> -> (v["translate"] as? String) to (v["text"] as? String)
            else -> null to null
        }

        /** As conquistas das versões 1.7 a 1.11. */
        @JvmStatic
        fun legacy(): AdvancementCatalog {
            val rows = """
                openInventory|Taking Inventory|Press 'E' to open your inventory|book
                mineWood|Getting Wood|Attack a tree until a block of wood pops out|log
                buildWorkBench|Benchmarking|Craft a workbench with four blocks of planks|crafting_table
                buildPickaxe|Time to Mine!|Use planks and sticks to make a pickaxe|wooden_pickaxe
                buildFurnace|Hot Topic|Construct a furnace out of eight cobblestone blocks|furnace
                acquireIron|Acquire Hardware|Smelt an iron ingot|iron_ingot
                buildHoe|Time to Farm!|Use planks and sticks to make a hoe|wooden_hoe
                makeBread|Bake Bread|Turn wheat into bread|bread
                bakeCake|The Lie|Wheat, sugar, milk and eggs!|cake
                buildBetterPickaxe|Getting an Upgrade|Construct a better pickaxe|stone_pickaxe
                cookFish|Delicious Fish|Catch and cook fish!|cooked_fish
                onARail|On A Rail|Travel by minecart at least 1 km from where you started|rail
                buildSword|Time to Strike!|Use planks and sticks to make a sword|wooden_sword
                killEnemy|Monster Hunter|Attack and destroy a monster|bone
                killCow|Cow Tipper|Harvest some leather|leather
                flyPig|When Pigs Fly|Fly a pig off a cliff|saddle
                snipeSkeleton|Sniper Duel|Kill a skeleton with an arrow from more than 50 meters|bow
                diamonds|DIAMONDS!|Acquire diamonds with your iron tools|diamond
                portal|We Need to Go Deeper|Build a portal to the Nether|obsidian
                ghast|Return to Sender|Kill a ghast with a fireball|ghast_tear
                blazeRod|Into Fire|Relieve a blaze of its rod|blaze_rod
                potion|Local Brewery|Brew a potion|potion
                theEnd|The End?|Locate the End|ender_eye
                theEnd2|The End.|Defeat the Ender Dragon|dragon_egg
                enchantments|Enchanter|Use a book, obsidian and diamonds to construct an enchantment table|enchanting_table
                overkill|Overkill|Deal nine hearts of damage in a single hit|diamond_sword
                bookcase|Librarian|Build some bookshelves to improve your enchantment table|bookshelf
                breedCow|Repopulation|Breed two cows with wheat|wheat
                spawnWither|The Beginning?|Build the wither|skull
                killWither|The Beginning.|Kill the wither|nether_star
                fullBeacon|Beaconator|Create a full beacon|beacon
                exploreAllBiomes|Adventuring Time|Discover all biomes|diamond_boots
                overpowered|Overpowered|Eat a Notch apple|golden_apple
            """.trimIndent()
            val defs = rows.lines().filter { it.isNotBlank() }.associate { line ->
                val (key, title, desc, icon) = line.split('|')
                val id = "achievement.$key"
                val frame = if (key in setOf("diamonds", "theEnd2", "overkill", "spawnWither", "killWither", "fullBeacon", "exploreAllBiomes", "overpowered", "snipeSkeleton", "flyPig")) Frame.CHALLENGE else Frame.TASK
                id to AdvancementDef(id, "achievement", "minecraft:$icon", null, title, null, desc, frame, null)
            }
            return AdvancementCatalog(defs)
        }
    }
}

/** Junta o que o jogador conquistou com as definições e os textos: a lista pronta para mostrar (só as conquistadas). */
object AdvancementViews {
    @JvmStatic
    @JvmOverloads
    fun achieved(report: AdvancementReport, catalog: AdvancementCatalog, translations: Translations = Translations.EMPTY): List<AdvancementView> {
        val effective = if (report.legacy && catalog.defs.isEmpty()) AdvancementCatalog.legacy() else catalog
        return report.entries.filter { it.done }.map { p ->
            val def = effective[p.id]
            val tab = def?.tab ?: if (report.legacy) "achievement" else p.id.substringAfter(':').substringBefore('/', missingDelimiterValue = p.id.substringBefore(':'))
            AdvancementView(
                id = p.id,
                tab = tab,
                // Conquistas antigas (até a 1.11) têm texto no arquivo de idioma: "achievement.<nome>" e "achievement.<nome>.desc"
                title = (if (report.legacy) translations[p.id] else null)
                    ?: def?.let { d -> d.titleKey?.let { translations[it] } ?: d.titleText ?: d.titleKey?.let { k -> Prettify.name(k.substringBeforeLast('.').substringAfterLast('.')) } }
                    ?: Prettify.name(p.id.substringAfterLast('.')),
                description = (if (report.legacy) translations["${p.id}.desc"]?.replace("%1\$s", "E") else null)
                    ?: def?.let { d -> d.descriptionKey?.let { translations[it] } ?: d.descriptionText }.orEmpty(),
                iconItem = def?.iconItem,
                frame = def?.frame ?: Frame.TASK,
                completedAt = p.completedAt
            )
        }.sortedWith(compareBy({ it.tab }, { it.completedAt ?: "" }))
    }
}
