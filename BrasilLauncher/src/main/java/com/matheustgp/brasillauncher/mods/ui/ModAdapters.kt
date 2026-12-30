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

package com.matheustgp.brasillauncher.mods.ui

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.matheustgp.brasillauncher.mods.ModFile
import com.matheustgp.brasillauncher.mods.ModImage
import com.matheustgp.brasillauncher.mods.ModProject
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ItemModFileBinding
import com.matheustgp.brasillauncher.databinding.ItemModImageBinding
import com.matheustgp.brasillauncher.databinding.ItemModProjectBinding
import java.text.DecimalFormat

internal fun formatCount(value: Long): String = when {
    value >= 1_000_000 -> AppStrings.get(R.string.bl_count_million, DecimalFormat("0.#").format(value / 1_000_000.0))
    value >= 1_000 -> AppStrings.get(R.string.bl_count_thousand, DecimalFormat("0.#").format(value / 1_000.0))
    else -> value.toString()
}

internal fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1024 * 1024 -> "${DecimalFormat("0.#").format(bytes / (1024.0 * 1024.0))} MB"
    else -> "${bytes / 1024} KB"
}

/** Lista de resultados da busca; pede mais itens ao chegar perto do fim. */
class ModProjectAdapter(
    private val onSelect: (ModProject) -> Unit,
    private val onInstall: (ModProject) -> Unit,
    private val onEndReached: () -> Unit
) : RecyclerView.Adapter<ModProjectAdapter.ViewHolder>() {
    private val items = ArrayList<ModProject>()

    @SuppressLint("NotifyDataSetChanged")
    fun replace(list: List<ModProject>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun append(list: List<ModProject>) {
        val start = items.size
        items.addAll(list)
        notifyItemRangeInserted(start, list.size)
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemModProjectBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
        if (position >= items.size - 4) onEndReached()
    }

    inner class ViewHolder(private val binding: ItemModProjectBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(project: ModProject) {
            binding.modTitle.text = project.title
            val author = if (project.author.isNotBlank()) AppStrings.get(R.string.bl_por, project.author) else ""
            binding.modMeta.text = AppStrings.get(R.string.bl_downloads, author, formatCount(project.downloads))
            binding.modDescription.text = project.description
            binding.modCategories.text = project.categories.take(4).joinToString("  ·  ")
            binding.modCategories.visibility = if (project.categories.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
            Glide.with(binding.modIcon).load(project.iconUrl)
                .placeholder(R.drawable.ic_profile_mods).error(R.drawable.ic_profile_mods)
                .into(binding.modIcon)
            binding.root.setOnClickListener { onSelect(project) }
            binding.modInstall.setOnClickListener { onInstall(project) }
        }
    }
}

/** Arquivos (versões) de um projeto, no diálogo de instalação. */
class ModFileAdapter(
    private val files: List<ModFile>,
    /** Versão do Minecraft filtrada: aparece primeiro na linha de cada arquivo (ex.: "1.12.2 (+75)"). */
    private val highlightVersion: String? = null,
    /** Toque no botão de novidades da versão. */
    private val onChangelog: (ModFile) -> Unit,
    private val onSelect: (ModFile) -> Unit
) : RecyclerView.Adapter<ModFileAdapter.ViewHolder>() {
    override fun getItemCount() = files.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemModFileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(files[position])

    inner class ViewHolder(private val binding: ItemModFileBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(file: ModFile) {
            binding.fileName.text = file.name
            val channel = when (file.channel) {
                "beta" -> "Beta"
                "alpha" -> "Alpha"
                else -> "Release"
            }
            // Versões do Minecraft da mais nova para a mais antiga; "+N" quando são muitas
            val mcVersions = com.matheustgp.brasillauncher.mods.sortMinecraftVersions(file.gameVersions)
                .ifEmpty { file.gameVersions }
            val mcText = when {
                highlightVersion != null && highlightVersion in mcVersions ->
                    if (mcVersions.size == 1) highlightVersion else "$highlightVersion (+${mcVersions.size - 1})"
                mcVersions.size <= 4 -> mcVersions.joinToString(", ")
                else -> mcVersions.take(3).joinToString(", ") + " +${mcVersions.size - 3}"
            }
            val parts = listOf(
                channel,
                mcText,
                file.loaders.filter { it in KNOWN_LOADERS }.joinToString(", "),
                formatSize(file.size)
            ).filter { it.isNotBlank() }
            binding.fileInfo.text = parts.joinToString(" · ")
            binding.fileChangelog.setOnClickListener { onChangelog(file) }
            binding.root.setOnClickListener { onSelect(file) }
        }
    }

    private companion object {
        val KNOWN_LOADERS = setOf("fabric", "forge", "neoforge", "quilt", "liteloader", "rift")
    }
}

/** Miniaturas da galeria no diálogo de detalhes. */
class ModImageAdapter(
    private val images: List<ModImage>,
    private val onSelect: (Int) -> Unit
) : RecyclerView.Adapter<ModImageAdapter.ViewHolder>() {
    override fun getItemCount() = images.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemModImageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(position)

    inner class ViewHolder(private val binding: ItemModImageBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(position: Int) {
            Glide.with(binding.imageThumb).load(images[position].url).override(480).into(binding.imageThumb)
            binding.root.setOnClickListener { onSelect(position) }
        }
    }
}

/** Páginas do visualizador de imagens em tela cheia (com zoom). */
class ModImagePagerAdapter(
    private val images: List<ModImage>
) : RecyclerView.Adapter<ModImagePagerAdapter.ViewHolder>() {
    override fun getItemCount() = images.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = ZoomImageView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        Glide.with(holder.view).load(images[position].url).override(2048).dontTransform().into(holder.view)
    }

    class ViewHolder(val view: ZoomImageView) : RecyclerView.ViewHolder(view)
}
