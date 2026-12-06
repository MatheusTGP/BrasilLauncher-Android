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

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * Desenhos em "pixels" de verdade (quadradinhos nítidos, como no jogo) para as telas vazias. Cada desenho é uma grade de
 * letras; a letra aponta uma cor da paleta e o ponto é transparente.
 */
class PixelArt(private val rows: List<String>, private val palette: Map<Char, Int>) : Drawable() {
    private val paint = Paint().apply { isAntiAlias = false }
    private val cols = rows.maxOf { it.length }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val cell = minOf(b.width() / cols, b.height() / rows.size).coerceAtLeast(1)
        val left = b.left + (b.width() - cell * cols) / 2
        val top = b.top + (b.height() - cell * rows.size) / 2
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                val color = palette[c] ?: return@forEachIndexed
                paint.color = color
                canvas.drawRect(
                    (left + x * cell).toFloat(), (top + y * cell).toFloat(),
                    (left + (x + 1) * cell).toFloat(), (top + (y + 1) * cell).toFloat(), paint
                )
            }
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** A cabeça do Steve, de frente. */
        fun steve() = PixelArt(
            listOf(
                "KKKKKKKK",
                "KKKKKKKK",
                "KSSKKSSK",
                "SSSSSSSS",
                "WBSSSSBW",
                "SSSNNSSS",
                "SSMMMMSS",
                "SSMSSMSS"
            ),
            mapOf('K' to 0xFF3B2A1C.toInt(), 'S' to 0xFFC4906E.toInt(), 'W' to 0xFFFFFFFF.toInt(),
                'B' to 0xFF3A4DB0.toInt(), 'N' to 0xFFA56A4B.toInt(), 'M' to 0xFF6E4430.toInt())
        )

        /** Um bloco de grama visto de frente. */
        fun grassBlock() = PixelArt(
            listOf(
                "GGGGGGGG",
                "GgGGGgGG",
                "DGDDGDDG",
                "DDDdDDDD",
                "DdDDDDdD",
                "DDDDdDDD",
                "DDdDDDDD",
                "DDDDDdDD"
            ),
            mapOf('G' to 0xFF5DAA3A.toInt(), 'g' to 0xFF4A9030.toInt(), 'D' to 0xFF8B5A35.toInt(), 'd' to 0xFF6E4527.toInt())
        )

        /** As barrinhas de conexão da lista de servidores do jogo, com só a primeira (vermelha) acesa. */
        fun noSignal(): PixelArt {
            val bars = listOf(3, 5, 7, 9, 11)
            val rows = (0 until 11).map { y ->
                buildString {
                    bars.forEachIndexed { i, h ->
                        val lit = y >= 11 - h
                        val c = if (!lit) '.' else if (i == 0) 'R' else 'X'
                        append(c).append(c)
                        if (i < bars.lastIndex) append('.')
                    }
                }
            }
            return PixelArt(rows, mapOf('R' to 0xFFE0443A.toInt(), 'X' to 0xFF4A4F4C.toInt()))
        }
    }
}
