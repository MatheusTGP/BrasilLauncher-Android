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

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/** Erro ao ler um arquivo NBT (formato inválido, truncado ou fora dos limites de segurança). */
class NbtException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Valores de um arquivo NBT do Minecraft: Java Edition, big-endian. */
sealed class Tag {
    data class ByteTag(val value: Byte) : Tag()
    data class ShortTag(val value: Short) : Tag()
    data class IntTag(val value: Int) : Tag()
    data class LongTag(val value: Long) : Tag()
    data class FloatTag(val value: Float) : Tag()
    data class DoubleTag(val value: Double) : Tag()
    class ByteArrayTag(val value: ByteArray) : Tag()
    data class StringTag(val value: String) : Tag()
    class ListTag(val items: List<Tag>) : Tag()
    class IntArrayTag(val value: IntArray) : Tag()
    class LongArrayTag(val value: LongArray) : Tag()
    class CompoundTag(val entries: Map<String, Tag>) : Tag() {
        operator fun get(name: String): Tag? = entries[name]
        fun has(name: String) = entries.containsKey(name)

        fun compound(name: String): CompoundTag? = entries[name] as? CompoundTag
        fun list(name: String): ListTag? = entries[name] as? ListTag
        fun string(name: String): String? = (entries[name] as? StringTag)?.value
        fun intArray(name: String): IntArray? = (entries[name] as? IntArrayTag)?.value
        fun longArray(name: String): LongArray? = (entries[name] as? LongArrayTag)?.value

        /** Qualquer número (byte, short, int, long, float, double) como [Number]; o jogo mudou o tipo de vários campos ao longo das versões. */
        fun number(name: String): Number? = when (val t = entries[name]) {
            is ByteTag -> t.value
            is ShortTag -> t.value
            is IntTag -> t.value
            is LongTag -> t.value
            is FloatTag -> t.value
            is DoubleTag -> t.value
            else -> null
        }

        fun int(name: String): Int? = number(name)?.toInt()
        fun long(name: String): Long? = number(name)?.toLong()
        fun double(name: String): Double? = number(name)?.toDouble()
        fun bool(name: String): Boolean? = number(name)?.let { it.toInt() != 0 }
    }
}

/**
 * Leitor de NBT. Aceita o arquivo comprimido (gzip: `level.dat`, `playerdata`) ou em zlib (chunks nas regiões) ou cru.
 *
 * Segurança: profundidade máxima (como o jogo, 512), tamanho máximo do conteúdo descomprimido e tamanho máximo de listas e
 * arrays, para um arquivo corrompido ou malicioso não gastar a memória do aparelho.
 */
object Nbt {
    const val MAX_DEPTH = 512
    const val DEFAULT_MAX_BYTES = 128L * 1024 * 1024
    private const val MAX_ELEMENTS = 8 * 1024 * 1024

    /** Lê o arquivo (descobre sozinho o tipo de compressão). */
    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun readFile(file: File, maxBytes: Long = DEFAULT_MAX_BYTES): Tag.CompoundTag =
        file.inputStream().buffered().use { read(it, maxBytes) }

    /** Lê de um fluxo, descobrindo a compressão pelos primeiros bytes. */
    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun read(input: InputStream, maxBytes: Long = DEFAULT_MAX_BYTES): Tag.CompoundTag {
        val buffered = if (input.markSupported()) input else BufferedInputStream(input)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val decoded: InputStream = when {
            b0 == 0x1f && b1 == 0x8b -> GZIPInputStream(buffered)
            b0 == 0x78 -> InflaterInputStream(buffered) // zlib: cabeçalho 0x78 (chunks de região)
            else -> buffered
        }
        return parse(LimitedInputStream(decoded, maxBytes))
    }

    @JvmStatic
    @Throws(IOException::class)
    fun readBytes(bytes: ByteArray, maxBytes: Long = DEFAULT_MAX_BYTES): Tag.CompoundTag = read(ByteArrayInputStream(bytes), maxBytes)

    private fun parse(stream: InputStream): Tag.CompoundTag = try {
        val data = DataInputStream(stream)
        val type = data.readUnsignedByte()
        if (type != TAG_COMPOUND) throw NbtException("o NBT precisa começar por um compound (veio o tipo $type)")
        data.readUTF() // nome da raiz (quase sempre vazio)
        readCompound(data, 1)
    } catch (e: NbtException) {
        throw e
    } catch (e: IOException) {
        throw NbtException("NBT inválido ou truncado: ${e.message}", e)
    }

    private fun readCompound(data: DataInputStream, depth: Int): Tag.CompoundTag {
        checkDepth(depth)
        val map = LinkedHashMap<String, Tag>()
        while (true) {
            val type = data.readUnsignedByte()
            if (type == TAG_END) break
            val name = data.readUTF()
            map[name] = readPayload(data, type, depth + 1)
        }
        return Tag.CompoundTag(map)
    }

    private fun readPayload(data: DataInputStream, type: Int, depth: Int): Tag {
        checkDepth(depth)
        return when (type) {
            1 -> Tag.ByteTag(data.readByte())
            2 -> Tag.ShortTag(data.readShort())
            3 -> Tag.IntTag(data.readInt())
            4 -> Tag.LongTag(data.readLong())
            5 -> Tag.FloatTag(data.readFloat())
            6 -> Tag.DoubleTag(data.readDouble())
            7 -> Tag.ByteArrayTag(ByteArray(length(data)).also { data.readFully(it) })
            8 -> Tag.StringTag(data.readUTF())
            9 -> {
                val itemType = data.readUnsignedByte()
                val n = length(data)
                if (n > 0 && itemType == TAG_END) throw NbtException("lista com tipo inválido")
                val items = ArrayList<Tag>(minOf(n, 1024))
                repeat(n) { items.add(readPayload(data, itemType, depth + 1)) }
                Tag.ListTag(items)
            }
            10 -> readCompound(data, depth)
            11 -> Tag.IntArrayTag(IntArray(length(data)).also { for (i in it.indices) it[i] = data.readInt() })
            12 -> Tag.LongArrayTag(LongArray(length(data)).also { for (i in it.indices) it[i] = data.readLong() })
            else -> throw NbtException("tipo de tag desconhecido: $type")
        }
    }

    private fun length(data: DataInputStream): Int {
        val n = data.readInt()
        if (n < 0 || n > MAX_ELEMENTS) throw NbtException("tamanho de lista/array fora do limite: $n")
        return n
    }

    private fun checkDepth(depth: Int) {
        if (depth > MAX_DEPTH) throw NbtException("NBT aninhado demais (limite $MAX_DEPTH)")
    }

    private const val TAG_END = 0
    private const val TAG_COMPOUND = 10

    /** Corta a leitura quando o conteúdo descomprimido passa do limite (proteção contra "zip bomb"). */
    private class LimitedInputStream(private val source: InputStream, private val limit: Long) : InputStream() {
        private var count = 0L

        override fun read(): Int {
            val b = source.read()
            if (b >= 0 && ++count > limit) throw NbtException("NBT maior que o limite de $limit bytes")
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = source.read(b, off, len)
            if (n > 0) {
                count += n
                if (count > limit) throw NbtException("NBT maior que o limite de $limit bytes")
            }
            return n
        }

        override fun close() = source.close()
    }
}
