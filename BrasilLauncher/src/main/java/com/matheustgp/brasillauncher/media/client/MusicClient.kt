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

package com.matheustgp.brasillauncher.media.client

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.matheustgp.brasillauncher.media.service.MusicService
import com.matheustgp.brasillauncher.utils.Logging

/**
 * Um controlador do player por processo (launcher ou jogo), dividido entre as telas.
 *
 * As telas "se registram" enquanto estão abertas ([register]/[unregister]). O controlador só é criado quando alguém
 * precisa dele ([connect]), ou ao abrir uma tela com a música já tocando ([connectIfRunning]), e só é solto quando a
 * última tela do processo fecha. É esse controlador ligado que diz ao [MusicService] que o app ainda está aberto: sem
 * nenhum, o serviço fecha sozinho. Assim abrir o launcher não sobe o processo da música à toa.
 *
 * Tudo aqui roda na thread principal.
 */
object MusicClient {
    private val holders = HashSet<Any>()
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private var future: ListenableFuture<MediaController>? = null

    /** O controlador ligado, ou `null` se ainda não ligou (ou o serviço fechou). */
    var controller: MediaController? = null
        private set

    @MainThread
    fun register(holder: Any) {
        holders.add(holder)
    }

    @MainThread
    fun unregister(holder: Any) {
        holders.remove(holder)
        if (holders.isEmpty()) disconnect()
    }

    /** Liga ao serviço (que sobe se não estiver rodando) e entrega o controlador em [onReady]. */
    @MainThread
    fun connect(context: Context, onReady: (MediaController) -> Unit = {}) {
        controller?.takeIf { it.isConnected }?.let { onReady(it); return }
        waiting.add(onReady)
        if (future != null) return
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, MusicService::class.java))
        val request = MediaController.Builder(app, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    // O serviço fechou (app saiu dos recentes, ou ficou sozinho): a próxima tela liga de novo
                    if (this@MusicClient.controller === controller) {
                        this@MusicClient.controller = null
                        future = null
                    }
                }
            })
            .buildAsync()
        future = request
        request.addListener({
            if (future !== request) return@addListener
            val ready = runCatching { request.get() }
                .onFailure { Logging.e(TAG, "Music controller failed", it) }
                .getOrNull()
            val callbacks = waiting.toList()
            waiting.clear()
            if (ready == null) {
                future = null
                return@addListener
            }
            controller = ready
            callbacks.forEach { it(ready) }
        }, ContextCompat.getMainExecutor(app))
    }

    /** Liga só se a música já estiver rodando (por exemplo, ao abrir o jogo com uma música tocando). */
    @MainThread
    fun connectIfRunning(context: Context, onReady: (MediaController) -> Unit = {}) {
        if (controller?.isConnected == true || isServiceRunning(context)) connect(context, onReady)
    }

    private fun disconnect() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        waiting.clear()
    }

    /** Os serviços do próprio app (de qualquer processo) ainda aparecem nesta lista em todas as versões. */
    @Suppress("DEPRECATION")
    private fun isServiceRunning(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        return runCatching {
            manager.getRunningServices(Int.MAX_VALUE).any { it.service.className == MusicService::class.java.name }
        }.getOrDefault(false)
    }

    private const val TAG = "MusicClient"
}
