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
import com.matheustgp.worldmanager.format.Json.asMap
import com.matheustgp.worldmanager.format.Json.asString
import java.io.File
import java.io.IOException

/**
 * Acha arquivos do "assets" que o Minecraft baixa (idiomas, por exemplo). O jogo guarda cada arquivo pelo hash
 * (`assets/objects/ab/abcdef...`) e um índice (`assets/indexes/<id>.json`) diz qual hash é de qual caminho.
 * O módulo não sabe onde fica a pasta `assets` (depende do programa): quem usa passa o caminho.
 */
object AssetIndex {
    /** Arquivo do assets para o [path] do índice (por exemplo `minecraft/lang/pt_br.json`); ignora maiúsculas e minúsculas. */
    @JvmStatic
    fun find(assetsDir: File, indexId: String, path: String): File? {
        // O id vem do json da versão: só letras, números, ponto, traço e sublinhado (não deixa sair da pasta)
        if (!Regex("[A-Za-z0-9._-]+").matches(indexId)) return null
        val index = File(assetsDir, "indexes/$indexId.json").takeIf { it.isFile } ?: return null
        val objects = try { Json.parse(index.readText(Charsets.UTF_8)).asMap()?.get("objects").asMap() } catch (_: IOException) { null } ?: return null
        val entry = objects[path] ?: objects.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value
        val hash = entry.asMap()?.get("hash").asString()?.takeIf { Regex("[0-9a-f]{40}").matches(it) } ?: return null
        return File(assetsDir, "objects/${hash.substring(0, 2)}/$hash").takeIf { it.isFile }
    }

    /**
     * Arquivo de idioma do jogo para [languageTag] (`pt-BR`, `pt_br`, `en`...): tenta `.json` (1.13+) e `.lang` (até a 1.12),
     * primeiro o idioma completo e depois só a língua (`pt`).
     */
    @JvmStatic
    fun findLanguage(assetsDir: File, indexId: String, languageTag: String): File? {
        val code = languageTag.replace('-', '_').lowercase()
        val short = code.substringBefore('_')
        for (c in listOf(code, short).distinct()) {
            for (ext in listOf("json", "lang")) find(assetsDir, indexId, "minecraft/lang/$c.$ext")?.let { return it }
        }
        // Só a língua ("pt") pode existir como "pt_br" ou "pt_pt": pega o primeiro do mesmo idioma
        return null
    }
}
