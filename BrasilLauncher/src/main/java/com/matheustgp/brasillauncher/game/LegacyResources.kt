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

package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.Logging
import org.json.JSONObject
import java.io.File

/**
 * Sons e músicas das versões antigas (Minecraft 1.5.2 e anteriores, índice de assets `pre-1.6`).
 *
 * Essas versões não usam a pasta de assets: elas leem os arquivos de `<pasta do jogo>/resources`. O download do launcher
 * grava tudo em `.minecraft/resources` (global), então com a instância isolada a pasta `resources` dela fica vazia, e o
 * jogo (que tentaria baixar do servidor antigo da Mojang, que não existe mais) abre sem nenhum som.
 * Aqui os arquivos que faltam são copiados para a pasta da instância antes de abrir o jogo.
 */
object LegacyResources {
    private const val TAG = "LegacyResources"

    /** `true` se o índice de assets [assetsId] manda os arquivos para a pasta `resources`. */
    private fun mapsToResources(assetsId: String): Boolean = runCatching {
        val index = File(ProfilePathHome.getAssetsHome(), "indexes/$assetsId.json")
        index.isFile && JSONObject(index.readText()).optBoolean("map_to_resources", false)
    }.getOrDefault(false)

    /** Copia para [gameDir]/resources o que falta de `.minecraft/resources`. Bloqueante; não faz nada em versões novas. */
    @JvmStatic
    fun sync(assetsId: String?, gameDir: File) {
        if (assetsId.isNullOrBlank() || !mapsToResources(assetsId)) return
        val source = File(ProfilePathHome.getResourcesHome())
        val target = File(gameDir, "resources")
        if (!source.isDirectory || source.canonicalPath == target.canonicalPath) return

        var copied = 0
        runCatching {
            source.walkTopDown().filter { it.isFile }.forEach { file ->
                val destination = File(target, file.relativeTo(source).path)
                if (destination.isFile && destination.length() == file.length()) return@forEach
                destination.parentFile?.mkdirs()
                file.copyTo(destination, overwrite = true)
                copied++
            }
        }.onFailure { Logging.w(TAG, "Could not copy the old-version resources: ${it.message}") }
        if (copied > 0) Logging.i(TAG, "Copied $copied resource files (sounds/music) to ${target.absolutePath}")
    }
}
