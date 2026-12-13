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

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.media.MusicCommands
import com.matheustgp.brasillauncher.media.cover.CoverArt
import java.util.Locale

/**
 * Liga as views de "tocando agora" (título, artista, capa, botões e barra de tempo) a um [MediaController]. Usado pela
 * tela do player no launcher e pelo painel do topo dentro do jogo. As views opcionais podem ser `null`.
 *
 * A barra de tempo só é atualizada enquanto [setVisible] estiver ligado e a música tocando (meio segundo por vez).
 */
class NowPlayingBinder(
    private val title: TextView,
    private val artist: TextView,
    private val cover: ImageView,
    private val coverSizePx: Int,
    private val playPause: ImageView,
    prev: View,
    next: View,
    private val shuffle: ImageView? = null,
    private val repeat: ImageView? = null,
    private val seek: SeekBar? = null,
    private val position: TextView? = null,
    private val duration: TextView? = null,
    /** Toque em tocar sem nada na fila (o launcher toca a lista aberta). */
    private val onPlayEmpty: (() -> Unit)? = null,
    /** A música atual mudou (para destacar na lista). */
    private val onItemChanged: ((Uri?) -> Unit)? = null
) : Player.Listener {
    private var controller: MediaController? = null
    private var visible = true
    private var userSeeking = false
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            if (shouldTick()) handler.postDelayed(this, TICK_MS)
        }
    }

    init {
        playPause.setOnClickListener { togglePlay() }
        prev.setOnClickListener { controller?.seekToPrevious() }
        next.setOnClickListener { controller?.takeIf { it.hasNextMediaItem() }?.seekToNext() }
        shuffle?.setOnClickListener { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
        repeat?.setOnClickListener { controller?.let { it.repeatMode = MusicCommands.nextRepeatMode(it.repeatMode) } }
        seek?.max = SEEK_MAX
        seek?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) position?.text = format(progress.toLong() * durationMs() / SEEK_MAX)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                userSeeking = false
                val c = controller ?: return
                val total = durationMs()
                if (total > 0) c.seekTo(bar.progress.toLong() * total / SEEK_MAX)
            }
        })
        bindAll()
    }

    fun attach(controller: MediaController) {
        if (this.controller === controller) return
        detach()
        this.controller = controller
        controller.addListener(this)
        bindAll()
    }

    fun detach() {
        controller?.removeListener(this)
        controller = null
        handler.removeCallbacks(ticker)
    }

    fun setVisible(visible: Boolean) {
        this.visible = visible
        handler.removeCallbacks(ticker)
        if (visible) bindAll()
    }

    fun currentUri(): Uri? = controller?.currentMediaItem?.let { uriOf(it) }

    private fun togglePlay() {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            onPlayEmpty?.invoke()
            return
        }
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    // ----- Player.Listener -----

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_TIMELINE_CHANGED
            )
        ) bindItem()
        if (events.containsAny(
                Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED
            )
        ) bindPlayState()
        if (events.containsAny(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) bindModes()
        if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_TIMELINE_CHANGED)) updateProgress()
    }

    // ----- Desenho -----

    private fun bindAll() {
        bindItem()
        bindPlayState()
        bindModes()
        updateProgress()
    }

    private fun bindItem() {
        val c = controller
        val item = c?.currentMediaItem
        if (item == null) {
            title.setText(R.string.bl_musica_nada_tocando)
            artist.setText(R.string.bl_musica_escolha_uma)
            CoverArt.into(cover, null, coverSizePx)
            onItemChanged?.invoke(null)
            return
        }
        val meta: MediaMetadata = c.mediaMetadata
        title.text = meta.title ?: item.mediaMetadata.title ?: ""
        val who = meta.artist ?: item.mediaMetadata.artist
        artist.text = if (who.isNullOrBlank()) artist.context.getString(R.string.bl_musica_artista_desconhecido) else who
        val uri = uriOf(item)
        CoverArt.into(cover, uri, coverSizePx)
        onItemChanged?.invoke(uri)
    }

    private fun bindPlayState() {
        val playing = controller?.isPlaying == true
        playPause.setImageResource(if (playing) R.drawable.ic_music_pause else R.drawable.ic_music_play)
        playPause.contentDescription = playPause.context.getString(if (playing) R.string.bl_musica_pausar else R.string.bl_musica_tocar)
        handler.removeCallbacks(ticker)
        if (shouldTick()) handler.post(ticker)
    }

    private fun bindModes() {
        val c = controller
        shuffle?.let {
            val on = c?.shuffleModeEnabled == true
            it.alpha = if (on) 1f else DIMMED
            it.isSelected = on
        }
        repeat?.let {
            val mode = c?.repeatMode ?: Player.REPEAT_MODE_OFF
            it.setImageResource(if (mode == Player.REPEAT_MODE_ONE) R.drawable.ic_music_repeat_one else R.drawable.ic_music_repeat)
            it.alpha = if (mode == Player.REPEAT_MODE_OFF) DIMMED else 1f
            it.isSelected = mode != Player.REPEAT_MODE_OFF
        }
    }

    private fun shouldTick() = visible && seek != null && controller?.isPlaying == true

    private fun durationMs(): Long = controller?.duration?.takeIf { it > 0 } ?: 0L

    private fun updateProgress() {
        if (seek == null && position == null && duration == null) return
        val c = controller
        val total = durationMs()
        val pos = c?.currentPosition?.coerceAtLeast(0) ?: 0L
        if (!userSeeking) {
            seek?.progress = if (total > 0) (pos * SEEK_MAX / total).toInt() else 0
            position?.text = format(pos)
        }
        duration?.text = format(total)
    }

    companion object {
        private const val SEEK_MAX = 1000
        private const val TICK_MS = 500L
        private const val DIMMED = 0.45f

        /** O endereço do arquivo: o Media3 não repassa o `uri` entre processos, por isso o id da mídia é o endereço. */
        fun uriOf(item: MediaItem): Uri? =
            item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
                ?: item.mediaId.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }

        fun format(ms: Long): String {
            val total = ms / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.ROOT, "%d:%02d", m, s)
        }
    }
}
