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

package com.matheustgp.brasillauncher.utils

import android.content.Context
import androidx.annotation.StringRes
import com.matheustgp.brasillauncher.context.ContextExecutor

/**
 * Acesso a textos traduzidos (strings.xml) de qualquer lugar, inclusive de objetos e classes sem [Context]
 * (mensagens de erro, nomes exibidos em listas, etc.). Usa o contexto da aplicação, que acompanha o idioma do sistema
 * (e o idioma por aplicativo do Android 13+).
 *
 * Onde já existe um Context/Fragment, prefira `getString(R.string.x)`.
 */
object AppStrings {
    @JvmStatic
    fun get(@StringRes id: Int, vararg args: Any?): String {
        val context: Context = ContextExecutor.getApplication()
        return if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
    }
}
