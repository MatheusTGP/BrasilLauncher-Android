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

import android.view.ViewGroup
import com.matheustgp.brasillauncher.horizontouch.HorizonTouchView
import com.matheustgp.brasillauncher.setting.AllSettings
import net.kdt.pojavlaunch.customcontrols.ControlLayout

/**
 * Opacidade geral dos controles na tela (opção do menu do jogo, de 10 a 100%). Multiplica a opacidade de cada botão
 * do Pojav e a das peças do Toque Horizon, sem mudar o layout salvo. Nos editores os botões continuam com a
 * opacidade própria, para dar para achar e ajustar cada um.
 */
object ControlsOpacity {
    const val MIN = 10
    const val MAX = 100

    /** Fator atual (0.1 a 1), lido uma vez e trocado pelo slider: o Horizon consulta a cada quadro. */
    @JvmStatic
    var factor: Float = load() / 100f
        private set

    @JvmStatic
    fun load(): Int = AllSettings.controlsOpacity.getValue().coerceIn(MIN, MAX)

    /** Opacidade final de um botão com opacidade própria [opacity]. */
    @JvmStatic
    fun of(opacity: Float): Float = (opacity * factor).coerceIn(0f, 1f)

    /** Troca o fator ([percent] de 10 a 100) e aplica ao vivo nos controles de [layout]. */
    @JvmStatic
    fun set(layout: ControlLayout?, percent: Int) {
        factor = percent.coerceIn(MIN, MAX) / 100f
        if (layout == null) return
        if (!layout.modifiable) {
            for (button in layout.buttonChildren) button.controlView.alpha = of(button.properties.opacity)
        }
        for (i in 0 until layout.childCount) (layout.getChildAt(i) as? HorizonTouchView)?.invalidate()
        (layout.parent as? ViewGroup)?.let { p ->
            for (i in 0 until p.childCount) (p.getChildAt(i) as? HorizonTouchView)?.invalidate()
        }
    }
}
