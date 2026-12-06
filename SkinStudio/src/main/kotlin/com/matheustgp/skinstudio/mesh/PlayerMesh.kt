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

package com.matheustgp.skinstudio.mesh

import com.matheustgp.skinstudio.skin.BodyPart
import com.matheustgp.skinstudio.skin.BoxFace
import com.matheustgp.skinstudio.skin.SkinBox
import com.matheustgp.skinstudio.skin.SkinLayer
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinModel
import kotlin.math.PI
import kotlin.math.sin

/**
 * Uma caixa do boneco como malha, toda com a textura da skin. Coordenadas em pixels: 1 unidade = 1 pixel da skin, com os pés
 * em y=0, a cabeça em y=32 e o boneco olhando para +z.
 *  - [uvs] vão de 0 a 1 sobre a textura 64x64 (v=0 no topo da imagem);
 *  - os triângulos são anti-horários vistos de fora.
 */
class PartMesh(
    val part: BodyPart,
    val layer: SkinLayer,
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray
)

/** O boneco inteiro: 12 caixas (6 partes x 2 camadas) e o ponto em torno do qual cada parte gira (animação). */
class PlayerMesh(val parts: List<PartMesh>, val pivots: Map<BodyPart, FloatArray>) {
    /** minX, minY, minZ, maxX, maxY, maxZ de todas as caixas das camadas pedidas. */
    fun bounds(includeOverlay: Boolean = true): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (p in parts) {
            if (!includeOverlay && p.layer == SkinLayer.OVERLAY) continue
            var i = 0
            while (i + 2 < p.positions.size) {
                for (a in 0..2) { b[a] = minOf(b[a], p.positions[i + a]); b[a + 3] = maxOf(b[a + 3], p.positions[i + a]) }
                i += 3
            }
        }
        return b
    }
}

/** Onde cada caixa fica no espaço 3D e como as faces da textura se ligam aos cantos dela. */
object PlayerGeometry {
    /** Quanto a camada de cima "incha" em volta da de baixo: o chapéu 0,5; jaqueta, mangas e calças 0,25 (como no jogo). */
    fun inflate(part: BodyPart, layer: SkinLayer): Float =
        if (layer == SkinLayer.BASE) 0f else if (part == BodyPart.HEAD) 0.5f else 0.25f

    /** minX, minY, minZ, maxX, maxY, maxZ da caixa base (sem inflar) da parte. */
    fun baseExtent(part: BodyPart, model: SkinModel): FloatArray {
        val arm = if (model == SkinModel.SLIM) 3f else 4f
        return when (part) {
            BodyPart.HEAD -> floatArrayOf(-4f, 24f, -4f, 4f, 32f, 4f)
            BodyPart.BODY -> floatArrayOf(-4f, 12f, -2f, 4f, 24f, 2f)
            BodyPart.RIGHT_ARM -> floatArrayOf(-4f - arm, 12f, -2f, -4f, 24f, 2f)   // o braço direito fica à esquerda de quem olha de frente
            BodyPart.LEFT_ARM -> floatArrayOf(4f, 12f, -2f, 4f + arm, 24f, 2f)
            BodyPart.RIGHT_LEG -> floatArrayOf(-4f, 0f, -2f, 0f, 12f, 2f)
            BodyPart.LEFT_LEG -> floatArrayOf(0f, 0f, -2f, 4f, 12f, 2f)
        }
    }

    /** A caixa da camada: a base inflada por [inflate]. */
    fun extent(part: BodyPart, layer: SkinLayer, model: SkinModel): FloatArray {
        val e = baseExtent(part, model)
        val k = inflate(part, layer)
        return floatArrayOf(e[0] - k, e[1] - k, e[2] - k, e[3] + k, e[4] + k, e[5] + k)
    }

    /** Ponto de giro de cada parte (ombros, quadris, pescoço) para animar o boneco. */
    fun pivot(part: BodyPart): FloatArray = when (part) {
        BodyPart.HEAD -> floatArrayOf(0f, 24f, 0f)
        BodyPart.BODY -> floatArrayOf(0f, 24f, 0f)
        BodyPart.RIGHT_ARM -> floatArrayOf(-5f, 22f, 0f)
        BodyPart.LEFT_ARM -> floatArrayOf(5f, 22f, 0f)
        BodyPart.RIGHT_LEG -> floatArrayOf(-2f, 12f, 0f)
        BodyPart.LEFT_LEG -> floatArrayOf(2f, 12f, 0f)
    }

    /**
     * Os 4 cantos de uma face (anti-horário visto de fora) com o (u,v) de cada um dentro do retângulo da face (0..1).
     * Frente olha para +z; a face "direita" é a do lado direito do boneco (x negativo).
     */
    fun faceCorners(face: BoxFace, e: FloatArray): List<Pair<FloatArray, FloatArray>> {
        val x1 = e[0]; val y1 = e[1]; val z1 = e[2]; val x2 = e[3]; val y2 = e[4]; val z2 = e[5]
        fun c(x: Float, y: Float, z: Float, u: Float, v: Float) = floatArrayOf(x, y, z) to floatArrayOf(u, v)
        return when (face) {
            BoxFace.FRONT -> listOf(c(x1, y2, z2, 0f, 0f), c(x1, y1, z2, 0f, 1f), c(x2, y1, z2, 1f, 1f), c(x2, y2, z2, 1f, 0f))
            BoxFace.BACK -> listOf(c(x2, y2, z1, 0f, 0f), c(x2, y1, z1, 0f, 1f), c(x1, y1, z1, 1f, 1f), c(x1, y2, z1, 1f, 0f))
            BoxFace.RIGHT -> listOf(c(x1, y2, z1, 0f, 0f), c(x1, y1, z1, 0f, 1f), c(x1, y1, z2, 1f, 1f), c(x1, y2, z2, 1f, 0f))
            BoxFace.LEFT -> listOf(c(x2, y2, z2, 0f, 0f), c(x2, y1, z2, 0f, 1f), c(x2, y1, z1, 1f, 1f), c(x2, y2, z1, 1f, 0f))
            BoxFace.TOP -> listOf(c(x1, y2, z1, 0f, 0f), c(x1, y2, z2, 0f, 1f), c(x2, y2, z2, 1f, 1f), c(x2, y2, z1, 1f, 0f))
            BoxFace.BOTTOM -> listOf(c(x1, y1, z2, 0f, 0f), c(x1, y1, z1, 0f, 1f), c(x2, y1, z1, 1f, 1f), c(x2, y1, z2, 1f, 0f))
        }
    }

    fun normal(face: BoxFace): FloatArray = when (face) {
        BoxFace.TOP -> floatArrayOf(0f, 1f, 0f)
        BoxFace.BOTTOM -> floatArrayOf(0f, -1f, 0f)
        BoxFace.RIGHT -> floatArrayOf(-1f, 0f, 0f)
        BoxFace.LEFT -> floatArrayOf(1f, 0f, 0f)
        BoxFace.FRONT -> floatArrayOf(0f, 0f, 1f)
        BoxFace.BACK -> floatArrayOf(0f, 0f, -1f)
    }
}

object PlayerMeshBuilder {
    fun build(model: SkinModel): PlayerMesh {
        val parts = SkinLayout.boxes(model).map { buildBox(it, model) }
        return PlayerMesh(parts, BodyPart.values().associateWith { PlayerGeometry.pivot(it) })
    }

    private fun buildBox(box: SkinBox, model: SkinModel): PartMesh {
        val extent = PlayerGeometry.extent(box.part, box.layer, model)
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val uv = ArrayList<Float>(); val idx = ArrayList<Int>()
        var count = 0
        for (face in BoxFace.values()) {
            val rect = box.face(face)
            val n = PlayerGeometry.normal(face)
            for ((p, t) in PlayerGeometry.faceCorners(face, extent)) {
                pos += p[0]; pos += p[1]; pos += p[2]
                nrm += n[0]; nrm += n[1]; nrm += n[2]
                // (u,v) 0..1 dentro da face -> pixel da textura -> 0..1 da textura inteira
                uv += (rect.x + t[0] * rect.w) / SkinLayout.SIZE
                uv += (rect.y + t[1] * rect.h) / SkinLayout.SIZE
            }
            idx += count; idx += count + 1; idx += count + 2
            idx += count; idx += count + 2; idx += count + 3
            count += 4
        }
        return PartMesh(box.part, box.layer, pos.toFloatArray(), nrm.toFloatArray(), uv.toFloatArray(), idx.toIntArray())
    }
}

/** Poses simples para mostrar o boneco: ângulo (graus, em torno do eixo X) de cada parte. */
object Poses {
    val STANDING: Map<BodyPart, Float> = emptyMap()

    /** Passo de caminhada: braços e pernas balançam em oposição, [seconds] avança a animação. */
    fun walk(seconds: Float): Map<BodyPart, Float> {
        val swing = (sin(seconds * 2.0 * PI * 1.1) * 35.0).toFloat()
        return mapOf(
            BodyPart.RIGHT_ARM to -swing, BodyPart.LEFT_ARM to swing,
            BodyPart.RIGHT_LEG to swing, BodyPart.LEFT_LEG to -swing
        )
    }
}
