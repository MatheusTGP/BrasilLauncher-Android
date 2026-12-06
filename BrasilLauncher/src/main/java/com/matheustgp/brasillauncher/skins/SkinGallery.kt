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

package com.matheustgp.brasillauncher.skins

import android.graphics.BitmapFactory
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.path.UrlManager
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class GalleryKind(val filter: String) { SKIN("skin"), CAPE("cape") }

enum class GallerySort(val value: String) { LIKES("likes"), NEWEST("time") }

/** Uma skin ou capa da galeria. [slim]: braços finos (só skins). */
class GalleryItem(
    val tid: Int,
    val name: String,
    val kind: GalleryKind,
    val slim: Boolean,
    val likes: Int,
    val hd: Boolean,
    val author: String
)

class GalleryPage(val items: List<GalleryItem>, val hasMore: Boolean)

/**
 * Galeria pública de skins e capas do LittleSkin (littleskin.cn), um servidor Blessing Skin aberto, sem chave de API.
 * Usa as mesmas rotas que o site: a lista (`/skinlib/list`), os dados de uma textura (`/texture/<id>`) e o PNG
 * (`/textures/<hash>`). Cada skin e capa pertence a quem enviou: o launcher só baixa o que o jogador escolhe e não guarda
 * nada além disso. As chamadas são bloqueantes: rode fora da thread principal.
 */
object SkinGallery {
    const val SITE = "https://littleskin.cn"

    private val client: OkHttpClient by lazy {
        UrlManager.createOkHttpClientBuilder {
            it.callTimeout(25, TimeUnit.SECONDS).connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        }.build()
    }

    /** Página [page] (a partir de 1) da lista. [keyword] vazio lista tudo. */
    @Throws(SkinSearchException::class)
    fun list(kind: GalleryKind, keyword: String, sort: GallerySort, page: Int): GalleryPage {
        if (isAdult(keyword)) return GalleryPage(emptyList(), false)
        val url = "$SITE/skinlib/list".toHttpUrl().newBuilder()
            .addQueryParameter("filter", kind.filter)
            .addQueryParameter("sort", sort.value)
            .addQueryParameter("page", page.toString())
            .apply { if (keyword.isNotBlank()) addQueryParameter("keyword", keyword.trim()) }
            .build()
        val root = JsonParser.parseString(fetch(url.toString()).toString(Charsets.UTF_8)).asJsonObject
        val items = root.getAsJsonArray("data").orEmpty().map { it.asJsonObject }.filterNot { isAdult(it.str("name")) }.map { o ->
            GalleryItem(
                tid = o.get("tid").asInt,
                name = o.str("name").ifBlank { "#" + o.get("tid").asInt },
                kind = kind,
                slim = o.str("type") == "alex",
                likes = o.get("likes")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                hd = o.get("hd")?.takeIf { !it.isJsonNull }?.asBoolean == true,
                author = o.str("nickname")
            )
        }
        val hasMore = root.get("next_page_url")?.takeIf { !it.isJsonNull } != null
        return GalleryPage(items, hasMore)
    }

    /**
     * O LittleSkin não marca conteúdo adulto na lista (a API só traz id, nome, tipo, curtidas e autor), então não dá para pedir
     * ao servidor que esconda. O filtro é pelo NOME: esconde o que se anuncia como +18/NSFW/erótico (em português, inglês e
     * chinês) e recusa buscas por esses termos. Não pega o que não diz no nome, mas tira o grosso.
     */
    fun isAdult(text: String): Boolean {
        val t = text.lowercase()
        return ADULT_TERMS.any { it in t } || Regex("""(^|[^a-z0-9])r-?18($|[^a-z0-9])""").containsMatchIn(t)
    }

    private val ADULT_TERMS = listOf(
        "nsfw", "18+", "+18", "hentai", "porn", "nude", "naked", "lewd", "ecchi", "erotic", "lingerie", "underwear", "bikini", "nipple", "boob", "breast",
        "fetish", "bdsm", "sexy", "sex", "succubus", "pelad", "erótic", "erotic", "pornô", "sensual", "calcinha", "sutiã",
        "18禁", "r18", "里番", "涩", "色图", "色色", "裸", "内衣", "内裤", "胸", "巨乳", "爆乳", "泳装", "比基尼", "福利", "性感", "诱惑", "情趣", "丝袜", "魅魔", "走光", "春光", "成人", "本子"
    )

    /** Imagem de prévia pronta (o personagem de frente, ou a capa), para as miniaturas. */
    fun previewUrl(item: GalleryItem, height: Int = 180) = "$SITE/preview/${item.tid}?height=$height"

    /** Baixa o PNG original da skin ou da capa. */
    @Throws(SkinSearchException::class)
    fun download(item: GalleryItem): ByteArray {
        val meta = JsonParser.parseString(fetch("$SITE/texture/${item.tid}").toString(Charsets.UTF_8)).asJsonObject
        val hash = meta.str("hash").ifEmpty { throw SkinSearchException(AppStrings.get(R.string.bl_imagem_vazia)) }
        val bytes = fetch("$SITE/textures/$hash")
        if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) {
            throw SkinSearchException(AppStrings.get(R.string.bl_a_imagem_recebida_nao_e_um))
        }
        return bytes
    }

    /** Uma capa serve se for 64x32 ou um múltiplo inteiro disso (as versões antigas do jogo só leem 64x32). */
    fun isValidCape(bytes: ByteArray): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth >= 64 && options.outWidth % 64 == 0 && options.outHeight == options.outWidth / 2
    }

    private fun fetch(url: String): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", "MatheusTGP/BrasilLauncher (Android)").build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SkinSearchException(AppStrings.get(R.string.bl_erro_ao_buscar_a_skin, response.code), IOException("HTTP ${response.code}"))
                }
                return response.body?.bytes() ?: throw SkinSearchException(AppStrings.get(R.string.bl_imagem_vazia))
            }
        } catch (e: SkinSearchException) {
            throw e
        } catch (e: IOException) {
            throw SkinSearchException(AppStrings.get(R.string.bl_sem_conexao_para_buscar_a_skin, e.message), e)
        }
    }

    private fun JsonObject.str(key: String) = get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    private fun com.google.gson.JsonArray?.orEmpty() = this ?: com.google.gson.JsonArray()
}
