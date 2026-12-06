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
import com.matheustgp.brasillauncher.setting.unit.StringSettingUnit
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.lwjgl.glfw.CursorShape
import java.io.File

/**
 * Cursores dos outros formatos (mão, texto, mira, redimensionar, proibido) que o jogo pede com
 * `glfwSetCursor` / `SDL_SetCursor`. Cada formato pode ter uma imagem escolhida da pasta de cursores
 * ([PathManager.DIR_CUSTOM_MOUSE], a mesma do cursor principal); sem escolha, vale a imagem padrão do launcher.
 * A seta é o cursor principal (Configurações › Controles › Mouse), por isso não está aqui.
 */
object ShapeCursors {
    /** Formatos que podem ser personalizados, na ordem em que aparecem na tela. */
    val SHAPES = listOf(
        CursorShape.Hand, CursorShape.IBeam, CursorShape.CrossHair,
        CursorShape.ResizeEW, CursorShape.ResizeNS, CursorShape.ResizeAll, CursorShape.NotAllowed
    )

    private val settings = SHAPES.associateWith { StringSettingUnit("custom_mouse_${it.name.lowercase()}", "") }

    @JvmStatic
    fun setting(shape: CursorShape): StringSettingUnit? = settings[shape]

    /** Imagem escolhida para o formato, ou `null` quando vale a padrão (ou o arquivo sumiu). */
    @JvmStatic
    fun customFile(shape: CursorShape): File? {
        val name = settings[shape]?.getValue().orEmpty()
        if (name.isEmpty()) return null
        return File(PathManager.DIR_CUSTOM_MOUSE, name).takeIf { it.isFile }
    }

    fun choose(shape: CursorShape, fileName: String?) {
        settings[shape]?.put(fileName.orEmpty())?.save()
    }

    @JvmStatic
    fun defaultRes(shape: CursorShape): Int = when (shape) {
        CursorShape.IBeam -> R.drawable.img_mouse_pointer_ibeam
        CursorShape.Hand -> R.drawable.img_mouse_pointer_link
        CursorShape.CrossHair -> R.drawable.img_mouse_pointer_crosshair
        CursorShape.ResizeNS -> R.drawable.img_mouse_pointer_resize_ns
        CursorShape.ResizeEW -> R.drawable.img_mouse_pointer_resize_ew
        CursorShape.ResizeAll -> R.drawable.img_mouse_pointer_resize_move
        CursorShape.NotAllowed -> R.drawable.img_mouse_pointer_not_allowed
        CursorShape.Arrow -> R.drawable.ic_mouse_pointer
    }

    fun label(shape: CursorShape): String = when (shape) {
        CursorShape.Hand -> AppStrings.get(R.string.bl_mao_links_e_botoes)
        CursorShape.IBeam -> AppStrings.get(R.string.bl_texto_campos_de_texto)
        CursorShape.CrossHair -> AppStrings.get(R.string.bl_mira)
        CursorShape.ResizeEW -> "Redimensionar ↔"
        CursorShape.ResizeNS -> "Redimensionar ↕"
        CursorShape.ResizeAll -> AppStrings.get(R.string.bl_mover_redimensionar_tudo)
        CursorShape.NotAllowed -> AppStrings.get(R.string.bl_proibido)
        CursorShape.Arrow -> AppStrings.get(R.string.bl_seta)
    }
}
