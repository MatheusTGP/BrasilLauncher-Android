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

import android.content.Context
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.rustengine.RustEngine
import net.kdt.pojavlaunch.multirt.MultiRTUtils
import java.io.File

/**
 * As versões do Minecraft em Rust: o Horizon (Starling, Minecraft 26.3) e o motor próprio do BrasilLauncher (RustEngine/engine,
 * porte fiel do Minecraft 1.0). Não passam pela JVM nem pelos renderizadores do launcher, por isso têm a aba "Rust" na lista
 * de versões e o botão "R" da Home, e não a lista normal de versões do manifesto da Mojang. Para acrescentar outra versão em
 * Rust (por exemplo mais um porte do motor próprio), basta uma entrada em [items] e o ramo dela em [launch].
 */
object RustGames {
    enum class Engine { HORIZON, OWN }

    /** @param version versão do Minecraft; [engine] diz qual motor a roda. */
    class Item(val engine: Engine, val version: String) {
        val id: String get() = "${engine.name.lowercase()}-$version"
        val title: String get() = "Minecraft $version"
    }

    /** Todas as versões em Rust conhecidas, na ordem em que aparecem (as indisponíveis neste aparelho também: veja [unsupportedReason]). */
    fun items(): List<Item> = buildList {
        add(Item(Engine.HORIZON, RustEngine.GAME_VERSION))
        RustEngine.ownEngineVersions.forEach { add(Item(Engine.OWN, it)) }
    }

    /** Por que [item] não pode rodar neste aparelho, ou `null` se pode. */
    fun unsupportedReason(context: Context, item: Item): String? = when (item.engine) {
        Engine.HORIZON -> RustEngine.unsupportedReason(context)
        Engine.OWN -> if (RustEngine.isOwnEngineAvailable(context)) null else "O motor próprio (libmcrust.so) não está neste build"
    }

    /** Abre [item]. Pode ser chamado da thread de UI: o trabalho pesado (copiar arquivos, baixar o jar) vai para segundo plano. */
    fun launch(context: Context, item: Item) {
        val app = context.applicationContext
        val reason = unsupportedReason(app, item)
        if (reason != null) {
            Toast.makeText(app, app.getString(R.string.bl_motor_rust_indisponivel, reason), Toast.LENGTH_LONG).show()
            return
        }
        when (item.engine) {
            Engine.HORIZON -> launchHorizon(app)
            Engine.OWN -> launchOwnEngine(app, item.version)
        }
    }

    /** Horizon (Starling), o jogo 26.3 em Rust. */
    private fun launchHorizon(context: Context) {
        TaskExecutors.getDefault().execute {
            // Reaproveita a 26.3 já baixada no launcher (o Starling confere os hashes e baixa só o que faltar)
            runCatching {
                RustEngine.useLauncherGameFiles(
                    context,
                    RustEngine.GameFiles(
                        File(ProfilePathHome.getVersionsHome()),
                        File(ProfilePathHome.getLibrariesHome()),
                        File(ProfilePathHome.getAssetsHome())
                    )
                )
            }
            // Reaproveita o Java 25 do próprio launcher na preparação dos arquivos do jogo (se não der, o Starling baixa o dele)
            runCatching {
                MultiRTUtils.getExactJreName(25)?.let { RustEngine.useLauncherJava(context, MultiRTUtils.getRuntimeHome(it)) }
            }
            TaskExecutors.runInUIThread { RustEngine.launch(context) }
        }
    }

    /** Motor próprio em Rust (RustEngine/engine): usa o .jar da versão instalada no launcher só para as texturas. */
    private fun launchOwnEngine(context: Context, version: String) {
        val jar = File(ProfilePathHome.getVersionsHome(), "$version/$version.jar")
        if (jar.isFile) {
            startOwnEngine(context, version, jar)
            return
        }
        // O motor precisa do jar oficial para texturas, interface e fonte: baixa sozinho na primeira vez
        Toast.makeText(context, "Baixando o Minecraft $version (só na primeira vez)...", Toast.LENGTH_LONG).show()
        TaskExecutors.getDefault().execute {
            val ok = RustEngine.ensureGameJar(version, jar)
            TaskExecutors.runInUIThread {
                if (ok) startOwnEngine(context, version, jar)
                else Toast.makeText(context, "Não consegui baixar o Minecraft $version. Confira a internet.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startOwnEngine(context: Context, version: String, jar: File) {
        // Os sons e a música saem dos assets que o launcher baixou para essa versão (índice `assetIndex.id` do JSON da versão)
        val assetIndex = runCatching {
            org.json.JSONObject(File(ProfilePathHome.getVersionsHome(), "$version/$version.json").readText())
                .getJSONObject("assetIndex").getString("id")
        }.getOrNull()
        RustEngine.launchOwnEngine(context, version, jar, assets = File(ProfilePathHome.getAssetsHome()), assetIndex = assetIndex)
    }
}
