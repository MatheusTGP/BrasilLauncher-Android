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

import com.matheustgp.worldmanager.format.Json
import java.io.File
import java.io.IOException

/**
 * Textos do jogo por chave (`item.minecraft.diamond_sword` -> "Espada de diamante"), vindos do arquivo de idioma que o próprio
 * Minecraft usa. Quem usa o módulo entrega o arquivo ([fromFile]); o módulo não sabe onde ele fica (isso depende do programa).
 * Sem tradução, os nomes saem em inglês, formatados a partir do id.
 */
class Translations(private val map: Map<String, String>) {
    operator fun get(key: String): String? = map[key]

    val size: Int get() = map.size

    /** Junta duas listas; onde a chave existe nas duas, vale a de [other]. */
    operator fun plus(other: Translations): Translations = if (other.map.isEmpty()) this else if (map.isEmpty()) other else Translations(map + other.map)

    companion object {
        val EMPTY = Translations(emptyMap())

        /** Arquivo de idioma do jogo: `.json` (1.13+) ou `.lang` (até a 1.12, linhas `chave=valor`). */
        @JvmStatic
        fun fromFile(file: File): Translations = try {
            val text = file.readText(Charsets.UTF_8)
            // No "assets" do jogo o arquivo se chama pelo hash (sem extensão): então olha o conteúdo, não o nome
            if (file.name.endsWith(".lang", ignoreCase = true) || (!file.name.endsWith(".json", ignoreCase = true) && !text.trimStart('﻿', ' ', '\n', '\r', '\t').startsWith("{"))) fromLang(text) else fromJson(text)
        } catch (_: IOException) {
            EMPTY
        }

        @JvmStatic
        fun fromJson(text: String): Translations {
            val root = try { Json.parse(text) } catch (_: IOException) { return EMPTY }
            val out = HashMap<String, String>()
            (root as? Map<*, *>)?.forEach { (k, v) -> if (k is String && v is String) out[k] = v }
            return Translations(out)
        }

        @JvmStatic
        fun fromLang(text: String): Translations {
            val out = HashMap<String, String>()
            text.lineSequence().forEach { line ->
                if (line.isBlank() || line.startsWith("#")) return@forEach
                val i = line.indexOf('=')
                if (i > 0) out[line.substring(0, i).trim()] = line.substring(i + 1).trim()
            }
            return Translations(out)
        }
    }
}

/** Formata um nome técnico para ler: `diamond_sword` -> "Diamond Sword", `keepInventory` -> "Keep Inventory". */
object Prettify {
    @JvmStatic
    fun name(raw: String): String {
        val path = raw.substringAfterLast(':').substringAfterLast('/')
        val spaced = path.replace('_', ' ').replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").trim()
        return spaced.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /** Tira os códigos de cor do jogo (`§a`, `§l`...) de um texto. */
    @JvmStatic
    fun stripColors(text: String): String = text.replace(Regex("§."), "")
}
