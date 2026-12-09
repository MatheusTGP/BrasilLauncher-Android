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

package com.matheustgp.brasillauncher.skins

import android.app.Activity
import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogSkinGalleryBinding
import com.matheustgp.brasillauncher.databinding.ItemSkinCardBinding
import com.matheustgp.brasillauncher.feature.accounts.AccountType
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.path.PathManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Galeria" de skins e capas (tela de Contas): navega pela biblioteca do LittleSkin ([SkinGallery]), com busca e
 * ordem, e deixa guardar uma skin na biblioteca do launcher ou usar a skin/capa na conta offline atual.
 * A capa da conta offline fica em `<uuid>.cape.png` ao lado da skin e é entregue ao jogo pelo [LocalSkinServer].
 *
 * @param onApplied chamado quando uma skin ou capa foi definida na conta offline (para a lista de contas se atualizar)
 */
class SkinGalleryDialog(private val activity: Activity, private val onApplied: () -> Unit) {
    private val binding = DialogSkinGalleryBinding.inflate(LayoutInflater.from(activity))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val adapter = CardAdapter()
    private val items = ArrayList<GalleryItem>()

    private var kind = GalleryKind.SKIN
    private var sort = GallerySort.LIKES
    private var keyword = ""
    private var page = 0
    private var hasMore = false
    private var loading = false
    private var selected: GalleryItem? = null
    private var loadJob: Job? = null

    fun show() {
        val dialog = AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setView(binding.root)
            .create()
        dialog.setOnDismissListener { scope.cancel() }
        // "Fechar" fica no cabeçalho: a barra de botões do AlertDialog roubava altura
        // e, em telas baixas, empurrava "Guardar"/"Usar" para fora da tela.
        binding.galleryCloseButton.setOnClickListener { dialog.dismiss() }

        val layoutManager = GridLayoutManager(activity, 3)
        binding.galleryList.layoutManager = layoutManager
        binding.galleryList.adapter = adapter
        binding.galleryList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                // Perto do fim da lista: pede a próxima página
                if (dy > 0 && layoutManager.findLastVisibleItemPosition() >= items.size - 4) loadNext()
            }
        })

        binding.galleryTabs.addTab(binding.galleryTabs.newTab().setText("Skins"))
        binding.galleryTabs.addTab(binding.galleryTabs.newTab().setText(AppStrings.get(R.string.bl_capas)))
        binding.galleryTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                kind = if (tab.position == 1) GalleryKind.CAPE else GalleryKind.SKIN
                reload()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })

        binding.gallerySearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                keyword = binding.gallerySearchInput.text.toString().trim()
                (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(binding.gallerySearchInput.windowToken, 0)
                reload()
                true
            } else false
        }
        binding.gallerySortButton.setOnClickListener {
            sort = if (sort == GallerySort.LIKES) GallerySort.NEWEST else GallerySort.LIKES
            refreshSortButton()
            reload()
        }
        binding.gallerySaveButton.setOnClickListener { saveToLibrary() }
        binding.galleryUseButton.setOnClickListener { useOnOfflineAccount() }

        refreshSortButton()
        refreshSelection()
        dialog.show()
        reload()
    }

    private fun refreshSortButton() {
        binding.gallerySortButton.text = AppStrings.get(
            if (sort == GallerySort.LIKES) R.string.bl_galeria_mais_curtidas else R.string.bl_galeria_mais_novas
        )
    }

    private fun setStatus(message: String?) {
        binding.galleryStatus.text = message.orEmpty()
        binding.galleryStatus.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    // ---- Lista ----

    /** Recomeça a lista (aba, busca ou ordem mudaram). */
    private fun reload() {
        loadJob?.cancel()
        loading = false
        items.clear()
        page = 0
        hasMore = false
        selected = null
        adapter.refresh()
        refreshSelection()
        loadNext()
    }

    private fun loadNext() {
        if (loading || (page > 0 && !hasMore)) return
        loading = true
        if (items.isEmpty()) setStatus(AppStrings.get(R.string.bl_galeria_carregando))
        val k = kind
        val q = keyword
        val s = sort
        val p = page + 1
        loadJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { SkinGallery.list(k, q, s, p) }
            }
            loading = false
            result.onSuccess { loaded ->
                // Se a aba ou a busca mudou enquanto carregava, esta página não vale mais
                if (k != kind || q != keyword || s != sort) return@onSuccess
                page = p
                hasMore = loaded.hasMore
                val start = items.size
                items.addAll(loaded.items)
                adapter.added(start, loaded.items.size)
                setStatus(if (items.isEmpty()) AppStrings.get(R.string.bl_galeria_vazia) else null)
            }.onFailure {
                setStatus(it.message ?: AppStrings.get(R.string.bl_nao_foi_possivel_buscar_a_skin))
            }
        }
    }

    private fun select(item: GalleryItem) {
        selected = item
        adapter.refresh()
        refreshSelection()
    }

    private fun refreshSelection() {
        val item = selected
        binding.gallerySelectedInfo.text = if (item == null) AppStrings.get(R.string.bl_galeria_escolha) else
            AppStrings.get(R.string.bl_galeria_item_info, item.name, item.author.ifBlank { "?" }, item.likes)
        binding.gallerySaveButton.visibility = if (kind == GalleryKind.SKIN) View.VISIBLE else View.GONE
        binding.gallerySaveButton.isEnabled = item != null
        binding.galleryUseButton.isEnabled = item != null
        binding.galleryUseButton.text = AppStrings.get(
            if (kind == GalleryKind.CAPE) R.string.bl_galeria_usar_capa else R.string.bl_usar_na_conta_offline
        )
    }

    // ---- Ações ----

    /** Baixa e confere o PNG do item escolhido; chama [then] na thread principal. */
    private fun fetchSelected(then: (GalleryItem, ByteArray) -> Unit) {
        val item = selected ?: return
        binding.gallerySaveButton.isEnabled = false
        binding.galleryUseButton.isEnabled = false
        setStatus(AppStrings.get(R.string.bl_baixando_2))
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { SkinGallery.download(item) } }
            setStatus(null)
            refreshSelection()
            result.onSuccess { bytes ->
                val valid = if (item.kind == GalleryKind.CAPE) SkinGallery.isValidCape(bytes) else {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { SkinLibrary.isValidSkin(it) } == true
                }
                if (!valid) toast(AppStrings.get(R.string.bl_galeria_invalida)) else then(item, bytes)
            }.onFailure { toast(it.message ?: AppStrings.get(R.string.bl_nao_foi_possivel_baixar_a_imagem, 0)) }
        }
    }

    private fun saveToLibrary() = fetchSelected { item, bytes ->
        // Sem duplicar se o mesmo PNG já estiver na biblioteca
        if (SkinLibrary.list().none { runCatching { it.readBytes().contentEquals(bytes) }.getOrDefault(false) }) {
            SkinLibrary.import(bytes, "LittleSkin-${item.tid}")
        }
        toast(AppStrings.get(R.string.bl_galeria_salva, item.name))
    }

    /** A conta atual, se for offline (a skin e a capa só podem ser trocadas à mão nessas). */
    private fun offlineAccount() = AccountsManager.currentAccount?.takeIf {
        it.accountType == AccountType.LOCAL.type && !AccountUtils.isOtherLoginAccount(it)
    }

    private fun useOnOfflineAccount() {
        val account = offlineAccount()
        if (account == null) {
            toast(AppStrings.get(R.string.bl_galeria_sem_conta_offline))
            return
        }
        fetchSelected { item, bytes ->
            val fileName = account.uniqueUUID + if (item.kind == GalleryKind.CAPE) ".cape.png" else ".png"
            runCatching {
                PathManager.DIR_USER_SKIN.mkdirs()
                File(PathManager.DIR_USER_SKIN, fileName).writeBytes(bytes)
                // A galeria sabe o modelo (braços finos ou clássicos): o jogo usa ele em vez de adivinhar pela imagem
                if (item.kind != GalleryKind.CAPE) OfflineSkin.saveModel(account.uniqueUUID, item.slim)
            }.onSuccess {
                toast(AppStrings.get(
                    if (item.kind == GalleryKind.CAPE) R.string.bl_galeria_capa_definida else R.string.bl_skin_de_definida_na_conta,
                    item.name, account.username
                ))
                onApplied()
            }.onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_definir_a_skin)) }
        }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    // ---- Cards ----

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.ViewHolder>() {
        override fun getItemCount() = items.size

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun refresh() = notifyDataSetChanged()

        fun added(start: Int, count: Int) = notifyItemRangeInserted(start, count)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            ViewHolder(ItemSkinCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(items[position])

        inner class ViewHolder(private val b: ItemSkinCardBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: GalleryItem) {
                Glide.with(b.root).load(SkinGallery.previewUrl(item)).into(b.skinThumb)
                b.skinThumbText.visibility = View.GONE
                b.skinLabel.text = item.name
                b.skinActive.visibility = View.GONE
                b.root.isSelected = item === selected
                b.root.setOnClickListener { select(item) }
            }
        }
    }
}
