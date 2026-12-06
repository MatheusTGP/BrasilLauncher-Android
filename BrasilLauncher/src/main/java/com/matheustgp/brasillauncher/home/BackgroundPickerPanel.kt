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

package com.matheustgp.brasillauncher.home

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentHomeBinding
import com.matheustgp.brasillauncher.databinding.ItemBackgroundCardBinding
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import java.io.File

/**
 * Painel que sobe por cima da barra inferior da Home com os fundos em cards que rolam na horizontal:
 * "+" para adicionar uma imagem (vai para a pasta `backgrounds`), o fundo padrão e as imagens da pasta.
 * Tocar num card troca o fundo na hora; segurar numa imagem pergunta se quer apagá-la.
 */
class BackgroundPickerPanel(
    private val fragment: Fragment,
    private val binding: FragmentHomeBinding,
    private val pickImage: () -> Unit,
    /** Avisado quando o painel abre (true) e quando termina de fechar (false): a Home esconde o boneco 3D por baixo. */
    private val onShownChanged: (Boolean) -> Unit = {}
) {
    private sealed class Entry {
        object Add : Entry()
        object Default : Entry()
        class Image(val file: File) : Entry()
    }

    private val context get() = fragment.requireContext()
    private val adapter = CardAdapter()
    private var shown = false

    fun attach() {
        binding.backgroundList.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        binding.backgroundList.adapter = adapter
        binding.buttonBackgrounds.setOnClickListener { if (shown) hide() else show() }
        binding.backgroundPanelClose.setOnClickListener { hide() }
        HomeBackgrounds.apply(binding.homeBackground)
    }

    fun show() {
        if (shown) return
        shown = true
        adapter.reload()
        onShownChanged(true)
        binding.backgroundPanel.visibility = View.VISIBLE
        binding.backgroundPanel.translationY = panelHeight()
        binding.backgroundPanel.animate().translationY(0f).setDuration(220).start()
    }

    fun hide() {
        if (!shown) return
        shown = false
        binding.backgroundPanel.animate().translationY(panelHeight()).setDuration(200).withEndAction {
            if (!shown) {
                binding.backgroundPanel.visibility = View.INVISIBLE
                onShownChanged(false)
            }
        }.start()
    }

    private fun panelHeight(): Float =
        binding.backgroundPanel.height.takeIf { it > 0 }?.toFloat() ?: (168 * context.resources.displayMetrics.density)

    /** Imagem escolhida no seletor de arquivos: copia para a pasta e já usa como fundo. */
    fun onImagePicked(uri: Uri) {
        val appContext = context.applicationContext
        Task.runTask {
            HomeBackgrounds.import(appContext, uri)
        }.ended(TaskExecutors.getAndroidUI()) { file ->
            if (fragment.view == null) return@ended
            if (file == null) {
                Toast.makeText(appContext, AppStrings.get(R.string.bl_o_arquivo_escolhido_nao_e_uma), Toast.LENGTH_SHORT).show()
            } else {
                HomeBackgrounds.select(file)
                HomeBackgrounds.apply(binding.homeBackground)
                adapter.reload()
                Toast.makeText(appContext, AppStrings.get(R.string.bl_fundo_adicionado), Toast.LENGTH_SHORT).show()
            }
        }.onThrowable(TaskExecutors.getAndroidUI()) {
            Toast.makeText(appContext, AppStrings.get(R.string.bl_nao_foi_possivel_adicionar_a_imagem), Toast.LENGTH_SHORT).show()
        }.execute()
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_apagar_fundo))
            .setMessage(AppStrings.get(R.string.bl_apagar_da_pasta_de_fundos, file.name))
            .setPositiveButton(AppStrings.get(R.string.bl_apagar)) { _, _ ->
                HomeBackgrounds.delete(file)
                HomeBackgrounds.apply(binding.homeBackground)
                adapter.reload()
            }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.ViewHolder>() {
        private var entries: List<Entry> = emptyList()
        private var selectedName: String = ""

        @SuppressLint("NotifyDataSetChanged")
        fun reload() {
            selectedName = HomeBackgrounds.selected()?.name.orEmpty()
            entries = listOf(Entry.Add, Entry.Default) + HomeBackgrounds.list().map { Entry.Image(it) }
            notifyDataSetChanged()
        }

        override fun getItemCount() = entries.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            ViewHolder(ItemBackgroundCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(entries[position])

        inner class ViewHolder(private val card: ItemBackgroundCardBinding) : RecyclerView.ViewHolder(card.root) {
            fun bind(entry: Entry) {
                card.backgroundAdd.visibility = if (entry is Entry.Add) View.VISIBLE else View.GONE
                card.backgroundLabel.visibility = if (entry is Entry.Add) View.GONE else View.VISIBLE
                card.root.setOnLongClickListener(null)
                when (entry) {
                    is Entry.Add -> {
                        card.backgroundThumb.setImageDrawable(null)
                        HomeBackgrounds.tint(card.backgroundThumb, null)
                        card.root.isSelected = false
                        card.root.setOnClickListener { pickImage() }
                    }
                    is Entry.Default -> {
                        HomeBackgrounds.tint(card.backgroundThumb, null)
                        Glide.with(card.backgroundThumb).load(R.drawable.home_background)
                            .signature(com.bumptech.glide.signature.ApplicationVersionSignature.obtain(context))
                            .override(480).centerCrop()
                            .into(card.backgroundThumb)
                        card.backgroundLabel.text = AppStrings.get(R.string.bl_padrao)
                        card.root.isSelected = selectedName.isEmpty()
                        card.root.setOnClickListener { choose(null) }
                    }
                    is Entry.Image -> {
                        HomeBackgrounds.tint(card.backgroundThumb, entry.file)
                        Glide.with(card.backgroundThumb).load(entry.file).override(480).centerCrop()
                            .into(card.backgroundThumb)
                        card.backgroundLabel.text = entry.file.nameWithoutExtension
                        card.root.isSelected = entry.file.name == selectedName
                        card.root.setOnClickListener { choose(entry.file) }
                        card.root.setOnLongClickListener { confirmDelete(entry.file); true }
                    }
                }
            }
        }

        private fun choose(file: File?) {
            HomeBackgrounds.select(file)
            HomeBackgrounds.apply(binding.homeBackground)
            selectedName = file?.name.orEmpty()
            notifyItemRangeChanged(0, itemCount)
        }
    }
}
