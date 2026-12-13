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
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.LinearLayoutManager
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ViewGameMusicBinding
import com.matheustgp.brasillauncher.media.client.MusicClient
import com.matheustgp.brasillauncher.media.library.MusicFolders
import com.matheustgp.brasillauncher.media.library.MusicLibrary
import com.matheustgp.brasillauncher.media.library.Song
import com.matheustgp.brasillauncher.ui.view.PopupOpacity
import java.util.concurrent.Executors

/**
 * Painel de música que desce do topo da tela do jogo (como os do lado: arquivos e configurações rápidas), com mini
 * capa, título, artista e os controles. A setinha expande uma lista compacta para escolher a música, com abas para o
 * aparelho e cada pasta escolhida na tela Música do launcher.
 *
 * Leve de propósito: a tela só é montada na primeira abertura, a capa vem do cache em memória ([CoverArt]) e nada é
 * atualizado com o painel fechado. Enquanto a tela do jogo existe, ela fica registrada no [MusicClient], o que mantém
 * a música tocando mesmo se o launcher fechou ao abrir o jogo.
 */
class GameMusicPanel(private val activity: Activity, private val host: FrameLayout) {
    private var views: ViewGameMusicBinding? = null
    private var nowPlaying: NowPlayingBinder? = null
    private val adapter = SongAdapter { position -> playFrom(position) }
    private var expanded = false
    private var source = MusicFolders.DEVICE
    private var loadId = 0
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
        // A lista sai da memória com o painel fechado; reabrir é rápido porque a biblioteca guarda a última leitura
        if (expanded) setExpanded(false)
        host.animate().translationY(-(host.height + host.top).toFloat()).setDuration(ANIM_MS)
            .setInterpolator(FastOutSlowInInterpolator())
            .withEndAction { if (!isOpen) host.visibility = View.GONE }
            .start()
    }

    /** A tela do jogo fechou. */
    fun release() {
        loadId++
        nowPlaying?.detach()
        nowPlaying = null
        MusicClient.unregister(this)
    }

    private fun build(): ViewGameMusicBinding {
        val b = ViewGameMusicBinding.inflate(LayoutInflater.from(activity), host, false)
        host.removeAllViews()
        host.addView(b.root)
        b.gameMusicClose.setOnClickListener { close() }
        b.gameMusicExpand.setOnClickListener { setExpanded(!expanded) }
        b.gameMusicList.layoutManager = LinearLayoutManager(activity)
        b.gameMusicList.adapter = adapter
        b.gameMusicList.setHasFixedSize(true)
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
            duration = b.gameMusicDuration,
            onItemChanged = { adapter.setCurrent(it) }
        )
        return b
    }

    // ----- Lista compacta -----

    private fun setExpanded(value: Boolean) {
        val b = views ?: return
        expanded = value
        b.gameMusicExpand.animate().rotation(if (value) 270f else 90f).setDuration(ANIM_MS).start()
        b.gameMusicLibrary.visibility = if (value) View.VISIBLE else View.GONE
        if (value) {
            if (source != MusicFolders.DEVICE && MusicFolders.list(activity).none { it.toString() == source }) {
                source = MusicFolders.DEVICE
            }
            buildSources()
            loadSongs()
        } else {
            loadId++
            adapter.submit(emptyList())
        }
    }

    /** Abas: "Aparelho" e cada pasta escolhida no launcher (os nomes das pastas são lidos fora da thread principal). */
    private fun buildSources() {
        val folders = MusicFolders.list(activity)
        EXECUTOR.execute {
            val labels = folders.map { it to MusicFolders.label(activity, it) }
            activity.runOnUiThread {
                val row = views?.gameMusicSources ?: return@runOnUiThread
                row.removeAllViews()
                row.addView(tab(activity.getString(R.string.bl_musica_aparelho), MusicFolders.DEVICE, false))
                labels.forEach { (uri, label) -> row.addView(tab(label, uri.toString(), true)) }
            }
        }
    }

    private fun tab(label: String, id: String, isFolder: Boolean): TextView {
        val row = requireNotNull(views).gameMusicSources
        val view = LayoutInflater.from(activity).inflate(R.layout.item_music_source, row, false) as TextView
        view.text = label
        view.isSelected = id == source
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (isFolder) R.drawable.ic_music_folder_small else R.drawable.ic_music_note_small, 0, 0, 0
        )
        view.setOnClickListener {
            if (source == id) return@setOnClickListener
            source = id
            for (i in 0 until row.childCount) row.getChildAt(i).isSelected = row.getChildAt(i) === view
            loadSongs()
        }
        return view
    }

    private fun loadSongs() {
        val b = views ?: return
        val id = source
        val request = ++loadId
        if (id == MusicFolders.DEVICE && !MusicLibrary.hasDevicePermission(activity)) {
            adapter.submit(emptyList())
            showEmpty(activity.getString(R.string.bl_musica_sem_permissao_jogo))
            return
        }
        // O que já foi lido antes (no jogo) aparece na hora; a leitura nova só atualiza
        val cached = MusicLibrary.cached(id)
        show(cached ?: emptyList(), loading = cached == null)
        b.gameMusicList.scrollToPosition(0)
        EXECUTOR.execute {
            val songs = if (id == MusicFolders.DEVICE) MusicLibrary.loadDevice(activity)
            else MusicLibrary.scanFolder(
                activity, Uri.parse(id),
                onPartial = { partial -> activity.runOnUiThread { if (request == loadId) show(partial, loading = true) } },
                isCancelled = { request != loadId }
            )
            activity.runOnUiThread { if (request == loadId) show(songs, loading = false) }
        }
    }

    private fun show(songs: List<Song>, loading: Boolean) {
        val b = views ?: return
        adapter.submit(songs)
        adapter.setCurrent(nowPlaying?.currentUri())
        when {
            songs.isNotEmpty() -> b.gameMusicEmpty.visibility = View.GONE
            loading -> showEmpty(activity.getString(R.string.bl_musica_lendo))
            else -> showEmpty(
                activity.getString(if (source == MusicFolders.DEVICE) R.string.bl_musica_aparelho_vazio else R.string.bl_musica_pasta_vazia)
            )
        }
    }

    private fun showEmpty(message: String) {
        val b = views ?: return
        b.gameMusicEmpty.text = message
        b.gameMusicEmpty.visibility = View.VISIBLE
    }

    /** Toca a aba aberta a partir da música tocada (liga o serviço se ainda não estiver rodando). */
    private fun playFrom(position: Int) {
        val songs = adapter.items()
        if (position !in songs.indices) return
        val items = songs.map { it.toMediaItem() }
        MusicClient.connect(activity) { c ->
            c.setMediaItems(items, position, 0L)
            c.prepare()
            c.play()
            nowPlaying?.attach(c)
        }
    }

    private companion object {
        const val ANIM_MS = 220L

        // Uma thread de leitura, daemon (não segura o processo do jogo)
        val EXECUTOR = Executors.newSingleThreadExecutor { r -> Thread(r, "game-music-list").apply { isDaemon = true } }
    }
}
