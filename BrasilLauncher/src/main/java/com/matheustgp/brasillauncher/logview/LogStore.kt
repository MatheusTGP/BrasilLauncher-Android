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

package com.matheustgp.brasillauncher.logview

/** Gravidade de uma linha do log, da menos para a mais grave (a ordem do enum é a ordem de gravidade). */
enum class LogLevel { DEBUG, INFO, WARN, ERROR, FATAL }

class LogLine(val id: Long, val text: String, val level: LogLevel)

/** Descobre a gravidade de uma linha do log do jogo (Minecraft/Forge/Fabric, log4j, Java e Android). */
object LogLevels {
    private val FATAL = Regex("""/FATAL]|\[FATAL]|\bFATAL\b|Fatal signal|SIGSEGV|SIGABRT""")
    private val ERROR = Regex("""/ERROR]|\[ERROR]|^ERROR\b|\bE/\w|Exception\b|\w+Error\b:|\bCaused by:|Failed to |failed to """)
    private val WARN = Regex("""/WARN]|\[WARN]|\bWARN(ING)?\b|\bW/\w""")
    private val DEBUG = Regex("""/DEBUG]|/TRACE]|\[DEBUG]|\[TRACE]|^\s*DEBUG\b|\bV/\w|\bD/\w""")

    // Linhas que continuam a anterior: "\tat foo.Bar.baz(Bar.java:1)", "Caused by: ...", "... 12 more"
    private val CONTINUATION = Regex("""^\s+at |^\s*\.\.\. \d+ (more|common frames omitted)|^\s*Suppressed: |^\s+\.\.\.""")

    @JvmStatic
    fun isContinuation(text: String): Boolean = CONTINUATION.containsMatchIn(text)

    /** [previous] é a gravidade da linha anterior; as linhas de pilha herdam dela (um stacktrace inteiro é erro). */
    @JvmStatic
    fun detect(text: String, previous: LogLevel = LogLevel.INFO): LogLevel {
        if (isContinuation(text)) return if (previous >= LogLevel.WARN) previous else LogLevel.ERROR
        return when {
            FATAL.containsMatchIn(text) -> LogLevel.FATAL
            ERROR.containsMatchIn(text) -> LogLevel.ERROR
            WARN.containsMatchIn(text) -> LogLevel.WARN
            DEBUG.containsMatchIn(text) -> LogLevel.DEBUG
            else -> LogLevel.INFO
        }
    }
}

/** Filtro da lista: gravidade mínima e texto (sem diferenciar maiúsculas). */
object LogFilter {
    @JvmStatic
    fun matches(line: LogLine, minLevel: LogLevel, query: String): Boolean {
        if (line.level < minLevel) return false
        return query.isEmpty() || line.text.contains(query, ignoreCase = true)
    }
}

/**
 * Guarda as últimas [capacity] linhas do log, com a gravidade de cada uma. Seguro para várias threads (a thread do log
 * escreve, a thread de interface lê). Linhas muito longas são cortadas ([maxLineLength]) para o desenho não travar, e as
 * mais antigas saem quando passa da capacidade: a memória nunca cresce sem limite (o TextView antigo guardava tudo).
 */
class LogStore(private val capacity: Int = 5000, private val maxLineLength: Int = 2000) {
    private val lines = ArrayDeque<LogLine>()
    private val counts = IntArray(LogLevel.values().size)
    private var nextId = 0L
    private var lastLevel = LogLevel.INFO

    /** Id da próxima linha: tudo o que tiver id menor já foi guardado. */
    @get:Synchronized
    val endId: Long get() = nextId

    @get:Synchronized
    val size: Int get() = lines.size

    /** Id da linha mais antiga ainda guardada (== [endId] se não há nenhuma). */
    @get:Synchronized
    val startId: Long get() = lines.firstOrNull()?.id ?: nextId

    /** Acrescenta [raw], que pode ter várias linhas (o JNI entrega pedaços de até 2 KB). @return quantas linhas entraram */
    @Synchronized
    fun append(raw: String): Int {
        var added = 0
        var start = 0
        val n = raw.length
        while (start <= n) {
            var end = raw.indexOf('\n', start)
            if (end < 0) end = n
            var piece = raw.substring(start, end)
            if (piece.endsWith('\r')) piece = piece.dropLast(1)
            // Uma linha vazia no fim do texto é só o "\n" final; no meio do texto é uma linha vazia de verdade
            if (end < n || piece.isNotEmpty()) {
                addLine(piece)
                added++
            }
            start = end + 1
        }
        return added
    }

    private fun addLine(rawText: String) {
        val text = if (rawText.length > maxLineLength) rawText.substring(0, maxLineLength) + " …" else rawText
        val level = LogLevels.detect(text, lastLevel)
        if (!LogLevels.isContinuation(text)) lastLevel = level
        lines.addLast(LogLine(nextId++, text, level))
        counts[level.ordinal]++
        while (lines.size > capacity) counts[lines.removeFirst().level.ordinal]--
    }

    @Synchronized
    fun clear() {
        lines.clear()
        counts.fill(0)
        lastLevel = LogLevel.INFO
    }

    /** Cópia das linhas guardadas (da mais antiga para a mais nova). */
    @Synchronized
    fun snapshot(): List<LogLine> = ArrayList(lines)

    /** As linhas com id maior ou igual a [id] (as que chegaram depois de uma leitura anterior). */
    @Synchronized
    fun linesFrom(id: Long): List<LogLine> {
        if (lines.isEmpty() || id >= nextId) return emptyList()
        val first = lines.first().id
        val skip = (maxOf(id, first) - first).toInt()
        return lines.drop(skip)
    }

    /** Quantas linhas guardadas têm exatamente a gravidade [level]. */
    @Synchronized
    fun count(level: LogLevel): Int = counts[level.ordinal]
}
