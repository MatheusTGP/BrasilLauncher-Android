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

package com.matheustgp.brasillauncher.servers

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.InfoDistributor
import com.matheustgp.brasillauncher.utils.path.UrlManager
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Um servidor da lista do minecraftserve.rs. */
class ServerEntry(
    val name: String,
    val slug: String,
    val url: String,
    val host: String,
    val port: Int,
    val edition: String,
    val tagline: String,
    val tags: List<String>,
    val version: String?,
    val motd: String?,
    val online: Boolean,
    val playersOnline: Int,
    val playersMax: Int,
    val votesMonth: Int,
    val votesTotal: Int,
    val ratingAverage: Double,
    val ratingCount: Int,
    val verified: Boolean,
    val banner: String?,
    val icon: String?,
    val createdAt: String?,
    /** JSON original: é o que vai para a tela de detalhes. */
    val raw: String
) {
    val isBedrock get() = edition.equals("bedrock", ignoreCase = true)
    val address get() = if (port == (if (isBedrock) 19132 else 25565)) host else "$host:$port"

    /** Data de criação em milissegundos (UTC), ou 0 se o servidor não informou. */
    val createdAtMillis: Long
        get() = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .parse(createdAt.orEmpty())?.time ?: 0L
        }.getOrDefault(0L)

    companion object {
        fun parse(json: JsonObject): ServerEntry {
            fun str(key: String) = json.get(key)?.takeIf { !it.isJsonNull }?.asString
            fun obj(key: String) = json.get(key)?.takeIf { it.isJsonObject }?.asJsonObject
            fun int(o: JsonObject?, key: String) = o?.get(key)?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val players = obj("players")
            val votes = obj("votes")
            val rating = obj("rating")
            return ServerEntry(
                name = str("name").orEmpty(),
                slug = str("slug").orEmpty(),
                url = str("url").orEmpty(),
                host = str("host").orEmpty(),
                port = json.get("port")?.takeIf { !it.isJsonNull }?.asInt ?: 25565,
                edition = str("edition") ?: "java",
                tagline = str("tagline").orEmpty(),
                tags = json.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { it.takeIf { e -> !e.isJsonNull }?.asString }.orEmpty(),
                version = str("version"),
                motd = str("motd"),
                online = json.get("online")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                playersOnline = int(players, "online"),
                playersMax = int(players, "max"),
                votesMonth = int(votes, "month"),
                votesTotal = int(votes, "total"),
                ratingAverage = rating?.get("average")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0,
                ratingCount = int(rating, "count"),
                verified = json.get("verified")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                banner = str("banner"),
                icon = str("icon"),
                createdAt = str("created_at"),
                raw = json.toString()
            )
        }

        fun fromRaw(raw: String): ServerEntry? = runCatching { parse(JsonParser.parseString(raw).asJsonObject) }.getOrNull()
    }
}

enum class ServerSort(val api: String, val label: String) {
    VOTES("votes", AppStrings.get(R.string.bl_mais_votados)),
    PLAYERS("players", AppStrings.get(R.string.bl_mais_jogadores)),
    NEW("new", AppStrings.get(R.string.bl_mais_novos)),
    RATING("rating", AppStrings.get(R.string.bl_melhor_avaliados)),
    NAME("name", AppStrings.get(R.string.bl_nome_a_z))
}

enum class ServerEdition(val api: String?, val label: String) {
    ALL(null, AppStrings.get(R.string.bl_todas_as_edicoes)),
    JAVA("java", "Java"),
    BEDROCK("bedrock", "Bedrock")
}

class ServerQuery(
    val text: String = "",
    val tag: String? = null,
    val edition: ServerEdition = ServerEdition.ALL,
    val sort: ServerSort = ServerSort.VOTES,
    val page: Int = 1
)

class ServerPage(val servers: List<ServerEntry>, val page: Int, val pages: Int, val total: Int)

class ServersApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Cliente da API pública do minecraftserve.rs (sem chave). As chamadas são bloqueantes: rode fora da thread principal.
 * As respostas ficam em memória por 60 segundos, que é o intervalo em que o site atualiza os números.
 */
object ServersApi {
    private const val BASE = "https://minecraftserve.rs"
    private const val PER_PAGE = 20
    private const val CACHE_MS = 60_000L
    private const val CACHE_LIMIT = 24

    /** Categorias (gamemodes) que existem hoje no site. */
    val TAGS = listOf(
        "survival", "economy", "pvp", "smp", "vanilla", "mcmmo", "skyblock", "roleplay", "towny", "modded",
        "minigames", "prison", "factions", "parkour", "creative", "hardcore", "anarchy", "bedwars"
    )

    private val client by lazy {
        UrlManager.createOkHttpClientBuilder { it.callTimeout(15, TimeUnit.SECONDS) }.build()
    }

    private class Cached(val time: Long, val page: ServerPage)

    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > CACHE_LIMIT
    }

    @Throws(ServersApiException::class)
    fun list(query: ServerQuery): ServerPage {
        val url = "$BASE/api/servers".toHttpUrl().newBuilder().apply {
            if (query.text.isNotBlank()) addQueryParameter("q", query.text.trim())
            query.tag?.let { addQueryParameter("tag", it) }
            query.edition.api?.let { addQueryParameter("edition", it) }
            addQueryParameter("sort", query.sort.api)
            addQueryParameter("page", query.page.toString())
            addQueryParameter("per", PER_PAGE.toString())
        }.build()
        val key = url.toString()

        synchronized(cache) {
            cache[key]?.takeIf { System.currentTimeMillis() - it.time < CACHE_MS }?.let { return it.page }
        }

        val request = Request.Builder().url(url).header("User-Agent", "${InfoDistributor.APP_NAME}/Android").build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw ServersApiException(AppStrings.get(R.string.bl_o_site_respondeu_com_erro, response.code))
                val json = JsonParser.parseString(body).asJsonObject
                val servers = json.getAsJsonArray("servers").map { ServerEntry.parse(it.asJsonObject) }
                val page = ServerPage(
                    servers,
                    json.get("page")?.asInt ?: query.page,
                    json.get("pages")?.asInt ?: 1,
                    json.get("total")?.asInt ?: servers.size
                )
                synchronized(cache) { cache[key] = Cached(System.currentTimeMillis(), page) }
                return page
            }
        } catch (e: IOException) {
            throw ServersApiException(AppStrings.get(R.string.bl_sem_conexao_com_o_minecraftserve_rs), e)
        } catch (e: RuntimeException) {
            throw ServersApiException(AppStrings.get(R.string.bl_resposta_inesperada_do_minecraftserve_rs), e)
        }
    }
}
