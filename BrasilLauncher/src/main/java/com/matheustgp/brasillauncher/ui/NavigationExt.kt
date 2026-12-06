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

package com.matheustgp.brasillauncher.ui

import androidx.annotation.IdRes
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import androidx.navigation.NavGraph.Companion.findStartDestination

/**
 * Navega para um destino do menu lateral com as mesmas opções que o `NavigationView.setupWithNavController`
 * usa nos itens do menu (pop até o início salvando o estado, single top e restauração).
 *
 * Um `navigate()` simples empilharia o destino sobre a Home; ao tocar em "Início" no menu,
 * o Navigation restauraria essa pilha salva e voltaria para o destino em vez da Home.
 */
fun Fragment.navigateToTopLevel(@IdRes destinationId: Int) {
    val navController = findNavController()
    navController.navigate(destinationId, null, navOptions {
        launchSingleTop = true
        restoreState = true
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
        }
    })
}
