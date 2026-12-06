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
import com.matheustgp.textureviewer.asBoolean
import com.matheustgp.textureviewer.asDouble
import com.matheustgp.textureviewer.asInt
import com.matheustgp.textureviewer.asList
import com.matheustgp.textureviewer.asObject
import com.matheustgp.textureviewer.asString
import com.matheustgp.textureviewer.pack.PackSource

/** Identificador `namespace:caminho` (o namespace padrão é `minecraft`). */
data class ResourceId(val namespace: String, val path: String) {
    override fun toString() = "$namespace:$path"

    val texturePath get() = "assets/$namespace/textures/$path.png"
    val modelPath get() = "assets/$namespace/models/$path.json"
    val blockstatePath get() = "assets/$namespace/blockstates/$path.json"

    companion object {
        fun parse(text: String, defaultNamespace: String = "minecraft"): ResourceId {
            val clean = text.trim()
            val i = clean.indexOf(':')
            return if (i < 0) ResourceId(defaultNamespace, clean) else ResourceId(clean.substring(0, i), clean.substring(i + 1))
        }
    }
}

enum class Direction(val key: String, val nx: Float, val ny: Float, val nz: Float) {
    DOWN("down", 0f, -1f, 0f), UP("up", 0f, 1f, 0f), NORTH("north", 0f, 0f, -1f),
    SOUTH("south", 0f, 0f, 1f), WEST("west", -1f, 0f, 0f), EAST("east", 1f, 0f, 0f);

    companion object {
        fun fromKey(key: String): Direction? = values().firstOrNull { it.key == key }
    }
}

/** Uma face de um elemento. [uv] é `[u1, v1, u2, v2]` em 0..16, ou null (calculado pelo tamanho do elemento). */
class Face(val uv: FloatArray?, val texture: String, val rotation: Int, val tintIndex: Int, val cullface: String?)

class ElementRotation(val origin: FloatArray, val axis: Char, val angle: Float, val rescale: Boolean)

/** Uma caixa do modelo, em unidades de 0 a 16 (um bloco inteiro = 16). */
class Element(val from: FloatArray, val to: FloatArray, val rotation: ElementRotation?, val shade: Boolean, val faces: Map<Direction, Face>)

/** Como o item aparece em cada situação ("gui", "ground", "thirdperson_righthand"...). */
class Display(val rotation: FloatArray, val translation: FloatArray, val scale: FloatArray)

/** Modelos que o jogo desenha por código, sem lista de elementos. */
enum class Builtin { GENERATED, ENTITY, MISSING }

/** Um modelo com a herança (`parent`) já aplicada e os `#variaveis` de textura já trocadas pelo caminho real. */
class ResolvedModel(
    val id: ResourceId,
    val elements: List<Element>,
    /** variável -> caminho da textura (ex.: `layer0` -> `minecraft:item/diamond_sword`) */
    val textures: Map<String, String>,
    val display: Map<String, Display>,
    val builtin: Builtin?
)

/**
 * Lê e resolve modelos JSON de um [PackSource] (normalmente um pack em camadas sobre o jar do Minecraft).
 * Cobre `parent` (com limite de profundidade), `textures` com `#variavel`, `elements`, `display` e os pais embutidos.
 */
class ModelResolver(private val source: PackSource) {
    private val cache = HashMap<ResourceId, ResolvedModel?>()

    /** @param id de um modelo, ex.: `minecraft:block/stone` ou `minecraft:item/diamond_sword` */
    fun resolve(id: ResourceId): ResolvedModel? = cache.getOrPut(id) { load(id) }

    private class Raw(val parent: ResourceId?, val builtin: Builtin?, val textures: Map<String, String>, val elements: List<Element>?, val display: Map<String, Display>)

    private fun load(id: ResourceId): ResolvedModel? {
        // Cadeia do filho até o ancestral mais distante
        val chain = ArrayList<Raw>()
        var current: ResourceId? = id
        var builtin: Builtin? = null
        var depth = 0
        while (current != null && depth++ < MAX_PARENT_DEPTH) {
            val raw = readRaw(current) ?: if (current == id) return null else break
            chain += raw
            if (raw.builtin != null) { builtin = raw.builtin; break }
            current = raw.parent
        }
        // Do pai para o filho: o filho sobrescreve
        val textures = LinkedHashMap<String, String>()
        val display = LinkedHashMap<String, Display>()
        var elements: List<Element> = emptyList()
        for (raw in chain.asReversed()) {
            textures.putAll(raw.textures)
            display.putAll(raw.display)
            if (raw.elements != null) elements = raw.elements
        }
        // Troca "#variavel" por outra variavel até chegar a um caminho (com limite: ciclo não trava)
        val resolved = LinkedHashMap<String, String>()
        for ((k, v) in textures) resolved[k] = deref(v, textures)
        // As faces carregam "#all": resolvidas na hora de montar a malha, com [resolved]
        return ResolvedModel(id, elements, resolved, display, builtin)
    }

    private fun deref(value: String, vars: Map<String, String>): String {
        var v = value
        var guard = 0
        while (v.startsWith("#") && guard++ < MAX_PARENT_DEPTH) v = vars[v.substring(1)] ?: return v
        return v
    }

    private fun readRaw(id: ResourceId): Raw? {
        val builtinKind = builtinOf(id)
        if (builtinKind != null) return Raw(null, builtinKind, emptyMap(), null, emptyMap())
        val json = source.read(id.modelPath)?.toString(Charsets.UTF_8)?.let { MiniJson.parseOrNull(it) }.asObject() ?: return null
        val parent = json["parent"].asString()?.let { ResourceId.parse(it) }
        val textures = json["textures"].asObject()?.mapNotNull { (k, v) -> v.asString()?.let { k to it } }?.toMap().orEmpty()
        val elements = json["elements"].asList()?.mapNotNull { parseElement(it.asObject()) }
        val display = json["display"].asObject()?.mapNotNull { (k, v) -> parseDisplay(v.asObject())?.let { k to it } }?.toMap().orEmpty()
        return Raw(parent, null, textures, elements, display)
    }

    private fun builtinOf(id: ResourceId): Builtin? =
        if (id.namespace != "minecraft") null else when (id.path) {
            "builtin/generated" -> Builtin.GENERATED
            "builtin/entity" -> Builtin.ENTITY
            "builtin/missing" -> Builtin.MISSING
            else -> null
        }

    private fun floats(node: Any?, count: Int): FloatArray? {
        val l = node.asList() ?: return null
        if (l.size < count) return null
        return FloatArray(count) { l[it].asDouble()?.toFloat() ?: return null }
    }

    private fun parseElement(o: Map<String, Any?>?): Element? {
        o ?: return null
        val from = floats(o["from"], 3) ?: return null
        val to = floats(o["to"], 3) ?: return null
        val rot = o["rotation"].asObject()?.let { r ->
            val origin = floats(r["origin"], 3) ?: floatArrayOf(8f, 8f, 8f)
            val axis = r["axis"].asString()?.firstOrNull()?.takeIf { it == 'x' || it == 'y' || it == 'z' } ?: return@let null
            ElementRotation(origin, axis, r["angle"].asDouble()?.toFloat() ?: 0f, r["rescale"].asBoolean() ?: false)
        }
        val faces = LinkedHashMap<Direction, Face>()
        o["faces"].asObject()?.forEach { (key, fv) ->
            val dir = Direction.fromKey(key) ?: return@forEach
            val f = fv.asObject() ?: return@forEach
            val texture = f["texture"].asString() ?: return@forEach
            faces[dir] = Face(floats(f["uv"], 4), texture, f["rotation"].asInt() ?: 0, f["tintindex"].asInt() ?: -1, f["cullface"].asString())
        }
        return Element(from, to, rot, o["shade"].asBoolean() ?: true, faces)
    }

    private fun parseDisplay(o: Map<String, Any?>?): Display? {
        o ?: return null
        return Display(
            floats(o["rotation"], 3) ?: floatArrayOf(0f, 0f, 0f),
            floats(o["translation"], 3) ?: floatArrayOf(0f, 0f, 0f),
            floats(o["scale"], 3) ?: floatArrayOf(1f, 1f, 1f)
        )
    }

    companion object {
        const val MAX_PARENT_DEPTH = 16
    }
}
