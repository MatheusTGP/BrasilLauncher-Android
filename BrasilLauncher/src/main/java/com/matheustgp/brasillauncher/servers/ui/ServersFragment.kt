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

package com.matheustgp.brasillauncher.servers.ui

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentServersBinding
import com.matheustgp.brasillauncher.databinding.ItemServerBinding
import com.matheustgp.brasillauncher.servers.ServerEdition
import com.matheustgp.brasillauncher.servers.ServerEntry
import com.matheustgp.brasillauncher.servers.ServerQuery
import com.matheustgp.brasillauncher.servers.ServerSort
import com.matheustgp.brasillauncher.servers.ServersApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat

/** Formata contagens grandes: 69530 -> "69,5 mil". */
internal fun formatCount(value: Int): String = when {
    value >= 1_000_000 -> AppStrings.get(R.string.bl_count_million, DecimalFormat("0.#").format(value / 1_000_000.0))
    value >= 10_000 -> AppStrings.get(R.string.bl_count_thousand, DecimalFormat("0.#").format(value / 1_000.0))
    else -> value.toString()
}

/** Lista de servidores do minecraftserve.rs com pesquisa, edição, ordenação e categorias. */
class ServersFragment : Fragment(R.layout.fragment_servers) {
    private var _binding: FragmentServersBinding? = null
    private val binding get() = requireNotNull(_binding)

    private var scope: CoroutineScope? = null
    private var searchJob: Job? = null

    private var text = ""
    private var selectedTag: String? = null
    private var edition = ServerEdition.ALL
    private var sort = ServerSort.VOTES

    private var page = 0
    private var totalPages = 1
    private var loading = false
    private var requestId = 0

    private val adapter = ServerAdapter(
        onSelect = { server ->
            findNavController().navigate(R.id.serverDetailFragment, bundleOf(ServerDetailFragment.ARG_SERVER to server.raw))
        },
        onEndReached = { loadNextPage() }
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentServersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        binding.serversList.layoutManager = LinearLayoutManager(requireContext())
        binding.serversList.adapter = adapter

        binding.serversEdition.setOnClickListener {
            popup(binding.serversEdition, ServerEdition.entries.map { it.label }) { edition = ServerEdition.entries[it]; updateLabels(); restart() }
        }
        binding.serversSort.setOnClickListener {
            popup(binding.serversSort, ServerSort.entries.map { it.label }) { sort = ServerSort.entries[it]; updateLabels(); restart() }
        }
        binding.serversSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { searchJob?.cancel(); text = binding.serversSearch.text.toString().trim(); restart(); true } else false
        }
        binding.serversSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val value = s?.toString()?.trim().orEmpty()
                if (value == text) return
                // Espera o usuário parar de digitar: uma busca por tecla pesaria na rede e no celular
                searchJob?.cancel()
                searchJob = scope?.launch { delay(500); text = value; restart() }
            }
        })

        buildTagChips()
        updateLabels()
        restart()
    }

    private fun popup(anchor: View, entries: List<String>, onPick: (Int) -> Unit) {
        PopupMenu(requireContext(), anchor).apply {
            entries.forEachIndexed { index, name -> menu.add(0, index, index, name) }
            setOnMenuItemClickListener { onPick(it.itemId); true }
        }.show()
    }

    private fun updateLabels() {
        binding.serversEdition.text = edition.label
        binding.serversSort.text = sort.label
    }

    /** Uma "pílula" por categoria; tocar na que já está marcada volta para todas. */
    private fun buildTagChips() {
        val container = binding.serversTags
        container.removeAllViews()
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        val accent = requireContext().getColor(R.color.accent_primary)
        val chips = ArrayList<Pair<String?, TextView>>()

        fun paint() = chips.forEach { (value, view) ->
            val selected = value == selectedTag
            view.setTextColor(if (selected) 0xFFFFFFFF.toInt() else accent)
            view.background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                if (selected) setColor(accent) else { setColor(0x00000000); setStroke(dp(1f), (accent and 0x00FFFFFF) or 0x66000000) }
            }
        }

        (listOf<String?>(null) + ServersApi.TAGS).forEach { value ->
            val chip = TextView(requireContext()).apply {
                text = value?.replaceFirstChar { it.uppercase() } ?: AppStrings.get(R.string.bl_todas)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
                setOnClickListener { selectedTag = value; paint(); restart() }
            }
            chips += value to chip
            container.addView(chip, ViewGroup.MarginLayoutParams(-2, -2).apply { marginEnd = dp(6f) })
        }
        paint()
    }

    private fun setStatus(message: String?, error: Boolean = false) {
        binding.serversError.visibility = if (error) View.VISIBLE else View.GONE
        binding.serversStatus.text = message.orEmpty()
        binding.serversStatus.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun restart() {
        if (_binding == null) return
        requestId++
        page = 0
        totalPages = 1
        loading = false
        adapter.replace(emptyList())
        loadNextPage()
    }

    private fun loadNextPage() {
        if (_binding == null || loading || page >= totalPages) return
        loading = true
        val id = requestId
        val query = ServerQuery(text, selectedTag, edition, sort, page + 1)
        if (page == 0) setStatus(AppStrings.get(R.string.bl_buscando_servidores))
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ServersApi.list(query) } }
            if (id != requestId || _binding == null) return@launch
            loading = false
            result.onSuccess { list ->
                page = list.page
                totalPages = list.pages
                if (list.page == 1) adapter.replace(list.servers) else adapter.append(list.servers)
                binding.serversSubtitle.text = AppStrings.get(R.string.bl_servidores_minecraftserve_rs, list.total)
                setStatus(if (adapter.itemCount == 0) AppStrings.get(R.string.bl_nenhum_servidor_encontrado) else null)
            }.onFailure { e ->
                totalPages = page // para de pedir páginas até o usuário mudar a busca
                if (page == 0) setStatus(null, error = true)
                else Toast.makeText(requireContext(), e.message ?: AppStrings.get(R.string.bl_erro_ao_buscar_servidores), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchJob?.cancel()
        scope?.cancel()
        scope = null
        _binding = null
    }
}

/** Lista de servidores; pede a próxima página ao chegar perto do fim. */
class ServerAdapter(
    private val onSelect: (ServerEntry) -> Unit,
    private val onEndReached: () -> Unit
) : RecyclerView.Adapter<ServerAdapter.ViewHolder>() {
    private val items = ArrayList<ServerEntry>()

    @SuppressLint("NotifyDataSetChanged")
    fun replace(list: List<ServerEntry>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun append(list: List<ServerEntry>) {
        val start = items.size
        items.addAll(list)
        notifyItemRangeInserted(start, list.size)
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemServerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
        if (position >= items.size - 4) onEndReached()
    }

    inner class ViewHolder(private val binding: ItemServerBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(server: ServerEntry) {
            val context = binding.root.context
            binding.serverName.text = server.name
            binding.serverVerified.visibility = if (server.verified) View.VISIBLE else View.GONE
            val meta = buildList {
                add(if (server.isBedrock) "Bedrock" else "Java")
                server.version?.takeIf { it.isNotBlank() && it.length <= 12 }?.let { add(it) }
                addAll(server.tags.take(3))
            }
            binding.serverMeta.text = meta.joinToString(" · ")
            binding.serverTagline.text = server.tagline
            binding.serverPlayers.text = formatCount(server.playersOnline)
            binding.serverDot.background = (binding.serverDot.background.mutate() as GradientDrawable).apply {
                setColor(if (server.online) 0xFF3DDC84.toInt() else 0xFF9E9E9E.toInt())
            }
            val radius = context.resources.getDimensionPixelSize(R.dimen._8sdp)
            Glide.with(binding.serverIcon).load(server.icon)
                .override(128)
                .transform(RoundedCorners(radius))
                .placeholder(R.drawable.ic_servers).error(R.drawable.ic_servers)
                .into(binding.serverIcon)
            binding.root.setOnClickListener { onSelect(server) }
        }
    }
}
