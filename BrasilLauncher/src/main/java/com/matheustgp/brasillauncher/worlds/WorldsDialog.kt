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

package com.matheustgp.brasillauncher.worlds

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogWorldsBinding
import com.matheustgp.brasillauncher.databinding.ItemWorldBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.ui.view.PopupOpacity
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.worldmanager.WorldRepository
import com.matheustgp.worldmanager.WorldSummary
import com.matheustgp.worldmanager.world.GameMode
import java.io.File
import java.util.concurrent.Executors

/**
 * Mundos de uma instância: ícone (`icon.png` que o jogo salva), nome, modo, versão, último acesso e tamanho, com o botão
 * "Ver mundo" que abre o mapa. A pasta é lida em segundo plano; o tamanho de cada mundo chega depois, sem travar a lista.
 */
class WorldsDialog(
    context: Context,
    private val version: Version
) : Dialog(context, R.style.CustomDialogStyle) {
    private val instanceName get() = version.getVersionName()
    private val gameDir: File get() = version.getGameDir()
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "worlds-list").apply { isDaemon = true } }
    private lateinit var binding: DialogWorldsBinding
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogWorldsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = context.resources.displayMetrics
            setLayout((dm.widthPixels * 0.86f).toInt().coerceAtMost((dm.heightPixels * 1.3f).toInt()), (dm.heightPixels * 0.9f).toInt())
        }
        PopupOpacity.apply(binding.root)
        binding.worldsSubtitle.text = instanceName
        binding.worldsClose.setOnClickListener { dismiss() }
        binding.worldsList.layoutManager = LinearLayoutManager(context)
        binding.worldsList.adapter = adapter
        load()
    }

    override fun dismiss() {
        worker.shutdownNow()
        super.dismiss()
    }

    private fun load() {
        worker.execute {
            val worlds = WorldRepository.listWorlds(gameDir)
            ui.post {
                if (!isShowing) return@post
                binding.worldsLoading.visibility = View.GONE
                adapter.submit(worlds)
                binding.worldsEmpty.visibility = if (worlds.isEmpty()) View.VISIBLE else View.GONE
            }
            // Tamanho em disco: percorre cada pasta, então vem depois e atualiza o item
            for ((index, w) in worlds.withIndex()) {
                if (Thread.currentThread().isInterrupted) return@execute
                val size = w.folderSizeBytes()
                ui.post { if (isShowing) adapter.setSize(index, size) }
            }
        }
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        private var worlds: List<WorldSummary> = emptyList()
        private val sizes = HashMap<Int, Long>()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<WorldSummary>) {
            worlds = list
            sizes.clear()
            notifyDataSetChanged()
        }

        fun setSize(index: Int, bytes: Long) {
            sizes[index] = bytes
            notifyItemChanged(index, PAYLOAD_SIZE)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemWorldBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = worlds.size

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(worlds[position], sizes[position])

        override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
            if (payloads.contains(PAYLOAD_SIZE)) holder.bindExtra(worlds[position], sizes[position]) else onBindViewHolder(holder, position)
        }

        inner class Holder(private val b: ItemWorldBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(w: WorldSummary, size: Long?) {
                b.worldName.text = w.displayName
                val info = w.info
                val parts = ArrayList<String>()
                if (info != null) {
                    parts += modeName(info.gameMode)
                    if (info.hardcore) parts += AppStrings.get(R.string.bl_hardcore)
                    info.versionName?.let { parts += it }
                } else {
                    parts += AppStrings.get(R.string.bl_mundo_ilegivel)
                }
                b.worldInfo.text = parts.joinToString(" · ")
                bindExtra(w, size)
                val icon = w.icon
                if (icon != null) {
                    Glide.with(b.worldIcon).load(icon).signature(com.bumptech.glide.signature.ObjectKey(icon.lastModified())).override(128).into(b.worldIcon)
                } else {
                    Glide.with(b.worldIcon).clear(b.worldIcon)
                    b.worldIcon.setImageResource(R.drawable.ic_old_grass_block)
                }
                // Mundo com level.dat quebrado não tem mapa confiável (sem posição), mas ainda abre se houver regiões
                b.worldView.setOnClickListener { WorldMapDialog(context, w).show() }
                b.worldPlayer.setOnClickListener { WorldDetailsDialog(context, instanceName, w, version, WorldDetailsDialog.Tab.PLAYER).show() }
                b.worldSettings.setOnClickListener { WorldDetailsDialog(context, instanceName, w, version, WorldDetailsDialog.Tab.WORLD).show() }
                b.worldAdvancements.setOnClickListener { WorldDetailsDialog(context, instanceName, w, version, WorldDetailsDialog.Tab.ADVANCEMENTS).show() }
            }

            fun bindExtra(w: WorldSummary, size: Long?) {
                val ago = DateUtils.getRelativeTimeSpanString(w.lastPlayedMillis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                val last = AppStrings.get(R.string.bl_ultimo_acesso, ago)
                b.worldExtra.text = if (size != null) "$last · ${Formatter.formatShortFileSize(context, size)}" else last
            }
        }
    }

    private fun modeName(mode: GameMode): String = AppStrings.get(
        when (mode) {
            GameMode.SURVIVAL -> R.string.bl_modo_sobrevivencia
            GameMode.CREATIVE -> R.string.bl_modo_criativo
            GameMode.ADVENTURE -> R.string.bl_modo_aventura
            GameMode.SPECTATOR -> R.string.bl_modo_espectador
            GameMode.UNKNOWN -> R.string.bl_modo_desconhecido
        }
    )

    private companion object {
        const val PAYLOAD_SIZE = "size"
    }
}
