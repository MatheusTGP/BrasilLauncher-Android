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

package com.matheustgp.textureviewer.model

import com.matheustgp.textureviewer.MiniJson
import com.matheustgp.textureviewer.asList
import com.matheustgp.textureviewer.asObject
import com.matheustgp.textureviewer.asString
import com.matheustgp.textureviewer.pack.PackSource

/**
 * Definições de item das versões novas (1.21.4 em diante): `assets/<ns>/items/<item>.json` diz QUAL modelo desenha o item,
 * com seletores por condição (arco puxado, item usado...), por valor (relógio, bússola) e por propriedade (tipo de bloco).
 * Para a prévia vale o estado "padrão" de cada um. Antes dessa versão o modelo era sempre `models/item/<item>.json`.
 */
class ItemDefinitionResolver(private val source: PackSource) {
    /**
     * @return null se o pack não tem a definição (versão antiga: use `models/item/`); lista vazia se tem mas o item é desenhado
     * por código (baús, cabeças, escudos), e a lista de modelos caso contrário (vários, num item composto).
     */
    fun choose(item: ResourceId): List<ModelChoice>? {
        val root = source.read("assets/${item.namespace}/items/${item.path}.json")
            ?.toString(Charsets.UTF_8)?.let { MiniJson.parseOrNull(it) }.asObject() ?: return null
        return walk(root["model"], 0)
    }

    private fun walk(node: Any?, depth: Int): List<ModelChoice> {
        val o = node.asObject() ?: return emptyList()
        if (depth > MAX_DEPTH) return emptyList()
        return when (o["type"].asString()?.removePrefix("minecraft:")) {
            "model" -> listOfNotNull(modelOf(o["model"]))
            "composite" -> o["models"].asList()?.flatMap { walk(it, depth + 1) }.orEmpty()
            // Estado padrão: falso (arco solto, item parado)
            "condition" -> walk(o["on_false"] ?: o["on_true"], depth + 1)
            "select" -> walk(o["fallback"] ?: o["cases"].asList()?.firstOrNull().asObject()?.get("model"), depth + 1)
            "range_dispatch" -> walk(o["fallback"] ?: o["entries"].asList()?.firstOrNull().asObject()?.get("model"), depth + 1)
            // Desenhados por código no jogo (baú, cabeça, escudo...): sem malha possível
            "special", "empty", "bundle/selected_item" -> emptyList()
            else -> listOfNotNull(modelOf(o["model"])) // tipo que não conheço: se ao menos aponta um modelo, usa
        }
    }

    private fun modelOf(node: Any?): ModelChoice? = node.asString()?.let { ModelChoice(ResourceId.parse(it), 0, 0) }

    companion object {
        private const val MAX_DEPTH = 12
    }
}
