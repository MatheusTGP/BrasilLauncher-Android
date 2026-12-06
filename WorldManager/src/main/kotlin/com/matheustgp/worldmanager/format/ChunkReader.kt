/*
 * WorldManager - Minecraft: Java Edition world library (NBT, regions, maps, player data)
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

package com.matheustgp.worldmanager.format

import com.matheustgp.worldmanager.map.BlockColors
import com.matheustgp.worldmanager.format.Tag

/**
 * A "superfície" de um chunk visto de cima: para cada uma das 16x16 colunas, a cor do bloco mais alto que conta, a altura
 * dele e, se for água, a profundidade. Índice da coluna: `z * 16 + x`.
 */
class ChunkSurface(
    /** Cor ARGB do bloco, [BlockColors.WATER] para água, ou 0 se a coluna não tem nada (ainda). */
    val colors: IntArray,
    val heights: IntArray,
    /** Profundidade da água (em blocos) nas colunas de água; 0 nas demais. */
    val waterDepth: IntArray
)

/**
 * Lê o NBT de um chunk e devolve a [ChunkSurface]. Entende os três formatos de blocos que o jogo já usou:
 *  - **1.18+**: `sections[].block_states` (paleta + dados, sem `Level`);
 *  - **1.13 a 1.17**: `Level.Sections[].Palette/BlockStates`;
 *  - **1.2.1 a 1.12**: `Level.Sections[].Blocks/Add/Data` (ids numéricos).
 * Chunk ainda em geração, sem seções ou em formato desconhecido devolve `null`.
 */
object ChunkReader {
    private const val SECTION_BLOCKS = 4096
    private const val MAX_WATER_SCAN = 24

    /** Primeira versão de dados (20w17a, 1.16) em que os índices da paleta deixaram de atravessar o limite entre longs. */
    private const val NO_SPANNING_DATA_VERSION = 2529

    /** @param maxY ignora blocos acima desta altura (o Nether tem teto de bedrock em 127; começa-se logo abaixo) */
    @JvmStatic
    @JvmOverloads
    fun readSurface(root: Tag.CompoundTag, maxY: Int = Int.MAX_VALUE): ChunkSurface? {
        val level = root.compound("Level")
        val holder = level ?: root
        val status = holder.string("Status")
        if (status != null && !status.endsWith("full")) return null // chunk ainda sendo gerado
        val dataVersion = root.int("DataVersion") ?: 0
        val sectionTags = holder.list(if (level != null) "Sections" else "sections") ?: return null

        val sections = HashMap<Int, Section>()
        for (t in sectionTags.items) {
            val c = t as? Tag.CompoundTag ?: continue
            val y = c.int("Y") ?: continue
            parseSection(c, dataVersion)?.let { sections[y] = it }
        }
        if (sections.isEmpty()) return null

        val ordered = sections.entries.sortedByDescending { it.key }
        val colors = IntArray(256)
        val heights = IntArray(256)
        val water = IntArray(256)
        for (z in 0 until 16) for (x in 0 until 16) {
            val col = z * 16 + x
            scan@ for ((sectionY, section) in ordered) {
                if (section.isEmpty) continue
                for (ly in 15 downTo 0) {
                    val y = sectionY * 16 + ly
                    if (y > maxY) continue
                    val c = section.colorAt((ly * 16 + z) * 16 + x)
                    if (c == BlockColors.SKIP) continue
                    colors[col] = c
                    heights[col] = y
                    if (c == BlockColors.WATER) water[col] = waterDepth(sections, x, y, z)
                    break@scan
                }
            }
        }
        return ChunkSurface(colors, heights, water)
    }

    /** Conta quantos blocos de água há de [y] para baixo (até um limite): dá o tom mais claro ou mais escuro no mapa. */
    private fun waterDepth(sections: Map<Int, Section>, x: Int, y: Int, z: Int): Int {
        var depth = 0
        var cy = y
        while (depth < MAX_WATER_SCAN) {
            val section = sections[Math.floorDiv(cy, 16)] ?: break
            val c = section.colorAt((Math.floorMod(cy, 16) * 16 + z) * 16 + x)
            if (c != BlockColors.WATER) break
            depth++
            cy--
        }
        return depth
    }

    /** Uma seção de 16x16x16 blocos já convertida para "cor por posição" (ordem YZX: `(y*16 + z)*16 + x`). */
    private class Section(val isEmpty: Boolean, val colorAt: (Int) -> Int)

    private fun parseSection(c: Tag.CompoundTag, dataVersion: Int): Section? = when {
        c.has("block_states") -> modernSection(c.compound("block_states"), spanning = false)
        c.has("Palette") -> modernSection(c, spanning = dataVersion < NO_SPANNING_DATA_VERSION, paletteKey = "Palette", dataKey = "BlockStates")
        c.has("Blocks") -> legacySection(c)
        else -> null
    }

    /** Seção com paleta (1.13+). A paleta diz o bloco de cada índice; os dados são os índices empacotados em longs. */
    private fun modernSection(
        tag: Tag.CompoundTag?,
        spanning: Boolean,
        paletteKey: String = "palette",
        dataKey: String = "data"
    ): Section? {
        tag ?: return null
        val palette = tag.list(paletteKey)?.items?.map { (it as? Tag.CompoundTag)?.string("Name") ?: "minecraft:air" } ?: return null
        if (palette.isEmpty()) return null
        val paletteColors = IntArray(palette.size) { BlockColors.forName(palette[it]) }
        if (palette.size == 1 || tag.longArray(dataKey) == null) {
            val only = paletteColors[0]
            return Section(only == BlockColors.SKIP) { only }
        }
        val data = tag.longArray(dataKey)!!
        val bits = maxOf(4, 32 - Integer.numberOfLeadingZeros(palette.size - 1))
        val indices = unpack(data, bits, spanning) ?: return null
        val empty = paletteColors.all { it == BlockColors.SKIP }
        return Section(empty) { i -> paletteColors.getOrElse(indices[i]) { BlockColors.SKIP } }
    }

    /**
     * Desempacota 4096 índices de [bits] bits cada. Desde a 1.16 cada long guarda `64 / bits` índices inteiros (sobra no fim);
     * antes, os índices podiam atravessar de um long para o próximo ([spanning]).
     */
    internal fun unpack(data: LongArray, bits: Int, spanning: Boolean): IntArray? {
        val out = IntArray(SECTION_BLOCKS)
        val mask = (1L shl bits) - 1
        if (spanning) {
            if (data.size * 64L < SECTION_BLOCKS.toLong() * bits) return null
            for (i in 0 until SECTION_BLOCKS) {
                val bitIndex = i.toLong() * bits
                val li = (bitIndex shr 6).toInt()
                val shift = (bitIndex and 63).toInt()
                var v = data[li] ushr shift
                if (shift + bits > 64) v = v or (data[li + 1] shl (64 - shift))
                out[i] = (v and mask).toInt()
            }
        } else {
            val perLong = 64 / bits
            if (data.size.toLong() * perLong < SECTION_BLOCKS) return null
            for (i in 0 until SECTION_BLOCKS) {
                out[i] = ((data[i / perLong] ushr ((i % perLong) * bits)) and mask).toInt()
            }
        }
        return out
    }

    /** Seção no formato antigo: id numérico em `Blocks` (+ `Add` para ids acima de 255) e o "data" em `Data`. */
    private fun legacySection(c: Tag.CompoundTag): Section? {
        val blocks = (c["Blocks"] as? Tag.ByteArrayTag)?.value ?: return null
        if (blocks.size < SECTION_BLOCKS) return null
        val add = (c["Add"] as? Tag.ByteArrayTag)?.value
        val data = (c["Data"] as? Tag.ByteArrayTag)?.value
        if (blocks.all { it.toInt() == 0 } && add == null) return Section(true) { BlockColors.SKIP }
        return Section(false) { i ->
            val id = (blocks[i].toInt() and 0xFF) or (nibble(add, i) shl 8)
            BlockColors.forLegacyId(id, nibble(data, i))
        }
    }

    private fun nibble(array: ByteArray?, index: Int): Int {
        if (array == null || array.size <= index / 2) return 0
        val b = array[index / 2].toInt()
        return if (index and 1 == 0) b and 0x0F else (b shr 4) and 0x0F
    }
}
