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

import com.matheustgp.skinstudio.skin.ImageCodec
import com.matheustgp.skinstudio.skin.PixelImage

class SkinImportException(message: String) : Exception(message)

/** Uma skin: 64x64 pixels ARGB e o tipo de braço. Mutável de propósito (o editor pinta direto nela). */
class Skin(val model: SkinModel, val pixels: IntArray = IntArray(SkinLayout.SIZE * SkinLayout.SIZE)) {
    init {
        require(pixels.size == SkinLayout.SIZE * SkinLayout.SIZE) { "uma skin tem ${SkinLayout.SIZE}x${SkinLayout.SIZE} pixels" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * SkinLayout.SIZE + x]
    operator fun set(x: Int, y: Int, argb: Int) { pixels[y * SkinLayout.SIZE + x] = argb }

    fun copy(model: SkinModel = this.model) = Skin(model, pixels.copyOf())

    fun toImage() = PixelImage(SkinLayout.SIZE, SkinLayout.SIZE, pixels.copyOf())

    companion object {
        fun blank(model: SkinModel = SkinModel.CLASSIC) = Skin(model)

        /**
         * Skin a partir de uma imagem de 64x64, ou do formato antigo de 64x32 (anterior à 1.8: sem braço e perna esquerdos,
         * que aqui são montados espelhando os direitos, como o jogo faz). Outro tamanho não é skin: lança [SkinImportException].
         */
        fun fromImage(image: PixelImage, model: SkinModel = SkinModel.CLASSIC): Skin {
            val s = SkinLayout.SIZE
            if (image.width != s || (image.height != s && image.height != s / 2)) {
                throw SkinImportException("uma skin tem 64x64 (ou 64x32, formato antigo); esta tem ${image.width}x${image.height}")
            }
            val skin = Skin(model)
            for (y in 0 until image.height) for (x in 0 until s) skin[x, y] = image.pixel(x, y)
            if (image.height == s / 2) upgradeLegacy(skin)
            return skin
        }

        /** Preenche o braço e a perna esquerdos (base) espelhando os direitos, como o jogo faz com skins de 64x32. */
        private fun upgradeLegacy(skin: Skin) {
            for ((from, to) in listOf(BodyPart.RIGHT_LEG to BodyPart.LEFT_LEG, BodyPart.RIGHT_ARM to BodyPart.LEFT_ARM)) {
                val src = SkinLayout.box(from, SkinLayer.BASE, SkinModel.CLASSIC)
                val dst = SkinLayout.box(to, SkinLayer.BASE, SkinModel.CLASSIC)
                for (face in BoxFace.values()) {
                    val swapped = when (face) { BoxFace.RIGHT -> BoxFace.LEFT; BoxFace.LEFT -> BoxFace.RIGHT; else -> face }
                    val a = src.face(swapped)
                    val b = dst.face(face)
                    for (dy in 0 until b.h) for (dx in 0 until b.w) skin[b.x + dx, b.y + dy] = skin[a.x + (a.w - 1 - dx), a.y + dy]
                }
            }
        }
    }
}

/** Ler e gravar skins em PNG, com o codec do chamador. */
object SkinCodec {
    /**
     * @param model o tipo de braço; null = detectar pela própria imagem ([detectModel])
     * @throws SkinImportException se os bytes não forem uma imagem ou não tiverem o tamanho de uma skin
     */
    fun import(bytes: ByteArray, codec: ImageCodec, model: SkinModel? = null): Skin {
        val image = codec.decode(bytes) ?: throw SkinImportException("o arquivo não é uma imagem PNG legível")
        val detected = model ?: detectModel(image)
        return Skin.fromImage(image, detected)
    }

    fun export(skin: Skin, codec: ImageCodec): ByteArray = codec.encode(skin.toImage())

    /**
     * Braço slim (Alex) deixa 2 colunas da textura do braço sem uso: se estão transparentes, a skin é slim. O formato
     * antigo (64x32) e qualquer dúvida contam como classic.
     */
    fun detectModel(image: PixelImage): SkinModel {
        if (image.width != SkinLayout.SIZE || image.height != SkinLayout.SIZE) return SkinModel.CLASSIC
        fun columnEmpty(x: Int, y0: Int, y1: Int) = (y0..y1).all { (image.pixel(x, it) ushr 24) == 0 }
        // braço direito: colunas 54 e 55 (linhas 20..31); braço esquerdo: colunas 46 e 47 (linhas 52..63)
        val unused = columnEmpty(55, 20, 31) && columnEmpty(54, 20, 31) && columnEmpty(47, 52, 63) && columnEmpty(46, 52, 63)
        // Uma skin totalmente vazia também deixaria as colunas vazias: só é slim se o braço direito tem alguma coisa pintada
        val armPainted = (44..53).any { x -> (20..31).any { y -> (image.pixel(x, y) ushr 24) != 0 } }
        return if (unused && armPainted) SkinModel.SLIM else SkinModel.CLASSIC
    }
}
