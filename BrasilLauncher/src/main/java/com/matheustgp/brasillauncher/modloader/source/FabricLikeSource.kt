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

package com.matheustgp.brasillauncher.modloader.source

import com.matheustgp.brasillauncher.modloader.ModLoader
import com.matheustgp.brasillauncher.modloader.ModLoaderVersion
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * Fabric e Quilt usam o mesmo formato de API ("meta"). Eles não precisam de instalador: a API entrega
 * o JSON completo da versão, que só precisa ser gravado na pasta da versão (o jogo baixa as bibliotecas
 * ao iniciar).
 */
class FabricLikeSource private constructor(
    override val loader: ModLoader,
    private val apiUrl: String
) : ModLoaderSource {

    override fun versionsFor(minecraftVersion: String): List<ModLoaderVersion> {
        if (!supportsMinecraft(minecraftVersion)) return emptyList()
        return jsonArray("$apiUrl/versions/loader", "${loader.name}_loader_versions").let { array ->
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ModLoaderVersion(
                    loader = loader,
                    minecraftVersion = minecraftVersion,
                    id = item.getString("version"),
                    isStable = item.optBoolean("stable", true)
                )
            }
        }
    }

    override fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome {
        progress(0)
        val profileUrl = "$apiUrl/versions/loader/${encode(version.minecraftVersion)}/${encode(version.id)}/profile/json"
        // O "id" do JSON vira o nome da versão escolhido pelo usuário
        val profile = JSONObject(DownloadUtils.downloadString(profileUrl)).put("id", customName)

        val versionDir = File(ProfilePathHome.getVersionsHome(), customName).also { it.mkdirs() }
        Tools.write(File(versionDir, "$customName.json").absolutePath, profile.toString())
        progress(100)
        return InstallOutcome.Finished
    }

    private fun supportsMinecraft(minecraftVersion: String): Boolean {
        val games = jsonArray("$apiUrl/versions/game", "${loader.name}_game_versions")
        return (0 until games.length()).any { games.getJSONObject(it).optString("version") == minecraftVersion }
    }

    private fun jsonArray(url: String, cacheName: String) =
        JSONArray(DownloadUtils.downloadStringCached(url, cacheName, false) { it })

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    companion object {
        fun fabric() = FabricLikeSource(ModLoader.FABRIC, "https://meta.fabricmc.net/v2")
        fun quilt() = FabricLikeSource(ModLoader.QUILT, "https://meta.quiltmc.org/v3")
    }
}
