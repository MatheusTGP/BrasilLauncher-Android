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

package com.matheustgp.brasillauncher.lan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.UrlManager
import okhttp3.Request
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Sala online para jogar com amigos à distância, usando o Terracotta (P2P sobre EasyTier, sem servidor seu).
 * O anfitrião abre o mundo para LAN no jogo e cria a sala; o convidado entra com o código e recebe um endereço
 * local para entrar no mundo. Tudo roda no processo do jogo (`:game`).
 *
 * Terracotta: https://github.com/burningtnt/Terracotta (AGPL-3.0).
 */
object LanManager {
    private const val TAG = "LanManager"
    private const val NODES_URL = "https://terracotta.glavo.site/nodes"
    private const val POLL_MS = 500L

    /** Estado atual da sala (`null` até o Terracotta iniciar). */
    class Current { @Volatile var value: LanState? = null }
    val state = Current()

    @Volatile
    private var initialized = false

    @Volatile
    var initError: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(LanState) -> Unit>()
    private var activity: WeakReference<Activity>? = null
    private var vpnLauncher: ActivityResultLauncher<Intent>? = null
    private var nodes: List<String>? = null

    /** A tela do jogo registra aqui a janela e o pedido de permissão da VPN. */
    fun attach(activity: Activity, vpnLauncher: ActivityResultLauncher<Intent>) {
        this.activity = WeakReference(activity)
        this.vpnLauncher = vpnLauncher
    }

    fun detach(activity: Activity) {
        if (this.activity?.get() === activity) {
            this.activity = null
            vpnLauncher = null
        }
    }

    fun addListener(listener: (LanState) -> Unit) { listeners += listener }
    fun removeListener(listener: (LanState) -> Unit) { listeners -= listener }

    /** Inicia o Terracotta (só na primeira vez). Devolve `false` se ele não pôde iniciar neste aparelho. */
    @Synchronized
    fun ensureStarted(context: Context): Boolean {
        if (initialized) return true
        return try {
            val root = File(context.filesDir, "lan").also { it.mkdirs() }
            val log = File(context.cacheDir, "lan.log")
            TerracottaAndroidAPI.initialize(root.absolutePath, log.absolutePath) { onVpnRequested() }
            initialized = true
            Thread({ pollLoop(context.applicationContext) }, "LanPoll").apply { isDaemon = true }.start()
            true
        } catch (t: Throwable) {
            initError = t.message ?: t.javaClass.simpleName
            Logging.e(TAG, "Terracotta did not start: ${t.message}")
            false
        }
    }

    private fun pollLoop(app: Context) {
        var lastIndex = -1
        while (true) {
            try {
                val parsed = LanState.parse(TerracottaAndroidAPI.getState())
                if (parsed != null && parsed.index > lastIndex) {
                    lastIndex = parsed.index
                    state.value = parsed
                    main.post { listeners.forEach { it(parsed) } }
                    if (LanVpnService.running) {
                        app.startService(
                            Intent(app, LanVpnService::class.java).setAction(LanVpnService.ACTION_UPDATE)
                                .putExtra(LanVpnService.EXTRA_TEXT, parsed.label())
                        )
                    }
                }
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                return
            } catch (t: Throwable) {
                Logging.e(TAG, "State polling failed: ${t.message}")
                Thread.sleep(POLL_MS * 4)
            }
        }
    }

    // ---------------------------------------------------------------- VPN

    /** Chamado pelo Terracotta (em outra thread) quando o EasyTier precisa de uma VPN. */
    private fun onVpnRequested() {
        main.post {
            val act = activity?.get()
            if (act == null) {
                rejectVpn()
                return@post
            }
            val consent = VpnService.prepare(act)
            if (consent == null) startVpnService(act) else vpnLauncher?.launch(consent) ?: rejectVpn()
        }
    }

    /** Resposta do pedido de permissão da VPN (feito pelo sistema). */
    fun onVpnPermissionResult(granted: Boolean) {
        val act = activity?.get()
        if (granted && act != null) startVpnService(act) else {
            rejectVpn()
            stop(stopVpn = false)
        }
    }

    private fun startVpnService(context: Context) {
        val intent = Intent(context, LanVpnService::class.java).setAction(LanVpnService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    private fun rejectVpn() {
        runCatching { TerracottaAndroidAPI.getPendingVpnServiceRequest().reject() }
    }

    // ---------------------------------------------------------------- operações

    /** Anfitrião: procura o mundo que está aberto para LAN e cria a sala. */
    fun host(player: String) {
        Thread({
            runCatching {
                TerracottaAndroidAPI.setScanning(null, player, fetchNodes())
            }.onFailure { Logging.e(TAG, "setScanning failed: ${it.message}") }
        }, "LanHost").start()
    }

    /** Convidado: entra na sala pelo código. [onInvalid] roda na thread principal se o código não é válido. */
    fun join(code: String, player: String, onInvalid: () -> Unit) {
        Thread({
            runCatching {
                val valid = TerracottaAndroidAPI.setGuesting(code.trim(), player, fetchNodes())
                if (!valid) main.post(onInvalid)
            }.onFailure {
                Logging.e(TAG, "setGuesting failed: ${it.message}")
                main.post(onInvalid)
            }
        }, "LanJoin").start()
    }

    /** O código parece uma sala válida? (rápido: só lê o formato) */
    fun isValidCode(code: String): Boolean =
        initialized && runCatching { TerracottaAndroidAPI.parseRoomCode(code.trim()) != null }.getOrDefault(false)

    /** Volta ao estado "aguardando": fecha a sala e (se [stopVpn]) a VPN. */
    fun stop(stopVpn: Boolean = true) {
        if (!initialized) return
        runCatching { TerracottaAndroidAPI.setWaiting() }
        val act = activity?.get()
        if (stopVpn && act != null && LanVpnService.running) {
            act.startService(Intent(act, LanVpnService::class.java).setAction(LanVpnService.ACTION_STOP))
        }
    }

    /** Ao sair do jogo. */
    fun shutdown() = stop(stopVpn = true)

    /** Servidores públicos de apoio do Terracotta (só os sem restrição de região). */
    private fun fetchNodes(): List<String> {
        nodes?.let { return it }
        val result = runCatching {
            val request = Request.Builder().url(NODES_URL).build()
            UrlManager.createOkHttpClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                JsonParser.parseString(response.body?.string().orEmpty()).asJsonArray.mapNotNull { element ->
                    val node = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val region = node.get("region")?.takeIf { !it.isJsonNull }?.asString
                    if (!region.isNullOrBlank()) return@mapNotNull null
                    node.get("url")?.takeIf { !it.isJsonNull }?.asString
                }
            }
        }.onFailure { Logging.w(TAG, "Could not fetch Terracotta nodes: ${it.message}") }.getOrDefault(emptyList())
        if (result.isNotEmpty()) nodes = result
        return result
    }

    /** Logs do Terracotta (para diagnóstico). */
    fun collectLogs(): String? = runCatching {
        TerracottaAndroidAPI.collectLogs().use { it.readText() }
    }.getOrNull()
}
