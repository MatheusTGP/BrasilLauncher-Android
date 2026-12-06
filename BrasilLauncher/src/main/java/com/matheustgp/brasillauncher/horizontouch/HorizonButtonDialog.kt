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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.controls.AutoClick
import com.matheustgp.brasillauncher.controls.KeySkinPicker
import com.matheustgp.brasillauncher.controls.KeySkins
import com.matheustgp.brasillauncher.ui.dialog.KeyboardDialog
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode
import net.kdt.pojavlaunch.customcontrols.ControlData

/**
 * A edição completa de um botão personalizado do Toque Horizon, com as mesmas opções do editor padrão de layouts:
 * nome, as 4 teclas pelo teclado inteiro (com os especiais: teclado, GUI, mouse virtual, cliques, rolagem, menu do
 * launcher), alternar, passagem do mouse, deslizável, clique contínuo (CPS), visibilidade no jogo e nos menus, e a
 * aparência (peça do Horizon, cores com borda e cantos, ou uma skin de tecla) com a largura.
 *
 * Mexe numa cópia; [onDone] recebe a cópia editada só ao confirmar.
 */
object HorizonButtonDialog {

    fun show(context: Context, original: HorizonCustomButton, onDone: (HorizonCustomButton) -> Unit) {
        val b = HorizonCustomButton.copyOf(original)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(4f), dp(20f), dp(8f))
        }
        fun header(text: String) = column.addView(TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            paint.isFakeBoldText = true
            setPadding(0, dp(14f), 0, dp(4f))
            alpha = 0.85f
        })
        fun label(text: String) = TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8f), 0, 0)
        }
        fun switch(text: String, value: Boolean, set: (Boolean) -> Unit) = SwitchCompat(context).apply {
            this.text = text
            isChecked = value
            setPadding(0, dp(6f), 0, dp(6f))
            setOnCheckedChangeListener { _, on -> set(on) }
        }.also { column.addView(it) }
        fun slider(parent: LinearLayout, title: String, min: Int, max: Int, value: Int, unit: String, set: (Int) -> Unit) {
            val l = label("")
            fun refresh(v: Int) { l.text = "$title: $v$unit" }
            refresh(value)
            parent.addView(l)
            parent.addView(SeekBar(context).apply {
                this.max = max - min
                progress = (value - min).coerceIn(0, max - min)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) { refresh(p + min); if (fromUser) set(p + min) }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            })
        }

        // ------------------------------------------------------------------------------------------ nome
        column.addView(label(AppStrings.get(R.string.generic_name)))
        column.addView(EditText(context).apply {
            setText(b.label)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(24))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { b.label = s?.toString()?.trim().orEmpty() }
            })
        })

        // ------------------------------------------------------------------------------------------ teclas
        header(AppStrings.get(R.string.customctrl_mapping))
        val specials = ControlData.buildSpecialButtonArray(context)
        val keyNames = EfficientAndroidLWJGLKeycode.generateKeyName()
        fun nameOf(code: Int): String = when {
            code == 0 -> AppStrings.get(R.string.bl_htouch_nenhuma)
            code < 0 -> specials.getOrNull(code + specials.size) ?: code.toString()
            else -> keyNames.getOrNull(EfficientAndroidLWJGLKeycode.getIndexByValue(code)) ?: code.toString()
        }
        // O KeyboardDialog devolve o índice da lista do editor padrão: especiais (invertidos) e depois as teclas
        fun codeOf(index: Int): Int =
            if (index < specials.size) index - specials.size
            else EfficientAndroidLWJGLKeycode.getValueByIndex(index - specials.size).toInt()

        for (i in 0 until HorizonCustomButton.KEYS) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3f), 0, dp(3f)) }
            val key = TextView(context).apply {
                text = nameOf(b.keycodes[i])
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(8f).toFloat()
                    setStroke(dp(1f), Color.argb(110, 128, 128, 128))
                }
            }
            key.setOnClickListener {
                KeyboardDialog(context).setOnKeycodeSelectListener { index ->
                    b.keycodes[i] = codeOf(index)
                    key.text = nameOf(b.keycodes[i])
                }.show()
            }
            val clear = TextView(context).apply {
                text = "✕"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(14f), dp(6f), dp(6f), dp(6f))
                setOnClickListener { b.keycodes[i] = 0; key.text = nameOf(0) }
            }
            row.addView(TextView(context).apply { text = "${i + 1}"; setPadding(0, 0, dp(10f), 0); alpha = 0.7f })
            row.addView(key, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(clear)
            column.addView(row)
        }

        // ------------------------------------------------------------------------------------------ comportamento
        header(AppStrings.get(R.string.bl_sec_behavior))
        switch(AppStrings.get(R.string.customctrl_toggle), b.toggle) { b.toggle = it }
        switch(AppStrings.get(R.string.customctrl_passthru), b.passThrough) { b.passThrough = it }
        switch(AppStrings.get(R.string.customctrl_swipeable), b.swipeable) { b.swipeable = it }
        val cpsBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        switch(AppStrings.get(R.string.bl_autoclick), AutoClick.isEnabled(b.autoClickCps)) { on ->
            b.autoClickCps = if (on) AutoClick.DEFAULT_CPS else 0
            cpsBox.visibility = if (on) View.VISIBLE else View.GONE
        }
        slider(cpsBox, "CPS", AutoClick.MIN_CPS, AutoClick.MAX_CPS,
            if (AutoClick.isEnabled(b.autoClickCps)) b.autoClickCps else AutoClick.DEFAULT_CPS, "") { b.autoClickCps = it }
        cpsBox.visibility = if (AutoClick.isEnabled(b.autoClickCps)) View.VISIBLE else View.GONE
        column.addView(cpsBox)

        header(AppStrings.get(R.string.controls_visibility))
        switch(AppStrings.get(R.string.controls_in_game), b.displayInGame) { b.displayInGame = it }
        switch(AppStrings.get(R.string.controls_in_menu), b.displayInMenu) { b.displayInMenu = it }

        // ------------------------------------------------------------------------------------------ aparência
        header(AppStrings.get(R.string.bl_sec_appearance))
        val colorBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val skinBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun refreshStyle() {
            colorBox.visibility = if (b.style == HorizonCustomButton.STYLE_COLOR) View.VISIBLE else View.GONE
            skinBox.visibility = if (b.style == HorizonCustomButton.STYLE_SKIN) View.VISIBLE else View.GONE
        }
        val styles = listOf(
            HorizonCustomButton.STYLE_HORIZON to AppStrings.get(R.string.bl_htouch_estilo_horizon),
            HorizonCustomButton.STYLE_COLOR to AppStrings.get(R.string.bl_htouch_estilo_cor),
            HorizonCustomButton.STYLE_SKIN to AppStrings.get(R.string.bl_estilo_da_tecla)
        )
        val group = RadioGroup(context).apply { orientation = RadioGroup.HORIZONTAL }
        styles.forEachIndexed { i, (style, name) ->
            group.addView(RadioButton(context).apply {
                id = 2000 + i
                text = name
                isChecked = b.style == style
                setPadding(0, 0, dp(8f), 0)
            })
        }
        group.setOnCheckedChangeListener { _, id -> b.style = styles[id - 2000].first; refreshStyle() }
        column.addView(group)

        fun colorRow(title: String, get: () -> Int, set: (Int) -> Unit) {
            val swatch = View(context)
            fun paint() {
                swatch.background = GradientDrawable().apply {
                    cornerRadius = dp(6f).toFloat()
                    setColor(get())
                    setStroke(dp(1f), Color.GRAY)
                }
            }
            paint()
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, dp(6f))
                addView(label(title).apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(swatch, LinearLayout.LayoutParams(dp(44f), dp(28f)))
                setOnClickListener { pickColor(context, get()) { c -> set(c); paint() } }
            }
            colorBox.addView(row)
        }
        colorRow(AppStrings.get(R.string.customctrl_background_color), { b.bgColor }) { b.bgColor = it }
        colorRow(AppStrings.get(R.string.customctrl_stroke_color), { b.strokeColor }) { b.strokeColor = it }
        slider(colorBox, AppStrings.get(R.string.customctrl_stroke_width), 0, 12, b.strokeWidth.toInt(), " dp") { b.strokeWidth = it.toFloat() }
        slider(colorBox, AppStrings.get(R.string.customctrl_corner_radius), 0, 100, b.cornerRadius.toInt(), "%") { b.cornerRadius = it.toFloat() }
        column.addView(colorBox)

        val skinButton = TextView(context).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = GradientDrawable().apply {
                cornerRadius = dp(8f).toFloat()
                setStroke(dp(1f), Color.argb(110, 128, 128, 128))
            }
        }
        fun refreshSkin() { skinButton.text = KeySkins.find(b.keySkin)?.label ?: AppStrings.get(R.string.bl_estilo_da_tecla) }
        refreshSkin()
        skinButton.setOnClickListener {
            KeySkinPicker.show(context, b.keySkin) { skin ->
                b.keySkin = skin?.id
                if (skin != null) {
                    // As teclas com símbolo já dizem a tecla: o botão passa a apertá-la
                    if (skin.remapsKey) b.keycodes[0] = skin.keycode
                    // O formato da tecla (altura/largura) vira a largura do botão
                    if (skin.aspect > 0f) b.widthScale = (1f / skin.aspect).coerceIn(0.4f, 5f)
                }
                refreshSkin()
            }
        }
        skinBox.addView(skinButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        column.addView(skinBox)
        refreshStyle()

        val sizeBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        slider(sizeBox, AppStrings.get(R.string.bl_htouch_largura), 40, 500, (b.widthScale * 100).toInt(), "%") { b.widthScale = it / 100f }
        slider(sizeBox, AppStrings.get(R.string.customctrl_button_opacity), 0, 100, (b.place.opacity * 100).toInt(), "%") { b.place.opacity = it / 100f }
        column.addView(sizeBox)

        AlertDialog.Builder(context)
            .setTitle(AppStrings.get(R.string.bl_edit_button_title))
            .setView(ScrollView(context).apply { addView(column) })
            .setPositiveButton(android.R.string.ok) { _, _ -> b.sanitize(); onDone(b) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Escolher cor: uma paleta rápida, o código hex (#AARRGGBB) e a transparência. */
    @SuppressLint("SetTextI18n")
    fun pickColor(context: Context, current: Int, onPicked: (Int) -> Unit) {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()
        var color = current
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        val preview = View(context)
        val hex = EditText(context).apply { setSingleLine(); filters = arrayOf(InputFilter.LengthFilter(9)) }
        val alphaBar = SeekBar(context).apply { max = 255 }
        var updating = false
        fun refresh(fromHex: Boolean = false) {
            updating = true
            preview.background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat(); setColor(color); setStroke(dp(1f), Color.GRAY) }
            if (!fromHex) hex.setText(String.format("#%08X", color))
            alphaBar.progress = Color.alpha(color)
            updating = false
        }
        column.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36f)))
        val palette = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFBDBDBD.toInt(), 0xFF616161.toInt(), 0xFF000000.toInt(), 0xFFE53935.toInt(), 0xFFFF7043.toInt(),
            0xFFFF9A3D.toInt(), 0xFFFDD835.toInt(), 0xFF7CB342.toInt(), 0xFF43A047.toInt(), 0xFF26A69A.toInt(), 0xFF29B6F6.toInt(),
            0xFF1E88E5.toInt(), 0xFF5E35B1.toInt(), 0xFF8E24AA.toInt(), 0xFFD81B60.toInt(), 0xFF6D4C41.toInt(), 0xFF3E2723.toInt()
        )
        val grid = GridLayout(context).apply { columnCount = 6; setPadding(0, dp(8f), 0, dp(4f)) }
        palette.forEach { c ->
            grid.addView(View(context).apply {
                background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(c); setStroke(dp(1f), Color.GRAY) }
                setOnClickListener {
                    // Mantém a transparência escolhida, troca só a cor
                    color = Color.argb(Color.alpha(color).takeIf { it > 0 } ?: 255, Color.red(c), Color.green(c), Color.blue(c))
                    refresh()
                }
            }, GridLayout.LayoutParams().apply { width = dp(36f); height = dp(30f); setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
        }
        column.addView(grid)
        column.addView(hex)
        column.addView(TextView(context).apply { text = AppStrings.get(R.string.customctrl_button_opacity); setPadding(0, dp(6f), 0, 0) })
        column.addView(alphaBar)
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                runCatching { Color.parseColor(s.toString().trim()) }.onSuccess { color = it; refresh(fromHex = true) }
            }
        })
        alphaBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                color = Color.argb(p, Color.red(color), Color.green(color), Color.blue(color))
                refresh()
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        refresh()
        AlertDialog.Builder(context)
            .setView(column)
            .setPositiveButton(android.R.string.ok) { _, _ -> onPicked(color) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
