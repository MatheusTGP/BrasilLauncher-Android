/*
 * TextureViewer - Minecraft: Java Edition texture viewer library (resource packs, models, 3D preview meshes)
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

package com.matheustgp.textureviewer

/** Imagem em pixels ARGB (um Int por pixel, linha por linha, origem no canto de cima à esquerda). */
class PixelImage(val width: Int, val height: Int, val argb: IntArray) {
    init {
        require(width > 0 && height > 0) { "tamanho inválido: ${width}x$height" }
        require(argb.size == width * height) { "esperava ${width * height} pixels, veio ${argb.size}" }
    }

    fun pixel(x: Int, y: Int): Int = argb[y * width + x]

    /** Alpha (0 a 255) do pixel; fora da imagem conta como transparente. */
    fun alphaAt(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= width || y >= height) 0 else pixel(x, y) ushr 24

    fun crop(x: Int, y: Int, w: Int, h: Int): PixelImage {
        require(x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= width && y + h <= height) { "recorte fora da imagem" }
        val out = IntArray(w * h)
        for (row in 0 until h) System.arraycopy(argb, (y + row) * width + x, out, row * w, w)
        return PixelImage(w, h, out)
    }

    /**
     * O primeiro quadro de uma textura animada. O Minecraft guarda a animação como uma tira vertical de quadros quadrados
     * (largura x N*largura): a prévia mostra só o primeiro, sem esticar a tira inteira sobre o modelo.
     */
    fun firstFrame(): PixelImage = if (height > width && height % width == 0) crop(0, 0, width, width) else this

    /** Amplia por vizinho mais próximo (sem suavizar: pixel de Minecraft tem de continuar quadradinho). */
    fun scaledNearest(factor: Int): PixelImage {
        require(factor >= 1) { "fator inválido" }
        if (factor == 1) return this
        val w = width * factor
        val h = height * factor
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = y / factor
            for (x in 0 until w) out[y * w + x] = argb[sy * width + x / factor]
        }
        return PixelImage(w, h, out)
    }

    companion object {
        /** A textura "que falta" do jogo: quadriculado magenta e preto, para o usuário ver que algo não foi encontrado. */
        fun missing(size: Int = 16): PixelImage {
            val magenta = 0xFFF800F8.toInt()
            val black = 0xFF000000.toInt()
            val half = maxOf(1, size / 2)
            return PixelImage(size, size, IntArray(size * size) { i ->
                val x = i % size
                val y = i / size
                if ((x / half + y / half) % 2 == 0) magenta else black
            })
        }
    }
}

/**
 * Porta para o que esta biblioteca não faz sozinha: ler e gravar PNG. No Android implementa-se com BitmapFactory, no
 * computador com javax.imageio. A biblioteca nunca decodifica imagem por conta própria.
 */
interface ImageCodec {
    /** @return null se os bytes não forem uma imagem legível */
    fun decode(bytes: ByteArray): PixelImage?

    fun encode(image: PixelImage): ByteArray
}
