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

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentMusicBinding
import com.matheustgp.brasillauncher.media.client.MusicClient
import com.matheustgp.brasillauncher.media.cover.CoverArt
import com.matheustgp.brasillauncher.media.library.MusicFolders
import com.matheustgp.brasillauncher.media.library.MusicLibrary
import com.matheustgp.brasillauncher.media.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tela do player de música no launcher: "tocando agora" à esquerda e a biblioteca à direita (músicas do aparelho e
 * pastas escolhidas), com busca. Tocar numa música toca a lista que está na tela a partir dela.
 *
 * A tela não liga o serviço só por abrir: ele sobe ao tocar a primeira música (ou já está rodando).
 */
class MusicFragment : Fragment() {
    private var _binding: FragmentMusicBinding? = null
    private val binding get() = requireNotNull(_binding)

    private var nowPlaying: NowPlayingBinder? = null
    private val adapter = SongAdapter { position -> playFrom(position) }

    private var source = MusicFolders.DEVICE
    private var allSongs: List<Song> = emptyList()
    private var query = ""
    private var loadJob: Job? = null

    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) reload()
        else if (!shouldShowRequestPermissionRationale(MusicLibrary.devicePermission())) openAppSettings()
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@registerForActivityResult
        val ctx = context ?: return@registerForActivityResult
        MusicFolders.add(ctx, tree)
        selectSource(tree.toString())
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMusicBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = binding
        b.musicList.layoutManager = LinearLayoutManager(requireContext())
        b.musicList.adapter = adapter
        b.musicList.setHasFixedSize(true)

        nowPlaying = NowPlayingBinder(
            title = b.musicNowTitle,
            artist = b.musicNowArtist,
            cover = b.musicNowCover,
            coverSizePx = resources.getDimensionPixelSize(R.dimen._190sdp).coerceAtLeast(256),
            playPause = b.musicPlay,
            prev = b.musicPrev,
            next = b.musicNext,
            shuffle = b.musicShuffle,
            repeat = b.musicRepeat,
            seek = b.musicSeek,
            position = b.musicPosition,
            duration = b.musicDuration,
            onPlayEmpty = { if (adapter.itemCount > 0) playFrom(0) },
            onItemChanged = {
                adapter.setCurrent(it)
                showBackdrop(it)
                // "Tocando agora" só quando há música na fila
                _binding?.musicNowLabel?.visibility = if (it != null) View.VISIBLE else View.INVISIBLE
            }
        )

        b.musicAddFolder.setOnClickListener { pickFolder.launch(null) }
        b.musicPlayAll.setOnClickListener { playAll(shuffle = false) }
        b.musicShuffleAll.setOnClickListener { playAll(shuffle = true) }
        b.musicSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
        })

        // Registra a tela e, se a música já estiver tocando, mostra o que toca
        MusicClient.register(this)
        MusicClient.connectIfRunning(requireContext()) { c -> nowPlaying?.attach(c) }

        source = MusicFolders.selected(requireContext())
        buildSources()
        reload()
    }

    override fun onStart() {
        super.onStart()
        nowPlaying?.setVisible(true)
    }

    override fun onStop() {
        nowPlaying?.setVisible(false)
        super.onStop()
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        backdropUri = null
        blurApplied = false
        nowPlaying?.detach()
        nowPlaying = null
        MusicClient.unregister(this)
        _binding = null
        super.onDestroyView()
    }

    // ----- Fontes (aparelho e pastas) -----

    private fun buildSources() {
        val ctx = context ?: return
        val folders = MusicFolders.list(ctx)
        if (source != MusicFolders.DEVICE && folders.none { it.toString() == source }) source = MusicFolders.DEVICE
        viewLifecycleOwner.lifecycleScope.launch {
            // O nome da pasta vem do provedor de documentos: lido fora da thread principal
            val labels = withContext(Dispatchers.IO) { folders.map { it to MusicFolders.label(ctx, it) } }
            val row = _binding?.musicSources ?: return@launch
            row.removeAllViews()
            row.addView(chip(getString(R.string.bl_musica_aparelho), MusicFolders.DEVICE, null))
            labels.forEach { (uri, label) -> row.addView(chip(label, uri.toString(), uri)) }
        }
    }

    private fun chip(label: String, id: String, folder: Uri?): TextView {
        val view = layoutInflater.inflate(R.layout.item_music_source, binding.musicSources, false) as TextView
        view.text = label
        view.isSelected = id == source
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (folder == null) R.drawable.ic_music_note_small else R.drawable.ic_music_folder_small, 0, 0, 0
        )
        view.setOnClickListener { selectSource(id) }
        if (folder != null) view.setOnLongClickListener { confirmRemove(folder, label); true }
        return view
    }

    private fun selectSource(id: String) {
        val ctx = context ?: return
        source = id
        MusicFolders.select(ctx, id)
        buildSources()
        reload()
    }

    private fun confirmRemove(folder: Uri, label: String) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.bl_musica_remover_pasta)
            .setMessage(getString(R.string.bl_musica_remover_pasta_msg, label))
            .setPositiveButton(R.string.bl_musica_remover) { _, _ ->
                MusicFolders.remove(requireContext(), folder)
                source = MusicFolders.selected(requireContext())
                buildSources()
                reload()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ----- Lista -----

    private fun reload() {
        val ctx = context ?: return
        loadJob?.cancel()
        val id = source
        if (id == MusicFolders.DEVICE && !MusicLibrary.hasDevicePermission(ctx)) {
            allSongs = emptyList()
            applyFilter()
            showEmpty(getString(R.string.bl_musica_sem_permissao), getString(R.string.bl_musica_permitir)) {
                requestAudio.launch(MusicLibrary.devicePermission())
            }
            return
        }
        // Mostra na hora o que já foi lido antes; a leitura nova só atualiza
        MusicLibrary.cached(id)?.let { allSongs = it; applyFilter() } ?: run { allSongs = emptyList(); applyFilter() }
        binding.musicLoading.visibility = View.VISIBLE
        binding.musicLoading.setText(R.string.bl_musica_lendo)
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val songs = withContext(Dispatchers.IO) {
                if (id == MusicFolders.DEVICE) MusicLibrary.loadDevice(ctx)
                else MusicLibrary.scanFolder(
                    ctx, Uri.parse(id),
                    onPartial = { partial ->
                        _binding?.root?.post {
                            if (source == id && loadJob?.isActive == true) {
                                allSongs = partial
                                applyFilter()
                                _binding?.musicLoading?.text = getString(R.string.bl_musica_lendo_n, partial.size)
                            }
                        }
                    },
                    isCancelled = { source != id || _binding == null }
                )
            }
            if (source != id || _binding == null) return@launch
            allSongs = songs
            binding.musicLoading.visibility = View.GONE
            applyFilter()
        }
    }

    private fun applyFilter() {
        val b = _binding ?: return
        val q = query.lowercase()
        val list = if (q.isEmpty()) allSongs else allSongs.filter {
            it.title.lowercase().contains(q) || it.artist?.lowercase()?.contains(q) == true ||
                it.album?.lowercase()?.contains(q) == true
        }
        adapter.submit(list)
        adapter.setCurrent(nowPlaying?.currentUri())
        b.musicCount.text = getString(R.string.bl_musica_n_musicas, list.size)
        val canPlay = list.isNotEmpty()
        b.musicPlayAll.isEnabled = canPlay
        b.musicShuffleAll.isEnabled = canPlay
        b.musicPlayAll.alpha = if (canPlay) 1f else DISABLED_ALPHA
        b.musicShuffleAll.alpha = if (canPlay) 1f else DISABLED_ALPHA
        when {
            list.isNotEmpty() -> b.musicEmpty.visibility = View.GONE
            allSongs.isNotEmpty() -> showEmpty(getString(R.string.bl_musica_busca_vazia), null, null)
            b.musicLoading.visibility == View.VISIBLE -> b.musicEmpty.visibility = View.GONE
            source == MusicFolders.DEVICE && !MusicLibrary.hasDevicePermission(requireContext()) -> Unit
            else -> showEmpty(
                getString(if (source == MusicFolders.DEVICE) R.string.bl_musica_aparelho_vazio else R.string.bl_musica_pasta_vazia),
                getString(R.string.bl_musica_adicionar_pasta)
            ) { pickFolder.launch(null) }
        }
    }

    private fun showEmpty(message: String, action: String?, onAction: (() -> Unit)?) {
        val b = _binding ?: return
        b.musicEmpty.visibility = View.VISIBLE
        b.musicEmptyText.text = message
        b.musicEmptyAction.visibility = if (action != null) View.VISIBLE else View.GONE
        b.musicEmptyAction.text = action
        b.musicEmptyAction.setOnClickListener { onAction?.invoke() }
    }

    /** Toca a lista que está na tela (com a busca aplicada), começando por [position]. */
    private fun playFrom(position: Int) {
        val songs = adapter.items()
        if (position !in songs.indices) return
        val ctx = context ?: return
        val items = songs.map { it.toMediaItem() }
        MusicClient.connect(ctx) { c ->
            c.setMediaItems(items, position, 0L)
            c.prepare()
            c.play()
            nowPlaying?.attach(c)
        }
    }

    /** Toca a lista da tela do começo, em ordem ou embaralhada. */
    private fun playAll(shuffle: Boolean) {
        val songs = adapter.items()
        if (songs.isEmpty()) return
        val ctx = context ?: return
        val items = songs.map { it.toMediaItem() }
        val start = if (shuffle) items.indices.random() else 0
        MusicClient.connect(ctx) { c ->
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(items, start, 0L)
            c.prepare()
            c.play()
            nowPlaying?.attach(c)
        }
    }

    // ----- Fundo do "tocando agora" -----

    private var backdropUri: Uri? = null
    private var blurApplied = false

    /**
     * Fundo do cartão "tocando agora": a capa da música, bem pequena e esticada (fica borrada de graça), com um blur de
     * verdade por cima no Android 12+. Sem capa, volta o brilho na cor de destaque.
     */
    private fun showBackdrop(uri: Uri?) {
        val b = _binding ?: return
        if (uri == backdropUri && b.musicNowBackdrop.drawable != null) return
        backdropUri = uri
        if (uri == null) {
            fadeBackdrop(null)
            return
        }
        val ctx = context ?: return
        // Mesmo tamanho das capas da lista: quase sempre já está no cache
        val sourcePx = resources.getDimensionPixelSize(R.dimen._34sdp).coerceAtLeast(96)
        CoverArt.load(ctx.applicationContext, uri, sourcePx) { bitmap ->
            if (_binding == null || backdropUri != uri) return@load
            fadeBackdrop(bitmap?.let { Bitmap.createScaledBitmap(it, BACKDROP_PX, BACKDROP_PX, true) })
        }
    }

    private fun fadeBackdrop(small: Bitmap?) {
        val b = _binding ?: return
        val view = b.musicNowBackdrop
        view.animate().cancel()
        if (small == null) {
            view.animate().alpha(0f).setDuration(250).withEndAction { if (backdropUri == null) view.setImageDrawable(null) }.start()
            b.musicNowGlow.animate().alpha(1f).setDuration(250).start()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !blurApplied) {
            view.setRenderEffect(RenderEffect.createBlurEffect(BLUR_RADIUS, BLUR_RADIUS, Shader.TileMode.CLAMP))
            blurApplied = true
        }
        view.setImageDrawable(BitmapDrawable(resources, small).apply { isFilterBitmap = true })
        view.animate().alpha(BACKDROP_ALPHA).setDuration(350).start()
        b.musicNowGlow.animate().alpha(0f).setDuration(350).start()
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${requireContext().packageName}"))
            )
        }
    }

    private companion object {
        const val BACKDROP_PX = 16
        const val BACKDROP_ALPHA = 0.75f
        const val BLUR_RADIUS = 24f
        const val DISABLED_ALPHA = 0.4f
    }
}
