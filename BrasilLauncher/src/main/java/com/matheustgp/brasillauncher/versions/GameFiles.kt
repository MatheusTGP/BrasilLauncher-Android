/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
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

package com.matheustgp.brasillauncher.versions

import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Arquivos de jogo que o editor de instância mexe: servidores (servers.dat), mundos (saves/) e opções (options.txt).
 * Todos relativos à pasta do jogo da versão (`Version.getGameDir()`).
 */

// ---------- NBT mínimo (sem compressão) ----------

/** Árvore NBT genérica: lê e grava de volta sem perder campos que o launcher não conhece. */
class Nbt private constructor(val type: Int, var value: Any?) {
    @Suppress("UNCHECKED_CAST")
    val map get() = value as LinkedHashMap<String, Nbt>

    @Suppress("UNCHECKED_CAST")
    val list get() = (value as ListValue).items

    class ListValue(val elementType: Int, val items: MutableList<Nbt>)

    fun string(): String? = if (type == STRING) value as String else null

    companion object {
        const val END = 0; const val BYTE = 1; const val SHORT = 2; const val INT = 3; const val LONG = 4
        const val FLOAT = 5; const val DOUBLE = 6; const val BYTE_ARRAY = 7; const val STRING = 8
        const val LIST = 9; const val COMPOUND = 10; const val INT_ARRAY = 11; const val LONG_ARRAY = 12

        fun string(text: String) = Nbt(STRING, text)
        fun byte(v: Int) = Nbt(BYTE, v.toByte())
        fun compound() = Nbt(COMPOUND, LinkedHashMap<String, Nbt>())
        fun list(elementType: Int) = Nbt(LIST, ListValue(elementType, mutableListOf()))

        /** Lê um arquivo NBT: tag raiz (tipo, nome) seguida do conteúdo. */
        fun read(file: File): Nbt = DataInputStream(file.inputStream().buffered()).use {
            val type = it.readUnsignedByte()
            it.readUTF()
            readPayload(it, type)
        }

        private fun readPayload(input: DataInputStream, type: Int): Nbt = when (type) {
            BYTE -> Nbt(type, input.readByte())
            SHORT -> Nbt(type, input.readShort())
            INT -> Nbt(type, input.readInt())
            LONG -> Nbt(type, input.readLong())
            FLOAT -> Nbt(type, input.readFloat())
            DOUBLE -> Nbt(type, input.readDouble())
            BYTE_ARRAY -> Nbt(type, ByteArray(input.readInt()).also { input.readFully(it) })
            STRING -> Nbt(type, input.readUTF())
            INT_ARRAY -> Nbt(type, IntArray(input.readInt()) { input.readInt() })
            LONG_ARRAY -> Nbt(type, LongArray(input.readInt()) { input.readLong() })
            LIST -> {
                val elementType = input.readUnsignedByte()
                val size = input.readInt()
                Nbt(type, ListValue(elementType, MutableList(size) { readPayload(input, elementType) }))
            }
            COMPOUND -> {
                val map = LinkedHashMap<String, Nbt>()
                while (true) {
                    val childType = input.readUnsignedByte()
                    if (childType == END) break
                    val name = input.readUTF()
                    map[name] = readPayload(input, childType)
                }
                Nbt(type, map)
            }
            else -> throw IllegalArgumentException("Tag NBT desconhecida: $type")
        }
    }

    fun write(file: File) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeByte(type)
            it.writeUTF("")
            writePayload(it)
        }
        file.parentFile?.mkdirs()
        file.writeBytes(bytes.toByteArray())
    }

    private fun writePayload(out: DataOutputStream) {
        when (type) {
            BYTE -> out.writeByte((value as Byte).toInt())
            SHORT -> out.writeShort((value as Short).toInt())
            INT -> out.writeInt(value as Int)
            LONG -> out.writeLong(value as Long)
            FLOAT -> out.writeFloat(value as Float)
            DOUBLE -> out.writeDouble(value as Double)
            BYTE_ARRAY -> (value as ByteArray).let { out.writeInt(it.size); out.write(it) }
            STRING -> out.writeUTF(value as String)
            INT_ARRAY -> (value as IntArray).let { out.writeInt(it.size); it.forEach(out::writeInt) }
            LONG_ARRAY -> (value as LongArray).let { out.writeInt(it.size); it.forEach(out::writeLong) }
            LIST -> (value as ListValue).let { l ->
                out.writeByte(l.elementType)
                out.writeInt(l.items.size)
                l.items.forEach { it.writePayload(out) }
            }
            COMPOUND -> {
                map.forEach { (name, tag) ->
                    out.writeByte(tag.type)
                    out.writeUTF(name)
                    tag.writePayload(out)
                }
                out.writeByte(END)
            }
        }
    }
}

// ---------- Servidores ----------

class GameServer(val name: String, val address: String)

class ServersFile(gameDir: File) {
    private val file = File(gameDir, "servers.dat")

    private fun root(): Nbt = runCatching { if (file.exists()) Nbt.read(file) else null }.getOrNull()
        ?.takeIf { it.type == Nbt.COMPOUND }
        ?: Nbt.compound()

    private fun serversOf(root: Nbt): Nbt =
        root.map.getOrPut("servers") { Nbt.list(Nbt.COMPOUND) }.takeIf { it.type == Nbt.LIST }
            ?: Nbt.list(Nbt.COMPOUND).also { root.map["servers"] = it }

    fun list(): List<GameServer> = serversOf(root()).list.mapNotNull { entry ->
        if (entry.type != Nbt.COMPOUND) return@mapNotNull null
        GameServer(entry.map["name"]?.string().orEmpty(), entry.map["ip"]?.string().orEmpty())
    }

    fun add(name: String, address: String) {
        val root = root()
        val servers = serversOf(root)
        val entry = Nbt.compound().apply {
            map["name"] = Nbt.string(name)
            map["ip"] = Nbt.string(address)
        }
        servers.list.add(entry)
        root.write(file)
    }

    fun remove(index: Int) {
        val root = root()
        val servers = serversOf(root)
        if (index in servers.list.indices) servers.list.removeAt(index)
        root.write(file)
    }
}

// ---------- Mundos ----------

class GameWorld(val folder: String, val lastModified: Long)

object Worlds {
    fun list(gameDir: File): List<GameWorld> = File(gameDir, "saves").listFiles { f -> f.isDirectory && File(f, "level.dat").exists() }
        ?.map { GameWorld(it.name, File(it, "level.dat").lastModified()) }
        ?.sortedByDescending { it.lastModified }
        .orEmpty()
}

// ---------- options.txt ----------

/** Linhas `chave:valor` do options.txt; guarda a ordem e as linhas que não têm esse formato. */
class OptionsFile(gameDir: File) {
    val file = File(gameDir, "options.txt")
    private val lines = mutableListOf<Pair<String?, String>>() // (chave, valor) ou (null, linha inteira)

    fun exists() = file.exists()

    fun load(): OptionsFile {
        lines.clear()
        if (!file.exists()) return this
        file.readLines().forEach { line ->
            val split = line.indexOf(':')
            if (split > 0) lines += line.substring(0, split) to line.substring(split + 1) else lines += null to line
        }
        return this
    }

    fun entries(): List<Pair<String, String>> = lines.mapNotNull { (k, v) -> k?.let { it to v } }

    fun set(key: String, value: String) {
        val index = lines.indexOfFirst { it.first == key }
        if (index >= 0) lines[index] = key to value
    }

    fun save() {
        file.writeText(lines.joinToString("\n") { (k, v) -> if (k == null) v else "$k:$v" } + "\n")
    }
}

// ---------- Jogar direto num mundo/servidor ----------

/**
 * "Quick Play" do Minecraft 1.20+: `--quickPlaySingleplayer <pasta>` e `--quickPlayMultiplayer <endereço>`.
 * Os argumentos vão por um arquivo porque o jogo roda em outro processo; o lançamento os consome uma única vez.
 */
object QuickPlay {
    @Volatile private var launchRequested = false

    private fun file() = File(PathManager.DIR_CACHE, "quickplay_args.txt")

    /** Minecraft 1.20 ou mais novo (inclui a numeração nova, tipo 26.x). */
    fun supports(minecraftVersion: String?): Boolean {
        val parts = minecraftVersion?.split('.', '-')?.mapNotNull { it.toIntOrNull() } ?: return false
        val major = parts.getOrNull(0) ?: return false
        val minor = parts.getOrNull(1) ?: 0
        return major > 1 || (major == 1 && minor >= 20)
    }

    fun requestWorld(folder: String) = request(listOf("--quickPlaySingleplayer", folder))

    fun requestServer(address: String) = request(listOf("--quickPlayMultiplayer", address))

    private fun request(args: List<String>) {
        file().writeText(args.joinToString("\n"))
        launchRequested = true
    }

    /** Descarta um pedido antigo (o botão Jogar normal não deve herdar um mundo/servidor de antes). */
    fun clear() { runCatching { file().delete() } }

    /** A tela inicial chama isto ao abrir: se houve um pedido, ela inicia o jogo. */
    fun takeLaunchRequest(): Boolean = launchRequested.also { launchRequested = false }

    /** Chamado na montagem dos argumentos do jogo. Devolve (e apaga) os argumentos pendentes; qualquer erro = sem argumentos. */
    @JvmStatic
    fun consumeArgs(): List<String> = runCatching {
        val f = file()
        if (!f.exists()) emptyList() else f.readLines().filter { it.isNotBlank() }.also { f.delete() }
    }.getOrDefault(emptyList())
}
