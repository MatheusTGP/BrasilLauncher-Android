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
import net.kdt.pojavlaunch.customcontrols.ControlLayout
import java.io.File
import kotlin.math.min

/**
 * Liga o controle "Toque Horizon" ao resto do launcher.
 *
 * Na lista de controles ele é um layout como os outros (o arquivo [FILE_NAME] em `controlmap/`, vazio no formato do
 * Pojav, para quem lê a lista continuar funcionando). Quando esse é o layout escolhido, o jogo não mostra botões do
 * Pojav (a não ser que o jogador tenha posto alguns pelo editor) e põe a [HorizonTouchView] sobre a tela do jogo; as posições e opções dele ficam em `horizon_touch.json`.
 */
object HorizonTouch {
    const val PRESET_ID = "brasil_horizon"
    const val FILE_NAME = "$PRESET_ID.json"

    /** Se o layout em [path] é o Toque Horizon. */
    @JvmStatic
    fun isHorizonLayout(path: String?): Boolean = path != null && File(path).name == FILE_NAME

    /**
     * Mostra (ou tira) a camada do Toque Horizon no jogo, conforme o layout [path].
     *
     * Ela entra DENTRO de [controlLayout], logo acima da tela do jogo e abaixo dos botões do Pojav. O arquivo do
     * Toque Horizon pode ganhar botões do Pojav pelo "Editar controles" do jogo; com a camada por cima de tudo (como
     * era), ela ficava com todo toque no jogo (ela aceita qualquer toque para girar a câmera) e esses botões paravam
     * de responder — e o toque neles virava "usar item"/"quebrar" do Toque Horizon. Agora cada dedo que cai num botão
     * do Pojav é dele, e o resto da tela continua do Toque Horizon. A hotbar ([parent]) continua por cima de ambos.
     */
    @JvmStatic
    fun sync(activity: Activity, parent: ViewGroup, controlLayout: android.view.View, path: String?) {
        val host = controlLayout as? ViewGroup ?: parent
        val existing = find(host)
        // Uma camada que tenha ficado no lugar antigo (por cima dos controles) sai
        if (host !== parent) find(parent)?.let { parent.removeView(it) }
        if (!isHorizonLayout(path)) {
            existing?.let { host.removeView(it) }
            return
        }
        if (existing != null) { existing.settings = HorizonTouchSettings.load(); return }
        lateinit var view: HorizonTouchView
        view = HorizonTouchView(activity) {
            HorizonTouchOptionsDialog.show(activity, view.settings) { changed -> view.settings = changed }
        }
        val index = if (host === parent) {
            parent.indexOfChild(controlLayout).let { if (it < 0) parent.childCount else it + 1 }
        } else {
            // Logo depois da tela do jogo: o touchpad do mouse virtual e os botões ficam por cima
            val surface = (host as? ControlLayout)?.gameSurface
            host.indexOfChild(surface).let { if (it < 0) 0 else it + 1 }
        }
        if (host !== parent) {
            // A tela do jogo (TextureView) é adicionada ao ControlLayout depois, por cima de tudo em Z 0; os botões do
            // Pojav ficam em Z 10. Z 1 põe a camada acima da tela e abaixo do touchpad do mouse virtual e dos botões.
            view.translationZ = 1f
        }
        host.addView(view, index, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Solta o que o Toque Horizon estiver segurando (a Activity foi pausada). */
    @JvmStatic
    fun releaseAll(controlLayout: android.view.View) {
        (controlLayout as? ViewGroup)?.let { find(it) }?.releaseAll()
    }

    private fun find(group: ViewGroup): HorizonTouchView? =
        (0 until group.childCount).map { group.getChildAt(it) }.filterIsInstance<HorizonTouchView>().firstOrNull()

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
