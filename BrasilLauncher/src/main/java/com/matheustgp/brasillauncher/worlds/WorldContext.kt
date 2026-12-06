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

package com.matheustgp.brasillauncher.worlds

import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.worldmanager.items.AssetIndex
import com.matheustgp.worldmanager.items.Translations
import java.io.File
import java.util.Locale

/**
 * Ponte entre a instância do launcher e o módulo WorldManager (que não conhece o launcher): diz onde está o jar da versão
 * (texturas e definições de conquistas) e o arquivo de idioma do jogo, e entrega só caminhos/objetos do módulo.
 */
class WorldContext(private val version: Version) {
    /** Jar do Minecraft desta instância, se existir. */
    val jar: File? by lazy {
        val name = version.getVersionName()
        val mc = version.getVersionInfo()?.minecraftVersion
        listOfNotNull(
            File(version.getVersionPath(), "$name.jar"),
            mc?.let { File(version.getVersionsFolder(), "$it/$it.jar") }
        ).firstOrNull { it.isFile }
    }

    /** Jars da pasta `mods` da instância (e de uma subpasta, como `mods/1.12.2`). Vazio se não há mods. */
    fun modJars(): List<File> {
        val dir = File(version.getGameDir(), "mods")
        val top = dir.listFiles().orEmpty()
        return (top.filter { it.isFile } + top.filter { it.isDirectory }.flatMap { it.listFiles().orEmpty().filter { f -> f.isFile } })
            .filter { it.name.endsWith(".jar", ignoreCase = true) }.sortedBy { it.name }
    }

    private val assetsDir get() = File(ProfilePathHome.getAssetsHome())

    /** Id do índice de assets, lido do json da versão (seguindo `inheritsFrom` para Fabric/Forge/etc.). */
    private fun assetIndexId(): String? {
        var dir = version.getVersionPath()
        var json = File(dir, "${dir.name}.json")
        repeat(4) {
            val o = runCatching { JsonParser.parseString(json.readText()).asJsonObject }.getOrNull() ?: return null
            o.getAsJsonObject("assetIndex")?.get("id")?.asString?.let { return it }
            o.get("assets")?.asString?.let { return it }
            val parent = o.get("inheritsFrom")?.asString ?: return null
            dir = File(version.getVersionsFolder(), parent)
            json = File(dir, "$parent.json")
        }
        return null
    }

    /** Textos do jogo no idioma do app (ou em inglês, se o idioma não existir nesta versão). */
    fun translations(): Translations {
        val id = assetIndexId() ?: return Translations.EMPTY
        val tag = Locale.getDefault().toLanguageTag()
        val file = AssetIndex.findLanguage(assetsDir, id, tag) ?: AssetIndex.findLanguage(assetsDir, id, "en_us")
        return file?.let { Translations.fromFile(it) } ?: Translations.EMPTY
    }
}
