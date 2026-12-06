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

import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.setting.AllStaticSettings

/**
 * Resolução personalizada da janela do jogo (experimental). O jogo renderiza em LxA e essa janela fica centralizada
 * na tela, com o resto preto. Só vale quando a opção está ligada; desligada, nada aqui altera o comportamento normal
 * (os valores de [AllStaticSettings] ficam nos padrões: a janela ocupa a tela toda).
 */
object CustomResolution {
    private const val MIN_WIDTH = 320
    private const val MIN_HEIGHT = 240
    private const val MAX_SIDE = 7680

    /** "1280x720" (aceita também `x`, `X`, `×` ou `*` entre os números); `null` se o texto não é uma resolução. */
    @JvmStatic
    fun parse(text: String?): Pair<Int, Int>? {
        val match = Regex("""^\s*(\d{3,5})\s*[xX×*]\s*(\d{3,5})\s*$""").find(text.orEmpty()) ?: return null
        val width = even(match.groupValues[1].toInt().coerceIn(MIN_WIDTH, MAX_SIDE))
        val height = even(match.groupValues[2].toInt().coerceIn(MIN_HEIGHT, MAX_SIDE))
        return width to height
    }

    private fun even(value: Int) = if (value % 2 != 0) value - 1 else value

    /** A opção está ligada e tem uma resolução válida? */
    @JvmStatic
    fun isEnabled(): Boolean = AllSettings.customResolutionEnabled.getValue() && parse(AllSettings.customResolution.getValue()) != null

    /** Janela personalizada ativa nesta partida (decidida em [prepare]). */
    @JvmStatic
    fun isActive(): Boolean = AllStaticSettings.customWindow

    /**
     * Calcula, para a tela de [screenWidth]x[screenHeight] pixels, o tamanho e a posição da janela do jogo.
     * A janela aparece no tamanho real (1:1) quando cabe; se for maior que a tela, é reduzida mantendo a proporção.
     * Chamar no início do jogo, antes de a superfície ser criada.
     */
    @JvmStatic
    fun prepare(screenWidth: Int, screenHeight: Int) {
        val resolution = if (AllSettings.customResolutionEnabled.getValue()) parse(AllSettings.customResolution.getValue()) else null
        if (resolution == null || screenWidth < 1 || screenHeight < 1) {
            reset()
            return
        }
        val (width, height) = resolution
        val shrink = minOf(1f, screenWidth.toFloat() / width, screenHeight.toFloat() / height)
        val viewWidth = (width * shrink).toInt().coerceAtLeast(1)
        val viewHeight = (height * shrink).toInt().coerceAtLeast(1)

        AllStaticSettings.customWindow = true
        AllStaticSettings.customWidth = width
        AllStaticSettings.customHeight = height
        AllStaticSettings.windowViewWidth = viewWidth
        AllStaticSettings.windowViewHeight = viewHeight
        AllStaticSettings.windowLeft = (screenWidth - viewWidth) / 2
        AllStaticSettings.windowTop = (screenHeight - viewHeight) / 2
        // Pixels do jogo por pixel da tela: a entrada (toque) usa isto para virar coordenada do jogo
        AllStaticSettings.scaleFactor = width.toFloat() / viewWidth
    }

    /** Volta tudo ao normal (janela do tamanho da tela, escala vinda da configuração de resolução). */
    @JvmStatic
    fun reset() {
        AllStaticSettings.customWindow = false
        AllStaticSettings.windowLeft = 0
        AllStaticSettings.windowTop = 0
        AllStaticSettings.scaleFactor = PowerSaver.ratio() / 100f
    }
}
