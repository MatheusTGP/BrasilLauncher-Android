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

package com.matheustgp.brasillauncher.home

import android.graphics.Bitmap
import android.graphics.Color
import com.matheustgp.meshviewer.GlMesh
import kotlin.random.Random

/**
 * O chão de blocos em que o boneco da Home fica em pé: um quadrado de blocos de grama sobre uma camada de terra, com
 * texturas 16x16 desenhadas aqui mesmo (sem arquivo de imagem), no estilo do jogo. Gira junto com o boneco.
 *
 * Medidas na mesma escala do boneco (32 de altura, pés em y = 0): um bloco tem [BLOCK] unidades (o boneco tem ~1,8 bloco).
 */
internal object HomeDiorama {
    const val BLOCK = 18f
    private const val N = 3 // blocos de lado

    /** minX, minY, minZ, maxX, maxY, maxZ do chão. */
    val bounds = floatArrayOf(-N * BLOCK / 2, -2 * BLOCK, -N * BLOCK / 2, N * BLOCK / 2, 0f, N * BLOCK / 2)

    fun build(): List<GlMesh> {
        val top = Quads(); val grassSide = Quads(); val dirt = Quads()
        val half = N * BLOCK / 2
        for (i in 0 until N) for (j in 0 until N) {
            val x0 = i * BLOCK - half; val x1 = x0 + BLOCK
            val z0 = j * BLOCK - half; val z1 = z0 + BLOCK
            top.add(floatArrayOf(x0, 0f, z0, x1, 0f, z0, x1, 0f, z1, x0, 0f, z1), 0f, 1f, 0f)
            dirt.add(floatArrayOf(x0, -2 * BLOCK, z0, x1, -2 * BLOCK, z0, x1, -2 * BLOCK, z1, x0, -2 * BLOCK, z1), 0f, -1f, 0f)
            // laterais só onde o bloco está na borda (as de dentro nunca aparecem); cada lado em duas camadas: grama em cima, terra embaixo
            fun side(q: (Float, Float) -> FloatArray, nx: Float, nz: Float) {
                grassSide.add(q(0f, -BLOCK), nx, 0f, nz)
                dirt.add(q(-BLOCK, -2 * BLOCK), nx, 0f, nz)
            }
            if (i == 0) side({ yt, yb -> floatArrayOf(x0, yt, z1, x0, yt, z0, x0, yb, z0, x0, yb, z1) }, -1f, 0f)
            if (i == N - 1) side({ yt, yb -> floatArrayOf(x1, yt, z0, x1, yt, z1, x1, yb, z1, x1, yb, z0) }, 1f, 0f)
            if (j == 0) side({ yt, yb -> floatArrayOf(x0, yt, z0, x1, yt, z0, x1, yb, z0, x0, yb, z0) }, 0f, -1f)
            if (j == N - 1) side({ yt, yb -> floatArrayOf(x1, yt, z1, x0, yt, z1, x0, yb, z1, x1, yb, z1) }, 0f, 1f)
        }
        val rnd = Random(7)
        return listOf(
            top.toMesh(grassTop(rnd)),
            grassSide.toMesh(grassSideTexture(rnd)),
            dirt.toMesh(dirtTexture(rnd))
        )
    }

    /** Vários retângulos (4 cantos cada, em ordem em volta) numa só malha; cada um mostra a textura inteira. */
    private class Quads {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val uv = ArrayList<Float>(); val idx = ArrayList<Int>()

        fun add(c: FloatArray, nx: Float, ny: Float, nz: Float) {
            val base = pos.size / 3
            val uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
            // o sentido anti-horário visto de fora decide a face da frente: se a ordem veio ao contrário, inverte
            val ax = c[3] - c[0]; val ay = c[4] - c[1]; val az = c[5] - c[2]
            val bx = c[6] - c[0]; val by = c[7] - c[1]; val bz = c[8] - c[2]
            val dot = (ay * bz - az * by) * nx + (az * bx - ax * bz) * ny + (ax * by - ay * bx) * nz
            for (k in 0..3) {
                pos += c[k * 3]; pos += c[k * 3 + 1]; pos += c[k * 3 + 2]
                nrm += nx; nrm += ny; nrm += nz
                uv += uvs[k * 2]; uv += uvs[k * 2 + 1]
            }
            if (dot >= 0) idx.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
            else idx.addAll(listOf(base, base + 2, base + 1, base, base + 3, base + 2))
        }

        fun toMesh(texture: Bitmap) = GlMesh(pos.toFloatArray(), nrm.toFloatArray(), uv.toFloatArray(), idx.toIntArray(), texture)
    }

    private fun shade(color: Int, delta: Int): Int =
        Color.rgb((Color.red(color) + delta).coerceIn(0, 255), (Color.green(color) + delta).coerceIn(0, 255), (Color.blue(color) + delta).coerceIn(0, 255))

    private fun noisy(base: Int, rnd: Random, spread: Int) = shade(base, rnd.nextInt(-spread, spread + 1))

    private fun grassTop(rnd: Random): Bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { b ->
        for (y in 0 until 16) for (x in 0 until 16) b.setPixel(x, y, noisy(0xFF5FA23A.toInt(), rnd, 14))
    }

    private fun dirtTexture(rnd: Random): Bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { b ->
        for (y in 0 until 16) for (x in 0 until 16) {
            val speck = rnd.nextInt(10) == 0
            b.setPixel(x, y, noisy(if (speck) 0xFF6B4A30.toInt() else 0xFF8A6342.toInt(), rnd, 10))
        }
    }

    /** Terra com a "franja" de grama no alto (3 a 5 pixels, irregular), como o lado de um bloco de grama. */
    private fun grassSideTexture(rnd: Random): Bitmap = dirtTexture(rnd).also { b ->
        for (x in 0 until 16) {
            val depth = 3 + rnd.nextInt(3)
            for (y in 0 until depth) b.setPixel(x, y, noisy(0xFF5FA23A.toInt(), rnd, 14))
        }
    }
}
