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

/**
 * NeoForge. Há dois repositórios: o `neoforge` (a partir do Minecraft 1.20.2, versões como `21.1.5`) e o
 * `forge` do NeoForged, que só serve o Minecraft 1.20.1 (versões como `1.20.1-47.1.82`).
 */
class NeoForgeSource : ModLoaderSource {
    override val loader = ModLoader.NEOFORGE

    override fun versionsFor(minecraftVersion: String): List<ModLoaderVersion> {
        val versions = if (minecraftVersion == LEGACY_MINECRAFT) legacyVersions() else modernVersions(minecraftVersion)
        return versions.sortedWith(compareBy(SourceUtils.NEWEST_FIRST) { SourceUtils.buildNumbers(it.label) })
    }

    private fun modernVersions(minecraftVersion: String) =
        SourceUtils.mavenVersions(NEOFORGE_METADATA_URL, "neoforge_versions")
            .filter { minecraftVersionOf(it) == minecraftVersion }
            .map { id ->
                ModLoaderVersion(loader, minecraftVersion, id, downloadUrl = NEOFORGE_INSTALLER_URL.format(id))
            }

    private fun legacyVersions() =
        SourceUtils.mavenVersions(LEGACY_METADATA_URL, "neoforged_forge_versions")
            .filter { it.startsWith("$LEGACY_MINECRAFT-") }
            .map { id ->
                ModLoaderVersion(
                    loader, LEGACY_MINECRAFT, id,
                    label = id.substringAfter('-'),
                    downloadUrl = LEGACY_INSTALLER_URL.format(id)
                )
            }

    override fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome {
        val url = requireNotNull(version.downloadUrl) { "NeoForge version without a download URL" }
        val installer = SourceUtils.downloadToCache(url, "neoforge-installer.jar", progress)
        InstallerProfile.renameVersion(installer, customName) {}
        return InstallOutcome.RunInstaller(installer, GuiInstall.neoForge(installer))
    }

    internal companion object {
        const val LEGACY_MINECRAFT = "1.20.1"
        private const val NEOFORGE_METADATA_URL = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
        private const val NEOFORGE_INSTALLER_URL = "https://maven.neoforged.net/releases/net/neoforged/neoforge/%1\$s/neoforge-%1\$s-installer.jar"
        private const val LEGACY_METADATA_URL = "https://maven.neoforged.net/releases/net/neoforged/forge/maven-metadata.xml"
        private const val LEGACY_INSTALLER_URL = "https://maven.neoforged.net/releases/net/neoforged/forge/%1\$s/forge-%1\$s-installer.jar"

        /**
         * Versão do Minecraft a que uma versão do NeoForge pertence:
         * `21.1.5` -> `1.21.1`, `20.4.237` -> `1.20.4`, `21.0.x` -> `1.21`, `26.1.2.129` -> `26.1.2`.
         * Versões que começam com `0.` são especiais (ex.: `0.25w14craftmine.3-beta` -> `25w14craftmine`).
         */
        fun minecraftVersionOf(neoForgeVersion: String): String {
            if (neoForgeVersion.startsWith("0.")) {
                return neoForgeVersion.removePrefix("0.").substringBefore("-").substringBeforeLast(".")
            }
            val numbers = SourceUtils.buildNumbers(neoForgeVersion.substringBefore("-"))
            val major = numbers.getOrElse(0) { 0 }
            val minor = numbers.getOrElse(1) { 0 }
            // A partir do 26 o Minecraft não tem mais o "1." na frente: 26.1.2.129 -> 26.1.2, 26.3.0.115 -> 26.3
            if (major >= 26) {
                val patch = numbers.getOrElse(2) { 0 }
                return if (patch != 0) "$major.$minor.$patch" else "$major.$minor"
            }
            return if (minor != 0) "1.$major.$minor" else "1.$major"
        }
    }
}
