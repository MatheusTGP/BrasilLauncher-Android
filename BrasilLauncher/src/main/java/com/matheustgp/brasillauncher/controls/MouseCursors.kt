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

import android.graphics.Bitmap
import android.graphics.Color
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set

/**
 * Cursores prontos que vêm com o launcher. São desenhados em "pixel art" (grade pequena ampliada sem suavização)
 * e gravados como PNG na pasta de cursores, onde aparecem no seletor como qualquer cursor importado.
 * O ponto que clica é o canto superior esquerdo da imagem, por isso todos têm a ponta nesse canto.
 */
object MouseCursors {
    private const val SCALE = 4

    private class Cursor(val fileName: String, val grid: Array<IntArray>)

    /** Cria os PNGs que ainda não existem (nunca sobrescreve: o usuário pode ter trocado a imagem). */
    fun ensureDefaults() {
        val folder = File(PathManager.DIR_CUSTOM_MOUSE).also { if (!it.exists()) it.mkdirs() }
        cursors().forEach { cursor ->
            val file = File(folder, cursor.fileName)
            if (file.exists()) return@forEach
            runCatching { file.outputStream().use { render(cursor.grid).compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
    }

    private fun cursors() = listOf(
        Cursor("Preto.png", arrow { _, _ -> 0xFF111111.toInt() }.outlined(0xFFFFFFFF.toInt())),
        Cursor("Branco.png", arrow { _, _ -> 0xFFFFFFFF.toInt() }.outlined(0xFF111111.toInt())),
        Cursor("Arco-iris.png", arrow { x, y -> Color.HSVToColor(floatArrayOf(((x * 14 + y * 22) % 360).toFloat(), 0.85f, 1f)) }
            .outlined(0xFF1B1B1B.toInt())),
        // Bloco de grama: faixa verde em cima e terra embaixo
        Cursor("Minecraft.png", arrow { _, y -> if (y < 4) 0xFF5DA130.toInt() else if (y < 8) 0xFF7A5230.toInt() else 0xFF8B8B8B.toInt() }
            .outlined(0xFF2B1D10.toInt())),
        Cursor("Espada-de-diamante.png", sword())
    )

    // Forma da seta: '#' = preenchimento. Largura 11, altura 16, ponta no canto superior esquerdo.
    private val ARROW = arrayOf(
        "#..........",
        "##.........",
        "###........",
        "####.......",
        "#####......",
        "######.....",
        "#######....",
        "########...",
        "#########..",
        "##########.",
        "######.....",
        "###.##.....",
        "##..###....",
        "#...###....",
        ".....###...",
        ".....###..."
    )

    /** Seta colorida pela função [color] (x, y da célula). Deixa 1 célula de folga para o contorno. */
    private fun arrow(color: (Int, Int) -> Int): Array<IntArray> {
        val grid = Array(ARROW.size + 2) { IntArray(ARROW[0].length + 2) }
        ARROW.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') grid[y + 1][x + 1] = color(x, y) } }
        return grid
    }

    /** Contorno de 1 célula em volta das células pintadas (8 vizinhas). */
    private fun Array<IntArray>.outlined(outline: Int): Array<IntArray> {
        val h = size
        val w = this[0].size
        val result = Array(h) { y -> this[y].copyOf() }
        for (y in 0 until h) for (x in 0 until w) {
            if (this[y][x] != 0) continue
            val touches = (-1..1).any { dy -> (-1..1).any { dx -> this.getOrNull(y + dy)?.getOrNull(x + dx)?.let { it != 0 } == true } }
            if (touches) result[y][x] = outline
        }
        return result
    }

    /** Espada de diamante na diagonal, com a ponta no canto superior esquerdo. */
    private fun sword(): Array<IntArray> {
        val size = 19
        val grid = Array(size) { IntArray(size) }
        val bladeLight = 0xFF4AEDD9.toInt()
        val bladeDark = 0xFF1FA6A0.toInt()
        val guard = 0xFFC9A227.toInt()
        val handle = 0xFF7B4A1E.toInt()
        fun put(x: Int, y: Int, color: Int) { if (x in 0 until size && y in 0 until size) grid[y][x] = color }

        for (i in 1..10) {
            put(i, i, bladeLight)
            put(i + 1, i, bladeDark)
            put(i, i + 1, bladeLight)
        }
        for (k in -3..3) put(12 + k, 12 - k, guard) // guarda cruzada
        for (k in -3..3) put(13 + k, 13 - k, guard)
        put(14, 14, handle); put(15, 15, handle); put(16, 16, handle)
        put(15, 14, handle); put(14, 15, handle)
        put(17, 17, guard) // pomo
        return grid.outlined(0xFF0B2B2A.toInt())
    }

    private fun render(grid: Array<IntArray>): Bitmap {
        val bitmap = createBitmap(grid[0].size * SCALE, grid.size * SCALE)
        for (y in grid.indices) for (x in grid[y].indices) {
            val color = grid[y][x]
            if (color == 0) continue
            for (dy in 0 until SCALE) for (dx in 0 until SCALE) bitmap[x * SCALE + dx, y * SCALE + dy] = color
        }
        return bitmap
    }
}
