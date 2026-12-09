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

package com.matheustgp.brasillauncher.skins

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Regras únicas para a skin de uma conta offline, usadas pelo jogo (servidor local), pela prévia da Home e pela biblioteca.
 *
 * - Skins HD (128x128, 256x256...) são aceitas pelo launcher, mas o Minecraft só entende 64x64 ou 64x32: da 1.17 em diante
 *   ele descarta a imagem (fica a Steve/Alex padrão) e antes disso desenha só um pedaço dela, com partes pretas. Por isso a
 *   skin é reduzida para 64 de largura antes de ir para o jogo e para a prévia.
 * - O modelo (braços finos ou clássicos) vem da galeria/busca quando elas sabem ([saveModel]); senão é detectado pela imagem,
 *   sempre pela mesma regra ([isSlim]), para o jogo e as prévias não discordarem.
 */
object OfflineSkin {
    private const val SIZE = 64

    private fun modelFile(uniqueUUID: String) = File(PathManager.DIR_USER_SKIN, "$uniqueUUID.model")

    /** Guarda o modelo conhecido da skin da conta; null apaga (o modelo volta a ser detectado pela imagem). */
    fun saveModel(uniqueUUID: String, slim: Boolean?) {
        runCatching {
            val file = modelFile(uniqueUUID)
            if (slim == null) file.delete()
            else {
                file.parentFile?.mkdirs()
                file.writeText(if (slim) "slim" else "classic")
            }
        }
    }

    /** Modelo guardado para a skin da conta, ou null se não houver (então vale a detecção pela imagem). */
    fun savedModel(uniqueUUID: String): Boolean? = runCatching {
        when (modelFile(uniqueUUID).takeIf { it.isFile }?.readText()?.trim()) {
            "slim" -> true
            "classic" -> false
            else -> null
        }
    }.getOrNull()

    /**
     * O PNG que o jogo recebe: skins HD reduzidas para 64x64 (ou 64x32), pixel a pixel. Uma skin já em 64 de largura (ou algo
     * que nem é imagem) volta sem mudança.
     */
    fun gamePng(png: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return png
        val reduced = toGameSize(bitmap)
        if (reduced === bitmap) return png
        return ByteArrayOutputStream().use { out ->
            reduced.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    /**
     * O PNG da capa para o jogo. O Minecraft lê a capa como uma grade 2:1 (64x32, ou múltiplos em HD); capas no formato antigo
     * do OptiFine (22x17, 46x22...) ou com outra proporção ficavam esticadas ou cortadas. Elas vão para o canto de uma imagem
     * transparente 2:1 do tamanho certo. Uma capa já 2:1 volta sem mudança.
     */
    fun capePng(png: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return png
        val w = bitmap.width
        val h = bitmap.height
        if (w == h * 2 && w % SIZE == 0) return png
        val k = maxOf(1, (w + SIZE - 1) / SIZE, (h + SIZE / 2 - 1) / (SIZE / 2))
        val canvas = Bitmap.createBitmap(SIZE * k, SIZE / 2 * k, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(canvas).drawBitmap(bitmap, 0f, 0f, null)
        return ByteArrayOutputStream().use { out ->
            canvas.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    /** A skin no tamanho do jogo (64 de largura); a mesma instância se já estiver nele ou se o tamanho não for de skin. */
    fun toGameSize(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= SIZE || w % SIZE != 0 || (h != w && h != w / 2)) return bitmap
        return Bitmap.createScaledBitmap(bitmap, SIZE, h * SIZE / w, false)
    }

    /**
     * Braços finos (Alex) deixam sem uso as colunas 54-55 do braço direito e 46-47 do esquerdo: se estão transparentes e o
     * braço tem algo pintado, a skin é slim. Formato antigo (64x32) e qualquer dúvida contam como clássica.
     * Mesma regra do editor de skins (SkinCodec.detectModel), aqui para qualquer escala.
     */
    fun isSlim(bitmap: Bitmap): Boolean {
        if (bitmap.width < SIZE || bitmap.height != bitmap.width) return false
        val f = bitmap.width / SIZE
        fun alpha(x: Int, y: Int) = bitmap.getPixel(x * f, y * f) ushr 24
        fun columnEmpty(x: Int, y0: Int, y1: Int) = (y0..y1).all { alpha(x, it) == 0 }
        val unused = columnEmpty(55, 20, 31) && columnEmpty(54, 20, 31) && columnEmpty(47, 52, 63) && columnEmpty(46, 52, 63)
        val armPainted = (44..53).any { x -> (20..31).any { y -> alpha(x, y) != 0 } }
        return unused && armPainted
    }

    /** Modelo da skin da conta: o guardado, se houver; senão o detectado pela imagem. */
    fun isSlim(uniqueUUID: String, bitmap: Bitmap): Boolean = savedModel(uniqueUUID) ?: isSlim(bitmap)
}
