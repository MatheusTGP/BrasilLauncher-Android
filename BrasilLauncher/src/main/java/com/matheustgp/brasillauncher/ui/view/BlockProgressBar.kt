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

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.floor

/** Barra de carregamento feita de blocos (a da splash): [progress] de 0 a 1 enche os blocos, da esquerda para a direita. */
class BlockProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint().apply { isAntiAlias = false }
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density

    var blocks = 10
    var progress = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    /** Enche a barra sozinha em [durationMs] (a splash curta de toda abertura). */
    fun fill(durationMs: Long) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { progress = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val gap = 4 * density
        val blockWidth = (width - gap * (blocks - 1)) / blocks
        val lit = floor(progress * blocks).toInt()
        for (i in 0 until blocks) {
            paint.color = when {
                i < lit - 1 -> FULL
                i == lit - 1 -> FRONT
                else -> EMPTY
            }
            val left = i * (blockWidth + gap)
            canvas.drawRect(left, 0f, left + blockWidth, height.toFloat(), paint)
        }
    }

    private companion object {
        const val FULL = 0xFF4FA83A.toInt()
        const val FRONT = 0xFF7BD05A.toInt()
        const val EMPTY = 0xFF2A2F2A.toInt()
    }
}
