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

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.utils.path.UrlManager
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class SkinSearchException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Skin encontrada: o PNG original, sem alterações. */
class FoundSkin(val name: String, val uuid: String, val png: ByteArray, val slim: Boolean)

/**
 * Busca a skin de um jogador pelo nome (ou UUID) nos servidores da Mojang, com a Ashcon como plano B quando a Mojang
 * está limitando os pedidos. As chamadas são bloqueantes: rode fora da thread principal.
 */
object SkinSearch {
    private val client: OkHttpClient by lazy {
        UrlManager.createOkHttpClientBuilder {
            it.callTimeout(20, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        }.build()
    }

    private val NAME = Regex("^[A-Za-z0-9_]{1,16}$")
    private val UUID = Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    @Throws(SkinSearchException::class)
    fun find(query: String): FoundSkin {
        val text = query.trim()
        if (text.isEmpty()) throw SkinSearchException(AppStrings.get(R.string.bl_digite_o_nome_do_jogador))
        if (!NAME.matches(text) && !UUID.matches(text)) {
            throw SkinSearchException(AppStrings.get(R.string.bl_nome_invalido_use_de_1_a))
        }
        return try {
            viaMojang(text)
        } catch (e: SkinSearchException) {
            // "Não encontrado" é a resposta final; só tenta o plano B quando a Mojang falhou por outro motivo
            if (e.cause == null) throw e
            viaAshcon(text)
        }
    }

    // ---- Mojang ----

    private fun viaMojang(query: String): FoundSkin {
        val uuid: String
        var name = query
        if (UUID.matches(query)) {
            uuid = query.replace("-", "").lowercase()
        } else {
            val body = get("https://api.mojang.com/users/profiles/minecraft/$query", notFoundOk = true)
                ?: throw SkinSearchException(AppStrings.get(R.string.bl_jogador_nao_encontrado, query))
            val profile = JsonParser.parseString(body).asJsonObject
            uuid = profile.str("id")
            name = profile.str("name").ifEmpty { query }
        }

        val sessionBody = get("https://sessionserver.mojang.com/session/minecraft/profile/$uuid", notFoundOk = true)
            ?: throw SkinSearchException(AppStrings.get(R.string.bl_jogador_nao_encontrado_2))
        val session = JsonParser.parseString(sessionBody).asJsonObject
        name = session.str("name").ifEmpty { name }
        val encoded = session.getAsJsonArray("properties")?.map { it.asJsonObject }
            ?.firstOrNull { it.str("name") == "textures" }?.str("value")
            ?: throw SkinSearchException(AppStrings.get(R.string.bl_este_jogador_nao_tem_skin))
        val textures = JsonParser.parseString(String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)).asJsonObject
        val skin = textures.getAsJsonObject("textures")?.getAsJsonObject("SKIN")
            ?: throw SkinSearchException(AppStrings.get(R.string.bl_este_jogador_usa_a_skin_padrao))
        val slim = skin.getAsJsonObject("metadata")?.str("model") == "slim"
        return FoundSkin(name, uuid, download(skin.str("url")), slim)
    }

    // ---- Plano B ----

    private fun viaAshcon(query: String): FoundSkin {
        val body = get("https://api.ashcon.app/mojang/v2/user/$query", notFoundOk = true)
            ?: throw SkinSearchException(AppStrings.get(R.string.bl_jogador_nao_encontrado, query))
        val user = JsonParser.parseString(body).asJsonObject
        val skin = user.getAsJsonObject("textures")?.getAsJsonObject("skin")
            ?: throw SkinSearchException(AppStrings.get(R.string.bl_este_jogador_nao_tem_skin))
        val url = skin.str("url").ifEmpty { throw SkinSearchException(AppStrings.get(R.string.bl_este_jogador_nao_tem_skin)) }
        return FoundSkin(
            user.str("username").ifEmpty { query },
            user.str("uuid").replace("-", ""),
            download(url),
            skin.get("slim")?.takeIf { !it.isJsonNull }?.asBoolean == true
        )
    }

    // ---- Rede ----

    /** GET com texto; devolve `null` para 204/404 quando [notFoundOk]. Falhas de rede/limite viram exceção com causa. */
    private fun get(url: String, notFoundOk: Boolean): String? {
        val request = Request.Builder().url(url).header("User-Agent", "MatheusTGP/BrasilLauncher (Android)").build()
        try {
            client.newCall(request).execute().use { response ->
                if (notFoundOk && (response.code == 204 || response.code == 404)) return null
                if (response.code == 429) throw SkinSearchException(AppStrings.get(R.string.bl_a_mojang_limitou_os_pedidos_tente), IOException("HTTP 429"))
                if (!response.isSuccessful) throw SkinSearchException(AppStrings.get(R.string.bl_erro_ao_buscar_a_skin, response.code), IOException("HTTP ${response.code}"))
                return response.body?.string().orEmpty()
            }
        } catch (e: SkinSearchException) {
            throw e
        } catch (e: IOException) {
            throw SkinSearchException(AppStrings.get(R.string.bl_sem_conexao_para_buscar_a_skin, e.message), e)
        }
    }

    private fun download(url: String): ByteArray {
        val request = Request.Builder().url(url.replace("http://", "https://")).build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw SkinSearchException(AppStrings.get(R.string.bl_nao_foi_possivel_baixar_a_imagem, response.code), IOException("HTTP"))
                val bytes = response.body?.bytes() ?: throw SkinSearchException(AppStrings.get(R.string.bl_imagem_vazia), IOException("empty"))
                if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) throw SkinSearchException(AppStrings.get(R.string.bl_a_imagem_recebida_nao_e_um))
                return bytes
            }
        } catch (e: SkinSearchException) {
            throw e
        } catch (e: IOException) {
            throw SkinSearchException(AppStrings.get(R.string.bl_falha_ao_baixar_a_imagem_da, e.message), e)
        }
    }

    private fun JsonObject.str(key: String) = get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    // ---- Salvar ----

    /**
     * Salva o PNG em Downloads/BrasilLauncher (visível na galeria e no gerenciador de arquivos) e guarda uma cópia na
     * biblioteca de skins do launcher. @return o texto do local para mostrar ao usuário.
     */
    @Throws(IOException::class)
    fun saveToDevice(context: Context, skin: FoundSkin): String {
        val fileName = "${skin.name.replace(Regex("[^A-Za-z0-9_]"), "_")}.png"
        // Na biblioteca de skins do launcher (sem duplicar se o mesmo PNG já estiver lá)
        if (SkinLibrary.list().none { runCatching { it.readBytes().contentEquals(skin.png) }.getOrDefault(false) }) {
            SkinLibrary.import(skin.png, skin.name)
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BrasilLauncher")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_criar_o_arquivo))
            resolver.openOutputStream(uri)?.use { it.write(skin.png) } ?: throw IOException(AppStrings.get(R.string.bl_nao_foi_possivel_gravar_o_arquivo))
            "Downloads/BrasilLauncher/$fileName"
        } else {
            // Android 9 ou menor: sem a permissão de armazenamento, grava na pasta do app
            val dir = File(context.getExternalFilesDir(null), "skins-baixadas").also { it.mkdirs() }
            File(dir, fileName).writeBytes(skin.png)
            "${dir.absolutePath}/$fileName"
        }
    }
}
