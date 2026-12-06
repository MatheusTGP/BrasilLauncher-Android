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
import com.matheustgp.brasillauncher.R
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.databinding.ItemInstalledVersionBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.feature.version.VersionIconUtils

/** Lista as instâncias (versões instaladas) com o ícone de cada uma e o botão de editar o perfil. */
class InstalledVersionAdapter(
    private val onEdit: (Version) -> Unit,
    private val onWorlds: (Version) -> Unit,
    private val onContent: (Version) -> Unit
) : RecyclerView.Adapter<InstalledVersionAdapter.ViewHolder>() {
    private var all: List<Version> = emptyList()
    private var shown: List<Version> = emptyList()
    private var query = ""

    @SuppressLint("NotifyDataSetChanged")
    fun refresh() {
        all = VersionsManager.getVersions()
        applyFilter()
    }

    fun setSearchQuery(text: String) {
        query = text.trim()
        applyFilter()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun applyFilter() {
        shown = if (query.isEmpty()) all else all.filter { it.getVersionName().contains(query, ignoreCase = true) }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemInstalledVersionBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = shown.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(shown[position])

    inner class ViewHolder(private val binding: ItemInstalledVersionBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(version: Version) {
            binding.installedName.text = version.getVersionName()
            val config = version.getVersionConfig().getDescription()
            binding.installedInfo.text = config.ifBlank { version.getVersionInfo()?.getInfoString() ?: AppStrings.get(R.string.bl_instalada) }
            VersionIconUtils(version).start(binding.installedIcon)
            binding.installedEdit.setOnClickListener { onEdit(version) }
            binding.installedWorlds.setOnClickListener { onWorlds(version) }
            binding.installedContent.setOnClickListener { onContent(version) }
            binding.root.setOnClickListener { onEdit(version) }
        }
    }
}
