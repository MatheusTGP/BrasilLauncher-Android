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
import android.util.Base64
import com.matheustgp.brasillauncher.utils.Logging
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Servidor local mínimo, no padrão Yggdrasil/authlib-injector, que entrega a skin de uma conta offline.
 *
 * O jogo (via `-javaagent:authlib-injector.jar=<url>`) pergunta ao "servidor de sessão" qual é a skin do
 * jogador e recebe a imagem daqui. Assim a skin funciona em qualquer versão do Minecraft que use skins por
 * perfil (1.7.2 em diante), sem mods. Só responde pelo UUID do próprio jogador; para os demais, não há skin.
 * Roda no mesmo processo da JVM do jogo e fica ativo até o jogo fechar.
 */
object LocalSkinServer {
    private const val TAG = "LocalSkinServer"

    /** Uma textura entregue ao jogo (skin ou capa): o PNG e o hash que vai na URL. */
    private class Texture(val png: ByteArray) {
        val hash: String = MessageDigest.getInstance("SHA-256").digest(png).joinToString("") { "%02x".format(it) }
    }

    /** A skin e a capa são independentes: dá para ter só uma delas. */
    private class SkinProfile(
        val id: String,
        val name: String,
        val skin: Texture?,
        val slim: Boolean,
        val cape: Texture?
    ) {
        /** A textura que a URL `/textures/<hash>.png` pede, se for uma das duas. */
        fun textureFor(hash: String): Texture? = listOfNotNull(skin, cape).firstOrNull { it.hash == hash }
    }

    @Volatile
    private var profile: SkinProfile? = null
    private var serverSocket: ServerSocket? = null

    /**
     * Inicia (ou atualiza) o servidor com a skin e/ou a capa do jogador.
     * @param uuid UUID (com ou sem hífens) da conta; zerado = o UUID offline do nome, o mesmo que vai em `--uuid`
     * @param slim modelo conhecido da skin (galeria/busca); null = detectar pela imagem
     * @return URL raiz da API, para o argumento do authlib-injector
     */
    @Synchronized
    fun start(uuid: String, name: String, skinFile: File?, capeFile: File? = null, slim: Boolean? = null): String {
        // Skin HD vira 64x64: o jogo descarta (ou desenha pela metade, com partes pretas) qualquer outro tamanho
        val skin = skinFile?.let { Texture(OfflineSkin.gamePng(it.readBytes())) }
        profile = SkinProfile(
            // A conta local guarda só zeros: o jogo recebe em --uuid o UUID offline do nome (veja gameUuid), então é ele que vale
            id = gameUuid(uuid, name),
            name = name,
            skin = skin,
            slim = skin?.let { slim ?: isSlim(it.png) } ?: false,
            cape = capeFile?.let { Texture(OfflineSkin.capePng(it.readBytes())) }
        )

        val url = ensureRunning()
        Logging.i(TAG, "Skin server for '$name' on $url (skin=${skin != null}, cape=${profile?.cape != null}, slim=${profile?.slim})")
        return url
    }

    /**
     * Inicia só a parte de sessão (sem skin): aceita o "join" e o "hasJoined". É o que faz uma conta offline conseguir
     * entrar em mundos LAN e em servidores sem verificação, em vez de falhar com "Sessão inválida".
     */
    @Synchronized
    fun startSessionOnly(): String {
        val url = ensureRunning()
        Logging.i(TAG, "Session-only server on $url")
        return url
    }

    /**
     * Par de chaves RSA para assinar a skin. O Minecraft 1.7.10 do ANFITRIÃO escreve a assinatura da skin no pacote que
     * mostra o jogador aos convidados, sem checar se ela existe: skin sem assinatura derruba o convidado logo depois de entrar
     * ("EncoderException: NullPointerException"). Por isso a skin sai assinada e a chave pública vai nos metadados.
     */
    private val keyPair: java.security.KeyPair by lazy {
        java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    private fun sign(value: String): String {
        val signature = java.security.Signature.getInstance("SHA1withRSA")
        signature.initSign(keyPair.private)
        signature.update(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    private fun publicKeyPem(): String =
        "-----BEGIN PUBLIC KEY-----\n" + Base64.encodeToString(keyPair.public.encoded, Base64.DEFAULT) + "-----END PUBLIC KEY-----\n"

    private fun ensureRunning(): String {
        // Gera a chave já agora, em segundo plano, para não atrasar o primeiro pedido do jogo
        thread(name = "BrasilSkinKey", isDaemon = true) { runCatching { keyPair } }
        val socket = serverSocket ?: ServerSocket(0, 20, InetAddress.getByName("127.0.0.1")).also { created ->
            serverSocket = created
            thread(name = "BrasilSkinServer", isDaemon = true) { acceptLoop(created) }
        }
        return "http://127.0.0.1:${socket.localPort}"
    }

    /** Skin "slim" (braços de 3px, modelo Alex), pela mesma regra da prévia do launcher. */
    private fun isSlim(png: ByteArray): Boolean {
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return false
        return OfflineSkin.isSlim(bitmap)
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = runCatching { server.accept() }.getOrNull() ?: continue
            thread(name = "BrasilSkinServer-conn", isDaemon = true) {
                runCatching { client.use { handle(it) } }.onFailure { Logging.w(TAG, "request failed: ${it.message}") }
            }
        }
    }

    private fun handle(socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        // lê os cabeçalhos (só o tamanho do corpo interessa)
        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        // descarta o corpo (o pedido de "join" traz um JSON que não precisamos conferir)
        var remaining = contentLength
        while (remaining > 0 && reader.read() != -1) remaining--

        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0).orEmpty()
        val target = parts.getOrNull(1) ?: "/"
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        val current = profile
        val out = socket.getOutputStream()

        // Minecraft anterior à 1.7.2 não tem sistema de perfil: baixa a skin de uma URL fixa
        // (http://s3.amazonaws.com/MinecraftSkins/<nome>.png ou skins.minecraft.net). Nelas o jogo usa este servidor como
        // proxy HTTP (-Dhttp.proxyHost) e o pedido chega com a URL completa.
        if (target.startsWith("http://", ignoreCase = true)) {
            Logging.i(TAG, "$method $target (proxy)")
            runCatching { handleProxy(out, method, target) }.onFailure {
                Logging.w(TAG, "proxy failed for $target: ${it.message}")
                runCatching { respond(out, 502, "text/plain", ByteArray(0)) }
            }
            return
        }
        Logging.i(TAG, "$method $path")
        when {
            path == "/" || path.isEmpty() -> json(out, 200, metadata())

            // O cliente avisa o "servidor de sessão" que vai entrar num servidor. Como o jogo roda com contas offline, aceita sempre.
            method == "POST" && path == "/sessionserver/session/minecraft/join" -> respond(out, 204, "text/plain", ByteArray(0))

            // O servidor (inclusive o mundo aberto para LAN) confere quem entrou. Aceita qualquer jogador, com um UUID
            // fixo derivado do nome, para duas contas offline conseguirem jogar juntas.
            path == "/sessionserver/session/minecraft/hasJoined" -> {
                val name = queryValue(query, "username")
                if (name.isNullOrBlank()) respond(out, 204, "text/plain", ByteArray(0))
                else json(out, 200, guestProfileJson(name).toString())
            }
            path.startsWith("/sessionserver/session/minecraft/profile/") -> {
                val requested = path.substringAfterLast('/').replace("-", "").lowercase()
                val guestName = knownGuests[requested]
                when {
                    current != null && requested == current.id -> json(out, 200, profileJson(current).toString())
                    guestName != null -> json(out, 200, guestProfileJson(guestName).toString())
                    else -> respond(out, 204, "text/plain", ByteArray(0))
                }
            }
            current != null && path.startsWith("/textures/") && path.endsWith(".png") &&
                    current.textureFor(path.removePrefix("/textures/").removeSuffix(".png")) != null ->
                respond(out, 200, "image/png", current.textureFor(path.removePrefix("/textures/").removeSuffix(".png"))!!.png)
            else -> json(out, 404, JSONObject().put("error", "NotFound").toString())
        }
    }

    /** Há uma skin definida para a conta (o proxy HTTP das versões antigas só faz sentido com ela)? */
    fun hasSkin(): Boolean = profile != null

    private val SKIN_PATH = Regex("""^/MinecraftSkins/(.+)\.png$""", RegexOption.IGNORE_CASE)
    private val CLOAK_PATH = Regex("""^/MinecraftCloaks/(.+)\.png$""", RegexOption.IGNORE_CASE)

    /**
     * Pedido no formato de proxy HTTP (URL completa). A skin e a capa do jogador saem daqui; todo o resto
     * (outros downloads antigos do jogo, do Forge...) é repassado como o jogo faria sem o proxy.
     */
    private fun handleProxy(out: java.io.OutputStream, method: String, target: String) {
        val url = java.net.URL(target)
        val skinName = SKIN_PATH.find(url.path)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
        val cloakName = CLOAK_PATH.find(url.path)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
        val current = profile
        when {
            skinName != null -> {
                val skin = current?.skin
                if (skin != null && skinName.equals(current.name, ignoreCase = true)) respond(out, 200, "image/png", skin.png)
                else respond(out, 404, "text/plain", ByteArray(0))
            }
            cloakName != null -> {
                val cape = current?.cape
                if (cape != null && cloakName.equals(current.name, ignoreCase = true)) respond(out, 200, "image/png", cape.png)
                else respond(out, 404, "text/plain", ByteArray(0))
            }
            method == "GET" || method == "HEAD" -> passThrough(out, method, url)
            else -> respond(out, 501, "text/plain", ByteArray(0))
        }
    }

    private fun passThrough(out: java.io.OutputStream, method: String, url: java.net.URL) {
        val connection = (url.openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = if (method == "HEAD" || stream == null) ByteArray(0) else stream.use { it.readBytes() }
            respond(out, code, connection.contentType ?: "application/octet-stream", body)
        } finally {
            connection.disconnect()
        }
    }

    /** Jogadores que já passaram pela verificação (UUID sem hífens -> nome), para responder ao pedido de perfil deles. */
    private val knownGuests = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun queryValue(query: String, key: String): String? =
        query.split('&').firstNotNullOfOrNull { pair ->
            val k = pair.substringBefore('=')
            if (k == key) java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") else null
        }

    /**
     * UUID que o jogo recebe em `--uuid` (sem hífens). A conta offline guarda só zeros; com ele o jogo pedia a skin do perfil
     * 000...0, que o servidor não reconhecia (ficava a Steve/Alex padrão), e no LAN todas as contas offline tinham o mesmo UUID.
     * Por isso vai o UUID offline do nome, o mesmo que o próprio Minecraft e os servidores offline calculam.
     */
    fun gameUuid(uuid: String, name: String): String {
        val plain = uuid.replace("-", "").lowercase()
        return if (plain.isEmpty() || plain.all { it == '0' }) offlineUuid(name) else plain
    }

    /** UUID de jogador offline (o mesmo cálculo do próprio Minecraft), sem hífens. */
    private fun offlineUuid(name: String): String =
        java.util.UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray(Charsets.UTF_8)).toString().replace("-", "")

    private fun guestProfileJson(name: String): JSONObject {
        val id = offlineUuid(name)
        knownGuests[id] = name
        return JSONObject().put("id", id).put("name", name).put("properties", JSONArray())
    }

    private fun metadata(): String = JSONObject()
        .put(
            "meta", JSONObject()
                .put("serverName", "BrasilLauncher (skin local)")
                .put("implementationName", "brasillauncher-local-skin")
                .put("implementationVersion", "1.0")
        )
        .put("skinDomains", JSONArray().put("127.0.0.1").put("localhost"))
        .put("signaturePublicKey", publicKeyPem())
        .toString()

    private fun profileJson(p: SkinProfile): JSONObject {
        val port = serverSocket?.localPort ?: 0
        val entries = JSONObject()
        p.skin?.let { texture ->
            val skin = JSONObject().put("url", "http://127.0.0.1:$port/textures/${texture.hash}.png")
            if (p.slim) skin.put("metadata", JSONObject().put("model", "slim"))
            entries.put("SKIN", skin)
        }
        p.cape?.let { texture -> entries.put("CAPE", JSONObject().put("url", "http://127.0.0.1:$port/textures/${texture.hash}.png")) }
        val textures = JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("profileId", p.id)
            .put("profileName", p.name)
            .put("textures", entries)
        val encoded = Base64.encodeToString(textures.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return JSONObject()
            .put("id", p.id)
            .put("name", p.name)
            .put(
                "properties", JSONArray().put(
                    JSONObject().put("name", "textures").put("value", encoded).put("signature", sign(encoded))
                )
            )
    }

    private fun json(out: java.io.OutputStream, status: Int, body: String) =
        respond(out, status, "application/json; charset=utf-8", body.toByteArray(Charsets.UTF_8))

    private fun respond(out: java.io.OutputStream, status: Int, type: String, body: ByteArray) {
        val reason = when (status) { 200 -> "OK"; 204 -> "No Content"; 404 -> "Not Found"; 501 -> "Not Implemented"; 502 -> "Bad Gateway"; else -> "Status" }
        val header = "HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }
}
