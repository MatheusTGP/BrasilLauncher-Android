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

package com.matheustgp.worldmanager.map

import com.matheustgp.worldmanager.format.ChunkReader
import com.matheustgp.worldmanager.format.ChunkSurface
import com.matheustgp.worldmanager.world.Dimension
import com.matheustgp.worldmanager.format.RegionStore
import java.io.Closeable
import java.io.File

/** Onde ficam as regiões de cada dimensão. O jogo mudou o layout ao longo das versões; tenta os dois. */
object DimensionFolders {
    /** Pasta `region` da dimensão, ou `null` se o mundo ainda não tem essa dimensão. */
    @JvmStatic
    fun regionDir(worldDir: File, dimension: Dimension): File? {
        val candidates = when (dimension) {
            Dimension.Overworld -> listOf("region", "dimensions/minecraft/overworld/region")
            Dimension.Nether -> listOf("DIM-1/region", "dimensions/minecraft/the_nether/region")
            Dimension.End -> listOf("DIM1/region", "dimensions/minecraft/the_end/region")
            is Dimension.Other -> {
                val (ns, name) = dimension.id.split(':', limit = 2).let { if (it.size == 2) it[0] to it[1] else "minecraft" to it[0] }
                // Nome vindo do arquivo: só letras, números e _-. (sem barra nem ".."), para não sair da pasta do mundo
                if (!SAFE.matches(ns) || !SAFE.matches(name)) return null
                listOf("dimensions/$ns/$name/region")
            }
        }
        return candidates.map { File(worldDir, it) }.firstOrNull { it.isDirectory }
    }

    private val SAFE = Regex("[a-z0-9_.-]+")
}

/**
 * Um retrato do mundo visto de cima, em pixels (1 pixel = 1 bloco). Guarda a cor base, a altura e a profundidade da água de
 * cada coluna; [render] aplica o relevo (sombra pela diferença de altura) e a cor da água por profundidade.
 */
class MapSurface(
    /** Coordenada de bloco do canto (x mínimo, z mínimo) da área. */
    val minBlockX: Int,
    val minBlockZ: Int,
    val width: Int,
    val depth: Int
) {
    private val base = IntArray(width * depth)
    private val heights = IntArray(width * depth) { NO_HEIGHT }
    private val water = IntArray(width * depth)

    /** Quantos chunks já foram preenchidos. */
    var chunksLoaded: Int = 0
        private set

    /** Escreve um chunk (coordenadas de chunk globais). Parte do chunk fora da área é ignorada. */
    fun putChunk(chunkX: Int, chunkZ: Int, s: ChunkSurface) {
        chunksLoaded++
        for (z in 0 until 16) for (x in 0 until 16) {
            val px = chunkX * 16 + x - minBlockX
            val pz = chunkZ * 16 + z - minBlockZ
            if (px !in 0 until width || pz !in 0 until depth) continue
            val src = z * 16 + x
            val dst = pz * width + px
            base[dst] = s.colors[src]
            heights[dst] = s.heights[src]
            water[dst] = s.waterDepth[src]
        }
    }

    /** O pixel tem dados? */
    fun hasData(px: Int, pz: Int): Boolean = px in 0 until width && pz in 0 until depth && base[pz * width + px] != 0

    /** Altura do bloco de cima na posição de bloco, ou `null` se não carregou. */
    fun heightAt(blockX: Int, blockZ: Int): Int? {
        val px = blockX - minBlockX
        val pz = blockZ - minBlockZ
        if (px !in 0 until width || pz !in 0 until depth) return null
        return heights[pz * width + px].takeIf { it != NO_HEIGHT }
    }

    /** Gera os pixels ARGB (`width * depth`, linha a linha). Coluna sem dados fica transparente. */
    fun render(out: IntArray = IntArray(width * depth)): IntArray {
        for (pz in 0 until depth) for (px in 0 until width) {
            val i = pz * width + px
            val color = base[i]
            if (color == 0) { out[i] = 0; continue }
            if (color == BlockColors.WATER) {
                out[i] = waterColor(water[i])
                continue
            }
            // Relevo: compara com o vizinho do norte (z - 1); mais alto = mais claro, mais baixo = mais escuro
            val north = if (pz > 0) heights[i - width] else NO_HEIGHT
            val dh = if (north == NO_HEIGHT || heights[i] == NO_HEIGHT) 0 else (heights[i] - north).coerceIn(-4, 4)
            out[i] = scale(color, (0.86f + 0.07f * dh).coerceIn(0.6f, 1.06f))
        }
        return out
    }

    private fun waterColor(depth: Int): Int {
        // Raso = azul claro; fundo = azul escuro
        val t = (depth.coerceIn(1, 16) - 1) / 15f
        fun mix(a: Int, b: Int) = (a + (b - a) * t).toInt()
        return (0xFF shl 24) or (mix(0x5F, 0x1B) shl 16) or (mix(0x8C, 0x2F) shl 8) or mix(0xE8, 0x7A)
    }

    private fun scale(color: Int, f: Float): Int {
        fun ch(shift: Int) = (((color shr shift) and 0xFF) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    companion object {
        const val NO_HEIGHT = Int.MIN_VALUE
    }
}

/** Quem acompanha o progresso do mapa. Chamado na thread que está renderizando. */
fun interface MapProgress {
    fun onProgress(chunksDone: Int, chunksTotal: Int, surface: MapSurface)
}

/**
 * Monta o mapa de uma dimensão lendo os chunks do centro para fora (o que está perto do jogador aparece primeiro).
 * Só leitura. Pode ser cancelado a qualquer momento. Rode fora da thread principal.
 */
class MapRenderer(private val worldDir: File, private val dimension: Dimension) : Closeable {
    private var store: RegionStore? = null

    /** O mundo tem regiões para esta dimensão? */
    fun isAvailable(): Boolean = DimensionFolders.regionDir(worldDir, dimension) != null

    /**
     * @param centerBlockX centro do mapa (bloco), por exemplo a posição do jogador
     * @param radiusChunks raio em chunks (um raio de 10 lê até 21x21 = 441 chunks)
     * @param progress chamado de tempos em tempos (e no fim) com o mapa até agora
     * @param isCancelled devolva `true` para parar
     */
    @JvmOverloads
    fun render(
        centerBlockX: Int,
        centerBlockZ: Int,
        radiusChunks: Int,
        progress: MapProgress? = null,
        isCancelled: () -> Boolean = { false }
    ): MapSurface {
        val radius = radiusChunks.coerceIn(1, MAX_RADIUS)
        val cx = Math.floorDiv(centerBlockX, 16)
        val cz = Math.floorDiv(centerBlockZ, 16)
        val size = (radius * 2 + 1) * 16
        val surface = MapSurface((cx - radius) * 16, (cz - radius) * 16, size, size)
        val regionDir = DimensionFolders.regionDir(worldDir, dimension)
        val total = (radius * 2 + 1) * (radius * 2 + 1)
        if (regionDir == null) {
            progress?.onProgress(total, total, surface)
            return surface
        }
        val regions = store ?: RegionStore(regionDir).also { store = it }
        val maxY = if (dimension == Dimension.Nether) NETHER_START_Y else Int.MAX_VALUE
        var done = 0
        var sinceReport = 0
        for (r in 0..radius) {
            for (dz in -r..r) for (dx in -r..r) {
                if (maxOf(Math.abs(dx), Math.abs(dz)) != r) continue // só a "casca" do anel atual
                if (isCancelled()) return surface
                regions.readChunk(cx + dx, cz + dz)?.let { tag ->
                    ChunkReader.readSurface(tag, maxY)?.let { surface.putChunk(cx + dx, cz + dz, it) }
                }
                done++
                if (++sinceReport >= REPORT_EVERY) {
                    sinceReport = 0
                    progress?.onProgress(done, total, surface)
                }
            }
        }
        progress?.onProgress(done, total, surface)
        return surface
    }

    override fun close() {
        store?.close()
        store = null
    }

    companion object {
        const val MAX_RADIUS = 32
        private const val REPORT_EVERY = 24

        /** O teto do Nether é de bedrock (y 127): começa logo abaixo, para o mapa mostrar as cavernas e não o teto. */
        private const val NETHER_START_Y = 120
    }
}
