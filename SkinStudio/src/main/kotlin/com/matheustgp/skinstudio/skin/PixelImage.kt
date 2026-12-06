/*
 * SkinStudio - Minecraft: Java Edition skin editor library (pixel editing, undo, 3D player model)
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

package com.matheustgp.skinstudio.skin

/** Imagem em pixels ARGB (um Int por pixel, linha por linha, origem no canto de cima à esquerda). */
class PixelImage(val width: Int, val height: Int, val argb: IntArray) {
    init {
        require(width > 0 && height > 0) { "tamanho inválido: ${width}x$height" }
        require(argb.size == width * height) { "esperava ${width * height} pixels, veio ${argb.size}" }
    }

    fun pixel(x: Int, y: Int): Int = argb[y * width + x]
}

/**
 * Porta para o que esta biblioteca não faz sozinha: ler e gravar PNG. No Android implementa-se com BitmapFactory, no
 * computador com javax.imageio. A biblioteca nunca decodifica nem codifica imagem por conta própria.
 */
interface ImageCodec {
    /** @return null se os bytes não forem uma imagem legível */
    fun decode(bytes: ByteArray): PixelImage?

    fun encode(image: PixelImage): ByteArray
}
