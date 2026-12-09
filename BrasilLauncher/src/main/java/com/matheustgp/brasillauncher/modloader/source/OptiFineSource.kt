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
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.htmlcleaner.HtmlCleaner
import org.htmlcleaner.HtmlNode
import org.htmlcleaner.TagNode
import org.htmlcleaner.TagNodeVisitor
import java.io.IOException
import java.io.File
import java.net.URL

/**
 * OptiFine: não há API, então a lista de versões é lida da página de downloads do site (HTML).
 * O download em si passa por uma página intermediária que contém o link direto do `.jar`.
 */
class OptiFineSource : ModLoaderSource {
    override val loader = ModLoader.OPTIFINE

    override fun versionsFor(minecraftVersion: String): List<ModLoaderVersion> =
        DownloadUtils.downloadStringCached(DOWNLOADS_URL, "of_downloads_page", false) { html -> OptiFinePage.parse(html) }
            .filter { it.minecraftVersion == minecraftVersion }
            .map { entry ->
                ModLoaderVersion(
                    loader, minecraftVersion, id = entry.name, downloadUrl = entry.pageUrl,
                    isStable = !entry.preview, forgeRequirement = entry.forge
                )
            }

    override fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome {
        val installer = downloadJar(version, "optifine-installer.jar", progress).first
        return InstallOutcome.RunInstaller(installer, GuiInstall.optiFine(installer, customName))
    }

    /**
     * Baixa o `.jar` do OptiFine (o mesmo arquivo serve de instalador e de mod do Forge) para o cache, com o nome
     * [cacheName]. Devolve o arquivo e o nome original do site (ex.: `OptiFine_1.20.1_HD_U_I6.jar`).
     * O jar não é redistribuído: sempre vem do site oficial, quando o usuário pede.
     */
    fun downloadJar(version: ModLoaderVersion, cacheName: String, progress: (Int) -> Unit): Pair<File, String> {
        val pageUrl = requireNotNull(version.downloadUrl) { "OptiFine version without a download page" }
        val directUrl = OptiFinePage.directDownloadUrl(pageUrl) ?: throw IOException("OptiFine download link not found")
        val jar = SourceUtils.downloadToCache(directUrl, cacheName, progress)
        val original = Regex("[?&]f=([^&]+)").find(directUrl)?.groupValues?.get(1)?.substringAfterLast('/')
            ?.takeIf { it.endsWith(".jar") && !it.contains("..") }
            ?: "OptiFine_${version.minecraftVersion}_${version.label.removePrefix("OptiFine").trim().replace(' ', '_')}.jar"
        return jar to original
    }

    private companion object {
        const val DOWNLOADS_URL = "https://optifine.net/downloads"
    }
}

/** Leitura (scraping) das páginas do site do OptiFine. */
private object OptiFinePage {
    class Entry(val minecraftVersion: String, val name: String, val pageUrl: String, val forge: String?, val preview: Boolean)

    /** Lista de versões da página de downloads: cada título "Minecraft X" é seguido das suas linhas de download. */
    fun parse(html: String): List<Entry> {
        val entries = ArrayList<Entry>()
        var currentMinecraft: String? = null

        fun walk(node: TagNode) {
            when {
                isDownloadLine(node) && currentMinecraft != null -> readDownloadLine(node, currentMinecraft!!)?.let(entries::add)
                isMinecraftTitle(node) -> currentMinecraft = node.text.toString().removePrefix("Minecraft ").trim()
                else -> node.childTags.forEach(::walk)
            }
        }
        walk(HtmlCleaner().clean(html))

        if (entries.isEmpty()) throw DownloadUtils.ParseException(null)
        return entries
    }

    private fun isDownloadLine(node: TagNode) =
        node.name == "tr" && node.getAttributeByName("class")?.startsWith("downloadLine") == true

    private fun isMinecraftTitle(node: TagNode) =
        node.name == "h2" && node.text.toString().startsWith("Minecraft ")

    private fun readDownloadLine(line: TagNode, minecraftVersion: String): Entry? {
        var name: String? = null
        var pageUrl: String? = null
        var forge: String? = null
        for (cell in line.childTags) {
            if (cell.name != "td") continue
            when (cell.getAttributeByName("class")) {
                "colFile" -> name = cell.text.toString()
                "colForge" -> forge = cell.text.toString().trim().takeIf { it.isNotEmpty() }
                "colMirror" -> pageUrl = cell.childTags
                    .firstOrNull { it.name == "a" && it.hasAttribute("href") }
                    ?.getAttributeByName("href")?.replace("http://", "https://")
            }
        }
        val preview = line.getAttributeByName("class")?.contains("downloadLinePreview") == true
        return if (name != null && pageUrl != null) Entry(minecraftVersion, name, pageUrl, forge, preview) else null
    }

    /** Na página intermediária, o link direto está no `<a onclick="onDownload()">` dentro de `<span id="Download">`. */
    fun directDownloadUrl(pageUrl: String): String? {
        var result: String? = null
        HtmlCleaner().clean(URL(pageUrl)).traverse(TagNodeVisitor { parent: TagNode?, node: HtmlNode ->
            if (node is TagNode && parent != null &&
                parent.name == "span" && parent.getAttributeByName("id") == "Download" &&
                node.name == "a" && node.getAttributeByName("onclick") == "onDownload()"
            ) {
                val href = node.getAttributeByName("href")
                result = if (href.startsWith("https://")) href else "https://optifine.net/$href"
                false
            } else true
        })
        return result
    }
}
