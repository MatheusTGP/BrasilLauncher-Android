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

package com.matheustgp.brasillauncher.home

import android.content.Context
import com.matheustgp.brasillauncher.utils.Logging
import net.kdt.pojavlaunch.utils.DownloadUtils
import java.io.File

/** Conteúdo do card "Novidades" da Home, lido do arquivo `Changelog.txt`. */
class ChangelogData(
    val version: String?,
    val date: String?,
    val title: String?,
    val lines: List<ChangelogLine>
)

sealed interface ChangelogLine {
    /** Título de seção (linha só com letras maiúsculas). */
    data class Section(val text: String) : ChangelogLine
    data class Item(val text: String) : ChangelogLine
    data class Text(val text: String) : ChangelogLine
    data object Blank : ChangelogLine
}

/**
 * Lê o changelog. O arquivo depende do idioma do aparelho: o `Changelog.txt` (português, o arquivo mestre que se edita
 * a cada versão) ou o `Changelog-<idioma>.txt` (en, ar, de, fr, ru, vi, zh-CN, zh-TW); idiomas sem arquivo usam o inglês.
 * Ordem de origem de cada arquivo:
 * 1. a cópia baixada da rede (`filesDir/<arquivo>`), se existir;
 * 2. o arquivo que vem dentro do app (`assets`).
 *
 * Para passar a atualizar pela rede, basta preencher [REMOTE_URL] com o endereço do arquivo: [refreshFromNetwork]
 * baixa e guarda a cópia, que passa a valer na próxima leitura. O formato do arquivo está descrito no próprio
 * `assets/Changelog.txt`.
 */
object Changelog {
    private const val TAG = "Changelog"
    private const val FILE_NAME = "Changelog.txt"

    /** Endereço do `Changelog.txt` publicado (ex.: um arquivo "raw" no GitHub). Vazio = só o arquivo do app. */
    private const val REMOTE_URL = ""

    private val TRANSLATED = setOf("en", "ar", "de", "fr", "ru", "vi")

    /** Nome do arquivo para o idioma atual: [FILE_NAME] (português) ou `Changelog-<idioma>.txt`. */
    private fun fileNameFor(context: Context): String {
        val locale = context.resources.configuration.locales[0]
        val tag = when {
            locale.language == "pt" -> null
            locale.language == "zh" ->
                if (locale.country in setOf("TW", "HK", "MO") || locale.script == "Hant") "zh-TW" else "zh-CN"
            locale.language in TRANSLATED -> locale.language
            else -> "en"
        }
        return if (tag == null) FILE_NAME else "Changelog-$tag.txt"
    }

    fun load(context: Context): ChangelogData {
        val fileName = fileNameFor(context)
        val text = readAsset(context, fileName)
            ?: readAsset(context, "Changelog-en.txt")
            ?: readAsset(context, FILE_NAME)
            ?: ""
        return parse(remoteCopy(context, fileName)?.takeIf { it.isNotBlank() } ?: text)
    }

    private fun readAsset(context: Context, name: String): String? =
        runCatching { context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() } }
            .onFailure { Logging.w(TAG, "Could not read the bundled changelog $name: ${it.message}") }.getOrNull()

    /** Baixa a versão mais nova da rede (se [REMOTE_URL] estiver definida). Bloqueante: rode fora da thread principal. */
    fun refreshFromNetwork(context: Context): Boolean {
        if (REMOTE_URL.isBlank()) return false
        return runCatching {
            val text = DownloadUtils.downloadString(REMOTE_URL)
            // Só guarda se for um changelog legível (evita trocar um bom arquivo por uma página de erro)
            if (parse(text).lines.none { it !is ChangelogLine.Blank }) return false
            File(context.filesDir, FILE_NAME).writeText(text, Charsets.UTF_8)
            true
        }.onFailure { Logging.w(TAG, "Could not refresh the changelog: ${it.message}") }.getOrDefault(false)
    }

    private fun remoteCopy(context: Context, fileName: String): String? =
        File(context.filesDir, fileName).takeIf { it.isFile }?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }

    /** Título de seção: só maiúsculas (ex.: NOVO) ou entre colchetes (ex.: [NOVO]; para idiomas sem maiúsculas). */
    private val SECTION = Regex("""^[\p{Lu}\p{N} /&-]{3,}$""")
    private val BRACKETED = Regex("""^\[(.+)]$""")
    private val KEY = Regex("""^(versao|versão|data|titulo|título)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ChangelogData {
        var version: String? = null
        var date: String? = null
        var title: String? = null
        val lines = ArrayList<ChangelogLine>()

        for (original in raw.removePrefix("﻿").lines()) {
            val line = original.trimEnd()
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#") -> continue
                trimmed.isEmpty() -> if (lines.isNotEmpty() && lines.last() != ChangelogLine.Blank) lines += ChangelogLine.Blank
                KEY.matches(trimmed) && lines.isEmpty() -> {
                    val match = KEY.find(trimmed)!!
                    val value = match.groupValues[2].trim()
                    when (match.groupValues[1].lowercase()) {
                        "versao", "versão" -> version = value
                        "data" -> date = value
                        "titulo", "título" -> title = value
                    }
                }
                trimmed.startsWith("-") || trimmed.startsWith("•") || trimmed.startsWith("*") ->
                    lines += ChangelogLine.Item(trimmed.trimStart('-', '•', '*', ' '))
                BRACKETED.matches(trimmed) -> lines += ChangelogLine.Section(BRACKETED.find(trimmed)!!.groupValues[1].trim())
                SECTION.matches(trimmed) -> lines += ChangelogLine.Section(trimmed)
                else -> lines += ChangelogLine.Text(trimmed)
            }
        }
        while (lines.lastOrNull() == ChangelogLine.Blank) lines.removeAt(lines.lastIndex)
        return ChangelogData(version, date, title, lines)
    }
}
