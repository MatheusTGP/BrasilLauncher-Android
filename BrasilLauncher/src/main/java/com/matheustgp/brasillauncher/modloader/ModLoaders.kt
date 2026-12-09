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

package com.matheustgp.brasillauncher.modloader

import android.app.Activity
import com.matheustgp.brasillauncher.modloader.source.FabricLikeSource
import com.matheustgp.brasillauncher.modloader.source.ForgeSource
import com.matheustgp.brasillauncher.modloader.source.LabyModSource
import com.matheustgp.brasillauncher.modloader.source.ModLoaderSource
import com.matheustgp.brasillauncher.modloader.source.NeoForgeSource
import com.matheustgp.brasillauncher.modloader.source.OptiFineSource
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.task.TaskExecutors
import net.kdt.pojavlaunch.Tools
import java.util.concurrent.ConcurrentHashMap

/**
 * Ponto de entrada de tudo o que é mod loader no BrasilLauncher: consultar as versões disponíveis
 * e instalar. Quem usa (telas) não precisa conhecer as fontes nem como cada instalador funciona.
 */
object ModLoaders {
    private val sources: Map<ModLoader, ModLoaderSource> = listOf(
        ForgeSource(),
        NeoForgeSource(),
        OptiFineSource(),
        FabricLikeSource.fabric(),
        FabricLikeSource.quilt(),
        LabyModSource()
    ).associateBy { it.loader }

    private val versionCache = ConcurrentHashMap<Pair<ModLoader, String>, List<ModLoaderVersion>>()

    internal fun sourceFor(loader: ModLoader): ModLoaderSource = sources.getValue(loader)

    /**
     * Consulta, em paralelo, as versões de cada mod loader para [minecraftVersion].
     * [onResult] é chamado na thread de UI, uma vez por loader, assim que o resultado dele fica pronto.
     * Resultados bem-sucedidos ficam em memória até o app fechar.
     */
    fun loadVersions(minecraftVersion: String, onResult: (ModLoader, Result<List<ModLoaderVersion>>) -> Unit) {
        ModLoader.entries.forEach { loader -> loadVersions(loader, minecraftVersion) { onResult(loader, it) } }
    }

    /** Como [loadVersions], mas só de [loader]. */
    fun loadVersions(loader: ModLoader, minecraftVersion: String, onResult: (Result<List<ModLoaderVersion>>) -> Unit) {
        TaskExecutors.getDefault().execute {
            val result = runCatching {
                versionCache.getOrPut(loader to minecraftVersion) { sourceFor(loader).versionsFor(minecraftVersion) }
            }.onFailure { Logging.e("ModLoaders", "Failed to load ${loader.displayName}: ${Tools.printToString(it)}") }
            TaskExecutors.runInUIThread { onResult(result) }
        }
    }

    /** Versões de [loader] já consultadas por [loadVersions] (ou `null` se ainda não vieram). */
    fun cachedVersions(loader: ModLoader, minecraftVersion: String): List<ModLoaderVersion>? =
        versionCache[loader to minecraftVersion]

    /**
     * Instala [version]. O andamento aparece na barra de progresso do launcher.
     * @param optiFine só com o Forge: OptiFine que entra junto, como mod (versão isolada)
     */
    fun install(activity: Activity, version: ModLoaderVersion, optiFine: ModLoaderVersion? = null) =
        ModLoaderInstaller.install(activity, version, optiFine)

    /**
     * `true` (uma única vez) quando uma instalação acabou de criar ou pode ter criado uma versão nova,
     * para a tela principal atualizar a lista de versões.
     */
    fun consumeVersionsChanged(): Boolean = ModLoaderInstaller.consumeVersionsChanged()
}
