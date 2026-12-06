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

package com.matheustgp.brasillauncher.controls

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import android.content.Context
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.customcontrols.CustomControls
import net.kdt.pojavlaunch.customcontrols.LayoutConverter
import java.io.File

/** Um layout de controles disponível para escolha: um preset do BrasilLauncher ou um arquivo do usuário. */
class ControlLayoutEntry(
    val file: File,
    val title: String,
    val description: String,
    val isPreset: Boolean
) {
    val path: String get() = file.absolutePath
}

/**
 * Onde ficam os layouts de controles (a pasta `controlmap/`): grava os presets do BrasilLauncher,
 * lista o que existe e guarda qual está selecionado (`AllSettings.defaultCtrl`).
 */
object ControlsRepository {
    private const val TAG = "ControlsRepository"

    private fun directory() = File(PathManager.DIR_CTRLMAP_PATH).also { it.mkdirs() }

    /** Grava na pasta os presets que ainda não existem (nunca sobrescreve um layout já editado). */
    fun ensurePresets() {
        val dir = directory()
        ControlPresets.ALL.forEach { preset ->
            val target = File(dir, preset.fileName)
            if (target.exists()) return@forEach
            runCatching { preset.build().save(target.absolutePath) }
                .onFailure { Logging.e(TAG, "Could not write preset ${preset.id}: ${it.message}") }
        }
    }

    /** Presets do BrasilLauncher primeiro; depois os demais layouts da pasta (os do usuário e o padrão original). */
    fun entries(): List<ControlLayoutEntry> {
        ensurePresets()
        val dir = directory()
        val presets = ControlPresets.ALL.map { ControlLayoutEntry(File(dir, it.fileName), it.name, it.description, true) }
        val presetNames = presets.map { it.file.name }.toSet()

        val others = dir.listFiles { f -> f.isFile && f.extension == "json" && f.name !in presetNames }
            .orEmpty()
            .sortedBy { it.name.lowercase() }
            .map { file ->
                val isOriginalDefault = file.name == "default.json"
                ControlLayoutEntry(
                    file,
                    if (isOriginalDefault) AppStrings.get(R.string.bl_padrao_do_launcher) else file.nameWithoutExtension,
                    if (isOriginalDefault) AppStrings.get(R.string.bl_o_layout_original_do_launcher) else AppStrings.get(R.string.bl_seu_layout),
                    false
                )
            }
        return presets + others
    }

    /** Layout atualmente escolhido (caminho do arquivo). */
    fun selectedPath(): String = AllSettings.defaultCtrl.getValue()

    fun select(entry: ControlLayoutEntry) {
        AllSettings.defaultCtrl.put(entry.path).save()
    }

    /** Lê um layout para mostrar na pré-visualização; `null` se o arquivo estiver ilegível. */
    fun load(context: Context, entry: ControlLayoutEntry): CustomControls? =
        runCatching { LayoutConverter.loadAndConvertIfNecessary(context, entry.path) }
            .onFailure { Logging.e(TAG, "Could not load ${entry.file.name}: ${it.message}") }
            .getOrNull()
}
