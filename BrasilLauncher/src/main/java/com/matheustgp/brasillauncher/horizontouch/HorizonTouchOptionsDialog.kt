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

import android.content.Context
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings

/**
 * As opções do Toque Horizon (a engrenagem no topo da tela durante o jogo): o esquema de controle, canhoto, joystick
 * dinâmico, como correr e agachar, tamanho, opacidade e sensibilidade. Cada mudança vale na hora e fica salva.
 */
object HorizonTouchOptionsDialog {

    fun show(context: Context, current: HorizonTouchSettings, onChanged: (HorizonTouchSettings) -> Unit) {
        val s = current
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()
        fun commit() { s.sanitize(); s.save(); onChanged(s) }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(8f))
        }
        fun header(res: Int) = column.addView(TextView(context).apply {
            text = AppStrings.get(res)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(12f), 0, dp(4f))
            alpha = 0.75f
        })

        // Esquema: os quatro do Bedrock (o D-pad tem a variante "com mira")
        header(R.string.bl_htouch_esquema)
        val schemes = listOf(
            Triple(HorizonMode.CROSSHAIR, false, R.string.bl_htouch_esquema_joystick_mira),
            Triple(HorizonMode.TAP, false, R.string.bl_htouch_esquema_joystick_toque),
            Triple(HorizonMode.DPAD, false, R.string.bl_htouch_esquema_dpad_toque),
            Triple(HorizonMode.DPAD, true, R.string.bl_htouch_esquema_dpad_mira)
        )
        val group = RadioGroup(context)
        schemes.forEachIndexed { i, (mode, split, label) ->
            group.addView(RadioButton(context).apply {
                id = 1000 + i
                text = AppStrings.get(label)
                isChecked = s.mode == mode && s.splitControls == split
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            val (mode, split, _) = schemes[checkedId - 1000]
            s.mode = mode; s.splitControls = split
            commit()
        }
        column.addView(group)

        header(R.string.bl_htouch_opcoes)
        fun switch(res: Int, value: Boolean, set: (Boolean) -> Unit) = column.addView(SwitchCompat(context).apply {
            text = AppStrings.get(res)
            isChecked = value
            setPadding(0, dp(6f), 0, dp(6f))
            setOnCheckedChangeListener { _, on -> set(on); commit() }
        })
        switch(R.string.bl_htouch_canhoto, s.leftHanded) { s.leftHanded = it }
        switch(R.string.bl_htouch_joystick_dinamico, s.dynamicJoystick) { s.dynamicJoystick = it }
        switch(R.string.bl_htouch_correr_joystick, s.sprintWithJoystick) { s.sprintWithJoystick = it }
        switch(R.string.bl_htouch_correr_alterna, s.sprintToggle) { s.sprintToggle = it }
        switch(R.string.bl_htouch_agachar_alterna, s.sneakToggle) { s.sneakToggle = it }
        switch(R.string.bl_htouch_ataque_gira, s.attackButtonLook) { s.attackButtonLook = it }
        switch(R.string.bl_htouch_gestos_mira, s.crosshairGestures) { s.crosshairGestures = it }
        switch(R.string.bl_htouch_trocar_pular_agachar, s.swapJumpSneak) { s.swapJumpSneak = it }
        switch(R.string.bl_htouch_botao_trocar_mao, s.offhandButton) { s.offhandButton = it }
        switch(R.string.bl_htouch_botao_escudo, s.shieldButton) { s.shieldButton = it }

        fun slider(res: Int, min: Int, max: Int, value: Int, set: (Int) -> Unit) {
            val label = TextView(context).apply { setPadding(0, dp(10f), 0, 0) }
            fun refresh(v: Int) { label.text = AppStrings.get(res) + ": $v%" }
            refresh(value)
            column.addView(label)
            column.addView(SeekBar(context).apply {
                this.max = max - min
                progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) { refresh(p + min); if (fromUser) set(p + min) }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) = commit()
                })
            })
        }
        slider(R.string.bl_htouch_tamanho, 50, 200, (s.buttonScale * 100).toInt()) { s.buttonScale = it / 100f }
        val opacityNow = (s.layouts[s.mode.ordinal].first().opacity * 100).toInt()
        slider(R.string.bl_htouch_opacidade, 10, 100, opacityNow) { v ->
            // Uma opacidade para todos os controles de todos os esquemas
            s.layouts.forEach { row -> row.forEach { it.opacity = v / 100f } }
        }
        slider(R.string.bl_htouch_sensibilidade, 10, 300, (s.sensitivity * 100).toInt()) { s.sensitivity = it / 100f }

        val scroll = ScrollView(context).apply {
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(context)
            .setTitle(AppStrings.get(R.string.bl_htouch_titulo))
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(AppStrings.get(R.string.bl_htouch_restaurar)) { _, _ -> onChanged(HorizonTouchSettings.reset()) }
            .show()
    }
}
