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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.context.ContextExecutor
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin
import net.kdt.pojavlaunch.value.MinecraftAccount
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
 * Skin e capa da conta Microsoft — tudo do recurso fica neste arquivo (API do perfil, biblioteca de skins no
 * aparelho e o desenho das prévias) e na tela em SkinsFragment.kt.
 *
 * A API é a do Minecraft Services (https://api.minecraftservices.com/minecraft/profile), com o token de acesso da
 * conta. Ela só informa a skin que está ativa agora e as capas que a conta possui; por isso a skin ativa é guardada
 * numa biblioteca local (pasta `skins`) junto com os PNGs importados, e é dela que se escolhe a skin a aplicar.
 */

class SkinsException(message: String, cause: Throwable? = null) : Exception(message, cause)

class RemoteSkin(val id: String, val url: String, val slim: Boolean, val active: Boolean)

class RemoteCape(val id: String, val url: String, val alias: String, val active: Boolean)

class McProfile(val name: String, val skins: List<RemoteSkin>, val capes: List<RemoteCape>) {
    val activeSkin get() = skins.firstOrNull { it.active }
    val activeCape get() = capes.firstOrNull { it.active }
}

/** Chamadas ao perfil da conta. Todas são bloqueantes: rode fora da thread principal. */
object MojangProfile {
    private const val PROFILE = "https://api.minecraftservices.com/minecraft/profile"
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .sslSocketFactory(com.matheustgp.brasillauncher.utils.TLSSecurity.sslSocketFactory, com.matheustgp.brasillauncher.utils.TLSSecurity.trustManager)
            .build()
    }

    @Throws(SkinsException::class)
    fun load(account: MinecraftAccount): McProfile = parse(call(account) { token -> request(PROFILE, token).get().build() })

    /** Envia o PNG como a skin da conta. [slim]: braços finos (Alex) em vez de clássicos (Steve). */
    @Throws(SkinsException::class)
    fun uploadSkin(account: MinecraftAccount, png: File, slim: Boolean): McProfile = parse(call(account) { token ->
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("variant", if (slim) "slim" else "classic")
            .addFormDataPart("file", png.name, png.asRequestBody("image/png".toMediaType()))
            .build()
        request("$PROFILE/skins", token).post(body).build()
    })

    /** Põe a capa [capeId] na conta; `null` esconde a capa. */
    @Throws(SkinsException::class)
    fun setCape(account: MinecraftAccount, capeId: String?): McProfile = parse(call(account) { token ->
        val url = "$PROFILE/capes/active"
        if (capeId == null) request(url, token).delete().build()
        else request(url, token).put(JsonObject().apply { addProperty("capeId", capeId) }.toString()
            .toRequestBody("application/json".toMediaType())).build()
    })

    /** Baixa uma textura (skin ou capa) para a memória. */
    @Throws(SkinsException::class)
    fun download(url: String): Bitmap {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw SkinsException(AppStrings.get(R.string.bl_nao_foi_possivel_baixar_a_imagem, response.code))
                val bytes = response.body?.bytes() ?: throw SkinsException(AppStrings.get(R.string.bl_imagem_vazia))
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw SkinsException(AppStrings.get(R.string.bl_imagem_invalida))
            }
        } catch (e: IOException) {
            throw SkinsException(AppStrings.get(R.string.bl_sem_conexao, e.message), e)
        }
    }

    private fun request(url: String, token: String) =
        Request.Builder().url(url).header("Authorization", "Bearer $token")

    /** Faz a chamada; se o token expirou (401), renova o login Microsoft da conta uma vez e tenta de novo. */
    private fun call(account: MinecraftAccount, build: (String) -> Request): String {
        var token = account.accessToken
        for (attempt in 0..1) {
            try {
                http.newCall(build(token)).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    when {
                        response.isSuccessful -> return body
                        response.code == 401 && attempt == 0 -> token = refreshLogin(account)
                        else -> throw SkinsException(errorMessage(response.code, body))
                    }
                }
            } catch (e: IOException) {
                throw SkinsException(AppStrings.get(R.string.bl_sem_conexao, e.message), e)
            }
        }
        throw SkinsException(AppStrings.get(R.string.bl_nao_foi_possivel_entrar_na_conta))
    }

    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JsonParser.parseString(body).asJsonObject.get("errorMessage")?.asString }.getOrNull()
        return when {
            code == 400 && detail != null -> detail
            code == 401 || code == 403 -> AppStrings.get(R.string.bl_a_microsoft_recusou_o_acesso_atualize)
            code == 429 -> AppStrings.get(R.string.bl_muitas_tentativas_espere_um_pouco_e)
            else -> AppStrings.get(R.string.bl_erro_da_microsoft, code, detail?.let { ": $it" }.orEmpty())
        }
    }

    /** Renova o login (refresh token) e devolve o novo token de acesso, já salvo na conta. */
    private fun refreshLogin(account: MinecraftAccount): String {
        val latch = CountDownLatch(1)
        var failure: Throwable? = null
        MicrosoftBackgroundLogin(true, account.msaRefreshToken).performLogin(
            ContextExecutor.getApplication(), account,
            { latch.countDown() },
            { error -> failure = error; latch.countDown() }
        )
        if (!latch.await(60, TimeUnit.SECONDS)) throw SkinsException(AppStrings.get(R.string.bl_o_login_demorou_demais_tente_de))
        failure?.let { throw SkinsException(AppStrings.get(R.string.bl_nao_foi_possivel_renovar_o_login), it) }
        // O MicrosoftBackgroundLogin atualiza o próprio objeto da conta e salva em disco
        return account.accessToken
    }

    private fun parse(json: String): McProfile {
        try {
            val root = JsonParser.parseString(json).asJsonObject
            val skins = root.getAsJsonArray("skins")?.map { it.asJsonObject }?.map {
                RemoteSkin(it.str("id"), it.str("url"), it.str("variant").equals("SLIM", true), it.str("state") == "ACTIVE")
            }.orEmpty()
            val capes = root.getAsJsonArray("capes")?.map { it.asJsonObject }?.map {
                RemoteCape(it.str("id"), it.str("url"), it.str("alias"), it.str("state") == "ACTIVE")
            }.orEmpty()
            return McProfile(root.str("name"), skins, capes)
        } catch (e: RuntimeException) {
            throw SkinsException(AppStrings.get(R.string.bl_resposta_inesperada_da_microsoft), e)
        }
    }

    private fun JsonObject.str(key: String) = get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()
}

/** Skins guardadas no aparelho (pasta `skins` do launcher): as da conta, já vistas, e as importadas. */
object SkinLibrary {
    fun dir(): File = PathManager.DIR_SKINS.also { if (!it.exists()) it.mkdirs() }

    fun list(): List<File> = dir().listFiles { f -> f.isFile && f.extension.equals("png", true) }
        ?.sortedBy { it.name.lowercase() }.orEmpty()

    fun load(file: File): Bitmap? = BitmapFactory.decodeFile(file.absolutePath)

    /** Guarda a skin ativa da conta na biblioteca. Se já existe um arquivo igual (ex.: o PNG que acabou de ser enviado), reaproveita. */
    fun keep(skin: RemoteSkin, bitmap: Bitmap): File {
        list().firstOrNull { load(it)?.sameAs(bitmap) == true }?.let { return it }
        val file = File(dir(), "Conta-${skin.id.take(8)}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    /** Copia um PNG escolhido pelo usuário para a biblioteca. @return o arquivo, ou `null` se não for uma skin válida. */
    fun import(bytes: ByteArray, name: String): File? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        if (!isValidSkin(bitmap)) return null
        val clean = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { AppStrings.get(R.string.bl_skin) }
        var file = File(dir(), "$clean.png")
        var n = 2
        while (file.exists()) file = File(dir(), "$clean-${n++}.png")
        file.writeBytes(bytes)
        return file
    }

    fun delete(file: File) {
        file.delete()
    }

    /** Skins do Minecraft são 64x64 ou 64x32 (e múltiplos inteiros disso). */
    fun isValidSkin(bitmap: Bitmap) =
        bitmap.width >= 64 && bitmap.width % 64 == 0 && (bitmap.height == bitmap.width || bitmap.height == bitmap.width / 2)

    /** Braços finos (Alex): a coluna de pixels no fim do braço fica transparente. */
    fun isSlim(bitmap: Bitmap): Boolean {
        if (bitmap.height < bitmap.width) return false
        val f = bitmap.width / 64
        return bitmap.getPixel(55 * f, 20 * f) ushr 24 == 0
    }
}

/** Desenha as prévias: a skin de frente e de costas (com a capa) e o lado de fora da capa. */
object SkinRenderer {
    private const val W = 16
    private const val H = 32

    /** Personagem de frente. [scale]: tamanho de cada pixel da skin na imagem final. */
    fun front(skin: Bitmap, slim: Boolean, scale: Int): Bitmap = figure(skin, slim, null, false).scaled(W, H, scale)

    /** Personagem de costas; a capa, se houver, aparece por cima das costas. */
    fun back(skin: Bitmap, slim: Boolean, cape: Bitmap?, scale: Int): Bitmap = figure(skin, slim, cape, true).scaled(W, H, scale)

    /** A parte da capa que se vê por fora (as costas), ampliada. */
    fun capeFace(cape: Bitmap, scale: Int): Bitmap {
        val px = IntArray(10 * 16)
        blit(cape, 64, 12, 1, 10, 16, px, 10, 0, 0, false)
        return px.toBitmap(10, 16).scaledTo(10 * scale, 16 * scale)
    }

    private fun figure(skin: Bitmap, slim: Boolean, cape: Bitmap?, backView: Boolean): IntArray {
        val px = IntArray(W * H)
        val modern = skin.height >= skin.width
        val aw = if (slim) 3 else 4
        // Colunas dos braços no desenho (de frente: o braço direito do personagem fica à esquerda de quem olha)
        val leftSlotX = 4 - aw
        val rightSlotX = 12

        fun part(frontX: Int, frontY: Int, backX: Int, w: Int, h: Int, dx: Int, dy: Int, flip: Boolean = false, layerY: Int? = null, layerFrontX: Int = frontX, layerBackX: Int = backX) {
            val sx = if (backView) backX else frontX
            blit(skin, 64, sx, frontY, w, h, px, W, dx, dy, flip)
            if (layerY != null) blit(skin, 64, if (backView) layerBackX else layerFrontX, layerY, w, h, px, W, dx, dy, flip)
        }

        // Pernas: pernas esquerda e direita do personagem; de costas a esquerda do personagem aparece à esquerda de quem olha
        val rLegX = 4; val rLegBackX = 12
        val lLegX = 20; val lLegBackX = 28
        val rLegDx = if (backView) 8 else 4   // perna direita do personagem
        val lLegDx = if (backView) 4 else 8
        part(rLegX, 20, rLegBackX, 4, 12, rLegDx, 20, layerY = 36)
        if (modern) part(lLegX, 52, lLegBackX, 4, 12, lLegDx, 20, layerY = 52, layerFrontX = 4, layerBackX = 12)
        else part(rLegX, 20, rLegBackX, 4, 12, lLegDx, 20, flip = true)

        // Corpo
        part(20, 20, 32, 8, 12, 4, 8, layerY = 36)

        // Braços
        val rArmFront = 44; val rArmBack = if (slim) 51 else 52
        val lArmFront = 36; val lArmBack = if (slim) 43 else 44
        val rSleeveFront = 44; val rSleeveBack = rArmBack
        val lSleeveFront = 52; val lSleeveBack = if (slim) 59 else 60
        val rArmDx = if (backView) rightSlotX else leftSlotX   // braço direito do personagem
        val lArmDx = if (backView) leftSlotX else rightSlotX
        part(rArmFront, 20, rArmBack, aw, 12, rArmDx, 8, layerY = 36, layerFrontX = rSleeveFront, layerBackX = rSleeveBack)
        if (modern) part(lArmFront, 52, lArmBack, aw, 12, lArmDx, 8, layerY = 52, layerFrontX = lSleeveFront, layerBackX = lSleeveBack)
        else part(rArmFront, 20, rArmBack, aw, 12, lArmDx, 8, flip = true)

        // Cabeça com o chapéu
        part(8, 8, 24, 8, 8, 4, 0, layerY = 8, layerFrontX = 40, layerBackX = 56)

        // Capa por cima das costas
        if (backView && cape != null) blit(cape, 64, 12, 1, 10, 16, px, W, 3, 8, false)
        return px
    }

    /**
     * Copia uma região da textura (coordenadas na grade de 64 px) para o desenho, pixel a pixel e sem suavizar.
     * Texturas maiores (128, 256...) são amostradas pelo centro de cada pixel; [flip] espelha na horizontal.
     */
    private fun blit(src: Bitmap, grid: Int, sx: Int, sy: Int, w: Int, h: Int, dst: IntArray, dstW: Int, dx: Int, dy: Int, flip: Boolean) {
        val f = maxOf(1, src.width / grid)
        for (y in 0 until h) for (x in 0 until w) {
            val tx = (sx + (if (flip) w - 1 - x else x)) * f + f / 2
            val ty = (sy + y) * f + f / 2
            if (tx >= src.width || ty >= src.height) continue
            val argb = src.getPixel(tx, ty)
            if (argb ushr 24 < 128) continue
            val di = (dy + y) * dstW + dx + x
            if (di in dst.indices) dst[di] = argb or (0xFF shl 24)
        }
    }

    private fun IntArray.toBitmap(w: Int, h: Int): Bitmap = Bitmap.createBitmap(this, w, h, Bitmap.Config.ARGB_8888)

    private fun IntArray.scaled(w: Int, h: Int, scale: Int): Bitmap = toBitmap(w, h).scaledTo(w * scale, h * scale)

    private fun Bitmap.scaledTo(w: Int, h: Int): Bitmap = Bitmap.createScaledBitmap(this, w, h, false)
}

/** Atualiza o avatar local depois de trocar a skin (o launcher guarda uma cópia da skin da conta). */
fun MinecraftAccount.refreshLocalSkin() {
    runCatching { updateMicrosoftSkin() }
    runCatching { AccountsManager.reload() }
}
