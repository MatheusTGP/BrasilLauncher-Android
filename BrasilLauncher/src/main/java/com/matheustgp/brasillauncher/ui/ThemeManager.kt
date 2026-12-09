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

package com.matheustgp.brasillauncher.ui

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.content.Context
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatDelegate
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings

/** Cores de destaque disponíveis. [swatch] é o tom de referência da cor (o mesmo nos dois modos); a bolinha do seletor usa [swatchFor]. */
enum class ThemeColor(
    val id: String,
    val label: String,
    @StyleRes val overlay: Int,
    val swatch: Int
) {
    ORANGE("orange", AppStrings.get(R.string.bl_laranja), R.style.ThemeOverlay_Brasil_Orange, 0xFFFF9A3D.toInt()),
    PURPLE("purple", AppStrings.get(R.string.bl_roxo), R.style.ThemeOverlay_Brasil_Purple, 0xFF983DFF.toInt()),
    BLUE("blue", AppStrings.get(R.string.bl_azul), R.style.ThemeOverlay_Brasil_Blue, 0xFF3D8BFF.toInt()),
    GREEN("green", AppStrings.get(R.string.bl_verde), R.style.ThemeOverlay_Brasil_Green, 0xFF3DFF7B.toInt()),
    RED("red", AppStrings.get(R.string.bl_vermelho), R.style.ThemeOverlay_Brasil_Red, 0xFFFF3D3D.toInt()),
    PINK("pink", AppStrings.get(R.string.bl_rosa), R.style.ThemeOverlay_Brasil_Pink, 0xFFFF3D8E.toInt()),
    MAGENTA("magenta", AppStrings.get(R.string.bl_magenta), R.style.ThemeOverlay_Brasil_Magenta, 0xFFFF3DFF.toInt()),
    INDIGO("indigo", AppStrings.get(R.string.bl_indigo), R.style.ThemeOverlay_Brasil_Indigo, 0xFF7A7AFF.toInt()),
    CYAN("cyan", AppStrings.get(R.string.bl_ciano), R.style.ThemeOverlay_Brasil_Cyan, 0xFF3DD8FF.toInt()),
    TEAL("teal", AppStrings.get(R.string.bl_turquesa), R.style.ThemeOverlay_Brasil_Teal, 0xFF3DFFD8.toInt()),
    LIME("lime", AppStrings.get(R.string.bl_lima), R.style.ThemeOverlay_Brasil_Lime, 0xFFA5FF3D.toInt()),
    YELLOW("yellow", AppStrings.get(R.string.bl_amarelo), R.style.ThemeOverlay_Brasil_Yellow, 0xFFFFCF3D.toInt()),
    GRAPHITE("graphite", AppStrings.get(R.string.bl_grafite), R.style.ThemeOverlay_Brasil_Graphite, 0xFF929AAA.toInt()),
    /** Fundo preto puro (economiza bateria em telas AMOLED) com destaque branco; força o modo escuro. */
    AMOLED("amoled", AppStrings.get(R.string.bl_preto_e_branco_amoled), R.style.ThemeOverlay_Brasil_Amoled, 0xFFFFFFFF.toInt()),
    /** Tema Clássico: cinza escuro, verde e botões com relevo (troca também os desenhos, não só as cores); força o modo escuro. */
    CLASSIC("classic", AppStrings.get(R.string.bl_classico), R.style.ThemeOverlay_Brasil_Classic, 0xFF4FA83A.toInt());

    /**
     * Cor da bolinha no seletor: o destaque de verdade deste overlay no modo atual (claro ou escuro). Antes a bolinha
     * sempre mostrava o tom neon do modo escuro, que no tema claro não correspondia à cor aplicada e sumia no fundo branco.
     */
    fun swatchFor(context: Context): Int {
        val a = context.obtainStyledAttributes(overlay, intArrayOf(R.attr.themeAccent))
        try {
            return a.getColor(0, swatch)
        } finally {
            a.recycle()
        }
    }

    /** Temas que só existem no modo escuro. */
    val darkOnly: Boolean get() = this == AMOLED || this == CLASSIC
}

/**
 * Gerencia a cor de destaque do launcher. As cores do app são atributos de tema (`?attr/themeAccent` etc.);
 * cada [ThemeColor] é um overlay que redefine esses atributos. Trocar a cor salva a escolha e recria a
 * Activity, então a mudança aparece na hora, sem reiniciar o launcher.
 */
object ThemeManager {
    @JvmStatic
    fun current(): ThemeColor =
        ThemeColor.entries.firstOrNull { it.id == AllSettings.themeColor.getValue() } ?: ThemeColor.ORANGE

    /**
     * Aplica o modo claro/escuro escolhido em "Tema" (sistema, claro ou escuro). Trocar o modo recria as
     * Activities abertas, então a mudança também é imediata.
     */
    @JvmStatic
    fun applyDayNight() {
        AppCompatDelegate.setDefaultNightMode(
            // O AMOLED (preto) e o Clássico só têm versão escura
            if (current().darkOnly) AppCompatDelegate.MODE_NIGHT_YES
            else when (AllSettings.launcherTheme.getValue()) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Aplica a cor escolhida ao tema da Activity. Chamar no início do `onCreate`, antes de inflar as views. */
    @JvmStatic
    fun apply(activity: Activity) {
        activity.theme.applyStyle(current().overlay, true)
        // Fonte estilo Minecraft (Monocraft) em todo o app, se o usuário ligou em Configurações > Aparência
        if (AllSettings.minecraftFont.getValue()) activity.theme.applyStyle(R.style.ThemeOverlay_Brasil_MinecraftFont, true)
    }

    /** Recria a Activity (com fade) para reaplicar o tema, por exemplo depois de ligar/desligar a fonte do Minecraft. */
    fun recreateWithFade(activity: Activity) {
        activity.recreate()
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Salva a nova cor e recria a Activity (com fade) para todas as telas já usarem a cor nova. */
    fun select(activity: Activity, color: ThemeColor) {
        if (color == current()) return
        AllSettings.themeColor.put(color.id).save()
        applyDayNight() // o AMOLED e o Clássico forçam o modo escuro; sair dele volta à escolha de "Tema"
        activity.recreate()
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}
