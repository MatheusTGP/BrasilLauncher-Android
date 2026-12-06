/*
 * SkinStudio - Minecraft: Java Edition skin editor library (pixel editing, undo, 3D player model)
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

package com.matheustgp.skinstudio.skin

import com.matheustgp.skinstudio.skin.BodyPart
import com.matheustgp.skinstudio.skin.BoxFace
import com.matheustgp.skinstudio.skin.Skin
import com.matheustgp.skinstudio.skin.SkinLayer
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinModel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Cores ARGB (um Int: 0xAARRGGBB) e conversões para escolher cor por matiz, saturação e brilho. */
object Colors {
    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    fun alpha(c: Int) = c ushr 24
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** [h] em graus (0..360), [s] e [v] em 0..1. */
    fun fromHsv(h: Float, s: Float, v: Float, a: Int = 255): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val c = v * s
        val x = c * (1 - abs((hh / 60f) % 2 - 1))
        val m = v - c
        val (r, g, b) = when {
            hh < 60 -> Triple(c, x, 0f); hh < 120 -> Triple(x, c, 0f); hh < 180 -> Triple(0f, c, x)
            hh < 240 -> Triple(0f, x, c); hh < 300 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return argb(a, ((r + m) * 255f).roundToInt(), ((g + m) * 255f).roundToInt(), ((b + m) * 255f).roundToInt())
    }

    /** [h (graus), s, v]. */
    fun toHsv(c: Int): FloatArray {
        val r = red(c) / 255f; val g = green(c) / 255f; val b = blue(c) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, if (mx == 0f) 0f else d / mx, mx)
    }

    /** Escurece ([factor] < 1) ou clareia ([factor] > 1) uma cor, mantendo o alpha. */
    fun shade(c: Int, factor: Float): Int =
        argb(alpha(c), (red(c) * factor).roundToInt(), (green(c) * factor).roundToInt(), (blue(c) * factor).roundToInt())

    /** Cores para começar: pele, cabelo, roupas, e os tons do jogo. */
    val PALETTE: IntArray = intArrayOf(
        0xFF000000.toInt(), 0xFF3C3C3C.toInt(), 0xFF7F7F7F.toInt(), 0xFFFFFFFF.toInt(),
        0xFFB87E5A.toInt(), 0xFFE0AC84.toInt(), 0xFF8A5A3C.toInt(), 0xFF4B2E1E.toInt(),
        0xFFB02E26.toInt(), 0xFFF9801D.toInt(), 0xFFFED83D.toInt(), 0xFF80C71F.toInt(),
        0xFF5E7C16.toInt(), 0xFF169C9C.toInt(), 0xFF3AB3DA.toInt(), 0xFF3C44AA.toInt(),
        0xFF8932B8.toInt(), 0xFFC74EBD.toInt(), 0xFFF38BAA.toInt(), 0xFF835432.toInt()
    )
}

/** Skins para começar: em branco, ou um guia colorido que mostra onde cada parte do corpo fica na textura. */
object SkinTemplates {
    fun blank(model: SkinModel = SkinModel.CLASSIC) = Skin.blank(model)

    /**
     * Cada parte do corpo numa cor (cabeça, tronco, braços e pernas) e cada face num tom (em cima mais claro, embaixo mais
     * escuro): serve para entender o mapa da textura antes de pintar. Não é a skin de ninguém, só cores.
     */
    fun guide(model: SkinModel = SkinModel.CLASSIC): Skin {
        val skin = Skin.blank(model)
        val colors = mapOf(
            BodyPart.HEAD to 0xFFD9A066.toInt(), BodyPart.BODY to 0xFF5B8DEF.toInt(),
            BodyPart.RIGHT_ARM to 0xFFE06C75.toInt(), BodyPart.LEFT_ARM to 0xFF98C379.toInt(),
            BodyPart.RIGHT_LEG to 0xFF9B7BD6.toInt(), BodyPart.LEFT_LEG to 0xFF56B6C2.toInt()
        )
        val tone = mapOf(
            BoxFace.TOP to 1.2f, BoxFace.FRONT to 1.0f, BoxFace.RIGHT to 0.92f,
            BoxFace.LEFT to 0.92f, BoxFace.BACK to 0.82f, BoxFace.BOTTOM to 0.68f
        )
        for (box in SkinLayout.boxes(model)) {
            if (box.layer != SkinLayer.BASE) continue
            for (face in BoxFace.values()) {
                val r = box.face(face)
                val c = Colors.shade(colors.getValue(box.part), tone.getValue(face))
                for (y in r.y until r.y + r.h) for (x in r.x until r.x + r.w) skin[x, y] = c
            }
        }
        return skin
    }
}
