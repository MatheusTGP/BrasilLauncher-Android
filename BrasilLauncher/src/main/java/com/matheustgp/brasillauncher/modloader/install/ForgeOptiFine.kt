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
package com.matheustgp.brasillauncher.modloader.install

import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.modloader.ModLoaderVersion
import com.matheustgp.brasillauncher.modloader.source.SourceUtils
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Forge + OptiFine na mesma versão. Desde o 1.7 o OptiFine funciona como um mod comum do Forge: basta o `.jar` dele
 * na pasta `mods` da instância. Para ele não entrar em outras versões (o que faria o jogo fechar), a versão nova fica
 * sempre isolada (pasta do jogo própria em `versions/<nome>/`).
 *
 * O instalador do Forge roda numa tela separada e termina sozinho, sem aviso para o launcher. Por isso o `.jar` do
 * OptiFine é baixado antes, para o cache, e fica "pendente": quando a lista de versões é recarregada e o JSON da versão
 * do Forge já existe, ele é movido para `mods` ([applyPending]). Se o usuário cancelar o instalador, o pendente expira.
 */
object ForgeOptiFine {
    private const val TAG = "ForgeOptiFine"
    private const val EXPIRE_MS = 24L * 60 * 60 * 1000

    private val pendingFile get() = File(PathManager.DIR_CACHE, "pending_forge_optifine.json")
    private val lock = Any()

    /**
     * Se a build do OptiFine [optiFine] serve para o Forge [forgeLabel] (ex.: `47.2.0`, `14.23.5.2860`,
     * `10.13.4.1614-1.7.10`), segundo a coluna "Forge" do site: a versão indicada ali é a mínima.
     */
    fun fitsForge(optiFine: ModLoaderVersion, forgeLabel: String): Boolean {
        val req = optiFine.forgeRequirement?.trim() ?: return false
        if (!req.startsWith("Forge ", ignoreCase = true) || req.contains("N/A", ignoreCase = true)) return false
        val wanted = req.substringAfter(' ').trim()
        val forgeNumbers = forgeLabel.substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
        if (wanted.startsWith("#")) {
            // "Forge #2847": número do build, o último do Forge antigo (14.23.5.2847)
            val build = wanted.removePrefix("#").toIntOrNull() ?: return false
            return (forgeNumbers.lastOrNull() ?: return false) >= build
        }
        val wantedNumbers = wanted.split('.').mapNotNull { it.toIntOrNull() }
        if (wantedNumbers.isEmpty()) return false
        for (i in 0 until maxOf(wantedNumbers.size, forgeNumbers.size)) {
            val a = forgeNumbers.getOrElse(i) { 0 }
            val b = wantedNumbers.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return true
    }

    /** O Forge [forge] aceita OptiFine como mod? Só no Forge com instalador (Minecraft 1.7 em diante). */
    fun supportsAddon(forge: ModLoaderVersion): Boolean {
        if (forge.legacyArchive) return false
        val mc = SourceUtils.buildNumbers(forge.minecraftVersion)
        return (mc.getOrElse(0) { 0 } > 1) || mc.getOrElse(1) { 0 } >= 7
    }

    /** Registra o OptiFine [jar] (nome original [fileName]) para entrar em `mods` da versão [versionName]. */
    fun addPending(versionName: String, jar: File, fileName: String) = synchronized(lock) {
        val list = readPending()
        list.put(JSONObject().put("version", versionName).put("jar", jar.absolutePath)
            .put("name", fileName).put("time", System.currentTimeMillis()))
        pendingFile.writeText(list.toString())
    }

    /** Move os OptiFine pendentes para as versões do Forge que já terminaram de instalar. Fazer fora da thread de UI. */
    fun applyPending() = synchronized(lock) {
        if (!pendingFile.exists()) return@synchronized
        val list = readPending()
        val remaining = JSONArray()
        val versionsHome = File(ProfilePathHome.getVersionsHome())
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = item.optString("version")
            val jar = File(item.optString("jar"))
            val versionDir = File(versionsHome, name)
            when {
                !jar.isFile -> Unit // cache limpo: nada a fazer
                File(versionDir, "$name.json").isFile -> runCatching { install(versionDir, jar, item.optString("name")) }
                    .onFailure { Logging.e(TAG, "Failed to add OptiFine to $name: $it"); remaining.put(item) }
                System.currentTimeMillis() - item.optLong("time") > EXPIRE_MS -> jar.delete() // instalador cancelado
                else -> remaining.put(item)
            }
        }
        if (remaining.length() == 0) pendingFile.delete() else pendingFile.writeText(remaining.toString())
    }

    private fun install(versionDir: File, jar: File, fileName: String) {
        // Instância isolada: o OptiFine não pode ir para a pasta "mods" compartilhada
        VersionConfig.parseConfig(versionDir).apply {
            setIsolationType(VersionConfig.IsolationType.ENABLE)
            saveWithThrowable()
        }
        val mods = File(versionDir, "mods").also { it.mkdirs() }
        val safeName = fileName.takeIf { it.endsWith(".jar") && !it.contains('/') && !it.contains("..") } ?: "OptiFine.jar"
        val target = File(mods, safeName)
        if (!jar.renameTo(target)) {
            jar.copyTo(target, overwrite = true)
            jar.delete()
        }
        Logging.i(TAG, "OptiFine added to ${versionDir.name}: $target")
    }

    private fun readPending(): JSONArray =
        runCatching { JSONArray(pendingFile.readText()) }.getOrDefault(JSONArray())
}
