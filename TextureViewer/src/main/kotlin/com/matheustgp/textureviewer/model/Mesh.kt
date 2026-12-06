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

package com.matheustgp.textureviewer.model

import com.matheustgp.textureviewer.model.ResourceId

/**
 * Parte de uma malha 3D que usa UMA textura. Os vértices vêm em arrays planos:
 *  - [positions]: x,y,z por vértice, com o bloco inteiro ocupando -0.5..0.5 (centrado na origem);
 *  - [normals]: x,y,z por vértice (para o sombreamento por face);
 *  - [uvs]: u,v por vértice em 0..1, com v=0 no TOPO da imagem (como numa imagem decodificada);
 *  - [indices]: triângulos (3 índices cada), sentido anti-horário visto de fora.
 * [tintIndex] >= 0 pede cor de bioma (grama, folhas); [shade] = sombrear por direção.
 */
class MeshPart(
    val texture: ResourceId,
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
    val tintIndex: Int,
    val shade: Boolean
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3
}

/** Uma malha completa: várias partes, cada uma com a sua textura. */
class PreviewModel(val parts: List<MeshPart>) {
    val isEmpty: Boolean get() = parts.all { it.vertexCount == 0 }

    /** minX, minY, minZ, maxX, maxY, maxZ de todos os vértices (para a câmera enquadrar o modelo). */
    fun bounds(): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (p in parts) {
            var i = 0
            while (i + 2 < p.positions.size) {
                for (a in 0..2) {
                    b[a] = minOf(b[a], p.positions[i + a])
                    b[a + 3] = maxOf(b[a + 3], p.positions[i + a])
                }
                i += 3
            }
        }
        return if (isEmpty) floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f) else b
    }
}

/** Acumula vértices de uma parte. */
internal class MeshBuilder(val texture: ResourceId, val tintIndex: Int, val shade: Boolean) {
    private val pos = ArrayList<Float>()
    private val nrm = ArrayList<Float>()
    private val uv = ArrayList<Float>()
    private val idx = ArrayList<Int>()
    private var count = 0

    /** Um quadrilátero: 4 vértices (x,y,z em 0..16) na ordem anti-horária vista de fora, com UV por vértice (0..1). */
    fun quad(p: Array<FloatArray>, n: FloatArray, u: Array<FloatArray>) {
        val base = count
        for (i in 0..3) {
            pos += p[i][0] / 16f - 0.5f; pos += p[i][1] / 16f - 0.5f; pos += p[i][2] / 16f - 0.5f
            nrm += n[0]; nrm += n[1]; nrm += n[2]
            uv += u[i][0]; uv += u[i][1]
        }
        idx += base; idx += base + 1; idx += base + 2
        idx += base; idx += base + 2; idx += base + 3
        count += 4
    }

    fun build() = MeshPart(texture, pos.toFloatArray(), nrm.toFloatArray(), uv.toFloatArray(), idx.toIntArray(), tintIndex, shade)
}
