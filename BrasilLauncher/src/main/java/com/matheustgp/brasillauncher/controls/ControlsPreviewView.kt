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

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.matheustgp.brasillauncher.setting.AllSettings
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.CustomControls

/**
 * Miniatura de um layout de controles: desenha, em escala reduzida, onde ficam os botões e joysticks
 * na tela do aparelho (as posições são calculadas com as mesmas expressões que o jogo usa).
 */
class ControlsPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private var shapes: List<Shape> = emptyList()
    private var screenWidth = 1f
    private var screenHeight = 1f

    /** Um botão já com posição e tamanho em pixels da tela real. */
    private class Shape(val rect: RectF, val data: ControlData, val round: Boolean)

    /** Mostra a miniatura do Toque Horizon (que não tem botões do Pojav) em vez de um layout. */
    private var horizon = false

    fun setHorizon() {
        horizon = true
        setLayout(null)
    }

    fun setLayout(controls: CustomControls?) {
        val metrics = Tools.currentDisplayMetrics
        screenWidth = metrics.widthPixels.toFloat().coerceAtLeast(1f)
        screenHeight = metrics.heightPixels.toFloat().coerceAtLeast(1f)
        if (controls != null) horizon = false
        shapes = controls?.let { collect(it) }.orEmpty()
        requestLayout() // a proporção da miniatura depende da tela
        invalidate()
    }

    private fun collect(controls: CustomControls): List<Shape> {
        val result = ArrayList<Shape>()
        val scale = AllSettings.buttonScale.getValue() / (controls.scaledAt.takeIf { it > 0 } ?: 100f)

        fun add(source: ControlData, round: Boolean) {
            runCatching {
                // Mesma conta do jogo: o tamanho (em pixels) passa pela escala dos botões antes de calcular a posição.
                // getWidth()/getHeight() já devolvem pixels.
                val widthPx = source.getWidth() * scale
                val heightPx = source.getHeight() * scale
                val data = ControlData(source).also {
                    it.setWidth(widthPx)
                    it.setHeight(heightPx)
                }
                val x = data.insertDynamicPos(data.dynamicX)
                val y = data.insertDynamicPos(data.dynamicY)
                result += Shape(RectF(x, y, x + widthPx, y + heightPx), data, round)
            }
        }
        controls.mControlDataList?.forEach { add(it, false) }
        controls.mJoystickDataList?.forEach { add(it, true) }
        controls.mDrawerDataList?.forEach { add(it.properties, false) }
        return result
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Mantém a proporção da tela do aparelho
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (width * screenHeight / screenWidth).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        if (horizon) {
            com.matheustgp.brasillauncher.horizontouch.HorizonTouch.drawPreview(context, canvas, width, height)
            return
        }
        val factor = width / screenWidth
        shapes.forEach { shape ->
            val r = RectF(shape.rect.left * factor, shape.rect.top * factor, shape.rect.right * factor, shape.rect.bottom * factor)
            val corner = if (shape.round) r.width() / 2f else minOf(r.width(), r.height()) * (shape.data.cornerRadius / 100f).coerceIn(0f, 0.5f)

            fill.color = (shape.data.bgColor and 0x00FFFFFF) or (0xB3 shl 24) // deixa visível mesmo com fundo bem transparente
            canvas.drawRoundRect(r, corner, corner, fill)
            stroke.color = shape.data.strokeColor
            stroke.strokeWidth = 1f
            canvas.drawRoundRect(r, corner, corner, stroke)

            val name = shape.data.name?.takeIf { it.isNotBlank() } ?: return@forEach
            label.color = 0xFFFFFFFF.toInt()
            label.textSize = (minOf(r.width(), r.height()) * 0.42f).coerceIn(5f, 28f)
            if (r.width() > label.textSize) {
                val text = name.take(if (r.width() > label.textSize * 3) 6 else 2)
                canvas.drawText(text, r.centerX(), r.centerY() + label.textSize * 0.35f, label)
            }
        }
    }
}
