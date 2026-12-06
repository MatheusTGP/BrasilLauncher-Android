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

import java.io.IOException

/** JSON inválido ou fora dos limites. */
class JsonException(message: String) : IOException(message)

/**
 * Leitor de JSON mínimo (o módulo não depende de nenhuma biblioteca). Devolve tipos simples:
 * `Map<String, Any?>`, `List<Any?>`, `String`, `Double`/`Long` (números), `Boolean` e `null`.
 * Serve para as conquistas, estatísticas, arquivos de idioma e definições de conquistas do jogo.
 */
object Json {
    private const val MAX_DEPTH = 128

    @JvmStatic
    @Throws(JsonException::class)
    fun parse(text: String): Any? {
        val p = Parser(text.removePrefix("﻿"))
        val value = p.value(0)
        p.skipSpace()
        if (!p.atEnd()) throw JsonException("texto sobrando depois do JSON na posição ${p.pos}")
        return value
    }

    /** Atalhos para ler o resultado sem `as`: devolvem `null` se o tipo não bater. */
    @Suppress("UNCHECKED_CAST")
    fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    fun Any?.asList(): List<Any?>? = this as? List<Any?>

    fun Any?.asString(): String? = this as? String
    fun Any?.asLong(): Long? = (this as? Number)?.toLong()
    fun Any?.asBool(): Boolean? = this as? Boolean

    private class Parser(private val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun skipSpace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonException("JSON aninhado demais")
            skipSpace()
            if (atEnd()) throw JsonException("JSON terminou antes do esperado")
            return when (val c = s[pos]) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw JsonException("caractere inesperado '$c' na posição $pos")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw JsonException("esperava '$word' na posição $pos")
            pos += word.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipSpace()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipSpace()
                if (peek() != '"') throw JsonException("esperava o nome de um campo na posição $pos")
                val key = string()
                skipSpace()
                if (peek() != ':') throw JsonException("esperava ':' na posição $pos")
                pos++
                map[key] = value(depth + 1)
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw JsonException("esperava ',' ou '}' na posição $pos")
                }
            }
        }

        private fun array(depth: Int): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipSpace()
            if (peek() == ']') { pos++; return list }
            while (true) {
                list.add(value(depth + 1))
                skipSpace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw JsonException("esperava ',' ou ']' na posição $pos")
                }
            }
        }

        private fun string(): String {
            pos++ // "
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonException("texto sem aspas de fechamento")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw JsonException("escape incompleto")
                        when (val e = s[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("\\u incompleto")
                                sb.append(s.substring(pos, pos + 4).toIntOrNull(16)?.toChar() ?: throw JsonException("\\u inválido"))
                                pos += 4
                            }
                            else -> throw JsonException("escape inválido \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            val text = s.substring(start, pos)
            return text.toLongOrNull() ?: text.toDoubleOrNull() ?: throw JsonException("número inválido '$text'")
        }

        private fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'
    }
}
