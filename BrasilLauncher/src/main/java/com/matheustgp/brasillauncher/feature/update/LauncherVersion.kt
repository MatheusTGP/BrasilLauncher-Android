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

package com.matheustgp.brasillauncher.feature.update

/**
 * Versão no estilo do versionName e das tags dos Releases: "1.2.3", "v1.2.3", "1.0.0-beta.2".
 * A ordem segue a do SemVer: 1.0.0-beta.1 < 1.0.0-beta.2 < 1.0.0-rc.1 < 1.0.0 < 1.0.1.
 * Partes que faltam contam como zero ("1.1" == "1.1.0"); um "+metadados" no fim é ignorado.
 */
class LauncherVersion private constructor(
    private val numbers: List<Int>,
    private val preRelease: List<String>
) : Comparable<LauncherVersion> {

    val isPreRelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: LauncherVersion): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val c = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        // Mesmo número: a versão final vem depois de qualquer beta dela
        if (preRelease.isEmpty() || other.preRelease.isEmpty()) {
            return other.preRelease.size.coerceAtMost(1) - preRelease.size.coerceAtMost(1)
        }
        for (i in 0 until maxOf(preRelease.size, other.preRelease.size)) {
            val a = preRelease.getOrNull(i) ?: return -1
            val b = other.preRelease.getOrNull(i) ?: return 1
            val na = a.toIntOrNull()
            val nb = b.toIntOrNull()
            val c = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1 // número vem antes de texto
                nb != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
            if (c != 0) return c
        }
        return 0
    }

    override fun equals(other: Any?) = other is LauncherVersion && compareTo(other) == 0
    override fun hashCode() = numbers.dropLastWhile { it == 0 }.hashCode() * 31 + preRelease.map { it.lowercase() }.hashCode()

    override fun toString() = numbers.joinToString(".") + if (preRelease.isEmpty()) "" else "-" + preRelease.joinToString(".")

    companion object {
        private val PATTERN = Regex("""^[vV]?(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$""")

        /** Lê a versão, ou devolve null quando o texto não parece uma versão (ex.: tag "nightly"). */
        @JvmStatic
        fun parse(text: String?): LauncherVersion? {
            val match = PATTERN.matchEntire(text?.trim() ?: return null) ?: return null
            val numbers = match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
            val pre = match.groupValues[2].takeIf { it.isNotEmpty() }?.split('.', '-')?.filter { it.isNotEmpty() } ?: emptyList()
            return LauncherVersion(numbers, pre)
        }
    }
}
