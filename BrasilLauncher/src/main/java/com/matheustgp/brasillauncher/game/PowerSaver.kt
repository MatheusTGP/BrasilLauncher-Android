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

import com.matheustgp.brasillauncher.feature.MCOptions
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.setting.AllSettings
import java.io.File
import java.util.Properties

/**
 * Modo economia: o jogo esquenta menos e gasta menos bateria. Quando ligado:
 *  - a resolução de renderização fica limitada a [MAX_RATIO]% (menos pixels para a GPU desenhar);
 *  - o limite de FPS do Minecraft (maxFps) vai para o valor escolhido, e a distância de renderização fica em no máximo
 *    [MAX_RENDER_DISTANCE] (só diminui, nunca aumenta);
 *  - a afinidade com núcleos grandes e o desempenho sustentado são ignorados (os dois esquentam mais).
 *
 * Os dois ajustes do options.txt são gravados na instância; os valores de antes ficam num arquivo de backup dentro da pasta
 * do jogo e voltam quando o modo é desligado.
 */
object PowerSaver {
    private const val TAG = "PowerSaver"
    const val MAX_RATIO = 70
    const val MAX_RENDER_DISTANCE = 8
    private const val BACKUP_FILE = ".brasillauncher_powersaver"
    private val KEYS = listOf("maxFps", "renderDistance")

    @JvmStatic
    fun enabled(): Boolean = AllSettings.powerSaver.getValue()

    /** Escala de resolução em uso (em %): a configurada, ou no máximo [MAX_RATIO] com o modo economia. */
    @JvmStatic
    fun ratio(): Int {
        val configured = AllSettings.resolutionRatio.getValue()
        return if (enabled()) minOf(configured, MAX_RATIO) else configured
    }

    @JvmStatic
    fun fpsLimit(): Int = AllSettings.powerSaverFps.getValue().toIntOrNull()?.coerceIn(20, 120) ?: 45

    /**
     * Aplica (ou desfaz) os limites no options.txt carregado em [MCOptions]. Chamar antes de o [MCOptions.save] do início do jogo.
     * @param gameDir pasta do jogo da instância
     */
    @JvmStatic
    fun applyToOptions(gameDir: File) {
        val backup = File(gameDir, BACKUP_FILE)
        runCatching {
            if (enabled()) {
                saveBackupIfMissing(backup)
                capFps()
                capRenderDistance()
                Logging.i(TAG, "Power saver on: maxFps<=${fpsLimit()}, renderDistance<=$MAX_RENDER_DISTANCE, resolution<=$MAX_RATIO%")
            } else if (backup.isFile) {
                restore(backup)
                backup.delete()
                Logging.i(TAG, "Power saver off: options restored")
            }
        }.onFailure { Logging.w(TAG, "Could not apply power saver: ${it.message}") }
    }

    private fun saveBackupIfMissing(backup: File) {
        if (backup.exists()) return
        val props = Properties()
        KEYS.forEach { key -> MCOptions.get(key)?.let { props.setProperty(key, it) } }
        backup.outputStream().use { props.store(it, "Valores do options.txt antes do modo economia") }
    }

    private fun restore(backup: File) {
        val props = Properties().apply { backup.inputStream().use { load(it) } }
        KEYS.forEach { key -> props.getProperty(key)?.let { MCOptions.set(key, it) } }
    }

    private fun capFps() {
        val limit = fpsLimit()
        val current = MCOptions.get("maxFps")?.toIntOrNull() ?: Int.MAX_VALUE
        if (current > limit) MCOptions.set("maxFps", limit.toString())
    }

    private fun capRenderDistance() {
        val current = MCOptions.get("renderDistance")?.toIntOrNull() ?: return
        if (current > MAX_RENDER_DISTANCE) MCOptions.set("renderDistance", MAX_RENDER_DISTANCE.toString())
    }
}
