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

package com.matheustgp.textureviewer

/**
 * Leitor de JSON mínimo e sem dependências, para `pack.mcmeta`, modelos e blockstates. Devolve: Map (objeto), List (lista),
 * String, Double (número), Boolean ou null. Rejeita aninhamento maior que [MAX_DEPTH] (arquivo malicioso não estoura a pilha).
 */
object MiniJson {
    const val MAX_DEPTH = 64

    class JsonException(message: String) : Exception(message)

    /** @return o valor, ou null se o texto não for JSON válido (nunca lança). */
    fun parseOrNull(text: String): Any? = try { parse(text) } catch (e: JsonException) { null } catch (e: StackOverflowError) { null }

    fun parse(text: String): Any? {
        val p = Parser(text.removePrefix("﻿")) // alguns editores gravam o BOM
        p.skipWs()
        val v = p.value(0)
        p.skipWs()
        if (!p.atEnd()) throw JsonException("texto sobrando depois do JSON")
        return v
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length

        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonException("aninhamento demais")
            skipWs()
            if (atEnd()) throw JsonException("fim inesperado")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw JsonException("caractere inesperado '$c' em $i")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw JsonException("esperava $word em $i")
            i += word.length
            return v
        }

        private fun num(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw JsonException("número inválido em $start")
        }

        private fun str(): String {
            i++ // "
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonException("texto sem fechar")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw JsonException("escape no fim")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw JsonException("\\u incompleto")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw JsonException("\\u inválido"))
                                i += 4
                            }
                            else -> throw JsonException("escape inválido \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            i++ // [
            val out = ArrayList<Any?>()
            skipWs()
            if (!atEnd() && s[i] == ']') { i++; return out }
            while (true) {
                out += value(depth + 1)
                skipWs()
                if (atEnd()) throw JsonException("lista sem fechar")
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> throw JsonException("esperava , ou ] em ${i - 1}")
                }
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (!atEnd() && s[i] == '}') { i++; return out }
            while (true) {
                skipWs()
                if (atEnd() || s[i] != '"') throw JsonException("esperava chave em $i")
                val key = str()
                skipWs()
                if (atEnd() || s[i++] != ':') throw JsonException("esperava : depois da chave")
                out[key] = value(depth + 1)
                skipWs()
                if (atEnd()) throw JsonException("objeto sem fechar")
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> throw JsonException("esperava , ou } em ${i - 1}")
                }
            }
        }
    }
}

// Acesso tolerante: arquivo de resource pack é escrito à mão e vem com todo tipo de formato; tipo errado vira null, não erro.
@Suppress("UNCHECKED_CAST")
fun Any?.asObject(): Map<String, Any?>? = this as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Any?.asList(): List<Any?>? = this as? List<Any?>

fun Any?.asString(): String? = this as? String
fun Any?.asDouble(): Double? = (this as? Number)?.toDouble()
fun Any?.asInt(): Int? = (this as? Number)?.toInt()
fun Any?.asBoolean(): Boolean? = this as? Boolean
