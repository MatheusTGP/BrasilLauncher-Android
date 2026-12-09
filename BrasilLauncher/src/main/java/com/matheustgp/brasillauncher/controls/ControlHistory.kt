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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.ControlLayout
import net.kdt.pojavlaunch.customcontrols.CustomControls

/**
 * Desfazer / refazer do editor de controles: guarda "fotos" (JSON) do layout. A foto é tirada no começo de cada
 * toque (pega o que foi digitado) e, com um pequeno atraso, no fim dele; fotos iguais à anterior são ignoradas.
 */
class ControlHistory(private val layout: ControlLayout) {
    private val states = ArrayList<String>()
    private var index = -1
    var onChanged: (() -> Unit)? = null

    val canUndo get() = index > 0
    val canRedo get() = index in 0 until states.size - 1

    private fun snapshot(): String? = layout.layout?.let { runCatching { Tools.GLOBAL_GSON.toJson(it) }.getOrNull() }

    /** Começa um histórico novo a partir do layout atual (ao abrir o editor ou carregar outro layout). */
    fun reset() {
        states.clear()
        index = -1
        commit()
    }

    fun commit() {
        val json = snapshot() ?: return
        if (index >= 0 && states[index] == json) return
        // Mudou algo desde a última foto: sem isso, mover/redimensionar não marcava o layout como modificado
        // e o "Sair" não oferecia salvar (as mudanças se perdiam).
        if (index >= 0) layout.setModified(true)
        while (states.size > index + 1) states.removeAt(states.size - 1)
        states.add(json)
        if (states.size > LIMIT) states.removeAt(0)
        index = states.size - 1
        onChanged?.invoke()
    }

    fun undo() {
        // Se há algo novo ainda não guardado, ele vira a "foto" a que o refazer volta
        commit()
        if (!canUndo) return
        index--
        restore()
    }

    fun redo() {
        if (!canRedo) return
        index++
        restore()
    }

    private fun restore() {
        val controls = runCatching { Tools.GLOBAL_GSON.fromJson(states[index], CustomControls::class.java) }.getOrNull() ?: return
        layout.restoreSnapshot(controls)
        onChanged?.invoke()
    }

    companion object {
        private const val LIMIT = 60
    }
}

/** Botões ↶ ↷ no canto do editor. */
@SuppressLint("ViewConstructor")
class ControlHistoryBar(context: Context, private val history: ControlHistory) : FrameLayout(context) {
    private val undo = chip("↶") { history.undo() }
    private val redo = chip("↷") { history.redo() }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    init {
        translationZ = 12f
        elevation = 8f
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
            .apply { bottomMargin = dp(8f); marginStart = dp(8f) }
        val accent = TypedValue().also { context.theme.resolveAttribute(R.attr.themeAccent, it, true) }.data
        background = GradientDrawable().apply {
            cornerRadius = dp(12f).toFloat()
            setColor(0xF2171120.toInt())
            setStroke(dp(1f), (accent and 0x00FFFFFF) or 0x99000000.toInt())
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4f), dp(3f), dp(4f), dp(3f))
            addView(undo)
            addView(redo)
        })
        history.onChanged = { refresh() }
        refresh()
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTypeface(typeface, Typeface.BOLD)
        minWidth = dp(40f)
        setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
        setOnClickListener { onClick() }
        contentDescription = if (text == "↶") AppStrings.get(R.string.bl_undo) else AppStrings.get(R.string.bl_redo)
    }

    fun refresh() {
        undo.alpha = if (history.canUndo) 1f else 0.3f
        redo.alpha = if (history.canRedo) 1f else 0.3f
    }
}

/** Botão que repete a ação enquanto o dedo fica nele (para mover aos poucos). */
object HoldRepeat {
    private val handler = Handler(Looper.getMainLooper())

    @JvmStatic
    @SuppressLint("ClickableViewAccessibility")
    fun attach(view: View, action: Runnable) {
        val repeat = object : Runnable {
            override fun run() {
                action.run()
                handler.postDelayed(this, 60)
            }
        }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    action.run()
                    handler.postDelayed(repeat, 380)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(repeat)
                }
            }
            true
        }
    }
}

/** Passo (em px) dos botões de mover; um toque no "Passo" alterna entre os valores. */
object NudgeStep {
    private val values = floatArrayOf(1f, 2f, 5f, 10f, 25f)
    private var position = 1

    @JvmStatic
    val current: Float get() = values[position]

    @JvmStatic
    fun cycle(): Float {
        position = (position + 1) % values.size
        return current
    }

    @JvmStatic
    fun label(): String = AppStrings.get(R.string.bl_nudge_step, current.toInt().toString())
}
