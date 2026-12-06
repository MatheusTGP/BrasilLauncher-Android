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

package com.matheustgp.textureviewer.pack

import com.matheustgp.textureviewer.ImageCodec
import com.matheustgp.textureviewer.PixelImage
import com.matheustgp.textureviewer.model.MeshPart
import com.matheustgp.textureviewer.model.ModelMesher
import com.matheustgp.textureviewer.model.PreviewModel
import com.matheustgp.textureviewer.MiniJson
import com.matheustgp.textureviewer.asInt
import com.matheustgp.textureviewer.asObject
import com.matheustgp.textureviewer.model.BlockStateResolver
import com.matheustgp.textureviewer.model.Direction
import com.matheustgp.textureviewer.model.Element
import com.matheustgp.textureviewer.model.Face
import com.matheustgp.textureviewer.model.ItemDefinitionResolver
import com.matheustgp.textureviewer.model.Builtin
import com.matheustgp.textureviewer.model.ModelResolver
import com.matheustgp.textureviewer.model.ResolvedModel
import com.matheustgp.textureviewer.model.ResourceId
import com.matheustgp.textureviewer.pack.PackSource

/**
 * O que a prévia de um bloco ou item precisa para ser desenhada.
 * @property textures a imagem (primeiro quadro, se animada) de cada textura usada pela [model]
 * @property tints cor ARGB por `tintIndex` (grama, folhas...); o que não está aqui fica sem tingimento
 * @property yaw graus em Y e [pitch] em X em que o jogo mostra o modelo no inventário (0 e 0 = de frente)
 * @property unsupported motivo, quando o modelo não dá para desenhar (ex.: baús e camas são desenhados por código no jogo)
 */
class PreviewResult(
    val model: PreviewModel,
    val textures: Map<ResourceId, PixelImage>,
    val tints: Map<Int, Int>,
    val yaw: Float,
    val pitch: Float,
    val unsupported: String?
)

/**
 * Monta prévias 3D e 2D a partir de um [source] (em geral o pack do usuário na frente e o jar do Minecraft atrás, para o
 * que o pack não traz). Guarda em memória o que já leu: pedir a mesma prévia de novo é de graça.
 */
class PackPreview(private val source: PackSource, private val codec: ImageCodec) {
    private val models = ModelResolver(source)
    private val states = BlockStateResolver(source)
    private val itemDefs = ItemDefinitionResolver(source)
    private val textureCache = HashMap<ResourceId, PixelImage?>()

    /** A textura (primeiro quadro) ou null se não existe. */
    fun texture(id: ResourceId): PixelImage? = textureCache.getOrPut(id) {
        val image = source.read(id.texturePath)?.let { codec.decode(it) } ?: return@getOrPut null
        firstFrameOf(image, id)
    }

    /** O primeiro quadro: pelo tamanho de quadro do `.png.mcmeta` (animação com quadro não quadrado), ou a tira quadrada. */
    private fun firstFrameOf(image: PixelImage, id: ResourceId): PixelImage {
        val anim = source.read(id.texturePath + ".mcmeta")?.toString(Charsets.UTF_8)?.let { MiniJson.parseOrNull(it) }.asObject()?.get("animation").asObject()
        val fw = anim?.get("width").asInt()
        val fh = anim?.get("height").asInt()
        if (fw == null && fh == null) return image.firstFrame()
        val w = (fw ?: image.width).coerceIn(1, image.width)
        val h = (fh ?: w).coerceIn(1, image.height)
        return image.crop(0, 0, w, h)
    }

    /**
     * Um bloco pelo blockstate (`minecraft:stone`), com as [properties] pedidas (ou o estado padrão). Se o pack (e o jogo por
     * baixo dele) não traz blockstate nem modelo, monta um cubo simples com as texturas `block/<nome>` e suas variações
     * `_top`, `_side`, `_bottom` e `_end`: assim um pack só de texturas também tem prévia.
     */
    fun block(block: ResourceId, properties: Map<String, String> = emptyMap()): PreviewResult? {
        val parts = ArrayList<MeshPart>()
        var first: ResolvedModel? = null
        fun add(m: ResolvedModel, rx: Int, ry: Int) {
            if (first == null) first = m
            parts += ModelMesher.mesh(m, rx, ry) { texture(it) }.parts
        }
        for (c in states.choose(block, properties)) models.resolve(c.model)?.let { add(it, c.rotX, c.rotY) }
        // Sem blockstate: tenta o modelo direto (packs antigos, mods mal feitos)
        if (first == null) models.resolve(ResourceId(block.namespace, "block/${block.path}"))?.let { add(it, 0, 0) }
        if (first == null) simpleCube(block)?.let { add(it, 0, 0) }
        val model = first ?: return null
        return finish(model, parts, tintFor(block.path))
    }

    /**
     * Um item. Versões novas (1.21.4+): `items/<item>.json` escolhe o modelo; antes: `models/item/<item>.json`. Sem nenhum dos
     * dois, tenta o modelo do bloco de mesmo nome, depois a textura `item/<nome>.png` como item plano, depois um cubo.
     */
    fun item(item: ResourceId): PreviewResult? {
        val parts = ArrayList<MeshPart>()
        var first: ResolvedModel? = null
        fun add(m: ResolvedModel) {
            if (first == null) first = m
            parts += ModelMesher.mesh(m, 0, 0) { texture(it) }.parts
        }
        val defs = itemDefs.choose(item)
        if (defs != null) {
            for (c in defs) models.resolve(c.model)?.let { add(it) }
            // A definição existe mas o item é desenhado por código no jogo (baú, cabeça, escudo...)
            if (defs.isEmpty()) return PreviewResult(PreviewModel(emptyList()), emptyMap(), emptyMap(), 0f, 0f, "entity")
        }
        if (first == null) models.resolve(ResourceId(item.namespace, "item/${item.path}"))?.let { add(it) }
        if (first == null) models.resolve(ResourceId(item.namespace, "block/${item.path}"))?.let { add(it) }
        if (first == null) flatItem(item)?.let { add(it) }
        if (first == null) simpleCube(item)?.let { add(it) }
        val model = first ?: return null
        return finish(model, parts, tintFor(item.path))
    }

    /** A textura `item/<nome>` como item plano (modelo gerado), para packs sem modelos. */
    private fun flatItem(id: ResourceId): ResolvedModel? {
        val tex = ResourceId(id.namespace, "item/${id.path}")
        if (!source.exists(tex.texturePath)) return null
        return ResolvedModel(tex, emptyList(), mapOf("layer0" to tex.toString()), emptyMap(), Builtin.GENERATED)
    }

    /** Cubo com as texturas `block/<nome>`, `_top`, `_side`, `_bottom` e `_end` que existirem; null se nenhuma existe. */
    private fun simpleCube(id: ResourceId): ResolvedModel? {
        fun has(name: String) = source.exists(ResourceId(id.namespace, "block/$name").texturePath)
        val n = id.path
        val top = listOf("${n}_top", "${n}_end", n).firstOrNull { has(it) }
        val side = listOf("${n}_side", n).firstOrNull { has(it) }
        if (top == null && side == null) return null
        val t = top ?: side!!
        val sd = side ?: t
        val bottom = listOf("${n}_bottom", "${n}_end", "${n}_top", n).firstOrNull { has(it) } ?: t
        fun ref(name: String) = ResourceId(id.namespace, "block/$name").toString()
        val faces = Direction.values().associateWith { d ->
            Face(null, when (d) { Direction.UP -> "#top"; Direction.DOWN -> "#bottom"; else -> "#side" }, 0, -1, null)
        }
        val cube = Element(floatArrayOf(0f, 0f, 0f), floatArrayOf(16f, 16f, 16f), null, true, faces)
        return ResolvedModel(
            ResourceId(id.namespace, "block/$n"), listOf(cube),
            mapOf("top" to ref(t), "side" to ref(sd), "bottom" to ref(bottom)), emptyMap(), null
        )
    }

    /** Um modelo qualquer pelo id (`minecraft:block/cube_all`), sem blockstate. */
    fun model(model: ResourceId, rotX: Int = 0, rotY: Int = 0): PreviewResult? {
        val m = models.resolve(model) ?: return null
        return finish(m, ModelMesher.mesh(m, rotX, rotY) { texture(it) }.parts, emptyMap())
    }

    private fun finish(model: ResolvedModel, parts: List<MeshPart>, tints: Map<Int, Int>): PreviewResult {
        val images = LinkedHashMap<ResourceId, PixelImage>()
        for (p in parts) images.getOrPut(p.texture) {
            (if (p.texture == ModelMesher.MISSING_TEXTURE) null else texture(p.texture)) ?: PixelImage.missing()
        }
        val unsupported = when (model.builtin) {
            Builtin.ENTITY -> "entity"
            Builtin.MISSING -> "missing"
            else -> if (parts.isEmpty()) "empty" else null
        }
        val gui = model.display["gui"]
        // Modelo de item plano costuma vir sem rotação: de frente. Bloco sem "gui" no pai: a vista isométrica padrão do jogo.
        val flat = model.builtin == Builtin.GENERATED
        val pitch = gui?.rotation?.get(0) ?: if (flat) 0f else 30f
        val yaw = gui?.rotation?.get(1) ?: if (flat) 0f else 225f
        return PreviewResult(PreviewModel(parts), images, tints, yaw, pitch, unsupported)
    }

    private fun tintFor(path: String): Map<Int, Int> {
        val name = path.substringAfterLast('/')
        val color = BlockTints.colorFor(name) ?: return emptyMap()
        return mapOf(0 to color)
    }
}

/** Cores de bioma padrão (planície) para o que o jogo tinge: grama, folhas, água. */
object BlockTints {
    private const val GRASS = 0xFF91BD59.toInt()
    private val table: Map<String, Int> = buildMap {
        for (n in listOf("grass_block", "grass", "short_grass", "tall_grass", "fern", "large_fern", "sugar_cane")) put(n, GRASS)
        for (n in listOf("oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine")) put(n, 0xFF48B518.toInt())
        put("birch_leaves", 0xFF80A755.toInt())
        put("spruce_leaves", 0xFF619961.toInt())
        put("water", 0xFF3F76E4.toInt())
        put("lily_pad", 0xFF208030.toInt())
    }

    /** ARGB do tingimento do bloco/item de [name] (sem namespace nem pasta), ou null se o jogo não o tinge. */
    fun colorFor(name: String): Int? = table[name]
}
