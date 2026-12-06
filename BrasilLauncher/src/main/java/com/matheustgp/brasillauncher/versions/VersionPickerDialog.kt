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

package com.matheustgp.brasillauncher.versions

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogVersionPickerBinding
import com.matheustgp.brasillauncher.databinding.ItemVersionPickBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionIconUtils
import com.matheustgp.brasillauncher.feature.version.VersionInfo
import com.matheustgp.brasillauncher.utils.AppStrings

/**
 * Janela de escolha da versão para jogar: lista com ícone, nome e "Minecraft x.y · Loader z" de cada instância,
 * em ordem de versão (a mais nova primeiro), com busca e a versão atual marcada.
 */
object VersionPickerDialog {

    fun show(context: Context, versions: List<Version>, currentName: String?, onPick: (Version) -> Unit): Dialog {
        val binding = DialogVersionPickerBinding.inflate(LayoutInflater.from(context))
        val rows = versions.distinctBy { it.getVersionName() }
            .map { Row(it) }
            .sortedWith { a, b -> compareNatural(b.sortKey, a.sortKey) }

        lateinit var dialog: AlertDialog
        val adapter = PickAdapter(currentName) { row ->
            dialog.dismiss()
            onPick(row.version)
        }

        val screenHeight = context.resources.displayMetrics.heightPixels
        binding.pickerList.maxHeightPx = (screenHeight * 0.55f).toInt()
        binding.pickerList.layoutManager = LinearLayoutManager(context)
        binding.pickerList.adapter = adapter
        binding.pickerList.itemAnimator = null

        fun filter(query: String) {
            val q = query.trim().lowercase()
            val shown = if (q.isEmpty()) rows else rows.filter { q in it.name.lowercase() || q in it.info.lowercase() }
            adapter.submit(shown)
            binding.pickerEmpty.isVisible = shown.isEmpty()
            binding.pickerCount.text = AppStrings.get(R.string.home_version_picker_count, shown.size)
        }
        filter("")
        // A busca só ajuda quando a lista é longa.
        binding.pickerSearch.isVisible = rows.size > SEARCH_MIN_ITEMS
        binding.pickerSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty())
        })

        dialog = AlertDialog.Builder(context).setView(binding.root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.5f).toInt().coerceIn(minOf(MIN_WIDTH_PX, context.resources.displayMetrics.widthPixels), context.resources.displayMetrics.widthPixels),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        // Abre já na versão atual
        adapter.positionOf(currentName).takeIf { it >= 0 }?.let { binding.pickerList.scrollToPosition(it) }
        return dialog
    }

    private fun infoOf(info: VersionInfo?): String {
        info ?: return ""
        val parts = mutableListOf("Minecraft ${info.minecraftVersion}")
        info.loaderInfo?.forEach { loader ->
            parts += listOf(loader.name, loader.version).filter { it.isNotBlank() }.joinToString(" ")
        }
        return parts.filter { it.isNotBlank() }.joinToString(" · ")
    }

    private class Row(val version: Version) {
        val name: String = version.getVersionName()
        private val versionInfo: VersionInfo? = version.getVersionInfo() // lido uma vez só por versão
        val info: String = infoOf(versionInfo)

        /** Ordena pela versão do Minecraft quando conhecida (assim "1.21" fica acima de "1.9"), senão pelo nome. */
        val sortKey: String = versionInfo?.minecraftVersion?.takeIf { it.isNotBlank() } ?: name
    }

    /** Compara "1.9" < "1.21" por blocos de números, não letra por letra. */
    private fun compareNatural(a: String, b: String): Int {
        val ta = Regex("""\d+|\D+""").findAll(a).map { it.value }.toList()
        val tb = Regex("""\d+|\D+""").findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ta.size, tb.size)) {
            val x = ta[i]
            val y = tb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val nx = x.toBigInteger()
                val ny = y.toBigInteger()
                nx.compareTo(ny)
            } else x.compareTo(y, ignoreCase = true)
            if (c != 0) return c
        }
        return ta.size.compareTo(tb.size)
    }

    private class PickAdapter(
        private val currentName: String?,
        private val onPick: (Row) -> Unit
    ) : RecyclerView.Adapter<PickAdapter.Holder>() {
        private var items: List<Row> = emptyList()

        fun submit(list: List<Row>) {
            items = list
            notifyDataSetChanged()
        }

        fun positionOf(name: String?): Int = items.indexOfFirst { it.name == name }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemVersionPickBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = items[position]
            val isCurrent = row.name == currentName
            holder.binding.pickName.text = row.name
            holder.binding.pickInfo.text = row.info
            holder.binding.pickInfo.isVisible = row.info.isNotEmpty()
            holder.binding.pickCheck.isVisible = isCurrent
            holder.binding.pickRoot.isSelected = isCurrent
            VersionIconUtils(row.version).start(holder.binding.pickIcon)
            holder.binding.pickRoot.setOnClickListener { onPick(row) }
        }

        class Holder(val binding: ItemVersionPickBinding) : RecyclerView.ViewHolder(binding.root)
    }

    private const val SEARCH_MIN_ITEMS = 6
    private const val MIN_WIDTH_PX = 600
}
