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
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.ControlLayout
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface
import org.lwjgl.glfw.CallbackBridge

/**
 * Barra da edição múltipla do editor de controles: aparece com um toque longo num botão e age em todos os
 * botões selecionados (tamanho, opacidade, alinhar, distribuir, igualar tamanho, excluir).
 */
@SuppressLint("ViewConstructor")
class ControlSelectionBar(context: Context, private val layout: ControlLayout) : FrameLayout(context) {
    private val count = TextView(context)
    private val accent = TypedValue().also { context.theme.resolveAttribute(R.attr.themeAccent, it, true) }.data

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    private val selection get() = layout.selection.toList()

    init {
        translationZ = 12f
        elevation = 8f
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            // Margens laterais: em telas pequenas a barra ficava por cima do desfazer/refazer (canto esquerdo)
            .apply { bottomMargin = dp(10f); marginStart = dp(112f); marginEnd = dp(112f) }
        background = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(0xF2171120.toInt())
            setStroke(dp(1f), (accent and 0x00FFFFFF) or 0x99000000.toInt())
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        }
        count.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4f), 0, dp(10f), 0)
        }
        row.addView(count)

        row.addView(group(AppStrings.get(R.string.bl_sel_size), { scale(0.9f) }, { scale(1.1f) }))
        row.addView(group(AppStrings.get(R.string.bl_sel_opacity), { opacity(-0.1f) }, { opacity(0.1f) }))
        row.addView(moveGroup())
        row.addView(chip(AppStrings.get(R.string.bl_sel_align) + " ▾") { showAlignMenu(it) })
        row.addView(chip(AppStrings.get(R.string.bl_sel_all)) { layout.selectAll() })
        row.addView(chip(AppStrings.get(R.string.bl_sel_delete)) { confirmDelete() })
        row.addView(chip("✕") { layout.clearSelection() })

        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun refresh() {
        count.text = AppStrings.get(R.string.bl_sel_count, layout.selection.size.toString())
    }

    // ---------------------------------------------------------------------------------------------- widgets

    private fun chip(text: String, onClick: (View) -> Unit) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        background = GradientDrawable().apply {
            cornerRadius = dp(8f).toFloat()
            setColor((accent and 0x00FFFFFF) or 0x44000000)
        }
        setOnClickListener(onClick)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(6f) }
    }

    /** Rótulo + botões − e +. */
    private fun group(label: String, minus: () -> Unit, plus: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = label
            alpha = 0.75f
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(6f), 0, dp(2f), 0)
        })
        addView(chip("−") { minus() })
        addView(chip("+") { plus() })
    }

    /** Rótulo + ◀ ▲ ▼ ▶ (repetem enquanto o dedo fica) + o passo em px. */
    private fun moveGroup() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = AppStrings.get(R.string.bl_sel_move)
            alpha = 0.75f
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(6f), 0, dp(2f), 0)
        })
        fun arrow(symbol: String, dx: Int, dy: Int) = chip(symbol) {}.also {
            HoldRepeat.attach(it) { nudge(dx * NudgeStep.current, dy * NudgeStep.current) }
        }
        addView(arrow("◀", -1, 0))
        addView(arrow("▲", 0, -1))
        addView(arrow("▼", 0, 1))
        addView(arrow("▶", 1, 0))
        val step = chip(NudgeStep.label()) {}
        step.setOnClickListener {
            NudgeStep.cycle()
            step.text = NudgeStep.label()
        }
        addView(step)
    }

    // ---------------------------------------------------------------------------------------------- ações

    private fun nudge(dx: Float, dy: Float) {
        selection.forEach { place(it, it.controlView.x + dx, it.controlView.y + dy) }
    }

    private fun View.bounds() = floatArrayOf(x, y, x + width, y + height)

    private fun place(button: ControlInterface, x: Float, y: Float) {
        // Sub-botão preso à gaveta: a posição dele vem da gaveta
        if (ControlLayout.isLockedToDrawer(button)) return
        val view = button.controlView
        val maxX = (if (layout.width > 0) layout.width else CallbackBridge.physicalWidth) - view.width
        val maxY = (if (layout.height > 0) layout.height else CallbackBridge.physicalHeight) - view.height
        val nx = x.coerceIn(0f, maxX.toFloat().coerceAtLeast(0f))
        val ny = y.coerceIn(0f, maxY.toFloat().coerceAtLeast(0f))
        view.x = nx
        view.y = ny
        button.regenerateDynamicCoordinates()
    }

    /** Muda o tamanho de todos mantendo o centro de cada botão (e a proporção). */
    private fun scale(factor: Float) {
        // Sub-botões presos a uma gaveta têm o tamanho da gaveta
        selection.filterNot { ControlLayout.isLockedToDrawer(it) }.forEach { button ->
            val p = button.properties
            val view = button.controlView
            val cx = view.x + view.width / 2f
            val cy = view.y + view.height / 2f
            val w = (p.width * factor).coerceIn(Tools.dpToPx(12f), Tools.dpToPx(500f))
            val h = (p.height * factor).coerceIn(Tools.dpToPx(12f), Tools.dpToPx(500f))
            p.width = w
            p.height = h
            button.updateProperties()
            view.x = cx - w / 2f
            view.y = cy - h / 2f
            place(button, cx - w / 2f, cy - h / 2f)
        }
    }

    private fun opacity(delta: Float) {
        selection.forEach { button ->
            val p = button.properties
            p.opacity = (p.opacity + delta).coerceIn(0.1f, 1f)
            button.controlView.alpha = p.opacity
        }
    }

    private fun showAlignMenu(anchor: View) {
        val menu = PopupMenu(context, anchor)
        val items = listOf(
            R.string.bl_align_left, R.string.bl_align_center_h, R.string.bl_align_right,
            R.string.bl_align_top, R.string.bl_align_center_v, R.string.bl_align_bottom,
            R.string.bl_distribute_h, R.string.bl_distribute_v, R.string.bl_same_size
        )
        items.forEachIndexed { i, res -> menu.menu.add(0, i, i, AppStrings.get(res)) }
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                0 -> alignEdge { b, box -> place(b, box[0], b.controlView.y) }
                1 -> alignEdge { b, box -> place(b, (box[0] + box[2]) / 2f - b.controlView.width / 2f, b.controlView.y) }
                2 -> alignEdge { b, box -> place(b, box[2] - b.controlView.width, b.controlView.y) }
                3 -> alignEdge { b, box -> place(b, b.controlView.x, box[1]) }
                4 -> alignEdge { b, box -> place(b, b.controlView.x, (box[1] + box[3]) / 2f - b.controlView.height / 2f) }
                5 -> alignEdge { b, box -> place(b, b.controlView.x, box[3] - b.controlView.height) }
                6 -> distribute(horizontal = true)
                7 -> distribute(horizontal = false)
                8 -> sameSize()
            }
            true
        }
        menu.show()
    }

    /** Caixa que envolve a seleção: [esquerda, topo, direita, base]. */
    private fun alignEdge(apply: (ControlInterface, FloatArray) -> Unit) {
        val buttons = selection
        if (buttons.isEmpty()) return
        val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        buttons.forEach {
            val b = it.controlView.bounds()
            box[0] = minOf(box[0], b[0]); box[1] = minOf(box[1], b[1])
            box[2] = maxOf(box[2], b[2]); box[3] = maxOf(box[3], b[3])
        }
        buttons.forEach { apply(it, box) }
    }

    /** Espaços iguais entre os botões, do primeiro ao último na ordem da tela. */
    private fun distribute(horizontal: Boolean) {
        val buttons = selection.sortedBy { if (horizontal) it.controlView.x else it.controlView.y }
        if (buttons.size < 3) return
        fun start(b: ControlInterface) = if (horizontal) b.controlView.x else b.controlView.y
        fun size(b: ControlInterface) = (if (horizontal) b.controlView.width else b.controlView.height).toFloat()
        val total = start(buttons.last()) + size(buttons.last()) - start(buttons.first())
        val gap = (total - buttons.sumOf { size(it).toDouble() }.toFloat()) / (buttons.size - 1)
        var cursor = start(buttons.first())
        buttons.forEach { b ->
            if (horizontal) place(b, cursor, b.controlView.y) else place(b, b.controlView.x, cursor)
            cursor += size(b) + gap
        }
    }

    /** Todos ficam com o tamanho do primeiro botão selecionado. */
    private fun sameSize() {
        val buttons = selection
        val ref = buttons.firstOrNull() ?: return
        val w = ref.properties.width
        val h = ref.properties.height
        buttons.drop(1).forEach { b ->
            b.properties.width = w
            b.properties.height = h
            b.updateProperties()
            b.regenerateDynamicCoordinates()
        }
    }

    private fun confirmDelete() {
        val buttons = selection
        if (buttons.isEmpty()) return
        AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setMessage(AppStrings.get(R.string.bl_sel_delete_confirm, buttons.size.toString()))
            .setPositiveButton(AppStrings.get(R.string.bl_sel_delete)) { _, _ ->
                layout.clearSelection()
                // Sub-botões de uma gaveta excluída já saem junto com ela (removeButton ignora os já removidos)
                buttons.forEach { it.removeButton() }
                layout.commitHistoryDelayed()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
