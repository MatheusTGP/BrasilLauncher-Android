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

package com.matheustgp.brasillauncher.worlds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.R
import kotlin.math.floor
import kotlin.math.min

/**
 * Mostra o mapa do mundo (um pixel por bloco): arrastar move, pinça e duplo toque dão zoom, a roda do mouse também.
 * Coordenadas da View = coordenadas de bloco * [scale] + deslocamento, então o desenho e os marcadores usam o mesmo sistema.
 * A imagem é desenhada sem suavização, para os blocos continuarem nítidos.
 */
class WorldMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var bitmap: Bitmap? = null
    private var minX = 0
    private var minZ = 0

    /** Pixels de tela por bloco. */
    private var scale = 2f
    private var tx = 0f
    private var ty = 0f

    private val bitmapPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val gridPaint = Paint().apply { color = 0x40FFFFFF; style = Paint.Style.STROKE }
    private val regionPaint = Paint().apply { color = 0x80FFFFFF.toInt(); style = Paint.Style.STROKE }
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt() }
    private val diamond = Path()
    private val density = resources.displayMetrics.density

    var showGrid = false
        set(value) { field = value; invalidate() }

    /** Posições de bloco (x, z) a marcar; `null` = sem marcador. */
    var player: Pair<Int, Int>? = null
        set(value) { field = value; invalidate() }
    var spawn: Pair<Int, Int>? = null
        set(value) { field = value; invalidate() }

    /** Avisa o centro da tela (em blocos) quando o usuário move ou dá zoom. */
    var onViewChanged: ((centerBlockX: Int, centerBlockZ: Int) -> Unit)? = null

    private var userMoved = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomAround(d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaleDetector.isInProgress) return false
            tx -= dx
            ty -= dy
            moved()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomAround(if (scale < MAX_SCALE / 2) 2f else 0.25f, e.x, e.y)
            return true
        }

        override fun onDown(e: MotionEvent) = true
    })

    init {
        setBackgroundColor(ContextCompat.getColor(context, R.color.map_background))
    }

    /** Troca a imagem. Na primeira vez centraliza na área; nas seguintes (mapa ainda carregando) mantém a posição do usuário. */
    fun setPixels(minBlockX: Int, minBlockZ: Int, width: Int, height: Int, pixels: IntArray) {
        var bmp = bitmap
        if (bmp == null || bmp.width != width || bmp.height != height) {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap = bmp
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        minX = minBlockX
        minZ = minBlockZ
        invalidate()
    }

    /** Esvazia o mapa (ao trocar de dimensão). */
    fun clear() {
        bitmap = null
        userMoved = false
        invalidate()
    }

    /** Leva o bloco ([blockX], [blockZ]) para o centro da tela. */
    fun centerOnBlock(blockX: Int, blockZ: Int) {
        if (width == 0) { post { centerOnBlock(blockX, blockZ) }; return }
        tx = width / 2f - (blockX + 0.5f) * scale
        ty = height / 2f - (blockZ + 0.5f) * scale
        userMoved = true
        notifyChanged()
        invalidate()
    }

    /** Ajusta o zoom para caber [blocksAcross] blocos no lado menor da tela e centraliza. */
    fun fitAround(blockX: Int, blockZ: Int, blocksAcross: Int) {
        if (width == 0) { post { fitAround(blockX, blockZ, blocksAcross) }; return }
        scale = (min(width, height).toFloat() / blocksAcross).coerceIn(MIN_SCALE, MAX_SCALE)
        centerOnBlock(blockX, blockZ)
    }

    private fun zoomAround(factor: Float, fx: Float, fy: Float) {
        val newScale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val f = newScale / scale
        tx = fx - (fx - tx) * f
        ty = fy - (fy - ty) * f
        scale = newScale
        moved()
    }

    private fun moved() {
        userMoved = true
        notifyChanged()
        invalidate()
    }

    private fun notifyChanged() {
        onViewChanged?.invoke(floor((width / 2f - tx) / scale).toInt(), floor((height / 2f - ty) / scale).toInt())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    /** Roda do mouse (emulador, tablet com mouse): zoom. */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (v != 0f) { zoomAround(if (v > 0) 1.25f else 0.8f, event.x, event.y); return true }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        canvas.save()
        canvas.translate(tx, ty)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, minX.toFloat(), minZ.toFloat(), bitmapPaint)
        if (showGrid && scale >= 1.2f) drawGrid(canvas)
        canvas.restore()
        spawn?.let { drawSpawn(canvas, it) }
        player?.let { drawPlayer(canvas, it) }
    }

    /** Linhas a cada 16 blocos (chunks); as de 512 (bordas de região) mais fortes. */
    private fun drawGrid(canvas: Canvas) {
        val left = -tx / scale
        val top = -ty / scale
        val right = (width - tx) / scale
        val bottom = (height - ty) / scale
        gridPaint.strokeWidth = 1f / scale
        regionPaint.strokeWidth = 2f / scale
        val x0 = floor(left / 16).toInt() * 16
        val z0 = floor(top / 16).toInt() * 16
        var x = x0
        while (x <= right) {
            canvas.drawLine(x.toFloat(), top, x.toFloat(), bottom, if (x % 512 == 0) regionPaint else gridPaint)
            x += 16
        }
        var z = z0
        while (z <= bottom) {
            canvas.drawLine(left, z.toFloat(), right, z.toFloat(), if (z % 512 == 0) regionPaint else gridPaint)
            z += 16
        }
    }

    private fun screenX(blockX: Int) = (blockX + 0.5f) * scale + tx
    private fun screenY(blockZ: Int) = (blockZ + 0.5f) * scale + ty

    private fun drawPlayer(canvas: Canvas, p: Pair<Int, Int>) {
        val x = screenX(p.first)
        val y = screenY(p.second)
        val r = 7f * density
        markerFill.color = 0xFFE53935.toInt()
        markerStroke.strokeWidth = 2f * density
        canvas.drawCircle(x, y, r, markerFill)
        canvas.drawCircle(x, y, r, markerStroke)
    }

    private fun drawSpawn(canvas: Canvas, p: Pair<Int, Int>) {
        val x = screenX(p.first)
        val y = screenY(p.second)
        val r = 8f * density
        diamond.reset()
        diamond.moveTo(x, y - r); diamond.lineTo(x + r, y); diamond.lineTo(x, y + r); diamond.lineTo(x - r, y); diamond.close()
        markerFill.color = 0xFFFFC107.toInt()
        markerStroke.strokeWidth = 2f * density
        canvas.drawPath(diamond, markerFill)
        canvas.drawPath(diamond, markerStroke)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        notifyChanged()
    }

    companion object {
        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 24f
    }
}
