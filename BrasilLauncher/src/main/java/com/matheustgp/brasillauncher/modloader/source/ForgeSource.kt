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
import com.matheustgp.brasillauncher.modloader.install.GuiInstall
import com.matheustgp.brasillauncher.modloader.install.InstallerProfile
import com.matheustgp.brasillauncher.modloader.install.LegacyForgeInstall
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.json.JSONArray

/**
 * Forge: as versões vêm do `maven-metadata.xml` do repositório oficial, no formato
 * `<minecraft>-<forge>` (ex.: `1.20.1-47.2.0`). O instalador roda na tela Java GUI.
 */
class ForgeSource : ModLoaderSource {
    override val loader = ModLoader.FORGE

    override fun versionsFor(minecraftVersion: String): List<ModLoaderVersion> {
        // Até o 1.6.x o Forge nem sempre tem instalador: descobre o arquivo que cada versão realmente tem
        val files = if (isOldMinecraft(minecraftVersion)) legacyFiles(minecraftVersion) else emptyMap()
        return SourceUtils.mavenVersions(METADATA_URL, "forge_versions")
            .filter { it.startsWith("$minecraftVersion-") }
            .mapNotNull { id ->
                val category = files[id]
                val legacy = category != null && category != "installer"
                // Para versões antigas conhecidas, descarta as que só têm arquivos que não servem (ex.: só código-fonte)
                if (isOldMinecraft(minecraftVersion) && files.isNotEmpty() && category == null) return@mapNotNull null
                ModLoaderVersion(
                    loader = loader,
                    minecraftVersion = minecraftVersion,
                    id = id,
                    label = id.substringAfter('-'),
                    downloadUrl = if (legacy) "$BASE_URL/$id/forge-$id-$category.zip" else INSTALLER_URL.format(id),
                    legacyArchive = legacy
                )
            }
            .sortedWith(compareBy(SourceUtils.NEWEST_FIRST) { SourceUtils.buildNumbers(it.label) })
    }

    /**
     * Minecraft 1.13+ (inclui a numeração nova, 26.x): o instalador do Forge é o SimpleInstaller 2.x, que aceita
     * `--installClient <pasta>` e instala sem janela (testado do 1.20.1 ao 26.3, inclusive no Java 8). Pela janela, o
     * agente que clica nos botões dava NullPointerException (botão sem texto) e não gravava o perfil do Forge.
     */
    private fun usesHeadlessInstaller(minecraftVersion: String): Boolean {
        val parts = SourceUtils.buildNumbers(minecraftVersion)
        val major = parts.getOrNull(0) ?: 0
        return major >= 26 || (major == 1 && (parts.getOrNull(1) ?: 0) >= 13)
    }

    /** Minecraft 1.0 a 1.6.x (o Forge só passou a ter instalador em todas as versões a partir da 1.7). */
    private fun isOldMinecraft(minecraftVersion: String): Boolean {
        val parts = SourceUtils.buildNumbers(minecraftVersion)
        return parts.getOrNull(0) == 1 && (parts.getOrNull(1) ?: 99) <= 6
    }

    /**
     * Id do Maven (`1.2.5-3.4.9.171`) -> melhor arquivo disponível: `installer`, senão `universal`, senão `client`.
     * Vem da lista do BMCLAPI. Se ela falhar, devolve vazio e tudo segue como antes (instalador).
     */
    private fun legacyFiles(minecraftVersion: String): Map<String, String> = runCatching {
        val array = JSONArray(DownloadUtils.downloadString("https://bmclapi2.bangbang93.com/forge/minecraft/$minecraftVersion"))
        val result = HashMap<String, String>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val version = item.optString("version")
            val branch = item.optString("branch").takeIf { it.isNotBlank() && it != "null" }
            val id = "$minecraftVersion-$version" + (branch?.let { "-$it" } ?: "")
            val files = item.optJSONArray("files") ?: continue
            val categories = (0 until files.length()).map { files.getJSONObject(it).optString("category") }
            val best = listOf("installer", "universal", "client").firstOrNull { it in categories } ?: continue
            result[id] = best
        }
        result
    }.getOrDefault(emptyMap())

    override fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome {
        val url = requireNotNull(version.downloadUrl) { "Forge version without a download URL" }
        if (version.legacyArchive) {
            // Forge antigo (sem instalador): baixa o .zip e aplica no minecraft.jar
            val archive = SourceUtils.downloadToCache(url, "forge-legacy.zip", progress)
            LegacyForgeInstall.install(archive, version.minecraftVersion, customName)
            progress(100)
            return InstallOutcome.Finished
        }
        val installer = SourceUtils.downloadToCache(url, "forge-installer.jar", progress)
        InstallerProfile.renameVersion(installer, customName) {}
        // Build 1.12.2 verificado com --installClient: evita o agente da janela
        val headless = usesHeadlessInstaller(version.minecraftVersion) || version.id == HEADLESS_1_12_2_BUILD
        return InstallOutcome.RunInstaller(installer, if (headless) GuiInstall.forgeHeadless(installer) else GuiInstall.forge(installer, version.id))
    }

    private companion object {
        const val HEADLESS_1_12_2_BUILD = "1.12.2-14.23.5.2864"
        const val METADATA_URL = "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml"
        const val BASE_URL = "https://maven.minecraftforge.net/net/minecraftforge/forge"
        const val INSTALLER_URL = "https://maven.minecraftforge.net/net/minecraftforge/forge/%1\$s/forge-%1\$s-installer.jar"
    }
}
