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

import com.matheustgp.skinstudio.skin.BoxFace
import com.matheustgp.skinstudio.skin.EditTarget
import com.matheustgp.skinstudio.skin.Skin
import com.matheustgp.skinstudio.skin.SkinBox
import com.matheustgp.skinstudio.skin.SkinLayer
import com.matheustgp.skinstudio.skin.SkinLayout
import kotlin.math.abs
import kotlin.math.floor

/** O pixel da skin que um raio acertou no boneco 3D (para pintar tocando direto no boneco). */
class PixelHit(val x: Int, val y: Int, val box: SkinBox, val face: BoxFace, val distance: Float)

/**
 * Do toque na tela ao pixel da skin: lança um raio (origem e direção no espaço do boneco, o mesmo de [PlayerMesh]) e acha o
 * pixel da textura que ele acerta primeiro. Matemática pura: quem desenha só precisa converter o toque em um raio.
 */
object SkinPicker {
    /**
     * @param showBase / [showOverlay] camadas visíveis (o que está escondido não é acertado)
     * @param target limita a uma camada; com ALL, parte da camada de cima transparente deixa o raio passar para o corpo
     * @return o acerto mais próximo, ou null se o raio erra o boneco
     */
    fun pick(
        skin: Skin, origin: FloatArray, dir: FloatArray,
        showBase: Boolean = true, showOverlay: Boolean = true, target: EditTarget = EditTarget.ALL
    ): PixelHit? {
        var best: PixelHit? = null
        for (box in SkinLayout.boxes(skin.model)) {
            if (box.layer == SkinLayer.BASE && (!showBase || target == EditTarget.OVERLAY)) continue
            if (box.layer == SkinLayer.OVERLAY && (!showOverlay || target == EditTarget.BASE)) continue
            val hit = intersect(box, skin, origin, dir) ?: continue
            // Camada de cima transparente naquele ponto: o raio segue para o que há atrás (só quando as duas valem)
            if (target == EditTarget.ALL && box.layer == SkinLayer.OVERLAY && (skin[hit.x, hit.y] ushr 24) == 0) continue
            if (best == null || hit.distance < best.distance) best = hit
        }
        return best
    }

    private fun intersect(box: SkinBox, skin: Skin, o: FloatArray, d: FloatArray): PixelHit? {
        val e = PlayerGeometry.extent(box.part, box.layer, skin.model)
        var tEnter = -Float.MAX_VALUE
        var tExit = Float.MAX_VALUE
        var enterAxis = -1
        var enterAtMin = true
        for (a in 0..2) {
            val lo = e[a]; val hi = e[a + 3]
            if (abs(d[a]) < 1e-8f) {
                if (o[a] < lo || o[a] > hi) return null
                continue
            }
            var t1 = (lo - o[a]) / d[a]
            var t2 = (hi - o[a]) / d[a]
            var atMin = true // entrou pela face de menor coordenada neste eixo
            if (t1 > t2) { val t = t1; t1 = t2; t2 = t; atMin = false }
            if (t1 > tEnter) { tEnter = t1; enterAxis = a; enterAtMin = atMin }
            if (t2 < tExit) tExit = t2
            if (tEnter > tExit) return null
        }
        if (enterAxis < 0 || tEnter < 0f || tExit < 0f) return null
        val p = floatArrayOf(o[0] + d[0] * tEnter, o[1] + d[1] * tEnter, o[2] + d[2] * tEnter)
        val face = when (enterAxis) {
            0 -> if (enterAtMin) BoxFace.RIGHT else BoxFace.LEFT
            1 -> if (enterAtMin) BoxFace.BOTTOM else BoxFace.TOP
            else -> if (enterAtMin) BoxFace.BACK else BoxFace.FRONT
        }
        val w = e[3] - e[0]; val h = e[4] - e[1]; val dep = e[5] - e[2]
        // fração (0..1) do ponto dentro da face, a mesma convenção dos cantos de PlayerGeometry.faceCorners
        val (fu, fv) = when (face) {
            BoxFace.FRONT -> (p[0] - e[0]) / w to (e[4] - p[1]) / h
            BoxFace.BACK -> (e[3] - p[0]) / w to (e[4] - p[1]) / h
            BoxFace.RIGHT -> (p[2] - e[2]) / dep to (e[4] - p[1]) / h
            BoxFace.LEFT -> (e[5] - p[2]) / dep to (e[4] - p[1]) / h
            BoxFace.TOP -> (p[0] - e[0]) / w to (p[2] - e[2]) / dep
            BoxFace.BOTTOM -> (p[0] - e[0]) / w to (e[5] - p[2]) / dep
        }
        val r = box.face(face)
        val px = r.x + floor(fu * r.w).toInt().coerceIn(0, r.w - 1)
        val py = r.y + floor(fv * r.h).toInt().coerceIn(0, r.h - 1)
        return PixelHit(px, py, box, face, tEnter)
    }
}
