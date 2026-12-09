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

package com.matheustgp.brasillauncher.ui.fragments

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentInstancesBinding
import com.matheustgp.brasillauncher.ui.adapters.InstalledVersionAdapter
import com.matheustgp.brasillauncher.worlds.WorldsDialog

/** Tela própria das instâncias (versões instaladas): abrir, editar e excluir. */
class InstancesFragment : Fragment(R.layout.fragment_instances) {
    private var _binding: FragmentInstancesBinding? = null

    private val adapter = InstalledVersionAdapter(
        onEdit = { version ->
            findNavController().navigate(R.id.versionEditFragment, bundleOf(VersionEditFragment.ARG_VERSION_NAME to version.getVersionName()))
        },
        // Mundos da instância (módulo WorldManager): lista com ícone e o mapa
        onWorlds = { version -> WorldsDialog(requireContext(), version).show() },
        // Mods, resource packs e shaders da instância: ligar/desligar e apagar (um shader que trava o jogo sai por aqui)
        onContent = { version ->
            com.matheustgp.brasillauncher.mods.ui.InstanceContentDialog(requireContext(), version) { onPicked ->
                pendingPick = onPicked
                filePicker.launch(arrayOf("*/*"))
            }.show()
        }
    )

    /** Quem pediu o seletor de arquivos (o diálogo de conteúdo aberto). */
    private var pendingPick: ((List<android.net.Uri>) -> Unit)? = null
    private val filePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        pendingPick?.invoke(uris)
        pendingPick = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentInstancesBinding.bind(view)
        _binding = binding
        binding.instancesList.layoutManager = LinearLayoutManager(requireContext())
        binding.instancesList.adapter = adapter
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = updateEmptyState()
        })
        binding.searchInstances.doAfterTextChanged { adapter.setSearchQuery(it?.toString().orEmpty()) }
        adapter.refresh()
        updateEmptyState()
    }

    override fun onResume() {
        super.onResume()
        // Voltou de editar/excluir uma instância, ou a pasta do jogo mudou
        if (_binding != null) adapter.refresh()
    }

    private fun updateEmptyState() {
        _binding?.instancesEmpty?.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
