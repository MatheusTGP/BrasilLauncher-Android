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
package com.matheustgp.brasillauncher.modloader

/**
 * Forge novo demais para um OptiFine. O site do OptiFine só diz o Forge **mínimo** de cada build; o máximo não aparece
 * em lugar nenhum. Quando um Forge novo muda uma classe do Minecraft que o OptiFine também substitui, o OptiFine volta a
 * versão antiga da classe e o jogo fecha com `NoSuchMethodError`/`NoSuchFieldError` (ex.: Forge 47.4.x + OptiFine I6:
 * `ResourceLocation.parse` não existe).
 *
 * Para um caso novo, basta acrescentar uma linha em [LIMITS].
 */
object OptiFineForgeLimits {
    /**
     * Para o Minecraft [minecraft], os OptiFine até a edição [upToEdition] (inclusive, ex.: `I6`) não rodam a partir do
     * Forge [firstBadForge]. [lastGoodForge] é o texto mostrado ao jogador ("47.3.x"). [reason] diz o que mudou.
     */
    data class Limit(
        val minecraft: String,
        val upToEdition: String,
        val firstBadForge: String,
        val lastGoodForge: String,
        val reason: String
    )

    private val LIMITS = listOf(
        // Forge 47.4.0 trouxe métodos do ResourceLocation da 1.21 (parse, fromNamespaceAndPath...), e o próprio Forge e
        // os mods passaram a usá-los; o OptiFine I6 (dez/2023) substitui o ResourceLocation pelo dele, sem esses métodos.
        // Relato: github.com/sp614x/optifine/issues/7985 (Forge 47.4.6) e log de jogador com Forge 47.4.29.
        Limit("1.20.1", "I6", "47.4.0", "47.3.x", "ResourceLocation.parse")
    )

    // "OptiFine HD U I6", "HD_U_I6_pre1", "OptiFine_1.20.1_HD_U_I6.jar", "HD U H9"
    private val EDITION = Regex("""HD[ _]?U[ _]?([A-Z])(\d+)""", RegexOption.IGNORE_CASE)

    /** A edição do OptiFine ("I6") lida do nome da build ou do arquivo; null se não reconhecer. */
    fun edition(text: String): String? =
        EDITION.find(text)?.let { it.groupValues[1].uppercase() + it.groupValues[2] }

    /** O limite que impede o OptiFine [optiFine] (nome da build ou do arquivo) no Forge [forgeVersion]; null se não há. */
    fun limitFor(minecraft: String?, optiFine: String, forgeVersion: String?): Limit? {
        if (minecraft == null || forgeVersion == null) return null
        val edition = edition(optiFine) ?: return null
        val forge = numbers(forgeVersion.trim().substringAfterLast("forge-", forgeVersion.trim()).removePrefix("$minecraft-").substringBefore('-'))
        if (forge.isEmpty()) return null
        return LIMITS.firstOrNull { l ->
            l.minecraft == minecraft && compareEdition(edition, l.upToEdition) <= 0 && compare(forge, numbers(l.firstBadForge)) >= 0
        }
    }

    private fun numbers(v: String) = v.split('.').mapNotNull { it.toIntOrNull() }

    private fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val c = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    private fun compareEdition(a: String, b: String): Int {
        val c = a[0].compareTo(b[0])
        if (c != 0) return c
        return (a.drop(1).toIntOrNull() ?: 0).compareTo(b.drop(1).toIntOrNull() ?: 0)
    }
}
