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

package com.matheustgp.brasillauncher.media.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ViewGameMusicBinding
import com.matheustgp.brasillauncher.media.client.MusicClient
import com.matheustgp.brasillauncher.ui.view.PopupOpacity

/**
 * Painel de música que desce do topo da tela do jogo (como os do lado: arquivos e configurações rápidas), com mini
 * capa, título, artista e os controles.
 *
 * Leve de propósito: a tela só é montada na primeira abertura, a capa vem do cache em memória ([CoverArt]) e nada é
 * atualizado com o painel fechado. Enquanto a tela do jogo existe, ela fica registrada no [MusicClient], o que mantém
 * a música tocando mesmo se o launcher fechou ao abrir o jogo.
 */
class GameMusicPanel(private val activity: Activity, private val host: FrameLayout) {
    private var views: ViewGameMusicBinding? = null
    private var nowPlaying: NowPlayingBinder? = null
    var isOpen = false
        private set

    init {
        MusicClient.register(this)
        // Música já tocando (vinda do launcher): liga agora, para o serviço saber que o jogo está aberto
        MusicClient.connectIfRunning(activity) { c -> nowPlaying?.attach(c) }
    }

    fun toggle() = if (isOpen) close() else open()

    fun open() {
        val b = views ?: build().also { views = it }
        PopupOpacity.apply(b.root)
        isOpen = true
        nowPlaying?.setVisible(true)
        MusicClient.controller?.let { nowPlaying?.attach(it) }
            ?: MusicClient.connectIfRunning(activity) { c -> nowPlaying?.attach(c) }
        host.visibility = View.VISIBLE
        host.post {
            host.translationY = -(host.height + host.top).toFloat()
            host.animate().translationY(0f).setDuration(ANIM_MS).setInterpolator(FastOutSlowInInterpolator()).start()
        }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        nowPlaying?.setVisible(false)
        host.animate().translationY(-(host.height + host.top).toFloat()).setDuration(ANIM_MS)
            .setInterpolator(FastOutSlowInInterpolator())
            .withEndAction { if (!isOpen) host.visibility = View.GONE }
            .start()
    }

    /** A tela do jogo fechou. */
    fun release() {
        nowPlaying?.detach()
        nowPlaying = null
        MusicClient.unregister(this)
    }

    private fun build(): ViewGameMusicBinding {
        val b = ViewGameMusicBinding.inflate(LayoutInflater.from(activity), host, false)
        host.removeAllViews()
        host.addView(b.root)
        b.gameMusicClose.setOnClickListener { close() }
        nowPlaying = NowPlayingBinder(
            title = b.gameMusicTitle,
            artist = b.gameMusicArtist,
            cover = b.gameMusicCover,
            coverSizePx = activity.resources.getDimensionPixelSize(R.dimen._44sdp).coerceAtLeast(128),
            playPause = b.gameMusicPlay,
            prev = b.gameMusicPrev,
            next = b.gameMusicNext,
            shuffle = b.gameMusicShuffle,
            repeat = b.gameMusicRepeat,
            seek = b.gameMusicSeek,
            position = b.gameMusicPosition,
            duration = b.gameMusicDuration
        )
        return b
    }

    private companion object {
        const val ANIM_MS = 220L
    }
}
