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
import com.matheustgp.textureviewer.asInt
import com.matheustgp.textureviewer.asList
import com.matheustgp.textureviewer.asObject
import com.matheustgp.textureviewer.asString
import com.matheustgp.textureviewer.pack.PackSource

/** Um modelo escolhido por um blockstate, com a rotação em graus (múltiplos de 90) que o jogo aplica ao bloco. */
class ModelChoice(val model: ResourceId, val rotX: Int, val rotY: Int)

/**
 * Lê `blockstates/<bloco>.json` e escolhe quais modelos desenham o bloco. Para a prévia basta o estado "padrão" (o primeiro
 * caso sem propriedades), ou o que bate com as [properties] dadas. Variante sorteada (lista com peso) fica com a primeira.
 */
class BlockStateResolver(private val source: PackSource) {
    fun choose(block: ResourceId, properties: Map<String, String> = emptyMap()): List<ModelChoice> {
        val json = source.read(block.blockstatePath)?.toString(Charsets.UTF_8)?.let { MiniJson.parseOrNull(it) }.asObject() ?: return emptyList()
        json["variants"].asObject()?.let { return listOfNotNull(pickVariant(it, properties)) }
        json["multipart"].asList()?.let { parts ->
            return parts.mapNotNull { p ->
                val part = p.asObject() ?: return@mapNotNull null
                val cond = part["when"]
                if (cond != null && !matches(cond, properties)) return@mapNotNull null
                modelOf(part["apply"])
            }
        }
        return emptyList()
    }

    private fun pickVariant(variants: Map<String, Any?>, props: Map<String, String>): ModelChoice? {
        // 1) a variante cujas propriedades batem com as pedidas; 2) a sem propriedades ("" ou "normal"); 3) a primeira
        val exact = if (props.isEmpty()) null else variants.entries.firstOrNull { (key, _) -> variantMatches(key, props) }
        val entry = exact ?: variants.entries.firstOrNull { it.key == "" || it.key == "normal" } ?: variants.entries.firstOrNull() ?: return null
        return modelOf(entry.value)
    }

    private fun variantMatches(key: String, props: Map<String, String>): Boolean {
        if (key.isEmpty()) return false
        return key.split(',').all { pair ->
            val kv = pair.split('=', limit = 2)
            kv.size == 2 && props[kv[0]] == kv[1]
        }
    }

    /** Condição de multipart: `{"facing":"north"}`, `{"OR":[...]}` e `{"AND":[...]}` (valor `a|b` = qualquer um). */
    private fun matches(cond: Any?, props: Map<String, String>): Boolean {
        val o = cond.asObject() ?: return true
        o["OR"].asList()?.let { l -> return l.any { matches(it, props) } }
        o["AND"].asList()?.let { l -> return l.all { matches(it, props) } }
        return o.all { (k, v) -> v.asString()?.split('|')?.contains(props[k]) == true }
    }

    private fun modelOf(node: Any?): ModelChoice? {
        val o = (node.asList()?.firstOrNull() ?: node).asObject() ?: return null
        val model = o["model"].asString() ?: return null
        return ModelChoice(ResourceId.parse(model), o["x"].asInt() ?: 0, o["y"].asInt() ?: 0)
    }
}
