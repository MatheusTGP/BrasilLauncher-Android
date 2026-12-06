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

/** Braço "classic" (Steve, 4 pixels de largura) ou "slim" (Alex, 3 pixels). */
enum class SkinModel { CLASSIC, SLIM }

enum class BodyPart { HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

/** A camada de baixo é o corpo; a de cima (chapéu, jaqueta, mangas, calças) fica um pouco maior por cima dela. */
enum class SkinLayer { BASE, OVERLAY }

/** As 6 faces de uma caixa do corpo, na ordem em que aparecem desenhadas na textura. */
enum class BoxFace { TOP, BOTTOM, RIGHT, FRONT, LEFT, BACK }

/** Retângulo de pixels na textura da skin. */
data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun contains(px: Int, py: Int) = px >= x && py >= y && px < x + w && py < y + h
    val area get() = w * h
}

/**
 * Uma caixa do boneco e onde as suas 6 faces ficam na textura. [u],[v] é o canto de cima à esquerda do bloco de faces;
 * [w],[h],[d] são largura, altura e profundidade em pixels (e em unidades do modelo 3D: 1 pixel = 1 unidade).
 */
class SkinBox(val part: BodyPart, val layer: SkinLayer, val u: Int, val v: Int, val w: Int, val h: Int, val d: Int) {
    fun face(face: BoxFace): Rect = when (face) {
        BoxFace.TOP -> Rect(u + d, v, w, d)
        BoxFace.BOTTOM -> Rect(u + d + w, v, w, d)
        BoxFace.RIGHT -> Rect(u, v + d, d, h)
        BoxFace.FRONT -> Rect(u + d, v + d, w, h)
        BoxFace.LEFT -> Rect(u + d + w, v + d, d, h)
        BoxFace.BACK -> Rect(u + 2 * d + w, v + d, w, h)
    }
}

/** Um pixel da textura visto como "parte do boneco": de que caixa, de que face. */
class SkinRegion(val box: SkinBox, val face: BoxFace, val rect: Rect)

/** Como tratar a simetria ao pintar: só um lado, ou refletindo no lado oposto do corpo. */
enum class Symmetry { NONE, MIRROR }

/**
 * O mapa da textura 64x64 de uma skin (o formato do jogo desde a 1.8): onde está cada parte do corpo, nas duas camadas.
 * É a única fonte desses números: o boneco 3D, a edição e a prévia usam todos este mapa.
 */
object SkinLayout {
    const val SIZE = 64

    private fun armWidth(model: SkinModel) = if (model == SkinModel.SLIM) 3 else 4

    /** A caixa de [part] na [layer] para o [model]. */
    fun box(part: BodyPart, layer: SkinLayer, model: SkinModel): SkinBox {
        val (u, v) = origin(part, layer)
        return when (part) {
            BodyPart.HEAD -> SkinBox(part, layer, u, v, 8, 8, 8)
            BodyPart.BODY -> SkinBox(part, layer, u, v, 8, 12, 4)
            BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM -> SkinBox(part, layer, u, v, armWidth(model), 12, 4)
            BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG -> SkinBox(part, layer, u, v, 4, 12, 4)
        }
    }

    private fun origin(part: BodyPart, layer: SkinLayer): Pair<Int, Int> = when (layer) {
        SkinLayer.BASE -> when (part) {
            BodyPart.HEAD -> 0 to 0
            BodyPart.BODY -> 16 to 16
            BodyPart.RIGHT_ARM -> 40 to 16
            BodyPart.LEFT_ARM -> 32 to 48
            BodyPart.RIGHT_LEG -> 0 to 16
            BodyPart.LEFT_LEG -> 16 to 48
        }
        SkinLayer.OVERLAY -> when (part) {
            BodyPart.HEAD -> 32 to 0
            BodyPart.BODY -> 16 to 32
            BodyPart.RIGHT_ARM -> 40 to 32
            BodyPart.LEFT_ARM -> 48 to 48
            BodyPart.RIGHT_LEG -> 0 to 32
            BodyPart.LEFT_LEG -> 0 to 48
        }
    }

    /** As 12 caixas (6 partes x 2 camadas). */
    fun boxes(model: SkinModel): List<SkinBox> =
        SkinLayer.values().flatMap { layer -> BodyPart.values().map { box(it, layer, model) } }

    /** Todas as regiões (12 caixas x 6 faces = 72 retângulos). */
    fun regions(model: SkinModel): List<SkinRegion> =
        boxes(model).flatMap { b -> BoxFace.values().map { SkinRegion(b, it, b.face(it)) } }

    /** De que região é o pixel ([x],[y]), ou null se ele não faz parte do boneco (as áreas sem uso da textura). */
    fun regionAt(x: Int, y: Int, model: SkinModel): SkinRegion? =
        if (x !in 0 until SIZE || y !in 0 until SIZE) null else regions(model).firstOrNull { it.rect.contains(x, y) }

    /** A caixa do outro lado do corpo: braço direito <-> esquerdo, perna direita <-> esquerda; cabeça e corpo são simétricos em si. */
    fun counterpart(part: BodyPart): BodyPart = when (part) {
        BodyPart.RIGHT_ARM -> BodyPart.LEFT_ARM
        BodyPart.LEFT_ARM -> BodyPart.RIGHT_ARM
        BodyPart.RIGHT_LEG -> BodyPart.LEFT_LEG
        BodyPart.LEFT_LEG -> BodyPart.RIGHT_LEG
        else -> part
    }

    /**
     * O pixel que o corpo espelha com ([x],[y]), ou null se o pixel não faz parte do boneco. Espelhar é virar o pixel de
     * lado dentro da face (esquerda <-> direita) e, nos membros, ir para o braço/perna do outro lado; as faces da direita e
     * da esquerda de uma caixa trocam de lugar (a orelha direita espelha a esquerda).
     */
    fun mirror(x: Int, y: Int, model: SkinModel): Pair<Int, Int>? {
        val r = regionAt(x, y, model) ?: return null
        val targetFace = when (r.face) { BoxFace.RIGHT -> BoxFace.LEFT; BoxFace.LEFT -> BoxFace.RIGHT; else -> r.face }
        val target = box(counterpart(r.box.part), r.box.layer, model).face(targetFace)
        val tx = target.x + (target.w - 1 - (x - r.rect.x))
        val ty = target.y + (y - r.rect.y)
        return tx to ty
    }
}
