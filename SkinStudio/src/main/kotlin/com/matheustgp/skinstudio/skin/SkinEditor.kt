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

import com.matheustgp.skinstudio.skin.EditTarget
import com.matheustgp.skinstudio.skin.Skin
import com.matheustgp.skinstudio.skin.SkinLayer
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinRegion
import com.matheustgp.skinstudio.skin.Symmetry
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Uma pincelada desfazível: quais pixels mudaram, de que cor e para que cor. */
class Stroke(val indices: IntArray, val before: IntArray, val after: IntArray)

/**
 * Ferramentas de pintura sobre uma [Skin], com desfazer/refazer. Sem Android, sem tela: quem usa liga isto a toques, mouse
 * ou ao que for.
 *
 * Regras que valem para toda ferramenta:
 *  - só se pinta o que é parte do boneco (as áreas sem uso da textura de 64x64 são ignoradas);
 *  - [target] limita a uma camada (só o corpo, só o chapéu/jaqueta/mangas/calças) ou deixa as duas;
 *  - com [symmetry] = MIRROR, cada pixel pintado também é pintado no lado oposto do corpo.
 *
 * Cada chamada de ferramenta vira UM item do histórico, a não ser que você agrupe várias com [beginStroke]/[endStroke]
 * (um arrasto de dedo = uma pincelada).
 */
class SkinEditor(val skin: Skin, private val maxHistory: Int = 200) {
    var symmetry: Symmetry = Symmetry.NONE
    var target: EditTarget = EditTarget.ALL

    private val undoStack = ArrayDeque<Stroke>()
    private val redoStack = ArrayDeque<Stroke>()
    private var open: LinkedHashMap<Int, IntArray>? = null // índice -> [antes, depois]

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    // ---------------------------------------------------------------- pinceladas
    fun beginStroke() { if (open == null) open = LinkedHashMap() }

    /** Fecha a pincelada. @return true se ela mudou alguma coisa (e portanto entrou no histórico) */
    fun endStroke(): Boolean {
        val changes = open ?: return false
        open = null
        val real = changes.filter { it.value[0] != it.value[1] }
        if (real.isEmpty()) return false
        undoStack.addLast(Stroke(real.keys.toIntArray(), real.values.map { it[0] }.toIntArray(), real.values.map { it[1] }.toIntArray()))
        redoStack.clear()
        while (undoStack.size > maxHistory) undoStack.removeFirst()
        return true
    }

    private inline fun <T> stroked(block: () -> T): T {
        val own = open == null
        if (own) beginStroke()
        try { return block() } finally { if (own) endStroke() }
    }

    // ---------------------------------------------------------------- regras de edição
    private fun allowed(x: Int, y: Int): Boolean {
        val region = SkinLayout.regionAt(x, y, skin.model) ?: return false
        return layerAllowed(region)
    }

    private fun layerAllowed(r: SkinRegion) = when (target) {
        EditTarget.ALL -> true
        EditTarget.BASE -> r.box.layer == SkinLayer.BASE
        EditTarget.OVERLAY -> r.box.layer == SkinLayer.OVERLAY
    }

    /** Escreve um pixel (respeitando as regras) e registra no histórico. @return true se a cor mudou */
    private fun put(x: Int, y: Int, argb: Int): Boolean {
        if (!allowed(x, y)) return false
        val index = y * SkinLayout.SIZE + x
        val old = skin.pixels[index]
        if (old == argb) return false
        val record = open!!.getOrPut(index) { intArrayOf(old, old) }
        record[1] = argb
        skin.pixels[index] = argb
        return true
    }

    private fun putSym(x: Int, y: Int, argb: Int): Int {
        var n = if (put(x, y, argb)) 1 else 0
        if (symmetry == Symmetry.MIRROR) {
            SkinLayout.mirror(x, y, skin.model)?.let { (mx, my) -> if ((mx != x || my != y) && put(mx, my, argb)) n++ }
        }
        return n
    }

    // ---------------------------------------------------------------- ferramentas
    /**
     * Lápis quadrado de [size] x [size] centrado em ([x],[y]). Com [withinFace], só pinta os pixels da MESMA face do corpo
     * que o centro: pintar no boneco 3D com pincel grande não vaza para a orelha, o ombro ou o que estiver ao lado na textura.
     * @return quantos pixels mudaram
     */
    fun pencil(x: Int, y: Int, argb: Int, size: Int = 1, withinFace: Boolean = false): Int = stroked {
        val s = size.coerceIn(1, 16)
        val start = -(s - 1) / 2
        val home = if (withinFace) SkinLayout.regionAt(x, y, skin.model) else null
        if (withinFace && home == null) return@stroked 0
        var n = 0
        for (dy in 0 until s) for (dx in 0 until s) {
            val px = x + start + dx
            val py = y + start + dy
            if (home != null && !home.rect.contains(px, py)) continue
            n += putSym(px, py, argb)
        }
        n
    }

    /** Borracha: pinta transparente (apaga também o que estiver por cima na camada permitida). */
    fun erase(x: Int, y: Int, size: Int = 1): Int = pencil(x, y, 0, size)

    /** Linha reta (Bresenham) entre dois pontos, com o lápis de [size]. */
    fun line(x0: Int, y0: Int, x1: Int, y1: Int, argb: Int, size: Int = 1, withinFace: Boolean = false): Int = stroked {
        var n = 0
        var x = x0; var y = y0
        val dx = abs(x1 - x0); val dy = -abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        while (true) {
            n += pencil(x, y, argb, size, withinFace)
            if (x == x1 && y == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; x += sx }
            if (e2 <= dx) { err += dx; y += sy }
        }
        n
    }

    /** Retângulo entre dois cantos, cheio ou só o contorno. */
    fun rect(x0: Int, y0: Int, x1: Int, y1: Int, argb: Int, filled: Boolean): Int = stroked {
        val l = min(x0, x1); val r = max(x0, x1); val t = min(y0, y1); val b = max(y0, y1)
        var n = 0
        for (y in t..b) for (x in l..r) if (filled || x == l || x == r || y == t || y == b) n += putSym(x, y, argb)
        n
    }

    /**
     * Balde: pinta os pixels vizinhos de mesma cor, mas SÓ dentro da mesma face do corpo (senão encheria a textura toda
     * a partir de um pixel transparente). Com simetria, enche também a face espelhada.
     */
    fun fill(x: Int, y: Int, argb: Int): Int = stroked {
        var n = fillRegion(x, y, argb)
        if (symmetry == Symmetry.MIRROR) {
            SkinLayout.mirror(x, y, skin.model)?.let { (mx, my) -> if (mx != x || my != y) n += fillRegion(mx, my, argb) }
        }
        n
    }

    private fun fillRegion(x: Int, y: Int, argb: Int): Int {
        val region = SkinLayout.regionAt(x, y, skin.model) ?: return 0
        if (!layerAllowed(region)) return 0
        val from = skin[x, y]
        if (from == argb) return 0
        var n = 0
        val queue = ArrayDeque<Int>()
        val seen = HashSet<Int>()
        queue.addLast(y * SkinLayout.SIZE + x)
        seen += queue.first()
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val cx = i % SkinLayout.SIZE; val cy = i / SkinLayout.SIZE
            if (put(cx, cy, argb)) n++
            for ((nx, ny) in listOf(cx + 1 to cy, cx - 1 to cy, cx to cy + 1, cx to cy - 1)) {
                if (!region.rect.contains(nx, ny)) continue
                val ni = ny * SkinLayout.SIZE + nx
                if (ni in seen || skin[nx, ny] != from) continue
                seen += ni
                queue.addLast(ni)
            }
        }
        return n
    }

    /** Conta-gotas: a cor do pixel (0 = transparente se estiver fora da textura). */
    fun pick(x: Int, y: Int): Int = if (x in 0 until SkinLayout.SIZE && y in 0 until SkinLayout.SIZE) skin[x, y] else 0

    /** Troca a skin inteira (importar PNG, aplicar modelo) como UMA ação desfazível, ignorando camada e simetria. */
    fun replaceAll(pixels: IntArray) {
        require(pixels.size == skin.pixels.size)
        val own = open == null
        if (own) beginStroke()
        for (i in pixels.indices) {
            val old = skin.pixels[i]
            if (old != pixels[i]) { open!!.getOrPut(i) { intArrayOf(old, old) }[1] = pixels[i]; skin.pixels[i] = pixels[i] }
        }
        if (own) endStroke()
    }

    // ---------------------------------------------------------------- histórico
    fun undo(): Boolean {
        endStroke()
        val s = undoStack.removeLastOrNull() ?: return false
        for (k in s.indices.indices) skin.pixels[s.indices[k]] = s.before[k]
        redoStack.addLast(s)
        return true
    }

    fun redo(): Boolean {
        val s = redoStack.removeLastOrNull() ?: return false
        for (k in s.indices.indices) skin.pixels[s.indices[k]] = s.after[k]
        undoStack.addLast(s)
        return true
    }
}
