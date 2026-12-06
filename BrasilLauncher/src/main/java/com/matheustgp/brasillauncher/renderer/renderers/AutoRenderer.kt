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

package com.matheustgp.brasillauncher.renderer.renderers

import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.renderer.RendererInterface
import com.matheustgp.brasillauncher.utils.AppStrings

/**
 * "Auto": não é um renderizador de verdade, é uma escolha. Na hora de abrir o jogo, [Renderers.setCurrentRenderer] troca o
 * Auto pelo renderizador mais indicado para a versão do Minecraft ([choose]). Por isso os métodos de renderização abaixo
 * nunca são usados; existem só para o Auto aparecer nas listas como qualquer outro.
 */
class AutoRenderer : RendererInterface {
    override fun getRendererId(): String = ID

    override fun getUniqueIdentifier(): String = UNIQUE_ID

    override fun getRendererName(): String = AppStrings.get(R.string.bl_auto_renderizador_nome)

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { emptyMap() }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = ""

    companion object {
        const val ID = "auto"
        const val UNIQUE_ID = "auto"

        // Identificadores dos renderizadores que o Auto escolhe (iguais aos das classes de cada um)
        private const val KRYPTON = "e7b90ed6-e518-4d4e-93dc-5c7133cd5b31"
        private const val MOBILEGLUES = "com.fcl.plugin.mobileglues"

        /**
         * Regra do Auto, pela versão do Minecraft:
         *  - 1.12.2 ou menor (e as versões antigas alpha/beta/classic): Krypton, mais estável que o GL4ES na maioria dos aparelhos;
         *  - 1.13 ou maior: MobileGlues.
         * Versão que não dá para ler cai no Krypton; se o MobileGlues não existir no aparelho, o Renderers cai no Krypton.
         */
        fun choose(minecraftVersion: String?): String {
            val id = minecraftVersion?.trim()?.lowercase().orEmpty()
            return when {
                id.isEmpty() -> KRYPTON
                isLegacyName(id) -> KRYPTON
                else -> chooseByNumber(id)
            }
        }

        /** Versões antigas pré-1.0: a1.2.6, b1.7.3, c0.30, rd-132211, inf-20100618... */
        private fun isLegacyName(id: String) =
            Regex("""^(a|b|c)\d""").containsMatchIn(id) || id.startsWith("rd-") || id.startsWith("inf-") || id.startsWith("in-")

        private fun chooseByNumber(id: String): String {
            // Release: "1.12.2", "1.21", "26.2", "26.3.1"
            Regex("""^(\d+)\.(\d+)""").find(id)?.let { m ->
                val major = m.groupValues[1].toInt()
                val minor = m.groupValues[2].toInt()
                return if (major == 1 && minor <= 12) KRYPTON else MOBILEGLUES
            }
            // Snapshot: "17w31a", "24w14a", "26w10a" (ano, "w", semana)
            Regex("""^(\d{2})w(\d{2})""").find(id)?.let { m ->
                val year = m.groupValues[1].toInt()
                val week = m.groupValues[2].toInt()
                return if (year < 17 || (year == 17 && week < 43)) KRYPTON else MOBILEGLUES // 17w43a é o primeiro do 1.13
            }
            return KRYPTON
        }
    }
}
