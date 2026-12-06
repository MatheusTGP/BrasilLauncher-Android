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

package com.matheustgp.brasillauncher.ui.view

import android.view.View
import android.view.ViewGroup
import com.matheustgp.brasillauncher.setting.AllSettings

/**
 * Opacidade dos popups do jogo (menu e gaveta de arquivos). Só o FUNDO fica transparente: textos e ícones continuam
 * nítidos. Vale para toda view marcada com `android:tag="popup_bg"`; o valor (30 a 100) é o da opção "Opacidade dos popups".
 */
object PopupOpacity {
    const val TAG = "popup_bg"
    const val MIN = 30
    const val MAX = 100

    @JvmStatic
    fun current(): Int = AllSettings.gamePopupOpacity.getValue().coerceIn(MIN, MAX)

    /** Aplica a opacidade (padrão: a salva) em [root] e em tudo dentro dele marcado com [TAG]. */
    @JvmStatic
    @JvmOverloads
    fun apply(root: View, percent: Int = current()) {
        val alpha = (percent.coerceIn(MIN, MAX) * 255 / 100)
        applyTo(root, alpha)
    }

    private fun applyTo(view: View, alpha: Int) {
        if (view.tag == TAG) view.background?.mutate()?.alpha = alpha
        if (view is ViewGroup) for (i in 0 until view.childCount) applyTo(view.getChildAt(i), alpha)
    }
}
