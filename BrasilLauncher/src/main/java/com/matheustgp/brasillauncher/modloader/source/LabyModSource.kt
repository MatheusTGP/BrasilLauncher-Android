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

import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.modloader.ModLoader
import com.matheustgp.brasillauncher.modloader.ModLoaderVersion
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * LabyMod 4 (EXPERIMENTAL, build 4.0.2 de julho de 2023), para as versões do Minecraft que o servidor do LabyMod ainda tem
 * para esse build: 1.8.9, 1.12.2, 1.16.5, 1.17.1, 1.18.2, 1.19.2, 1.19.4 e 1.20.1.
 *
 * O LabyMod 4 não é um mod loader: é um cliente com lançador próprio. O manifesto de versão dele (`releases.r2.labymod.net`)
 * é um JSON no formato da Mojang com a classe principal `net.minecraft.launchwrapper.Launch`, mas só com as bibliotecas da
 * Mojang. O lançador do LabyMod junta as dele (LaunchWrapper próprio, ASM, Mixin... e o jar do LabyMod); a lista de um
 * build que funciona está em [LabyModDependencies]. O build atual (50.x) usa outras dependências que não achei documentadas,
 * por isso o instalador usa o 4.0.2, cuja lista é conhecida. O resto é o fluxo normal do BrasilLauncher.
 *
 * Nada do LabyMod é redistribuído: tudo é baixado dos servidores dele, no aparelho do usuário, sob os termos do LabyMod.
 */
class LabyModSource : ModLoaderSource {
    override val loader: ModLoader = ModLoader.LABYMOD

    private fun manifestUrl(minecraftVersion: String) =
        "$DOWNLOAD_URL/manifest/labymod4/production/$minecraftVersion/${LabyModDependencies.COMMIT}.json"

    override fun versionsFor(minecraftVersion: String): List<ModLoaderVersion> {
        // Só oferece se o servidor ainda tem o manifesto desse build para a versão (a maioria das versões novas não tem)
        val exists = runCatching { DownloadUtils.downloadString(manifestUrl(minecraftVersion)).isNotBlank() }.getOrDefault(false)
        if (!exists) return emptyList()
        return listOf(
            ModLoaderVersion(
                loader = loader,
                minecraftVersion = minecraftVersion,
                id = LabyModDependencies.COMMIT,
                label = "v${LabyModDependencies.VERSION}",
                downloadUrl = manifestUrl(minecraftVersion)
            )
        )
    }

    override fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome {
        progress(0)
        val versionJson = JSONObject(DownloadUtils.downloadString(manifestUrl(version.minecraftVersion)))
        versionJson.put("id", customName)
        // Marca do BrasilLauncher para reconhecer a instância como LabyMod (o resto vem do próprio manifesto)
        versionJson.put("_labymod", LabyModDependencies.VERSION)

        // As bibliotecas do LabyMod entram no fim da lista, como no JSON do lançador dele; o jar do LabyMod é a última
        val merged = versionJson.optJSONArray("libraries") ?: JSONArray()
        val extras = JSONArray(LabyModDependencies.LIBRARIES_JSON)
        for (i in 0 until extras.length()) merged.put(extras.getJSONObject(i))
        // Versões do Minecraft sem fastutil (antes da 1.14) precisam dele para o LabyMod
        val hasFastutil = (0 until merged.length()).any { merged.getJSONObject(it).optString("name").startsWith(LabyModDependencies.FASTUTIL_NAME) }
        if (!hasFastutil) merged.put(JSONObject(LabyModDependencies.FASTUTIL_JSON))
        versionJson.put("libraries", merged)
        progress(60)

        val versionDir = File(ProfilePathHome.getVersionsHome(), customName).also { it.mkdirs() }
        Tools.write(File(versionDir, "$customName.json").absolutePath, versionJson.toString())
        progress(100)
        return InstallOutcome.Finished
    }

    private companion object {
        const val DOWNLOAD_URL = "https://releases.r2.labymod.net/api/v1/download"
    }
}
