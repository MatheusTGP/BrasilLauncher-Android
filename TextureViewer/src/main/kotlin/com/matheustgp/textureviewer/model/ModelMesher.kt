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

import com.matheustgp.textureviewer.PixelImage
import com.matheustgp.textureviewer.model.Builtin
import com.matheustgp.textureviewer.model.Direction
import com.matheustgp.textureviewer.model.Element
import com.matheustgp.textureviewer.model.ResolvedModel
import com.matheustgp.textureviewer.model.ResourceId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Transforma um modelo resolvido numa malha 3D. Sem Android, sem OpenGL: só geometria. */
object ModelMesher {
    /** Textura de uma variável que não existe: o quadriculado "missing" do jogo. */
    val MISSING_TEXTURE = ResourceId("minecraft", "missingno")

    /**
     * @param rotX rotação X do blockstate (0, 90, 180, 270), @param rotY idem para Y.
     * @param textureLoader entrega a imagem de uma textura (só os itens planos precisam, para achar as bordas)
     */
    fun mesh(model: ResolvedModel, rotX: Int = 0, rotY: Int = 0, textureLoader: (ResourceId) -> PixelImage? = { null }): PreviewModel =
        when (model.builtin) {
            Builtin.GENERATED -> PreviewModel(ItemExtruder.layers(model, textureLoader))
            Builtin.ENTITY, Builtin.MISSING -> PreviewModel(emptyList())
            null -> PreviewModel(elements(model, rotX, rotY))
        }

    private fun resolveTexture(ref: String, model: ResolvedModel): ResourceId {
        val real = if (ref.startsWith("#")) model.textures[ref.substring(1)] ?: return MISSING_TEXTURE else ref
        return if (real.startsWith("#")) MISSING_TEXTURE else ResourceId.parse(real)
    }

    private fun elements(model: ResolvedModel, rotX: Int, rotY: Int): List<MeshPart> {
        val builders = LinkedHashMap<Triple<ResourceId, Int, Boolean>, MeshBuilder>()
        for (el in model.elements) for ((dir, face) in el.faces) {
            val tex = resolveTexture(face.texture, model)
            val b = builders.getOrPut(Triple(tex, face.tintIndex, el.shade)) { MeshBuilder(tex, face.tintIndex, el.shade) }

            val corners = faceCorners(dir, el.from, el.to)
            val uv = face.uv ?: defaultUv(dir, el.from, el.to)
            val uvCorners = arrayOf(
                floatArrayOf(uv[0], uv[1]), floatArrayOf(uv[0], uv[3]), floatArrayOf(uv[2], uv[3]), floatArrayOf(uv[2], uv[1])
            )
            val shift = ((face.rotation / 90) % 4 + 4) % 4
            val uvOut = Array(4) { i ->
                val c = uvCorners[(i + shift) % 4]
                floatArrayOf(c[0] / 16f, c[1] / 16f)
            }

            var normal = floatArrayOf(dir.nx, dir.ny, dir.nz)
            el.rotation?.let { r ->
                for (c in corners) rotateAround(c, r.origin, r.axis, r.angle, r.rescale)
                normal = rotateVector(normal, r.axis, r.angle)
            }
            if (rotX != 0 || rotY != 0) {
                val pivot = floatArrayOf(8f, 8f, 8f)
                for (c in corners) {
                    if (rotX != 0) rotateAround(c, pivot, 'x', -rotX.toFloat(), false)
                    if (rotY != 0) rotateAround(c, pivot, 'y', -rotY.toFloat(), false)
                }
                if (rotX != 0) normal = rotateVector(normal, 'x', -rotX.toFloat())
                if (rotY != 0) normal = rotateVector(normal, 'y', -rotY.toFloat())
            }
            b.quad(corners, normal, uvOut)
        }
        return builders.values.map { it.build() }
    }

    /** Os 4 cantos da face, na ordem anti-horária vista de fora (a mesma do jogo), em 0..16. */
    internal fun faceCorners(dir: Direction, f: FloatArray, t: FloatArray): Array<FloatArray> {
        val x1 = f[0]; val y1 = f[1]; val z1 = f[2]
        val x2 = t[0]; val y2 = t[1]; val z2 = t[2]
        return when (dir) {
            Direction.DOWN -> arrayOf(floatArrayOf(x1, y1, z2), floatArrayOf(x1, y1, z1), floatArrayOf(x2, y1, z1), floatArrayOf(x2, y1, z2))
            Direction.UP -> arrayOf(floatArrayOf(x1, y2, z1), floatArrayOf(x1, y2, z2), floatArrayOf(x2, y2, z2), floatArrayOf(x2, y2, z1))
            Direction.NORTH -> arrayOf(floatArrayOf(x2, y2, z1), floatArrayOf(x2, y1, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x1, y2, z1))
            Direction.SOUTH -> arrayOf(floatArrayOf(x1, y2, z2), floatArrayOf(x1, y1, z2), floatArrayOf(x2, y1, z2), floatArrayOf(x2, y2, z2))
            Direction.WEST -> arrayOf(floatArrayOf(x1, y2, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x1, y1, z2), floatArrayOf(x1, y2, z2))
            Direction.EAST -> arrayOf(floatArrayOf(x2, y2, z2), floatArrayOf(x2, y1, z2), floatArrayOf(x2, y1, z1), floatArrayOf(x2, y2, z1))
        }
    }

    /** UV de uma face que não define o próprio: vem do tamanho do elemento (regra do jogo). */
    internal fun defaultUv(dir: Direction, f: FloatArray, t: FloatArray): FloatArray {
        val x1 = f[0]; val y1 = f[1]; val z1 = f[2]
        val x2 = t[0]; val y2 = t[1]; val z2 = t[2]
        return when (dir) {
            Direction.DOWN -> floatArrayOf(x1, 16 - z2, x2, 16 - z1)
            Direction.UP -> floatArrayOf(x1, z1, x2, z2)
            Direction.NORTH -> floatArrayOf(16 - x2, 16 - y2, 16 - x1, 16 - y1)
            Direction.SOUTH -> floatArrayOf(x1, 16 - y2, x2, 16 - y1)
            Direction.WEST -> floatArrayOf(z1, 16 - y2, z2, 16 - y1)
            Direction.EAST -> floatArrayOf(16 - z2, 16 - y2, 16 - z1, 16 - y1)
        }
    }

    /** Gira [p] (no lugar) em torno de [origin], no eixo [axis], [degrees] graus (regra da mão direita). */
    internal fun rotateAround(p: FloatArray, origin: FloatArray, axis: Char, degrees: Float, rescale: Boolean) {
        val v = floatArrayOf(p[0] - origin[0], p[1] - origin[1], p[2] - origin[2])
        val r = rotateVector(v, axis, degrees)
        if (rescale && abs(degrees) > 0.001f) {
            val s = 1f / cos(Math.toRadians(degrees.toDouble())).toFloat()
            when (axis) { 'x' -> { r[1] *= s; r[2] *= s }; 'y' -> { r[0] *= s; r[2] *= s }; else -> { r[0] *= s; r[1] *= s } }
        }
        p[0] = r[0] + origin[0]; p[1] = r[1] + origin[1]; p[2] = r[2] + origin[2]
    }

    internal fun rotateVector(v: FloatArray, axis: Char, degrees: Float): FloatArray {
        val a = degrees * (PI / 180.0)
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        // Valores exatos nos múltiplos de 90 (evita 0.00000004 virar "quase zero" nos testes e nas normais)
        val cc = if (abs(c) < 1e-6f) 0f else c
        val ss = if (abs(s) < 1e-6f) 0f else s
        return when (axis) {
            'x' -> floatArrayOf(v[0], v[1] * cc - v[2] * ss, v[1] * ss + v[2] * cc)
            'y' -> floatArrayOf(v[0] * cc + v[2] * ss, v[1], -v[0] * ss + v[2] * cc)
            else -> floatArrayOf(v[0] * cc - v[1] * ss, v[0] * ss + v[1] * cc, v[2])
        }
    }
}

/** Itens planos (`builtin/generated`): a textura ganha espessura de 1 pixel, como no jogo. */
internal object ItemExtruder {
    private const val MAX_GRID = 64 // textura HD não vira milhões de quadradinhos nas bordas

    fun layers(model: ResolvedModel, loader: (ResourceId) -> PixelImage?): List<MeshPart> {
        val out = ArrayList<MeshPart>()
        var layer = 0
        while (true) {
            val ref = model.textures["layer$layer"] ?: break
            val id = if (ref.startsWith("#")) ModelMesher.MISSING_TEXTURE else ResourceId.parse(ref)
            out += extrude(id, loader(id)?.firstFrame(), layer)
            layer++
        }
        return out
    }

    private fun extrude(id: ResourceId, image: PixelImage?, layer: Int): MeshPart {
        val b = MeshBuilder(id, -1, false)
        val off = 0.01f * layer // as camadas de cima ficam um fio à frente, sem brigar por profundidade
        val zFront = 8.5f + off
        val zBack = 7.5f - off
        // frente e costas (a costas espelhada, para ler certo vista por trás)
        b.quad(
            arrayOf(floatArrayOf(0f, 16f, zFront), floatArrayOf(0f, 0f, zFront), floatArrayOf(16f, 0f, zFront), floatArrayOf(16f, 16f, zFront)),
            floatArrayOf(0f, 0f, 1f), arrayOf(floatArrayOf(0f, 0f), floatArrayOf(0f, 1f), floatArrayOf(1f, 1f), floatArrayOf(1f, 0f))
        )
        b.quad(
            arrayOf(floatArrayOf(16f, 16f, zBack), floatArrayOf(16f, 0f, zBack), floatArrayOf(0f, 0f, zBack), floatArrayOf(0f, 16f, zBack)),
            floatArrayOf(0f, 0f, -1f), arrayOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 1f), floatArrayOf(0f, 0f))
        )
        if (image != null) sides(b, image, zBack, zFront)
        return b.build()
    }

    /** Uma faixa na borda de cada pixel opaco que encosta num transparente (ou na beirada da imagem). */
    private fun sides(b: MeshBuilder, image: PixelImage, z1: Float, z2: Float) {
        val gw = minOf(image.width, MAX_GRID)
        val gh = minOf(image.height, MAX_GRID)
        val cw = image.width / gw
        val ch = image.height / gh
        // um quadradinho da grade vale pelo pixel do meio dele
        fun opaque(cx: Int, cy: Int): Boolean =
            cx in 0 until gw && cy in 0 until gh && image.alphaAt(cx * cw + cw / 2, cy * ch + ch / 2) > 0
        val pw = 16f / gw
        val ph = 16f / gh
        for (cy in 0 until gh) for (cx in 0 until gw) {
            if (!opaque(cx, cy)) continue
            val x1 = cx * pw; val x2 = x1 + pw
            val yT = 16f - cy * ph; val yB = yT - ph
            val u = (cx * cw + cw / 2 + 0.5f) / image.width
            val v = (cy * ch + ch / 2 + 0.5f) / image.height
            val uv = arrayOf(floatArrayOf(u, v), floatArrayOf(u, v), floatArrayOf(u, v), floatArrayOf(u, v))
            if (!opaque(cx - 1, cy)) b.quad(arrayOf(floatArrayOf(x1, yT, z1), floatArrayOf(x1, yB, z1), floatArrayOf(x1, yB, z2), floatArrayOf(x1, yT, z2)), floatArrayOf(-1f, 0f, 0f), uv)
            if (!opaque(cx + 1, cy)) b.quad(arrayOf(floatArrayOf(x2, yT, z2), floatArrayOf(x2, yB, z2), floatArrayOf(x2, yB, z1), floatArrayOf(x2, yT, z1)), floatArrayOf(1f, 0f, 0f), uv)
            if (!opaque(cx, cy - 1)) b.quad(arrayOf(floatArrayOf(x1, yT, z1), floatArrayOf(x1, yT, z2), floatArrayOf(x2, yT, z2), floatArrayOf(x2, yT, z1)), floatArrayOf(0f, 1f, 0f), uv)
            if (!opaque(cx, cy + 1)) b.quad(arrayOf(floatArrayOf(x1, yB, z2), floatArrayOf(x1, yB, z1), floatArrayOf(x2, yB, z1), floatArrayOf(x2, yB, z2)), floatArrayOf(0f, -1f, 0f), uv)
        }
    }
}
