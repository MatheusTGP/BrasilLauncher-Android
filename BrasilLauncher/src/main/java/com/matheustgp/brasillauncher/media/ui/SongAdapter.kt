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

import android.annotation.SuppressLint
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ItemMusicSongBinding
import com.matheustgp.brasillauncher.media.cover.CoverArt
import com.matheustgp.brasillauncher.media.library.Song

/**
 * Lista de músicas da tela do player: capa pequena (lida sob demanda e guardada), título, artista e duração. A que está
 * tocando ganha fundo de destaque, título na cor do tema e equalizador por cima da capa.
 */
class SongAdapter(private val onClick: (Int) -> Unit) : RecyclerView.Adapter<SongAdapter.Holder>() {
    private var songs: List<Song> = emptyList()
    private var current: Uri? = null

    fun items(): List<Song> = songs

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Song>) {
        songs = list
        notifyDataSetChanged()
    }

    fun setCurrent(uri: Uri?) {
        if (uri == current) return
        val old = current
        current = uri
        songs.indexOfFirst { it.uri == old }.takeIf { it >= 0 }?.let { notifyItemChanged(it) }
        songs.indexOfFirst { it.uri == uri }.takeIf { it >= 0 }?.let { notifyItemChanged(it) }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemMusicSongBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = songs.size

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(songs[position])

    inner class Holder(private val b: ItemMusicSongBinding) : RecyclerView.ViewHolder(b.root) {
        private val coverSize = b.root.resources.getDimensionPixelSize(R.dimen._34sdp).coerceAtLeast(96)

        init {
            b.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onClick(pos)
            }
        }

        private val titleColor = b.songTitle.textColors
        private val accentColor = MaterialColors.getColor(b.root, R.attr.themeAccent)

        fun bind(song: Song) {
            b.songTitle.text = song.title
            b.songArtist.text = song.artist ?: b.root.context.getString(R.string.bl_musica_artista_desconhecido)
            b.songDuration.text = if (song.durationMs > 0) NowPlayingBinder.format(song.durationMs) else ""
            val playing = song.uri == current
            b.root.isSelected = playing
            b.songPlaying.visibility = if (playing) View.VISIBLE else View.GONE
            if (playing) b.songTitle.setTextColor(accentColor) else b.songTitle.setTextColor(titleColor)
            CoverArt.into(b.songCover, song.uri, coverSize)
        }
    }
}
