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
import com.matheustgp.brasillauncher.R
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Teclas "estilo Bedrock" para os botões de controle. Cada tecla é uma imagem em `assets/keycaps/<id>.png`.
 * [keycode] é o código GLFW da tecla desenhada; 0 = tecla em branco (o texto do botão aparece por cima).
 */
object KeySkins {
    /**
     * [aspect] = altura / largura. Estilos PNG: imagem em assets/keycaps; estilos XML ([xml]): fundo desenhado por
     * res/drawable/bg_touch_key e, se [icon] != 0, um ícone vetorial por cima.
     */
    class Skin(
        val id: String, val label: String, val keycode: Int, val group: String, val aspect: Float,
        val icon: Int = 0, val xml: Boolean = false
    ) {
        /** Sem símbolo desenhado: o nome do botão aparece por cima. */
        val blank get() = keycode == 0 && icon == 0
        /** Escolher este estilo também define a tecla do botão (só as teclas PNG com símbolo). */
        val remapsKey get() = keycode != 0
        val assetPath get() = "keycaps/$id.png"
    }

    val all: List<Skin> = listOf(
        Skin("esc", "Esc", 256, AppStrings.get(R.string.bl_funcoes), 0.845f),
        Skin("f1", "F1", 290, AppStrings.get(R.string.bl_funcoes), 0.861f),
        Skin("f2", "F2", 291, AppStrings.get(R.string.bl_funcoes), 0.853f),
        Skin("f3", "F3", 292, AppStrings.get(R.string.bl_funcoes), 0.861f),
        Skin("f4", "F4", 293, AppStrings.get(R.string.bl_funcoes), 0.870f),
        Skin("f5", "F5", 294, AppStrings.get(R.string.bl_funcoes), 0.861f),
        Skin("f6", "F6", 295, AppStrings.get(R.string.bl_funcoes), 0.853f),
        Skin("f7", "F7", 296, AppStrings.get(R.string.bl_funcoes), 0.861f),
        Skin("f8", "F8", 297, AppStrings.get(R.string.bl_funcoes), 0.845f),
        Skin("f9", "F9", 298, AppStrings.get(R.string.bl_funcoes), 0.853f),
        Skin("f10", "F10", 299, AppStrings.get(R.string.bl_funcoes), 0.861f),
        Skin("f11", "F11", 300, AppStrings.get(R.string.bl_funcoes), 0.989f),
        Skin("f12", "F12", 301, AppStrings.get(R.string.bl_funcoes), 1.000f),
        Skin("n1", "1", 49, AppStrings.get(R.string.bl_numeros), 0.900f),
        Skin("n2", "2", 50, AppStrings.get(R.string.bl_numeros), 0.909f),
        Skin("n3", "3", 51, AppStrings.get(R.string.bl_numeros), 0.918f),
        Skin("n4", "4", 52, AppStrings.get(R.string.bl_numeros), 0.928f),
        Skin("n5", "5", 53, AppStrings.get(R.string.bl_numeros), 0.909f),
        Skin("n6", "6", 54, AppStrings.get(R.string.bl_numeros), 0.928f),
        Skin("n7", "7", 55, AppStrings.get(R.string.bl_numeros), 0.909f),
        Skin("n8", "8", 56, AppStrings.get(R.string.bl_numeros), 0.909f),
        Skin("n9", "9", 57, AppStrings.get(R.string.bl_numeros), 0.957f),
        Skin("n0", "0", 48, AppStrings.get(R.string.bl_numeros), 0.947f),
        Skin("minus", "−", 45, AppStrings.get(R.string.bl_numeros), 0.938f),
        Skin("backspace", AppStrings.get(R.string.bl_apagar), 259, AppStrings.get(R.string.bl_numeros), 0.891f),
        Skin("lq", "Q", 81, AppStrings.get(R.string.bl_letras), 0.862f),
        Skin("lw", "W", 87, AppStrings.get(R.string.bl_letras), 0.959f),
        Skin("le", "E", 69, AppStrings.get(R.string.bl_letras), 0.989f),
        Skin("lr", "R", 82, AppStrings.get(R.string.bl_letras), 0.979f),
        Skin("lt", "T", 84, AppStrings.get(R.string.bl_letras), 0.979f),
        Skin("ly", "Y", 89, AppStrings.get(R.string.bl_letras), 0.979f),
        Skin("lu", "U", 85, AppStrings.get(R.string.bl_letras), 0.979f),
        Skin("li", "I", 73, AppStrings.get(R.string.bl_letras), 0.979f),
        Skin("lo", "O", 79, AppStrings.get(R.string.bl_letras), 0.989f),
        Skin("lp", "P", 80, AppStrings.get(R.string.bl_letras), 0.959f),
        Skin("la", "A", 65, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("ls", "S", 83, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("ld", "D", 68, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("lf", "F", 70, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("lg", "G", 71, AppStrings.get(R.string.bl_letras), 0.968f),
        Skin("lh", "H", 72, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("lj", "J", 74, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("lk", "K", 75, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("ll", "L", 76, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("lz", "Z", 90, AppStrings.get(R.string.bl_letras), 0.920f),
        Skin("lx", "X", 88, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("lc", "C", 67, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("lv", "V", 86, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("lb", "B", 66, AppStrings.get(R.string.bl_letras), 0.948f),
        Skin("ln", "N", 78, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("lm", "M", 77, AppStrings.get(R.string.bl_letras), 0.958f),
        Skin("brackets", "[ ]", 91, AppStrings.get(R.string.bl_simbolos), 0.979f),
        Skin("backslash", AppStrings.get(R.string.bl_barra_invertida), 92, AppStrings.get(R.string.bl_simbolos), 0.839f),
        Skin("semicolon", ";", 59, AppStrings.get(R.string.bl_simbolos), 0.958f),
        Skin("quote", AppStrings.get(R.string.bl_aspas), 39, AppStrings.get(R.string.bl_simbolos), 1.071f),
        Skin("comma", ",", 44, AppStrings.get(R.string.bl_simbolos), 0.948f),
        Skin("period", ".", 46, AppStrings.get(R.string.bl_simbolos), 0.979f),
        Skin("slash", "/", 47, AppStrings.get(R.string.bl_simbolos), 0.948f),
        Skin("shift", "Shift", 340, AppStrings.get(R.string.bl_modificadoras), 0.477f),
        Skin("shift2", "Shift (curta)", 340, AppStrings.get(R.string.bl_modificadoras), 0.552f),
        Skin("tab", "Tab", 258, AppStrings.get(R.string.bl_modificadoras), 0.746f),
        Skin("caps", "Caps", 280, AppStrings.get(R.string.bl_modificadoras), 0.758f),
        Skin("alt", "Alt", 342, AppStrings.get(R.string.bl_modificadoras), 0.798f),
        Skin("alt2", "Alt (2)", 342, AppStrings.get(R.string.bl_modificadoras), 0.639f),
        Skin("ctrl", "Ctrl", 341, AppStrings.get(R.string.bl_modificadoras), 0.554f),
        Skin("enter", "Enter ↵", 257, AppStrings.get(R.string.bl_modificadoras), 0.820f),
        Skin("enter2", "Enter", 257, AppStrings.get(R.string.bl_modificadoras), 0.497f),
        Skin("up", "▲", 265, AppStrings.get(R.string.bl_setas), 0.926f),
        Skin("down", "▼", 264, AppStrings.get(R.string.bl_setas), 0.957f),
        Skin("left", "◀", 263, AppStrings.get(R.string.bl_setas), 1.000f),
        Skin("right", "▶", 262, AppStrings.get(R.string.bl_setas), 0.978f),
        Skin("up2", "↑", 265, AppStrings.get(R.string.bl_setas), 0.958f),
        Skin("left2", "←", 263, AppStrings.get(R.string.bl_setas), 0.843f),
        Skin("right2", "→", 262, AppStrings.get(R.string.bl_setas), 0.805f),
        Skin("blank", AppStrings.get(R.string.bl_em_branco), 0, AppStrings.get(R.string.bl_em_branco), 0.780f),
        Skin("blank2", AppStrings.get(R.string.bl_em_branco_larga), 0, AppStrings.get(R.string.bl_em_branco), 0.708f),
        Skin("blank3", AppStrings.get(R.string.bl_em_branco_extra_larga), 0, AppStrings.get(R.string.bl_em_branco), 0.165f),
    )

    /** Estilo "Bedrock" feito só com XML (sem imagem): botão chanfrado + ícone vetorial. */
    val xmlSkins: List<Skin> by lazy {
        val g = "XML"
        listOf(
            Skin("xml_blank", AppStrings.get(R.string.bl_xml_blank), 0, g, 1f, xml = true),
            Skin("xml_wide", AppStrings.get(R.string.bl_xml_wide), 0, g, 0.5f, xml = true),
            Skin("xml_attack", AppStrings.get(R.string.bl_xml_attack), 0, g, 1f, R.drawable.ic_tk_sword, true),
            Skin("xml_jump", AppStrings.get(R.string.bl_xml_jump), 0, g, 1f, R.drawable.ic_tk_jump, true),
            Skin("xml_sneak", AppStrings.get(R.string.bl_xml_sneak), 0, g, 1f, R.drawable.ic_tk_sneak, true),
            Skin("xml_sprint", AppStrings.get(R.string.bl_xml_sprint), 0, g, 1f, R.drawable.ic_tk_sprint, true),
            Skin("xml_aim", AppStrings.get(R.string.bl_xml_aim), 0, g, 1f, R.drawable.ic_tk_aim, true),
            Skin("xml_chat", AppStrings.get(R.string.bl_xml_chat), 0, g, 1f, R.drawable.ic_tk_chat, true),
            Skin("xml_pause", AppStrings.get(R.string.bl_xml_pause), 0, g, 1f, R.drawable.ic_tk_pause, true),
            Skin("xml_gear", AppStrings.get(R.string.bl_xml_gear), 0, g, 1f, R.drawable.ic_tk_gear, true),
            Skin("xml_more", AppStrings.get(R.string.bl_xml_more), 0, g, 1f, R.drawable.ic_tk_more, true),
            Skin("xml_person", AppStrings.get(R.string.bl_xml_person), 0, g, 1f, R.drawable.ic_tk_person, true),
            Skin("xml_up", AppStrings.get(R.string.bl_xml_up), 0, g, 1f, R.drawable.ic_tk_up, true),
            Skin("xml_down", AppStrings.get(R.string.bl_xml_down), 0, g, 1f, R.drawable.ic_tk_down, true),
            Skin("xml_left", AppStrings.get(R.string.bl_xml_left), 0, g, 1f, R.drawable.ic_tk_left, true),
            Skin("xml_right", AppStrings.get(R.string.bl_xml_right), 0, g, 1f, R.drawable.ic_tk_right, true),
        )
    }

    private val byId by lazy { (all + xmlSkins).associateBy { it.id } }
    private val bitmaps = ConcurrentHashMap<String, Bitmap>()

    @JvmStatic
    fun find(id: String?): Skin? = if (id == null) null else byId[id]

    @JvmStatic
    fun isXml(id: String?): Boolean = find(id)?.xml == true

    fun bitmap(context: Context, skin: Skin): Bitmap? {
        bitmaps[skin.id]?.let { return it }
        return runCatching {
            context.assets.open(skin.assetPath).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.also { bitmaps[skin.id] = it }
    }

    /** Fundo do botão com a tecla escolhida, ou `null` se [skinId] for vazio/desconhecido. */
    @JvmStatic
    fun drawable(context: Context, skinId: String?): Drawable? {
        val skin = find(skinId) ?: return null
        if (skin.xml) return xmlDrawable(context, skin)
        val bitmap = bitmap(context, skin) ?: return null
        return BitmapDrawable(context.resources, bitmap).apply { setFilterBitmap(true) }
    }

    /** Fundo chanfrado (com estado apertado) e, se houver, o ícone com uma margem em volta. */
    private fun xmlDrawable(context: Context, skin: Skin): Drawable? {
        val background = ContextCompat.getDrawable(context, R.drawable.bg_touch_key) ?: return null
        if (skin.icon == 0) return background
        val icon = ContextCompat.getDrawable(context, skin.icon) ?: return background
        return LayerDrawable(arrayOf(background, InsetDrawable(icon, 0.22f)))
    }

    /** Proporção altura/largura da tecla (para ajustar o botão ao formato dela); 0 se [skinId] for desconhecido. */
    @JvmStatic
    fun aspect(skinId: String?): Float = find(skinId)?.aspect ?: 0f
}
