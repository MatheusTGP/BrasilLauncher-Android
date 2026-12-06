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

package com.matheustgp.brasillauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/**
 * O cenário padrão da Home, desenhado aqui mesmo em pixel art (nada de arquivo de imagem): céu, sol, nuvens, colinas e
 * árvores de bloco. O chão por cima dele é o [HomeGroundView].
 */
internal object HomeScenery {
    private const val W = 200
    private const val H = 90
    /** Parte do dia: igual às saudações da Home (manhã 5–11, tarde 12–17, noite o resto). */
    enum class Period { MORNING, AFTERNOON, NIGHT;
        /** Filtro de cor que o chão usa para combinar com o céu (null = sem mudança). */
        val groundTint: Int? get() = when (this) { MORNING -> null; AFTERNOON -> 0xFFFFD8B0.toInt(); NIGHT -> 0xFF5C6A9A.toInt() }
    }

    fun period(hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) =
        when (hour) { in 5..11 -> Period.MORNING; in 12..17 -> Period.AFTERNOON; else -> Period.NIGHT }

    private val cached = HashMap<Period, Bitmap>()

    /** A imagem do fundo da parte do dia (200x90; ao ampliar, use filtro desligado para os pixels ficarem nítidos). */
    fun background(period: Period = period()): Bitmap = cached.getOrPut(period) { draw(period) }

    private fun draw(period: Period): Bitmap {
        val night = period == Period.NIGHT
        val noon = period == Period.AFTERNOON
        val skyTop = when (period) { Period.MORNING -> 0xFF4C98E6; Period.AFTERNOON -> 0xFF4F6FB8; Period.NIGHT -> 0xFF050B24 }.toInt()
        val skyLow = when (period) { Period.MORNING -> 0xFFC6E4F8; Period.AFTERNOON -> 0xFFFFA860; Period.NIGHT -> 0xFF1D2E5C }.toInt()
        val cloud = when (period) { Period.MORNING -> 0xFFFFFFFF; Period.AFTERNOON -> 0xFFFFD6B4; Period.NIGHT -> 0xFF2C3B69 }.toInt()
        val cloudLow = when (period) { Period.MORNING -> 0xFFE4EFF9; Period.AFTERNOON -> 0xFFE89E78; Period.NIGHT -> 0xFF202D55 }.toInt()
        val farHill = when (period) { Period.MORNING -> 0xFF86B8A8; Period.AFTERNOON -> 0xFF9C8794; Period.NIGHT -> 0xFF1B3047 }.toInt()
        val nearHill = when (period) { Period.MORNING -> 0xFF5FA23A; Period.AFTERNOON -> 0xFF4F8A36; Period.NIGHT -> 0xFF1D4A2B }.toInt()
        val nearEdge = when (period) { Period.MORNING -> 0xFF7BC453; Period.AFTERNOON -> 0xFF8DAA48; Period.NIGHT -> 0xFF2C6A3C }.toInt()
        val leaf = when (period) { Period.MORNING -> 0xFF2F7D32; Period.AFTERNOON -> 0xFF2C6A2C; Period.NIGHT -> 0xFF123D1C }.toInt()
        val leafTop = when (period) { Period.MORNING -> 0xFF3C9440; Period.AFTERNOON -> 0xFF3B7C37; Period.NIGHT -> 0xFF1B5128 }.toInt()
        val leafLow = when (period) { Period.MORNING -> 0xFF256A29; Period.AFTERNOON -> 0xFF205A24; Period.NIGHT -> 0xFF0C2E14 }.toInt()
        val trunk = if (night) 0xFF3A2A18.toInt() else 0xFF6B4A2B.toInt()

        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint().apply { isAntiAlias = false; isFilterBitmap = false }
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) { p.color = color; c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), p) }

        // céu em faixas (cada faixa 3 pixels de altura): cor do alto até a do horizonte
        for (y in 0 until H step 3) rect(0, y, W, 3, blend(skyTop, skyLow, (y / 70f).coerceIn(0f, 1f)))

        val rnd = Random(11)
        if (night) {
            repeat(46) { rect(rnd.nextInt(W), rnd.nextInt(52), 1, 1, if (rnd.nextInt(4) == 0) 0xFFFFFFFF.toInt() else 0xFFA9B4D8.toInt()) }
        } else if (noon) {
            // sol grande e baixo, perto do horizonte
            rect(140, 40, 17, 17, 0xFFFFD27A.toInt()); rect(137, 43, 23, 11, 0xFFFFD27A.toInt()); rect(143, 37, 11, 23, 0xFFFFD27A.toInt())
            rect(143, 43, 11, 11, 0xFFFFEBB0.toInt())
        } else {
            rect(148, 10, 9, 9, 0xFFFFE680.toInt()); rect(150, 8, 5, 13, 0xFFFFE680.toInt()); rect(146, 12, 13, 5, 0xFFFFE680.toInt())
        }

        repeat(7) {
            val x = rnd.nextInt(-10, W - 20); val y = rnd.nextInt(6, 38); val w = rnd.nextInt(18, 34)
            rect(x, y, w, 4, cloud); rect(x + 4, y - 3, w - 10, 3, cloud); rect(x + 2, y + 4, w - 4, 2, cloudLow)
        }
        if (night) { // a lua vai por cima das nuvens e longe dos botões do canto
            rect(118, 12, 9, 9, 0xFFE9ECF5.toInt()); rect(116, 14, 13, 5, 0xFFE9ECF5.toInt()); rect(120, 10, 5, 13, 0xFFE9ECF5.toInt())
            rect(122, 15, 2, 2, 0xFFC4C9DC.toInt()); rect(120, 18, 2, 2, 0xFFC4C9DC.toInt())
        }
        // colinas ao longe e perto
        for (x in 0 until W) {
            val far = (60 + 6 * sin(x * 0.045) + 4 * sin(x * 0.13 + 2)).toInt()
            rect(x, far, 1, H - far, farHill)
            val near = (69 + 5 * sin(x * 0.04 + 1) + 3 * sin(x * 0.11)).toInt()
            rect(x, near, 1, H - near, nearHill)
            rect(x, near, 1, 1, nearEdge)
        }
        // árvores de bloco sobre a colina da frente
        for (x in intArrayOf(14, 47, 96, 128, 176)) {
            val ground = (69 + 5 * sin((x + 3) * 0.04 + 1) + 3 * sin((x + 3) * 0.11)).toInt()
            val tall = if (x % 2 == 0) 7 else 5
            rect(x + 3, ground - tall, 2, tall + 1, trunk)
            rect(x - 1, ground - tall - 7, 10, 7, leaf)
            rect(x + 1, ground - tall - 10, 6, 3, leafTop)
            rect(x - 1, ground - tall - 3, 10, 1, leafLow)
        }
        return b
    }

    private fun blend(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )

    private fun noisy(base: Int, rnd: Random, spread: Int): Int {
        val d = rnd.nextInt(-spread, spread + 1)
        return Color.rgb((Color.red(base) + d).coerceIn(0, 255), (Color.green(base) + d).coerceIn(0, 255), (Color.blue(base) + d).coerceIn(0, 255))
    }

    fun grassTop(): Bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { b ->
        val rnd = Random(3)
        for (y in 0 until 16) for (x in 0 until 16) b.setPixel(x, y, noisy(0xFF5FA23A.toInt(), rnd, 14))
    }

    fun dirt(): Bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { b ->
        val rnd = Random(5)
        for (y in 0 until 16) for (x in 0 until 16) b.setPixel(x, y, noisy(if (rnd.nextInt(10) == 0) 0xFF6B4A30.toInt() else 0xFF8A6342.toInt(), rnd, 10))
    }

    /** Terra com a franja de grama no alto (3 a 5 pixels, irregular). */
    fun grassSide(): Bitmap = dirt().copy(Bitmap.Config.ARGB_8888, true).also { b ->
        val rnd = Random(9)
        for (x in 0 until 16) for (y in 0 until 3 + rnd.nextInt(3)) b.setPixel(x, y, noisy(0xFF5FA23A.toInt(), rnd, 14))
    }
}

/**
 * O chão da Home, de ponta a ponta da largura: uma faixa de grama vista de cima (onde o boneco pisa), uma fileira de blocos
 * de grama e terra por baixo. Os cartões e o botão Jogar ficam em cima dele.
 */
internal class HomeGroundView(context: Context) : View(context) {
    private val top = HomeScenery.grassTop()
    private val side = HomeScenery.grassSide()
    private val dirt = HomeScenery.dirt()
    private val paint = Paint().apply {
        isAntiAlias = false; isFilterBitmap = false
        // o chão escurece/esquenta junto com o céu (tarde alaranjada, noite azulada)
        HomeScenery.period().groundTint?.let { colorFilter = android.graphics.PorterDuffColorFilter(it, android.graphics.PorterDuff.Mode.MULTIPLY) }
    }
    private val shade = Paint()
    private val src = Rect(0, 0, 16, 16)
    private val dst = Rect()

    override fun onDraw(canvas: Canvas) {
        val w = width; val h = height
        val tile = (h / 3.2f).toInt().coerceAtLeast(8)
        val topBand = (tile * 0.45f).toInt()
        var x = 0
        while (x < w) {
            dst.set(x, 0, x + tile, topBand); canvas.drawBitmap(top, src, dst, paint)
            var y = topBand; var row = 0
            while (y < h) {
                dst.set(x, y, x + tile, y + tile); canvas.drawBitmap(if (row == 0) side else dirt, src, dst, paint)
                y += tile; row++
            }
            x += tile
        }
        // escurece de leve a parte de baixo: os cartões continuam legíveis sobre a terra
        shade.shader = LinearGradient(0f, topBand.toFloat(), 0f, h.toFloat(), 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, topBand.toFloat(), w.toFloat(), h.toFloat(), shade)
    }
}
