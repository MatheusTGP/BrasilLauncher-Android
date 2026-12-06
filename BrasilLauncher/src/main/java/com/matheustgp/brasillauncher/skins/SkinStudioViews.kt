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

package com.matheustgp.brasillauncher.skins

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.meshviewer.GlMesh
import com.matheustgp.meshviewer.MeshScene
import com.matheustgp.skinstudio.skin.Colors
import com.matheustgp.skinstudio.skin.ImageCodec
import com.matheustgp.skinstudio.skin.PixelImage
import com.matheustgp.skinstudio.mesh.PartMesh
import com.matheustgp.skinstudio.mesh.PlayerMeshBuilder
import com.matheustgp.skinstudio.skin.BodyPart
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinModel
import java.io.ByteArrayOutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** PNG no Android: o SkinStudio só pede "decodifique/codifique isto" e quem faz é o Bitmap. */
object AndroidSkinCodec : ImageCodec {
    override fun decode(bytes: ByteArray): PixelImage? {
        val opts = android.graphics.BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = false }
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val image = PixelImage(bmp.width, bmp.height, px)
        bmp.recycle()
        return image
    }

    override fun encode(image: PixelImage): ByteArray {
        val bmp = Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { bmp.recycle() }
    }
}

/** O boneco 3D em malhas do MeshViewer, uma por caixa, todas com o Bitmap da skin (trocar a skin é só atualizar o Bitmap). */
class PlayerScene(model: SkinModel, bitmap: Bitmap) {
    class Item(val part: PartMesh, val mesh: GlMesh)

    val items: List<Item>
    val scene: MeshScene

    init {
        val mesh = PlayerMeshBuilder.build(model)
        val movable = setOf(BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG)
        items = mesh.parts.map { p ->
            // A camada de baixo mostra um cinza onde a skin ainda é transparente: sem isso uma skin nova é invisível e não dá para pintar
            // (um cinza diferente por parte, para dar para ver onde acaba o braço e começa o tronco)
            val backdrop = if (p.layer == com.matheustgp.skinstudio.skin.SkinLayer.BASE) when (p.part) {
                BodyPart.HEAD -> 0xFFB4B4C0.toInt()
                BodyPart.BODY -> 0xFF8E8E9A.toInt()
                BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM -> 0xFFA2A2AE.toInt()
                else -> 0xFF7A7A86.toInt()
            } else 0
            Item(p, GlMesh(p.positions, p.normals, p.uvs, p.indices, bitmap, Color.WHITE, true, if (p.part in movable) mesh.pivots[p.part] else null, backdrop))
        }
        scene = MeshScene.of(items.map { it.mesh })
    }
}

/**
 * A textura 64x64 da skin em 2D: quadriculado por baixo (para ver o que é transparente), pixels nítidos, grade quando o zoom
 * deixa, guia das faces do corpo (opcional), pinça para zoom e dois dedos para mover. Um dedo pinta (quem recebe decide o quê).
 */
class SkinCanvasView(context: Context) : View(context) {
    fun interface PixelListener { fun onPixel(action: Int, x: Int, y: Int) }

    var bitmap: Bitmap? = null
    var listener: PixelListener? = null
    var model: SkinModel = SkinModel.CLASSIC
    var showGuide: Boolean = false
        set(value) { field = value; invalidate() }

    private var scale = 8f
    private var offX = 0f
    private var offY = 0f
    private var fitted = false
    private var painting = false
    private var lastCx = 0f
    private var lastCy = 0f
    // Pré-visualização de linha/retângulo enquanto o dedo arrasta: [tipo (0 linha, 1 retângulo), x0, y0, x1, y1]
    private var preview: IntArray? = null
    private var previewColor = Color.WHITE
    private val previewPaint = Paint()

    fun setPreview(kind: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        preview = intArrayOf(kind, x0, y0, x1, y1)
        previewColor = color
        invalidate()
    }

    fun clearPreview() { if (preview != null) { preview = null; invalidate() } }

    private fun drawTexel(c: Canvas, x: Int, y: Int) {
        if (x !in 0 until SkinLayout.SIZE || y !in 0 until SkinLayout.SIZE) return
        c.drawRect(offX + x * scale, offY + y * scale, offX + (x + 1) * scale, offY + (y + 1) * scale, previewPaint)
    }

    private val bitmapPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val gridPaint = Paint().apply { color = 0x33FFFFFF; strokeWidth = 1f }
    private val guidePaint = Paint().apply { color = 0xAAF2C14E.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f }
    private val lightPaint = Paint().apply { color = 0xFF3A3A44.toInt() }
    private val darkPaint = Paint().apply { color = 0xFF2A2A32.toInt() }
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val old = scale
            scale = (scale * d.scaleFactor).coerceIn(minScale(), minScale() * 12f)
            // o ponto sob os dedos fica no lugar
            offX = d.focusX - (d.focusX - offX) * (scale / old)
            offY = d.focusY - (d.focusY - offY) * (scale / old)
            invalidate()
            return true
        }
    })

    private fun minScale() = min(width, height) / SkinLayout.SIZE.toFloat() * 0.5f

    private fun fit() {
        scale = min(width, height) / SkinLayout.SIZE.toFloat()
        offX = (width - scale * SkinLayout.SIZE) / 2f
        offY = (height - scale * SkinLayout.SIZE) / 2f
        fitted = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (w > 0 && h > 0 && !fitted) fit() }

    fun resetView() { fitted = false; if (width > 0) fit(); invalidate() }

    override fun onDraw(c: Canvas) {
        val s = scale
        val size = SkinLayout.SIZE
        // quadriculado de fundo, uma casa por texel (cada pixel transparente fica visível)
        for (y in 0 until size) for (x in 0 until size) {
            c.drawRect(offX + x * s, offY + y * s, offX + (x + 1) * s, offY + (y + 1) * s, if ((x + y) % 2 == 0) lightPaint else darkPaint)
        }
        bitmap?.let { c.drawBitmap(it, null, android.graphics.RectF(offX, offY, offX + size * s, offY + size * s), bitmapPaint) }
        if (s >= 8f) {
            for (i in 0..size) {
                c.drawLine(offX + i * s, offY, offX + i * s, offY + size * s, gridPaint)
                c.drawLine(offX, offY + i * s, offX + size * s, offY + i * s, gridPaint)
            }
        }
        preview?.let { p ->
            previewPaint.color = (previewColor and 0x00FFFFFF) or (0xB0 shl 24) // um pouco transparente: dá para ver o que está por baixo
            if (p[0] == 1) {
                for (y in min(p[2], p[4])..max(p[2], p[4])) for (x in min(p[1], p[3])..max(p[1], p[3])) drawTexel(c, x, y)
            } else {
                var x = p[1]; var y = p[2]
                val dx = kotlin.math.abs(p[3] - p[1]); val dy = -kotlin.math.abs(p[4] - p[2])
                val sx = if (p[1] < p[3]) 1 else -1; val sy = if (p[2] < p[4]) 1 else -1
                var err = dx + dy
                while (true) {
                    drawTexel(c, x, y)
                    if (x == p[3] && y == p[4]) break
                    val e2 = 2 * err
                    if (e2 >= dy) { err += dy; x += sx }
                    if (e2 <= dx) { err += dx; y += sy }
                }
            }
        }
        if (showGuide) for (r in SkinLayout.regions(model)) {
            c.drawRect(offX + r.rect.x * s, offY + r.rect.y * s, offX + (r.rect.x + r.rect.w) * s, offY + (r.rect.y + r.rect.h) * s, guidePaint)
        }
    }

    private fun texel(v: Float, off: Float) = floor((v - off) / scale).toInt()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                painting = true
                listener?.onPixel(MotionEvent.ACTION_DOWN, texel(e.x, offX), texel(e.y, offY))
            }
            MotionEvent.ACTION_POINTER_DOWN -> { // o segundo dedo encerra a pincelada e passa a mover/dar zoom
                if (painting) { listener?.onPixel(MotionEvent.ACTION_UP, -1, -1); painting = false }
                lastCx = (e.getX(0) + e.getX(1)) / 2f; lastCy = (e.getY(0) + e.getY(1)) / 2f
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val cx = (e.getX(0) + e.getX(1)) / 2f; val cy = (e.getY(0) + e.getY(1)) / 2f
                    offX += cx - lastCx; offY += cy - lastCy
                    lastCx = cx; lastCy = cy
                    invalidate()
                } else if (painting) listener?.onPixel(MotionEvent.ACTION_MOVE, texel(e.x, offX), texel(e.y, offY))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (painting) listener?.onPixel(MotionEvent.ACTION_UP, texel(e.x, offX), texel(e.y, offY))
                painting = false
            }
        }
        return true
    }
}

/** Escolher a cor: matiz, saturação, brilho e opacidade, código hexadecimal e a paleta para começar. */
object ColorPickerDialog {
    fun show(activity: Activity, initial: Int, onColor: (Int) -> Unit) {
        val dp = activity.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        var color = initial
        val hsv = Colors.toHsv(initial)
        var updating = false

        val preview = View(activity)
        val hex = EditText(activity).apply {
            setSingleLine(); filters = arrayOf(InputFilter.LengthFilter(9)); hint = "#AARRGGBB"; textSize = 14f
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val bars = ArrayList<SeekBar>()

        fun refreshFromHsv(a: Int) {
            color = Colors.fromHsv(hsv[0], hsv[1], hsv[2], a)
            preview.setBackgroundColor(color)
            updating = true
            hex.setText(String.format("#%08X", color))
            updating = false
        }

        fun slider(label: Int, max: Int, value: Int, onChange: (Int) -> Unit): LinearLayout {
            val bar = SeekBar(activity).apply {
                this.max = max; progress = value
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) {}
                })
            }
            bars += bar
            return LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(activity).apply { text = AppStrings.get(label); textSize = 12f }, LinearLayout.LayoutParams(px(78), LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(bar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }

        var alpha = Colors.alpha(initial)
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(12), px(20), 0) }
        root.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(40)))
        root.addView(slider(R.string.bl_skin_hue, 360, hsv[0].toInt()) { hsv[0] = it.toFloat(); refreshFromHsv(alpha) })
        root.addView(slider(R.string.bl_skin_sat, 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f; refreshFromHsv(alpha) })
        root.addView(slider(R.string.bl_skin_val, 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f; refreshFromHsv(alpha) })
        root.addView(slider(R.string.bl_skin_alpha, 255, alpha) { alpha = it; refreshFromHsv(alpha) })
        root.addView(hex)

        val palette = GridLayout(activity).apply { columnCount = 10 }
        for (c in Colors.PALETTE) {
            palette.addView(View(activity).apply {
                setBackgroundColor(c)
                setOnClickListener {
                    val h = Colors.toHsv(c)
                    hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]; alpha = 255
                    refreshFromHsv(alpha)
                    bars[0].progress = hsv[0].toInt(); bars[1].progress = (hsv[1] * 100).toInt(); bars[2].progress = (hsv[2] * 100).toInt(); bars[3].progress = 255
                }
            }, GridLayout.LayoutParams().apply { width = px(26); height = px(26); setMargins(px(2), px(2), px(2), px(2)) })
        }
        root.addView(palette, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })

        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val t = s?.toString().orEmpty().removePrefix("#")
                val v = t.toLongOrNull(16) ?: return
                if (t.length != 6 && t.length != 8) return
                color = if (t.length == 6) (0xFF000000L or v).toInt() else v.toInt()
                val h = Colors.toHsv(color)
                hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]; alpha = Colors.alpha(color)
                preview.setBackgroundColor(color)
                bars[0].progress = hsv[0].toInt(); bars[1].progress = (hsv[1] * 100).toInt(); bars[2].progress = (hsv[2] * 100).toInt(); bars[3].progress = alpha
            }
        })

        refreshFromHsv(alpha)
        AlertDialog.Builder(activity)
            .setTitle(R.string.bl_skin_color)
            .setView(root)
            .setPositiveButton(android.R.string.ok) { _, _ -> onColor(color) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
