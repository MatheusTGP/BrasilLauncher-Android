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

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.content.Intent
import android.widget.Toast
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.modloader.install.ForgeOptiFine
import com.matheustgp.brasillauncher.modloader.source.InstallOutcome
import com.matheustgp.brasillauncher.modloader.source.OptiFineSource
import com.matheustgp.brasillauncher.feature.version.MinecraftDownloader
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.LauncherProfiles
import net.kdt.pojavlaunch.JavaGUILauncherActivity
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Instala um mod loader, em três etapas:
 * 1. garante que a versão do Minecraft (vanilla) esteja instalada;
 * 2. baixa o que o loader precisa ([com.matheustgp.brasillauncher.modloader.source.ModLoaderSource.download]);
 * 3. se o loader tiver instalador (Forge, NeoForge, OptiFine), abre a tela Java GUI para executá-lo.
 * Forge + OptiFine: o OptiFine é baixado antes e entra em `mods` quando o Forge termina ([ForgeOptiFine]).
 */
internal object ModLoaderInstaller {
    private const val TAG = "ModLoaderInstaller"
    private val versionsChanged = AtomicBoolean(false)

    fun consumeVersionsChanged(): Boolean = versionsChanged.getAndSet(false)

    /** @param optiFine com o Forge: build do OptiFine que vai junto, como mod, numa versão isolada */
    fun install(activity: Activity, version: ModLoaderVersion, optiFine: ModLoaderVersion? = null) {
        val loaderName = version.loader.displayName + if (optiFine != null) " + OptiFine" else ""
        val baseName = defaultVersionName(version) + (optiFine?.let { "-OptiFine-" + optiFineShortName(it) } ?: "")
        val customName = uniqueVersionName(baseName)
        val progressKey = ProgressKeeper.uniqueKey(ProgressLayout.INSTALL_RESOURCE)
        ProgressKeeper.submitProgress(progressKey, 0, R.string.mod_download_progress, loaderName)

        TaskExecutors.getDefault().execute {
            try {
                ensureMinecraftInstalled(version.minecraftVersion)

                // OptiFine primeiro: se o download dele falhar, o Forge nem chega a ser instalado
                if (optiFine != null) {
                    val (jar, fileName) = OptiFineSource().downloadJar(optiFine, "optifine-$customName.jar") { percent ->
                        ProgressKeeper.submitProgress(progressKey, percent, R.string.mod_download_progress, "OptiFine")
                    }
                    ForgeOptiFine.addPending(customName, jar, fileName)
                }

                val outcome = ModLoaders.sourceFor(version.loader).download(version, customName) { percent ->
                    ProgressKeeper.submitProgress(progressKey, percent, R.string.mod_download_progress, loaderName)
                }
                ProgressLayout.clearProgress(progressKey)

                when (outcome) {
                    InstallOutcome.Finished -> {
                        versionsChanged.set(true)
                        VersionsManager.refresh("ModLoaderInstalled", true)
                        TaskExecutors.runInUIThread {
                            Toast.makeText(activity, AppStrings.get(R.string.bl_instalado, loaderName, customName), Toast.LENGTH_LONG).show()
                        }
                    }
                    is InstallOutcome.RunInstaller -> TaskExecutors.runInUIThread {
                        openGuiInstaller(activity, outcome)
                    }
                }
            } catch (t: Throwable) {
                Logging.e(TAG, "Failed to install $loaderName: ${Tools.printToString(t)}")
                ProgressLayout.clearProgress(progressKey)
                Tools.showErrorRemote(t)
            }
        }
    }

    /** Espera (na thread atual) a instalação da versão vanilla, baixando-a se ainda não existir. */
    internal fun ensureMinecraftInstalled(minecraftVersion: String) {
        // Um download interrompido deixa o JSON mas não o jogo completo: nesse caso baixa de novo (retoma do que já tem)
        if (VersionsManager.isVersionExists(minecraftVersion, true) &&
            !net.kdt.pojavlaunch.tasks.MinecraftDownloader.isIncomplete(minecraftVersion)) return

        val done = CountDownLatch(1)
        var failure: Throwable? = null
        MinecraftDownloader().downloadVersion(minecraftVersion, object : AsyncMinecraftDownloader.DoneListener {
            override fun onDownloadDone() = done.countDown()
            override fun onDownloadFailed(throwable: Throwable?) {
                failure = throwable ?: IllegalStateException("Minecraft $minecraftVersion download failed")
                done.countDown()
            }
        })
        done.await()
        failure?.let { throw it }
    }

    /** Abre a tela Java GUI executando o instalador do loader. Chamar na thread de UI. */
    internal fun openGuiInstaller(activity: Activity, outcome: InstallOutcome.RunInstaller) {
        val intent = Intent(activity, JavaGUILauncherActivity::class.java)
        outcome.guiInstall.applyTo(intent)
        intent.putExtra(JavaGUILauncherActivity.EXTRAS_JRE_NAME, installerRuntime())

        LauncherProfiles.generateLauncherProfiles()
        versionsChanged.set(true)
        activity.startActivity(intent)
    }

    /** Java usado pelo instalador: o padrão escolhido nas configurações, ou `null` para a seleção automática. */
    private fun installerRuntime(): String? =
        if (AllSettings.selectRuntimeMode.getValue() == "default") {
            AllSettings.defaultRuntime.getValue().takeIf { it.isNotEmpty() }
        } else null

    /**
     * Nome sugerido para a pasta da versão, sem caracteres problemáticos, sempre no formato
     * `<minecraft>-<loader>-<versão do loader>`. Ex.: `1.20.1-Forge-47.2.0`, `1.13.2-OptiFine-HD_U_G5`.
     */
    private fun defaultVersionName(version: ModLoaderVersion): String {
        // O OptiFine já traz o próprio nome no rótulo ("OptiFine HD U G5"); tira para não repetir
        val loaderVersion = version.label.removePrefix(version.loader.displayName).trim()
        val raw = "${version.minecraftVersion}-${version.loader.displayName}-$loaderVersion"
        return raw.replace(Regex("[^A-Za-z0-9._+-]"), "_")
    }

    /** "OptiFine HD U I6" -> "I6" (o "HD U" se repete em todas as builds). */
    private fun optiFineShortName(optiFine: ModLoaderVersion): String =
        optiFine.label.removePrefix("OptiFine").trim().removePrefix("HD U").trim()
            .replace(Regex("[^A-Za-z0-9._+-]"), "_").ifEmpty { "OF" }

    internal fun uniqueVersionName(base: String): String {
        var name = base
        var counter = 2
        while (VersionsManager.isVersionExists(name)) name = "$base-${counter++}"
        return name
    }
}
