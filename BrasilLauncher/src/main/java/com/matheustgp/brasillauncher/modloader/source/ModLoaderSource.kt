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
import java.io.File

/** O que falta fazer depois que a [ModLoaderSource] terminou de baixar o necessário. */
sealed interface InstallOutcome {
    /** A instalação já terminou (ex.: Fabric/Quilt só precisam gravar o JSON da versão). */
    data object Finished : InstallOutcome

    /** Falta executar o instalador [jar] na tela Java GUI, com os argumentos de [guiInstall]. */
    class RunInstaller(val jar: File, val guiInstall: GuiInstall) : InstallOutcome
}

/**
 * Origem das versões de um mod loader e do que é preciso baixar para instalá-lo.
 * Todos os métodos fazem rede/disco: chame-os fora da thread de UI.
 */
interface ModLoaderSource {
    val loader: ModLoader

    /** Versões deste loader disponíveis para [minecraftVersion], da mais nova para a mais antiga. */
    @Throws(Exception::class)
    fun versionsFor(minecraftVersion: String): List<ModLoaderVersion>

    /**
     * Baixa o necessário para instalar [version] numa versão chamada [customName].
     * @param progress recebe o andamento do download, de 0 a 100
     */
    @Throws(Exception::class)
    fun download(version: ModLoaderVersion, customName: String, progress: (Int) -> Unit): InstallOutcome
}
