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

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.matheustgp.brasillauncher.media.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.media.MusicCommands

/**
 * Serviço do player de música: um ExoPlayer dentro de uma sessão do Media3, que cuida da notificação de mídia completa
 * (e dos controles na tela de bloqueio, fones Bluetooth etc.).
 *
 * Roda no processo `:media`, separado do launcher e do jogo: o launcher pode se matar ao abrir o jogo ("fechar o
 * launcher") e o processo do jogo morre quando a partida termina, e a música não pode cair junto.
 *
 * Fecha por completo (para a música, some a notificação e o processo pode ser encerrado) quando:
 *  - o app é tirado dos recentes ([onTaskRemoved]);
 *  - nenhuma tela do app (launcher ou jogo) segura mais um controlador por [ALONE_GRACE_MS]: o launcher e o jogo
 *    ligam um controlador enquanto estão abertos (MusicClient), então isso só acontece quando o app inteiro fechou.
 *
 * A imagem da notificação é SEMPRE o fundo da Home ([WallpaperArtworkLoader]), não a capa da música.
 */
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopIfAlone = Runnable {
        if (appControllerCount() == 0) shutdown()
    }

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true
            )
            // Fone desconectado: pausa em vez de sair no alto-falante
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.shuffleModeEnabled = prefs.getBoolean(KEY_SHUFFLE, false)
        player.repeatMode = prefs.getInt(KEY_REPEAT, Player.REPEAT_MODE_ALL)
        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                prefs.edit().putBoolean(KEY_SHUFFLE, shuffleModeEnabled).apply()
                refreshButtons()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                prefs.edit().putInt(KEY_REPEAT, repeatMode).apply()
                refreshButtons()
            }
        })

        // Tocar na notificação traz o app de volta (o jogo, se ele estiver aberto, porque é a mesma tarefa)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val openApp = launch?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        session = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setBitmapLoader(WallpaperArtworkLoader(applicationContext))
            .setCallback(SessionCallback())
            .apply { if (openApp != null) setSessionActivity(openApp) }
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.bl_musica_canal)
                .build()
                .apply { setSmallIcon(R.drawable.ic_music_note) }
        )
        refreshButtons()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** App tirado dos recentes: fecha o player inteiro, mesmo tocando. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdown()
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopIfAlone)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private fun shutdown() {
        handler.removeCallbacks(stopIfAlone)
        session?.player?.let { it.stop(); it.clearMediaItems() }
        pauseAllPlayersAndStopSelf()
    }

    /** Controladores das telas do app (launcher/jogo). Não conta a própria notificação nem o System UI. */
    private fun appControllerCount(): Int {
        val s = session ?: return 0
        return s.connectedControllers.count {
            it.packageName == packageName && !s.isMediaNotificationController(it) &&
                it.controllerVersion != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION
        }
    }

    /** Botões extras da notificação: aleatório e repetir, com o ícone do estado atual. */
    private fun refreshButtons() {
        val s = session ?: return
        s.setMediaButtonPreferences(buttons(s.player))
    }

    private fun buttons(player: Player): List<CommandButton> {
        val shuffle = CommandButton.Builder(if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
            .setDisplayName(getString(R.string.bl_musica_aleatorio))
            .setSessionCommand(MusicCommands.SHUFFLE)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()
        val repeatIcon = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            else -> CommandButton.ICON_REPEAT_OFF
        }
        val repeat = CommandButton.Builder(repeatIcon)
            .setDisplayName(getString(R.string.bl_musica_repetir))
            .setSessionCommand(MusicCommands.REPEAT)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()
        return listOf(shuffle, repeat)
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.ConnectionResult> {
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (controller.isTrusted) {
                builder.setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(MusicCommands.SHUFFLE)
                        .add(MusicCommands.REPEAT)
                        .build()
                )
            }
            builder.setMediaButtonPreferences(buttons(session.player))
            return Futures.immediateFuture(builder.build())
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (appControllerCount() > 0) handler.removeCallbacks(stopIfAlone)
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            // Espera um pouco: ao abrir o jogo, o launcher pode se fechar antes de a tela do jogo se ligar
            if (appControllerCount() == 0) {
                handler.removeCallbacks(stopIfAlone)
                handler.postDelayed(stopIfAlone, ALONE_GRACE_MS)
            }
        }

        /**
         * Itens vindos de outro processo chegam sem o endereço do arquivo (o Media3 não o repassa por segurança): o
         * launcher manda o endereço em `requestMetadata.mediaUri` e ele é recolocado aqui.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.mapNotNullTo(ArrayList()) { item ->
                when {
                    item.localConfiguration != null -> item
                    item.requestMetadata.mediaUri != null -> item.buildUpon().setUri(item.requestMetadata.mediaUri).build()
                    else -> null
                }
            }
            return Futures.immediateFuture(resolved)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            val player = session.player
            when (customCommand.customAction) {
                MusicCommands.ACTION_SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                MusicCommands.ACTION_REPEAT -> player.repeatMode = MusicCommands.nextRepeatMode(player.repeatMode)
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private companion object {
        const val SESSION_ID = "brasil_music"
        const val CHANNEL_ID = "brasil_music"
        const val PREFS = "brasil_music_player"
        const val KEY_SHUFFLE = "shuffle"
        const val KEY_REPEAT = "repeat"

        /** Tempo sem nenhuma tela do app ligada antes de fechar o player (cobre a troca launcher -> jogo). */
        const val ALONE_GRACE_MS = 8_000L
    }
}
