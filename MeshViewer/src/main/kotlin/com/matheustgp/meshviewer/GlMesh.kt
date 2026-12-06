/*
 * MeshViewer - 3D mesh viewer for Android (OpenGL ES 3)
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

package com.matheustgp.meshviewer

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Uma malha para desenhar, com UMA textura. Arrays planos, todos do mesmo número de vértices:
 *  - [positions] x,y,z; [normals] x,y,z (unitários); [uvs] u,v em 0..1 (v=0 no TOPO da imagem, como num Bitmap);
 *  - [indices] triângulos, anti-horários vistos de fora.
 *
 * @property tint cor que multiplica a textura (ARGB; branco = sem mudança)
 * @property shade sombrear por direção (false = cor chapada, como um item plano)
 * @property pivot ponto em torno do qual [angleX] gira a malha (animação de membros); null = não gira
 */
class GlMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
    texture: Bitmap?,
    val tint: Int = Color.WHITE,
    val shade: Boolean = true,
    val pivot: FloatArray? = null,
    /** Cor (ARGB) que aparece NOS PIXELS TRANSPARENTES da textura; alpha 0 = nenhuma (o pixel transparente some). Serve para ver o corpo de uma skin ainda em branco. */
    val backdrop: Int = 0
) {
    init {
        require(positions.size % 3 == 0 && normals.size == positions.size && uvs.size == positions.size / 3 * 2) { "arrays de tamanhos diferentes" }
        require(indices.all { it in 0 until positions.size / 3 }) { "índice fora dos vértices" }
    }

    /** A textura atual; troque com [updateTexture] (a tela reenvia para a GPU no próximo quadro). */
    @Volatile var texture: Bitmap? = texture
        private set

    @Volatile internal var textureVersion = 0

    /** Mostrar ou esconder esta malha (ex.: camada de cima da skin). */
    @Volatile var visible = true

    /** Ângulo, em graus, em torno do eixo X e do [pivot] (só vale se houver pivot). */
    @Volatile var angleX = 0f

    fun updateTexture(bitmap: Bitmap?) {
        texture = bitmap
        textureVersion++
    }
}

/** Um conjunto de malhas que formam um objeto. [bounds] = minX, minY, minZ, maxX, maxY, maxZ (para a câmera enquadrar). */
class MeshScene(val meshes: List<GlMesh>, val bounds: FloatArray) {
    init { require(bounds.size == 6) { "bounds tem 6 valores" } }

    companion object {
        /** Calcula os limites de todos os vértices de [meshes]. */
        fun of(meshes: List<GlMesh>): MeshScene {
            val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            var any = false
            for (m in meshes) {
                var i = 0
                while (i + 2 < m.positions.size) {
                    any = true
                    for (a in 0..2) { b[a] = minOf(b[a], m.positions[i + a]); b[a + 3] = maxOf(b[a + 3], m.positions[i + a]) }
                    i += 3
                }
            }
            return MeshScene(meshes, if (any) b else floatArrayOf(-1f, -1f, -1f, 1f, 1f, 1f))
        }
    }
}
