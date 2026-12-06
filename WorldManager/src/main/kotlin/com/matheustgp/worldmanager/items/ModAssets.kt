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

package com.matheustgp.worldmanager.items

import com.matheustgp.worldmanager.format.Json
import com.matheustgp.worldmanager.format.Json.asMap
import com.matheustgp.worldmanager.format.Json.asString
import com.matheustgp.worldmanager.items.Translations
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Texturas e textos de itens de **mods**, tirados dos `.jar` que o usuário passa (normalmente a pasta `mods` da instância).
 * Cada mod guarda seus arquivos em `assets/<modid>/`: texturas em `textures/item|block`, modelos em `models/item|block` e
 * idiomas em `lang/`.
 *
 * Feito para ser leve: os jars só são abertos quando alguém pede algo de um mod (um mundo só com itens do Minecraft não abre
 * nenhum); a primeira busca lê só a lista de nomes de cada jar para saber em qual `modid` ele está, e depois só os jars
 * daquele `modid` são abertos, poucos por vez.
 */
class ModAssets(private val jars: List<File>) : Closeable {
    /** modid -> jars que têm `assets/<modid>/`. Montado na primeira necessidade. */
    private var index: Map<String, List<File>>? = null

    // Poucos zips abertos ao mesmo tempo (o Android limita arquivos abertos), os menos usados saem primeiro
    private val open = object : LinkedHashMap<File, ZipFile?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<File, ZipFile?>): Boolean {
            if (size <= MAX_OPEN) return false
            try { eldest.value?.close() } catch (_: IOException) { }
            return true
        }
    }
    private val icons = HashMap<String, ByteArray?>()

    /** Namespaces (modids) que têm assets nos jars. */
    @Synchronized
    fun namespaces(): Set<String> = index().keys

    @Synchronized
    private fun index(): Map<String, List<File>> = index ?: buildIndex().also { index = it }

    private fun buildIndex(): Map<String, List<File>> {
        val out = LinkedHashMap<String, MutableList<File>>()
        for (jar in jars) {
            val names = HashSet<String>()
            try {
                ZipFile(jar).use { z ->
                    val e = z.entries()
                    while (e.hasMoreElements()) {
                        val n = e.nextElement().name
                        if (n.startsWith("assets/")) names.add(n.substring(7).substringBefore('/'))
                    }
                }
            } catch (_: IOException) {
                continue
            } catch (_: RuntimeException) {
                continue // zip corrompido
            }
            for (ns in names) if (ns.isNotEmpty() && ns != "minecraft") out.getOrPut(ns) { ArrayList() }.add(jar)
        }
        return out
    }

    private fun zip(jar: File): ZipFile? = open.getOrPut(jar) { try { ZipFile(jar) } catch (_: IOException) { null } catch (_: RuntimeException) { null } }

    private fun read(ns: String, entry: String): ByteArray? {
        for (jar in index()[ns].orEmpty()) {
            val z = zip(jar) ?: continue
            try {
                z.getEntry(entry)?.let { e -> return z.getInputStream(e).use { it.readBytes() } }
            } catch (_: IOException) { }
        }
        return null
    }

    /** Ícone do item `modid:nome`; `null` se nenhum jar tem uma textura que dê para usar. */
    @Synchronized
    fun iconPng(id: String): ByteArray? {
        if (!id.contains(':')) return null
        val ns = id.substringBefore(':')
        val path = id.substringAfter(':')
        if (ns == "minecraft" || ns !in index()) return null
        return icons.getOrPut(id) { find(ns, path) }
    }

    private fun find(ns: String, path: String): ByteArray? {
        // 1) Definição de item das versões novas (1.21.4+): assets/<ns>/items/<nome>.json -> modelo
        read(ns, "assets/$ns/items/$path.json")?.let { bytes ->
            modelRefIn(Json.parse(bytes.toString(Charsets.UTF_8)))?.let { ref -> textureFromModel(ref, ns)?.let { return it } }
        }
        // 2) Modelo do item: o mais fiel, porque diz exatamente qual textura o item usa
        textureFromModel("$ns:item/$path", ns)?.let { return it }
        // 3) Textura com o mesmo nome do item (e variantes comuns de bloco)
        for (folder in FOLDERS) {
            read(ns, "assets/$ns/textures/$folder/$path.png")?.let { return it }
            for (s in SUFFIXES) read(ns, "assets/$ns/textures/$folder/${path}_$s.png")?.let { return it }
        }
        // 4) Modelo do bloco com o mesmo nome (item de bloco sem modelo de item próprio)
        return textureFromModel("$ns:block/$path", ns)
    }

    /** Procura o primeiro `"model": "<texto>"` numa definição de item nova (que pode ter vários níveis). */
    private fun modelRefIn(v: Any?, depth: Int = 0): String? {
        if (depth > 8) return null
        val m = v.asMap()
        if (m != null) {
            (m["model"] as? String)?.let { return it }
            for (value in m.values) modelRefIn(value, depth + 1)?.let { return it }
        } else if (v is List<*>) {
            for (value in v) modelRefIn(value, depth + 1)?.let { return it }
        }
        return null
    }

    /** Segue `parent` juntando os `textures` e devolve o PNG da textura mais representativa. */
    private fun textureFromModel(ref: String, defaultNs: String): ByteArray? {
        val textures = LinkedHashMap<String, String>()
        var current: String? = ref
        var hops = 0
        while (current != null && hops++ < 6) {
            val ns = if (current.contains(':')) current.substringBefore(':') else defaultNs
            val p = current.substringAfter(':')
            if (ns == "minecraft") break // modelos base do jogo (item/generated, block/cube_all...) não estão nos jars de mods
            val bytes = read(ns, "assets/$ns/models/$p.json") ?: break
            val root = try { Json.parse(bytes.toString(Charsets.UTF_8)).asMap() } catch (_: IOException) { null } ?: break
            root["textures"].asMap()?.forEach { (k, v) -> v.asString()?.let { textures.putIfAbsent(k, it) } }
            current = root["parent"].asString()
        }
        if (textures.isEmpty()) return null
        val key = PREFERRED.firstOrNull { it in textures } ?: textures.keys.first()
        var value = textures[key] ?: return null
        var guard = 0
        while (value.startsWith("#") && guard++ < 5) value = textures[value.substring(1)] ?: return null
        val ns = if (value.contains(':')) value.substringBefore(':') else defaultNs
        if (ns == "minecraft") return null
        return read(ns, "assets/$ns/textures/${value.substringAfter(':')}.png")
    }

    /**
     * Textos dos mods para os [namespaces] pedidos, no idioma de [languageTag] (`pt-BR`) e, onde faltar, em inglês.
     * Versões novas usam `lang/pt_br.json`; as antigas, `lang/pt_BR.lang`.
     */
    @Synchronized
    fun translations(languageTag: String, namespaces: Collection<String>): Translations {
        val code = languageTag.replace('-', '_')
        val wanted = listOf(code, code.substringBefore('_')).distinct()
        var result = Translations.EMPTY
        // Inglês primeiro; o idioma pedido sobrescreve
        for (tags in listOf(listOf("en_us"), wanted.reversed()).distinct()) { // o idioma completo ("pt_BR") vale mais que a língua ("pt")
            for (ns in namespaces) {
                if (ns !in index()) continue
                for (tag in tags) {
                    val lower = tag.lowercase()
                    val variants = listOf("lang/$lower.json", "lang/${lower.substringBefore('_')}_${lower.substringAfter('_', "").uppercase()}.lang", "lang/$lower.lang")
                    for (v in variants) {
                        val bytes = read(ns, "assets/$ns/$v") ?: continue
                        val text = bytes.toString(Charsets.UTF_8)
                        result += if (v.endsWith(".json")) Translations.fromJson(text) else Translations.fromLang(text)
                        break
                    }
                }
            }
        }
        return result
    }

    @Synchronized
    override fun close() {
        for (z in open.values) try { z?.close() } catch (_: IOException) { }
        open.clear()
    }

    private companion object {
        const val MAX_OPEN = 6
        val FOLDERS = listOf("item", "block", "items", "blocks")
        val SUFFIXES = listOf("front", "top", "side", "off", "0", "00", "standby", "stage_0")
        val PREFERRED = listOf("layer0", "all", "front", "top", "side", "texture", "particle", "0")
    }
}
