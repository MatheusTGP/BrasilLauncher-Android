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

import com.matheustgp.worldmanager.format.Nbt
import com.matheustgp.worldmanager.format.Tag
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * Um arquivo de região do Minecraft (`r.<x>.<z>.mca`, formato Anvil): 32x32 chunks.
 *
 * Só leitura. O cabeçalho (4 KiB de posições) fica em memória; cada chunk é lido sob demanda, sem carregar a região inteira.
 * Chunk ausente, corrompido ou num formato que não lemos devolve `null` (nunca derruba a leitura do mapa).
 */
class RegionFile(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val length = raf.length()
    private val header = ByteArray(HEADER_BYTES)

    init {
        if (length < SECTOR * 2) {
            raf.close()
            throw IOException("região incompleta: ${file.name}")
        }
        raf.readFully(header)
    }

    /** O chunk existe neste arquivo? (coordenadas locais 0 a 31) */
    fun hasChunk(localX: Int, localZ: Int): Boolean = sectorOffset(localX, localZ) != 0

    /** Lê o NBT do chunk, ou `null` se não existe, está corrompido ou usa compressão que não lemos (LZ4 e chunk externo). */
    fun readChunk(localX: Int, localZ: Int): Tag.CompoundTag? {
        val index = entryIndex(localX, localZ)
        val offset = ((header[index].toInt() and 0xFF) shl 16) or ((header[index + 1].toInt() and 0xFF) shl 8) or (header[index + 2].toInt() and 0xFF)
        val sectors = header[index + 3].toInt() and 0xFF
        if (offset == 0 || sectors == 0) return null
        val start = offset.toLong() * SECTOR
        if (start + 5 > length) return null
        return try {
            synchronized(raf) {
                raf.seek(start)
                val size = raf.readInt()
                // O tamanho precisa caber nos setores reservados e no arquivo (protege contra cabeçalho corrompido)
                if (size <= 1 || size > sectors * SECTOR || start + 4 + size > length || size > MAX_CHUNK_BYTES) return null
                val compression = raf.readUnsignedByte()
                val payload = ByteArray(size - 1)
                raf.readFully(payload)
                Nbt.read(decompress(compression, payload) ?: return null, maxBytes = MAX_CHUNK_NBT_BYTES)
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun decompress(type: Int, payload: ByteArray): InputStream? = when (type) {
        1 -> GZIPInputStream(ByteArrayInputStream(payload))
        2 -> InflaterInputStream(ByteArrayInputStream(payload))
        3 -> ByteArrayInputStream(payload)
        else -> null // 4 = LZ4 (1.20.5+, opcional) e 128+ = chunk gigante em arquivo .mcc: ainda não lemos
    }

    private fun entryIndex(localX: Int, localZ: Int) = 4 * ((localX and 31) + (localZ and 31) * 32)

    private fun sectorOffset(localX: Int, localZ: Int): Int {
        val i = entryIndex(localX, localZ)
        return ((header[i].toInt() and 0xFF) shl 16) or ((header[i + 1].toInt() and 0xFF) shl 8) or (header[i + 2].toInt() and 0xFF)
    }

    override fun close() = raf.close()

    companion object {
        const val SECTOR = 4096
        private const val HEADER_BYTES = 4096
        private const val MAX_CHUNK_BYTES = 8 * 1024 * 1024
        private const val MAX_CHUNK_NBT_BYTES = 32L * 1024 * 1024
    }
}

/**
 * Abre as regiões de uma dimensão sob demanda e mantém poucas abertas ao mesmo tempo (as últimas usadas).
 * Pede chunks por coordenada de chunk global; região que não existe vira `null`.
 */
class RegionStore(private val regionDir: File, private val maxOpen: Int = 4) : Closeable {
    private val open = object : LinkedHashMap<Long, RegionFile?>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, RegionFile?>): Boolean {
            val remove = size > maxOpen
            if (remove) eldest.value?.close()
            return remove
        }
    }

    fun readChunk(chunkX: Int, chunkZ: Int): Tag.CompoundTag? {
        val rx = Math.floorDiv(chunkX, 32)
        val rz = Math.floorDiv(chunkZ, 32)
        val key = (rx.toLong() shl 32) xor (rz.toLong() and 0xFFFFFFFFL)
        // containsKey: região que não existe fica guardada como null e não é procurada no disco a cada chunk
        if (!open.containsKey(key)) {
            val f = File(regionDir, "r.$rx.$rz.mca")
            open[key] = if (f.isFile) try { RegionFile(f) } catch (_: IOException) { null } else null
        }
        val region = open[key] ?: return null
        return region.readChunk(Math.floorMod(chunkX, 32), Math.floorMod(chunkZ, 32))
    }

    override fun close() {
        open.values.forEach { it?.close() }
        open.clear()
    }
}
