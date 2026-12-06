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

import java.util.Random

/**
 * Ordem das dicas da tela de carregamento: embaralha todas e mostra uma de cada vez; só repete depois de mostrar todas, e
 * a primeira de uma nova rodada nunca é igual à última da anterior (nada de a mesma dica duas vezes seguidas).
 * Matemática pura (sem Android) para poder ser testada na JVM.
 */
class TipRotation(private val count: Int, private val random: Random = Random()) {
    private var order = IntArray(0)
    private var position = 0
    private var last = -1

    init {
        require(count > 0) { "precisa de pelo menos uma dica" }
    }

    /** Índice (0 até count-1) da próxima dica. */
    fun next(): Int {
        if (position >= order.size) reshuffle()
        last = order[position++]
        return last
    }

    private fun reshuffle() {
        order = IntArray(count) { it }
        for (i in count - 1 downTo 1) { // Fisher–Yates
            val j = random.nextInt(i + 1)
            val t = order[i]; order[i] = order[j]; order[j] = t
        }
        // O fim da rodada anterior não pode ser o começo da nova
        if (count > 1 && order[0] == last) {
            val t = order[0]; order[0] = order[count - 1]; order[count - 1] = t
        }
        position = 0
    }
}
