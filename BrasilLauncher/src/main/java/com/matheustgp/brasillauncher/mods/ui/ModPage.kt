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

import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.text.HtmlCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogModFilesBinding
import com.matheustgp.brasillauncher.databinding.ViewModPageBinding
import com.matheustgp.brasillauncher.mods.ModApi
import com.matheustgp.brasillauncher.mods.ModDetails
import com.matheustgp.brasillauncher.mods.ModFile
import com.matheustgp.brasillauncher.mods.ModImage
import com.matheustgp.brasillauncher.mods.ModKind
import com.matheustgp.brasillauncher.mods.ModLoaderFilter
import com.matheustgp.brasillauncher.mods.ModProject
import com.matheustgp.brasillauncher.mods.bestMatchingVersion
import com.matheustgp.brasillauncher.utils.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Página de um projeto (mod, textura, shader ou modpack), aberta por cima da lista da tela de mods no lugar dos antigos
 * diálogos de detalhes e de arquivos.
 *
 * - **Sobre**: resumo, categorias, data de atualização, versões do Minecraft suportadas e a descrição completa.
 * - **Versões**: escolha a versão do Minecraft (já vem a da instância, ou a mais próxima), o loader e o canal; a lista
 *   mostra só os arquivos que servem. Era aqui que antes era preciso caçar o arquivo certo numa lista misturada.
 * - **Imagens**: galeria em grade; toque abre em tela cheia.
 */
class ModPage(
    private val host: FrameLayout,
    private val scope: CoroutineScope,
    private val project: ModProject,
    private val kind: ModKind,
    /** Nome da instância de destino (null = nenhuma escolhida). */
    private val instanceName: String?,
    /** Versão do Minecraft da instância (null = desconhecida). */
    private val instanceMc: String?,
    initialLoader: ModLoaderFilter,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        /** Instala [file]; [onDone] libera a lista de novo (deu certo ou não). */
        fun install(files: DialogModFilesBinding, file: ModFile, mcVersion: String?, loader: ModLoaderFilter, onDone: () -> Unit)
        fun openImage(images: List<ModImage>, index: Int)
        fun onClosed()
    }

    private val context = host.context
    private val b = ViewModPageBinding.inflate(LayoutInflater.from(context), host, false)
    private val api = ModApi.of(project.platform)

    /** Versão do Minecraft escolhida no filtro; `null` = todas. */
    private var mc: String? = if (kind == ModKind.MODPACK) null else instanceMc
    private var loader = if (kind == ModKind.MOD) initialLoader else ModLoaderFilter.ANY
    private var stableOnly = false
    private var versions: List<String> = emptyList()
    private var images: List<ModImage> = emptyList()
    private var filesRequest = 0
    private var installing = false
    var isOpen = false
        private set

    /** Mostra a página na aba [startTab] (0 = Sobre, 1 = Versões, 2 = Imagens). */
    fun show(startTab: Int) {
        host.removeAllViews()
        host.addView(b.root)
        host.visibility = View.VISIBLE
        isOpen = true

        b.pageBack.setOnClickListener { close() }
        b.pageTitle.text = project.title
        b.pageMeta.text = listOfNotNull(
            project.author.takeIf { it.isNotBlank() }?.let { AppStrings.get(R.string.bl_por_2, it) },
            AppStrings.get(R.string.bl_mod_downloads, formatCount(project.downloads)),
            project.platform.displayName
        ).joinToString(" · ")
        b.pageSummary.text = project.description
        b.pageSummary.visibility = if (project.description.isBlank()) View.GONE else View.VISIBLE
        Glide.with(b.pageIcon).load(project.iconUrl)
            .placeholder(R.drawable.ic_profile_mods).error(R.drawable.ic_profile_mods).into(b.pageIcon)

        listOf(AppStrings.get(R.string.bl_sobre), AppStrings.get(R.string.bl_mod_aba_versoes), AppStrings.get(R.string.bl_imagens))
            .forEach { b.pageTabs.addTab(b.pageTabs.newTab().setText(it)) }
        b.pageTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        b.pageTabs.getTabAt(startTab)?.select()
        showTab(startTab)

        // Sobre
        b.pageBody.movementMethod = LinkMovementMethod.getInstance()
        b.pageBody.text = AppStrings.get(R.string.bl_carregando_descricao)
        b.pageInfo.visibility = View.GONE

        // Versões
        val files = b.pageFiles
        files.filesTitle.visibility = View.GONE
        files.filesList.layoutManager = LinearLayoutManager(context)
        // No diálogo antigo a lista tinha altura fixa; aqui ocupa o espaço que sobra
        files.filesList.layoutParams = (files.filesList.layoutParams as ViewGroup.MarginLayoutParams).apply { height = 0 }
        (files.filesList.layoutParams as? android.widget.LinearLayout.LayoutParams)?.weight = 1f
        files.root.setPadding(0, files.root.paddingTop / 2, 0, 0)
        b.pageMcVersion.setOnClickListener { pickVersion() }
        b.pageLoader.setOnClickListener { pickLoader() }
        b.pageChannel.setOnClickListener { pickChannel() }
        b.pageLoader.visibility = if (kind == ModKind.MOD) View.VISIBLE else View.GONE
        updateFilterLabels()
        files.filesStatus.text = AppStrings.get(R.string.bl_procurando_arquivos)

        // Imagens
        b.pageImagesList.layoutManager = GridLayoutManager(context, 3)
        b.pageImagesStatus.text = AppStrings.get(R.string.bl_carregando_imagens)

        loadDetails()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        filesRequest++
        host.visibility = View.GONE
        host.removeAllViews()
        callbacks.onClosed()
    }

    private fun showTab(position: Int) {
        b.pageAbout.visibility = if (position == 0) View.VISIBLE else View.GONE
        b.pageVersions.visibility = if (position == 1) View.VISIBLE else View.GONE
        b.pageImages.visibility = if (position == 2) View.VISIBLE else View.GONE
    }

    // ---- Sobre ----

    private fun loadDetails() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.details(project) } }
            if (!isOpen) return@launch
            result.onSuccess { details ->
                showDetails(details)
                versions = details.gameVersions
                if (kind != ModKind.MODPACK) {
                    // A versão da instância, ou a da mesma linha (instância 1.12.2, projeto marcado como "1.12").
                    // Se o projeto não lista versões, filtra pela da instância mesmo.
                    mc = if (versions.isEmpty()) instanceMc else bestMatchingVersion(instanceMc, versions)
                }
            }.onFailure { e ->
                b.pageBody.text = e.message ?: AppStrings.get(R.string.bl_erro_ao_buscar)
                b.pageImagesStatus.text = AppStrings.get(R.string.bl_nao_foi_possivel_carregar_as_imagens)
            }
            updateFilterLabels()
            loadFiles()
        }
    }

    private fun showDetails(details: ModDetails) {
        val info = ArrayList<String>()
        if (details.categories.isNotEmpty()) info += AppStrings.get(R.string.bl_mod_categorias, details.categories.joinToString(", "))
        formatDate(details.updated)?.let { info += AppStrings.get(R.string.bl_mod_atualizado, it) }
        if (details.gameVersions.isNotEmpty()) info += AppStrings.get(R.string.bl_mod_versoes_suportadas, summarizeVersions(details.gameVersions))
        b.pageInfo.text = info.joinToString("\n")
        b.pageInfo.visibility = if (info.isEmpty()) View.GONE else View.VISIBLE

        val body = renderHtml(details.bodyHtml)
        b.pageBody.text = if (body.isBlank()) project.description.ifBlank { AppStrings.get(R.string.bl_mod_sem_descricao) } else body

        images = details.images
        if (images.isEmpty()) {
            b.pageImagesStatus.text = AppStrings.get(R.string.bl_este_projeto_nao_tem_imagens)
        } else {
            b.pageImagesStatus.visibility = View.GONE
            b.pageImagesList.adapter = GridImageAdapter(images) { index -> callbacks.openImage(images, index) }
        }
    }

    /** HTML da descrição → texto com formatação e links. Imagens e vídeos embutidos ficam de fora (a galeria mostra). */
    private fun renderHtml(html: String): CharSequence {
        if (html.isBlank()) return ""
        val cleaned = html
            .replace(Regex("(?is)<img[^>]*>"), "")
            .replace(Regex("(?is)<iframe.*?</iframe>"), "")
            .replace(Regex("(?is)<(script|style).*?</\\1>"), "")
        return HtmlCompat.fromHtml(cleaned, HtmlCompat.FROM_HTML_MODE_COMPACT).trim()
    }

    /** "26.3 … 1.12.2 (14 versões)": a lista inteira ficaria enorme em projetos antigos. */
    private fun summarizeVersions(list: List<String>): String = when {
        list.size <= 6 -> list.joinToString(", ")
        else -> AppStrings.get(R.string.bl_mod_versoes_intervalo, list.first(), list.last(), list.size)
    }

    private fun formatDate(iso: String): String? {
        if (iso.length < 10) return null
        val (y, m, d) = iso.substring(0, 10).split('-').takeIf { it.size == 3 } ?: return null
        return "$d/$m/$y"
    }

    // ---- Versões ----

    private fun updateFilterLabels() {
        b.pageMcVersion.text = AppStrings.get(R.string.bl_mod_filtro_minecraft, mc ?: AppStrings.get(R.string.bl_todas))
        b.pageLoader.text = "Loader: ${loader.displayName}"
        b.pageChannel.text = AppStrings.get(if (stableOnly) R.string.bl_mod_so_estaveis else R.string.bl_mod_todos_canais)
        val files = b.pageFiles
        files.filesSubtitle.text = when {
            kind == ModKind.MODPACK -> AppStrings.get(R.string.bl_cria_uma_instancia_nova_com_este)
            instanceName == null -> AppStrings.get(R.string.bl_escolha_uma_instancia_para_instalar)
            else -> AppStrings.get(
                R.string.bl_para_a_instancia, instanceName, instanceMc?.let { " · $it" }.orEmpty(),
                if (kind == ModKind.MOD && loader != ModLoaderFilter.ANY) " (${loader.displayName})" else ""
            )
        }
    }

    private fun pickVersion() {
        val entries = ArrayList<String?>()
        entries += null
        // A versão da instância no topo, mesmo que o projeto não a liste
        if (instanceMc != null && instanceMc !in versions && kind != ModKind.MODPACK) entries += instanceMc
        entries += versions
        popup(b.pageMcVersion, entries.map { version ->
            when (version) {
                null -> AppStrings.get(R.string.bl_mod_todas_as_versoes)
                instanceMc -> AppStrings.get(R.string.bl_mod_versao_da_instancia, version)
                else -> version
            }
        }) { index ->
            mc = entries[index]
            updateFilterLabels()
            loadFiles()
        }
    }

    private fun pickLoader() {
        popup(b.pageLoader, ModLoaderFilter.entries.map { it.displayName }) { index ->
            loader = ModLoaderFilter.entries[index]
            updateFilterLabels()
            loadFiles()
        }
    }

    private fun pickChannel() {
        popup(b.pageChannel, listOf(AppStrings.get(R.string.bl_mod_todos_canais), AppStrings.get(R.string.bl_mod_so_estaveis))) { index ->
            stableOnly = index == 1
            updateFilterLabels()
            loadFiles()
        }
    }

    private fun popup(anchor: View, entries: List<String>, onPick: (Int) -> Unit) {
        PopupMenu(context, anchor).apply {
            entries.forEachIndexed { index, name -> menu.add(0, index, index, name) }
            setOnMenuItemClickListener { onPick(it.itemId); true }
        }.show()
    }

    private fun loadFiles() {
        if (!isOpen) return
        val files = b.pageFiles
        val id = ++filesRequest
        files.filesStatus.visibility = View.VISIBLE
        files.filesStatus.text = AppStrings.get(R.string.bl_procurando_arquivos)
        files.filesList.visibility = View.GONE
        val version = mc
        val fileLoader = if (kind == ModKind.MOD) loader else ModLoaderFilter.ANY
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.files(project, kind, version, fileLoader) } }
            if (!isOpen || id != filesRequest) return@launch
            result.onSuccess { all ->
                val list = if (stableOnly) all.filter { it.channel == "release" } else all
                if (list.isEmpty()) {
                    files.filesStatus.text = AppStrings.get(
                        R.string.bl_mod_nenhum_arquivo_para,
                        version ?: AppStrings.get(R.string.bl_todas),
                        if (fileLoader != ModLoaderFilter.ANY) " (${fileLoader.displayName})" else ""
                    )
                    return@onSuccess
                }
                files.filesStatus.visibility = View.GONE
                files.filesList.visibility = View.VISIBLE
                files.filesList.alpha = 1f
                files.filesList.adapter = ModFileAdapter(list, version, ::showChangelog) { file ->
                    if (installing) return@ModFileAdapter
                    installing = true
                    callbacks.install(files, file, version ?: instanceMc, fileLoader) { installing = false }
                }
            }.onFailure { e ->
                files.filesStatus.text = e.message ?: AppStrings.get(R.string.bl_erro_ao_buscar_arquivos)
            }
        }
    }

    /** O que mudou em [file], nas palavras do autor. Abre na hora e o texto entra quando a plataforma responder. */
    private fun showChangelog(file: ModFile) {
        val dialog = AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_mod_novidades_titulo, file.name))
            .setMessage(AppStrings.get(R.string.bl_mod_novidades_carregando))
            .setPositiveButton(AppStrings.get(R.string.bl_fechar), null)
            .show()
        val message = dialog.findViewById<TextView>(android.R.id.message)
        message?.movementMethod = LinkMovementMethod.getInstance()
        scope.launch {
            // A conversão do HTML fica fora da tela: há novidades com o histórico inteiro do mod
            val result = withContext(Dispatchers.IO) { runCatching { renderHtml(api.changelog(project, file)) } }
            if (!isOpen || !dialog.isShowing) return@launch
            message?.text = result.fold(
                onSuccess = { it.ifBlank { AppStrings.get(R.string.bl_mod_novidades_vazio) } },
                onFailure = { it.message ?: AppStrings.get(R.string.bl_erro_ao_buscar) }
            )
        }
    }

    /** Grade de imagens da aba "Imagens". */
    private class GridImageAdapter(
        private val images: List<ModImage>,
        private val onSelect: (Int) -> Unit
    ) : RecyclerView.Adapter<GridImageAdapter.Holder>() {
        override fun getItemCount() = images.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val density = parent.resources.displayMetrics.density
            val image = ImageView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (110 * density).toInt()).apply {
                    val margin = (3 * density).toInt()
                    setMargins(margin, margin, margin, margin)
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
            }
            return Holder(image)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            Glide.with(holder.image).load(images[position].url).override(480).centerCrop().into(holder.image)
            holder.image.setOnClickListener { onSelect(position) }
        }

        class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)
    }
}
