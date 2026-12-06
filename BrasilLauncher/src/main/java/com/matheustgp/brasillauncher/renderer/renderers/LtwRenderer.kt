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

package com.matheustgp.brasillauncher.renderer.renderers

import com.matheustgp.brasillauncher.renderer.RendererInterface

/**
 * LTW ("Large Thin Wrapper", MojoLauncher/LTW, LGPL-3.0): um wrapper fino de OpenGL "core" sobre OpenGL ES 3, feito
 * para o Minecraft. A mesma `libltw.so` serve de biblioteca de GL e de EGL (como no Amethyst/PojavLauncher).
 *
 * A biblioteca NÃO vem no código: é compilada com `tools/ltw/build_ltw.sh` e fica em `src/main/jniLibs/<abi>/libltw.so`.
 * Sem ela o renderizador não aparece na lista (veja `Renderers.getCompatibleRenderers`).
 */
class LtwRenderer : RendererInterface {
    override fun getRendererId(): String = "opengles3_ltw"

    override fun getUniqueIdentifier(): String = "f3c9a1d7-5b24-4e86-8a0d-6c1e92b7d405"

    override fun getRendererName(): String = "LTW (OpenGL 3.x sobre OpenGL ES, 1.17+)"

    // O LTW precisa de um contexto OpenGL ES 3
    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { mapOf("LIBGL_ES" to "3") }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = "libltw.so"

    /** A própria libltw.so exporta o EGL que o jogo usa. */
    override fun getRendererEGL(): String = "libltw.so"

    companion object {
        const val LIBRARY = "libltw.so"
    }
}
