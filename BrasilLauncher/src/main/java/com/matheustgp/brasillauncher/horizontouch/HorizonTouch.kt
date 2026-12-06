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

package com.matheustgp.brasillauncher.horizontouch

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File
import kotlin.math.min

/**
 * Liga o controle "Toque Horizon" ao resto do launcher.
 *
 * Na lista de controles ele é um layout como os outros (o arquivo [FILE_NAME] em `controlmap/`, vazio no formato do
 * Pojav, para quem lê a lista continuar funcionando). Quando esse é o layout escolhido, o jogo não mostra botões do
 * Pojav e põe a [HorizonTouchView] por cima; as posições e opções dele ficam em `horizon_touch.json`.
 */
object HorizonTouch {
    const val PRESET_ID = "brasil_horizon"
    const val FILE_NAME = "$PRESET_ID.json"

    /** Se o layout em [path] é o Toque Horizon. */
    @JvmStatic
    fun isHorizonLayout(path: String?): Boolean = path != null && File(path).name == FILE_NAME

    /**
     * Mostra (ou tira) a camada do Toque Horizon no jogo, conforme o layout [path]. Ela entra logo acima dos controles
     * do Pojav em [parent] (a hotbar continua por cima, para tocar nos espaços dela).
     */
    @JvmStatic
    fun sync(activity: Activity, parent: ViewGroup, controlLayout: android.view.View, path: String?) {
        val existing = (0 until parent.childCount).map { parent.getChildAt(it) }.filterIsInstance<HorizonTouchView>().firstOrNull()
        if (!isHorizonLayout(path)) {
            existing?.let { parent.removeView(it) }
            return
        }
        if (existing != null) { existing.settings = HorizonTouchSettings.load(); return }
        lateinit var view: HorizonTouchView
        view = HorizonTouchView(activity) {
            HorizonTouchOptionsDialog.show(activity, view.settings) { changed -> view.settings = changed }
        }
        val index = parent.indexOfChild(controlLayout).let { if (it < 0) parent.childCount else it + 1 }
        parent.addView(view, index, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** A miniatura do layout na lista de controles: os sprites nas posições do esquema atual, parados. */
    @JvmStatic
    fun drawPreview(context: Context, canvas: Canvas, width: Int, height: Int) {
        val settings = HorizonTouchSettings.load()
        val paint = Paint().apply { isFilterBitmap = false }
        val aspect = width.toFloat() / height.coerceAtLeast(1)
        fun bmp(name: String): Bitmap? = PREVIEW_CACHE.getOrPut(name) {
            runCatching { context.assets.open("horizon_touch/$name.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
        for (c in HorizonControl.entries) {
            if (!settings.visible(c)) continue
            val p = settings.placement(c)
            val side = min(p.size * settings.buttonScale, min(aspect, 1f)) * height
            val half = side / 2f
            val cx = (p.x * width).coerceIn(half, width - half)
            val cy = (p.y * height).coerceIn(half, height - half)
            val r = RectF(cx - half, cy - half, cx + half, cy + half)
            paint.alpha = (p.opacity.coerceAtLeast(0.5f) * 255).toInt()
            val name = when (c) {
                HorizonControl.MOVE -> if (settings.mode == HorizonMode.DPAD) "dpad_middle" else "stick"
                HorizonControl.JUMP -> "jump"
                HorizonControl.SNEAK -> "sneak"
                HorizonControl.ATTACK -> "attack"
                HorizonControl.USE -> "use"
                HorizonControl.CHAT -> "chat"
                HorizonControl.PAUSE -> "pause"
                HorizonControl.INVENTORY -> "inventory"
                HorizonControl.DEBUG -> "debug"
                HorizonControl.PERSPECTIVE -> "camera"
                HorizonControl.OFFHAND -> "offhand"
                else -> "dpad_middle"
            }
            bmp(name)?.let { canvas.drawBitmap(it, null, r, paint) }
        }
        // Os botões personalizados: só a peça lisa (o texto seria pequeno demais na miniatura)
        for (b in settings.customButtons) {
            val p = settings.placement(b)
            val side = min(p.size * settings.buttonScale, min(aspect, 1f)) * height
            val half = side / 2f
            val cx = (p.x * width).coerceIn(half, width - half)
            val cy = (p.y * height).coerceIn(half, height - half)
            paint.alpha = (p.opacity.coerceAtLeast(0.5f) * 255).toInt()
            bmp("dpad_middle")?.let { canvas.drawBitmap(it, null, RectF(cx - half, cy - half, cx + half, cy + half), paint) }
        }
    }

    private val PREVIEW_CACHE = HashMap<String, Bitmap?>()
}
