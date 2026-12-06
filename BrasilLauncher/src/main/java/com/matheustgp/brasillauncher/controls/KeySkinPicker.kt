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

import com.matheustgp.brasillauncher.utils.AppStrings
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R

/**
 * Diálogo para escolher o estilo de um botão de controle: teclas em PNG ([KeySkins.all]) ou o estilo "Bedrock"
 * desenhado só com XML ([KeySkins.xmlSkins]). `null` = botão normal, sem estilo.
 */
object KeySkinPicker {
    fun show(context: Context, currentId: String?, onPicked: (KeySkins.Skin?) -> Unit) {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()
        val accent = TypedValue().also { context.theme.resolveAttribute(R.attr.themeAccent, it, true) }.data
        val dialog = AlertDialog.Builder(context, R.style.CustomAlertDialogTheme).create()
        var xmlMode = KeySkins.isXml(currentId)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(10f))
        }
        root.addView(TextView(context).apply {
            text = AppStrings.get(R.string.bl_estilo_da_tecla)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
        })

        // Abas: teclas PNG | estilo XML
        val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val tabPng = TextView(context)
        val tabXml = TextView(context)
        listOf(tabPng to AppStrings.get(R.string.bl_keycaps_png), tabXml to AppStrings.get(R.string.bl_estilo_bedrock_xml)).forEach { (tab, label) ->
            tab.apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2f), dp(8f), dp(2f), dp(6f)) })
        }
        root.addView(tabs)

        val hint = TextView(context).apply {
            alpha = 0.65f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, 0, 0, dp(8f))
        }
        root.addView(hint)

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(dp(470f), dp(210f)))

        fun pick(skin: KeySkins.Skin?) {
            dialog.dismiss()
            onPicked(skin)
        }

        fun styleTab(tab: TextView, selected: Boolean) {
            tab.background = GradientDrawable().apply {
                cornerRadius = dp(8f).toFloat()
                setColor(if (selected) (accent and 0x00FFFFFF) or 0x33000000 else Color.TRANSPARENT)
                setStroke(dp(if (selected) 2f else 1f), if (selected) accent else 0x33808080)
            }
        }

        fun cellBackground(selected: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(8f).toFloat()
            setColor(if (selected) (accent and 0x00FFFFFF) or 0x33000000 else Color.TRANSPARENT)
            setStroke(dp(if (selected) 2f else 1f), if (selected) accent else 0x22808080)
        }

        fun render() {
            styleTab(tabPng, !xmlMode)
            styleTab(tabXml, xmlMode)
            hint.text = if (xmlMode) AppStrings.get(R.string.bl_xml_picker_hint) else AppStrings.get(R.string.bl_escolha_uma_tecla_as_teclas_com)
            list.removeAllViews()

            list.addView(TextView(context).apply {
                text = if (currentId == null) AppStrings.get(R.string.bl_sem_estilo_botao_padrao) else AppStrings.get(R.string.bl_sem_estilo_botao_padrao_2)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10f).toFloat()
                    setStroke(dp(1f), if (currentId == null) accent else 0x55808080)
                }
                setOnClickListener { pick(null) }
            }, LinearLayout.LayoutParams(-1, -2))

            if (xmlMode) {
                val grid = GridLayout(context).apply { columnCount = 6 }
                KeySkins.xmlSkins.forEach { skin ->
                    val cell = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
                        background = cellBackground(skin.id == currentId)
                        setOnClickListener { pick(skin) }
                    }
                    cell.addView(ImageView(context).apply {
                        contentDescription = skin.label
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(KeySkins.drawable(context, skin.id))
                    }, LinearLayout.LayoutParams(dp(if (skin.aspect < 1f) 56f else 40f), dp(if (skin.aspect < 1f) 28f else 40f)))
                    cell.addView(TextView(context).apply {
                        text = skin.label
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                    }, LinearLayout.LayoutParams(dp(64f), -2))
                    grid.addView(cell, GridLayout.LayoutParams().apply {
                        width = dp(72f)
                        height = -2
                        setMargins(dp(2f), dp(4f), dp(2f), dp(2f))
                    })
                }
                list.addView(grid)
                return
            }

            val columns = 7
            val cell = dp(58f)
            KeySkins.all.groupBy { it.group }.forEach { (group, skins) ->
                list.addView(TextView(context).apply {
                    text = group.uppercase()
                    setTextColor(accent)
                    letterSpacing = 0.08f
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(10f), 0, dp(4f))
                })
                val grid = GridLayout(context).apply { columnCount = columns }
                skins.forEach { skin ->
                    grid.addView(ImageView(context).apply {
                        contentDescription = skin.label
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
                        KeySkins.bitmap(context, skin)?.let { setImageBitmap(it) }
                        background = cellBackground(skin.id == currentId)
                        setOnClickListener { pick(skin) }
                    }, GridLayout.LayoutParams().apply {
                        width = cell
                        height = cell
                        setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
                    })
                }
                list.addView(grid)
            }
        }

        tabPng.setOnClickListener { xmlMode = false; render() }
        tabXml.setOnClickListener { xmlMode = true; render() }
        render()

        root.addView(TextView(context).apply {
            text = AppStrings.get(R.string.bl_fechar)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })

        dialog.setView(root)
        dialog.show()
    }
}
