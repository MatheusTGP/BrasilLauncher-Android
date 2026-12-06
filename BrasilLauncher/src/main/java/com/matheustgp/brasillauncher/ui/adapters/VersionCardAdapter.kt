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

package com.matheustgp.brasillauncher.ui.adapters

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.feature.version.MinecraftDownloader
import android.view.View
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import com.matheustgp.brasillauncher.modloader.ModLoaderPanel
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.game.RustGames
import com.matheustgp.brasillauncher.databinding.ItemVersionCardBinding
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.feature.version.VersionType
import net.kdt.pojavlaunch.JMinecraftVersionList
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader

/**
 * Lista de versões do manifesto, filtrada por tipo e pesquisa.
 * Cada card mostra o estado da versão: Baixar, Baixando… ou Instalada.
 */
class VersionCardAdapter : RecyclerView.Adapter<VersionCardAdapter.ViewHolder>() {
    private val allVersions = mutableListOf<JMinecraftVersionList.Version>()
    private val versions = mutableListOf<JMinecraftVersionList.Version>()
    private val downloading = mutableSetOf<String>()

    /** Versão cujo card está expandido (mostrando os mod loaders); só uma por vez. */
    private var expandedId: String? = null

    /** Versões em Rust (aba "Rust"); [rustShown] é a lista já filtrada pela pesquisa. */
    private val rustItems = RustGames.items()
    private val rustShown = mutableListOf<RustGames.Item>()

    private var selectedType = VersionType.RELEASE
    private var searchQuery = ""

    fun refreshVersions(newVersions: List<JMinecraftVersionList.Version>) {
        allVersions.clear()
        allVersions.addAll(newVersions)
        applyFilter()
    }

    fun setVersionType(type: VersionType) {
        selectedType = type
        applyFilter()
    }

    fun setSearchQuery(query: String) {
        searchQuery = query.trim()
        applyFilter()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun applyFilter() {
        expandedId = null
        if (selectedType == VersionType.RUST) {
            rustShown.clear()
            rustShown.addAll(rustItems.filter { searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true) || it.engine.name.contains(searchQuery, ignoreCase = true) })
            notifyDataSetChanged()
            return
        }
        val typeId = when (selectedType) {
            VersionType.RELEASE -> "release"
            VersionType.SNAPSHOT, VersionType.SPECIAL -> "snapshot"
            VersionType.BETA -> "old_beta"
            VersionType.ALPHA -> "old_alpha"
            VersionType.RUST -> "" // não passa por aqui: as versões em Rust têm lista própria
        }
        versions.clear()
        versions.addAll(
            allVersions.filter { version ->
                version.type.equals(typeId, ignoreCase = true) &&
                        // brincadeiras só na aba "Especiais"; ficam fora de Snapshot
                        (VersionType.isJoke(version.id) == (selectedType == VersionType.SPECIAL)) &&
                        (searchQuery.isBlank() || version.id.contains(searchQuery, ignoreCase = true))
            }
        )
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemVersionCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun getItemCount() = if (selectedType == VersionType.RUST) rustShown.size else versions.size

    /** `true` na aba "Rust" (a lista não vem do manifesto da Mojang e não tem mod loaders). */
    val isRustTab: Boolean get() = selectedType == VersionType.RUST

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (selectedType == VersionType.RUST) holder.bindRust(rustShown[position]) else holder.bind(versions[position])
    }

    private fun download(versionId: String, toastContext: android.content.Context) {
        if (!downloading.add(versionId)) return
        notifyVersionChanged(versionId)

        MinecraftDownloader().downloadVersion(versionId, object : AsyncMinecraftDownloader.DoneListener {
            override fun onDownloadDone() {
                VersionsManager.refresh("VersionDownloaded", true)
                VersionsManager.selectCurrentVersion(versionId)
                TaskExecutors.runInUIThread {
                    downloading.remove(versionId)
                    notifyVersionChanged(versionId)
                    Toast.makeText(toastContext, AppStrings.get(R.string.bl_minecraft_baixado_com_sucesso, versionId), Toast.LENGTH_LONG).show()
                    // Notificação do sistema (só se o usuário permitiu em Configurações › Permissões)
                    com.matheustgp.brasillauncher.utils.DownloadNotifier.versionDownloaded(toastContext, versionId)
                }
            }

            override fun onDownloadFailed(throwable: Throwable?) {
                TaskExecutors.runInUIThread {
                    downloading.remove(versionId)
                    notifyVersionChanged(versionId)
                    Toast.makeText(
                        toastContext,
                        AppStrings.get(R.string.bl_falha_ao_baixar_toque_em_baixar, versionId),
                        Toast.LENGTH_LONG
                    ).show()
                }
                // Tela de erro com a mensagem completa e a opção de copiar
                throwable?.let { net.kdt.pojavlaunch.Tools.showErrorRemote(it) }
            }
        })
    }

    private fun notifyVersionChanged(versionId: String) {
        val index = versions.indexOfFirst { it.id == versionId }
        if (index >= 0) notifyItemChanged(index)
    }

    inner class ViewHolder(private val binding: ItemVersionCardBinding) : RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context
        private val loaderPanel = ModLoaderPanel(binding.loaderPanel)

        /** Card de uma versão em Rust: sem mod loaders; o botão abre o motor dela. */
        fun bindRust(item: RustGames.Item) {
            val reason = RustGames.unsupportedReason(context, item)
            binding.versionName.text = item.title
            binding.versionDescription.text = reason ?: AppStrings.get(
                if (item.engine == RustGames.Engine.HORIZON) R.string.bl_rust_horizon_desc else R.string.bl_rust_own_desc
            )
            binding.versionIcon.setImageResource(R.drawable.ic_rust_engine)
            // Sem painel de mod loaders nem seta de expandir
            binding.loaderPanel.root.visibility = View.GONE
            binding.versionExpandArrow.visibility = View.GONE
            binding.root.setOnClickListener(null)
            binding.root.isClickable = false
            binding.versionAction.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
                if (reason == null) {
                    text = AppStrings.get(R.string.bl_jogar_2)
                    setTextColor(0xFFFFFFFF.toInt())
                    setBackgroundResource(R.drawable.bg_button_accent)
                    isClickable = true
                    setOnClickListener { RustGames.launch(context, item) }
                } else {
                    text = AppStrings.get(R.string.bl_rust_unavailable)
                    setTextColor(context.getColor(R.color.primary_text))
                    setBackgroundResource(R.drawable.bg_button_neutral)
                    isClickable = false
                    setOnClickListener(null)
                }
            }
        }

        fun bind(version: JMinecraftVersionList.Version) {
            binding.versionExpandArrow.visibility = View.VISIBLE // pode ter sido escondida por um card da aba Rust
            binding.root.isClickable = true
            binding.versionName.text = version.id
            binding.versionDescription.text = when (selectedType) {
                VersionType.RELEASE -> AppStrings.get(R.string.bl_versao_oficial)
                VersionType.SNAPSHOT -> "Snapshot"
                VersionType.BETA -> "Beta antiga"
                VersionType.ALPHA -> "Alpha antiga"
                VersionType.SPECIAL -> AppStrings.get(R.string.bl_edicao_de_brincadeira)
                VersionType.RUST -> ""
            }
            binding.versionIcon.setImageResource(
                when (selectedType) {
                    VersionType.RELEASE -> R.drawable.ic_minecraft
                    VersionType.SNAPSHOT -> R.drawable.ic_command_block
                    VersionType.BETA -> R.drawable.ic_old_grass_block
                    VersionType.ALPHA -> R.drawable.ic_old_cobblestone
                    VersionType.SPECIAL -> R.drawable.ic_command_block
                    VersionType.RUST -> R.drawable.ic_rust_engine
                }
            )
            bindAction(version.id)
            bindExpansion(version.id)
        }

        /** Tocar no card faz a área de mod loaders descer (ou subir) com uma animação. */
        private fun bindExpansion(versionId: String) {
            applyExpanded(versionId == expandedId, versionId)
            binding.root.setOnClickListener {
                val previous = expandedId
                TransitionManager.beginDelayedTransition(binding.root, AutoTransition().setDuration(220))
                expandedId = if (previous == versionId) null else versionId
                applyExpanded(expandedId == versionId, versionId)
                previous?.takeIf { it != versionId }?.let(::notifyVersionChanged)
            }
        }

        private fun applyExpanded(expanded: Boolean, versionId: String) {
            binding.loaderPanel.root.visibility = if (expanded) View.VISIBLE else View.GONE
            binding.versionExpandArrow.animate().rotation(if (expanded) 180f else 0f).setDuration(220).start()
            if (expanded) loaderPanel.show(versionId) else loaderPanel.hide()
        }

        private fun bindAction(versionId: String) {
            binding.versionAction.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
                setOnClickListener(null)
                isClickable = false
                when {
                    versionId in downloading -> {
                        text = AppStrings.get(R.string.bl_baixando_2)
                        setTextColor(context.getColor(R.color.primary_text))
                        setBackgroundResource(R.drawable.bg_button_neutral)
                    }
                    VersionsManager.isVersionExists(versionId, true) && !net.kdt.pojavlaunch.tasks.MinecraftDownloader.isIncomplete(versionId) -> {
                        text = AppStrings.get(R.string.bl_instalada)
                        setTextColor(context.getColor(R.color.accent_primary))
                        setBackgroundResource(R.drawable.bg_pill_accent)
                        setCompoundDrawablesRelativeWithIntrinsicBounds(
                            context.getDrawable(R.drawable.ic_check)?.mutate()?.apply {
                                setTint(context.getColor(R.color.accent_primary))
                            }, null, null, null
                        )
                        compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen._4sdp)
                    }
                    else -> {
                        text = AppStrings.get(R.string.bl_baixar)
                        setTextColor(0xFFFFFFFF.toInt())
                        setBackgroundResource(R.drawable.bg_button_accent)
                        isClickable = true
                        setOnClickListener { download(versionId, context.applicationContext) }
                    }
                }
            }
        }
    }
}
