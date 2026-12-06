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

package com.matheustgp.brasillauncher.texturelab

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentTextureViewerBinding
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.textureviewer.pack.TextureCategory
import com.matheustgp.textureviewer.pack.TextureEntry
import java.io.File
import java.util.concurrent.Executors

/**
 * Tela "Texturas": abre um resource pack (arquivo ou instalado), mostra as texturas por categoria e, ao tocar numa, a imagem
 * em 2D e, para blocos e itens, o modelo 3D. A leitura do pack roda numa thread só (as prévias guardam cache e não são
 * thread-safe); as miniaturas são decodificadas em duas threads e só as visíveis na tela.
 */
class TextureViewerFragment : Fragment(R.layout.fragment_texture_viewer) {
    private var _binding: FragmentTextureViewerBinding? = null
    private val binding get() = _binding!!

    private val io = Executors.newSingleThreadExecutor()
    private val thumbExec = Executors.newFixedThreadPool(2)
    private val thumbCache = object : LruCache<String, Bitmap>(320) {}

    private var loaded: LoadedPack? = null
    private var entries: List<TextureEntry> = emptyList()
    private var group: Set<TextureCategory> = setOf(TextureCategory.BLOCK)
    private var query = ""
    private var installed: List<InstalledPack> = emptyList()
    private var jars: List<VersionJar> = emptyList()
    private var currentFile: File? = null
    private var currentName = ""
    private var generation = 0

    private val adapter = TextureAdapter(
        onThumb = { entry, view -> requestThumb(entry, view) },
        onClick = { entry -> loaded?.let { TextureDetailDialog.show(requireActivity(), it, entry, io) } }
    )

    private val pickPack = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importPicked(it) } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentTextureViewerBinding.bind(view)
        binding.texBack.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        binding.texGrid.layoutManager = GridLayoutManager(requireContext(), 5)
        binding.texGrid.adapter = adapter
        binding.texGrid.setHasFixedSize(true)
        binding.texBtnFile.setOnClickListener { pickPack.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }

        val groups = listOf(
            R.string.bl_tex_cat_blocks to setOf(TextureCategory.BLOCK),
            R.string.bl_tex_cat_items to setOf(TextureCategory.ITEM),
            R.string.bl_tex_cat_entities to setOf(TextureCategory.ENTITY),
            R.string.bl_tex_cat_gui to setOf(TextureCategory.GUI),
            R.string.bl_tex_cat_other to setOf(TextureCategory.ENVIRONMENT, TextureCategory.PARTICLE, TextureCategory.OTHER)
        )
        for ((label, set) in groups) binding.texTabs.addTab(binding.texTabs.newTab().setText(AppStrings.get(label)).setTag(set))
        binding.texTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            @Suppress("UNCHECKED_CAST")
            override fun onTabSelected(tab: TabLayout.Tab) { group = tab.tag as Set<TextureCategory>; showList() }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        binding.texSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); showList() }
        })

        io.execute {
            val packs = TextureLabSources.installedPacks()
            val versions = TextureLabSources.versionJars()
            view.post { if (_binding != null) fillSources(packs, versions) }
        }
    }

    /** 0 = sem jogo base; i > 0 = jars[i - 1]. */
    private var baseIndex = 0

    private fun fillSources(packs: List<InstalledPack>, versions: List<VersionJar>) {
        installed = packs
        jars = versions
        // Padrão: a versão mais nova instalada (o pack sozinho não traz os modelos do jogo)
        baseIndex = if (versions.isNotEmpty()) 1 else 0
        binding.texRowInstalled.setOnClickListener { pickInstalled() }
        binding.texRowBase.setOnClickListener { pickBase() }
        refreshRows()
    }

    /** A seta de cada linha, num tamanho de ícone (o vetor original é grande e ocupava a linha inteira). */
    private fun shrinkChevron(tv: TextView) {
        val d = androidx.core.content.ContextCompat.getDrawable(requireContext(), R.drawable.ic_spinner_arrow_right)?.mutate() ?: return
        val s = resources.getDimensionPixelSize(R.dimen._12sdp)
        d.setBounds(0, 0, s, s)
        d.setTint(tv.currentTextColor)
        tv.setCompoundDrawablesRelative(null, null, d, null)
    }

    private fun refreshRows() {
        if (_binding == null) return
        shrinkChevron(binding.texRowInstalled)
        shrinkChevron(binding.texRowBase)
        binding.texRowInstalled.text = currentName.ifEmpty { AppStrings.get(if (installed.isEmpty()) R.string.bl_tex_no_packs else R.string.bl_tex_installed_pick) }
        binding.texRowBase.text = jars.getOrNull(baseIndex - 1)?.name ?: AppStrings.get(R.string.bl_tex_base_none)
    }

    private fun pickInstalled() {
        if (installed.isEmpty()) return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.bl_tex_installed)
            .setItems(installed.map { it.name }.toTypedArray()) { _, i -> installed[i].let { openPack(it.name, it.file) } }
            .show()
    }

    private fun pickBase() {
        val names = listOf(AppStrings.get(R.string.bl_tex_base_none)) + jars.map { it.name }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.bl_tex_base_game)
            .setSingleChoiceItems(names.toTypedArray(), baseIndex) { dialog, i ->
                dialog.dismiss()
                if (i == baseIndex) return@setSingleChoiceItems
                baseIndex = i
                refreshRows()
                currentFile?.let { openPack(currentName, it) } // trocou a versão base: refaz as prévias
            }
            .show()
    }

    private fun baseJar(): File? = jars.getOrNull(baseIndex - 1)?.file

    // ---------------------------------------------------------------- abrir um pack
    private fun importPicked(uri: Uri) {
        showStatus(AppStrings.get(R.string.bl_tex_loading), progress = true)
        val ctx = requireContext().applicationContext
        io.execute {
            runCatching {
                var name = "resource pack"
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                }
                val dir = File(PathManager.DIR_CACHE, "texturelab").also { it.mkdirs() }
                val target = File(dir, "picked.zip")
                ctx.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                name.removeSuffix(".zip") to target
            }.onSuccess { (name, file) -> view?.post { if (_binding != null) openPack(name, file) } }
                .onFailure { view?.post { if (_binding != null) showStatus(AppStrings.get(R.string.bl_tex_error), progress = false) } }
        }
    }

    private fun openPack(name: String, file: File) {
        currentFile = file
        currentName = name
        showStatus(AppStrings.get(R.string.bl_tex_loading), progress = true)
        val gen = ++generation
        val base = baseJar()
        io.execute {
            val result = runCatching {
                val lp = LoadedPack.open(name, file, base)
                val list = lp.pack.namespaces().flatMap { lp.pack.textures(it) }
                if (list.isEmpty() && lp.pack.info.packFormat == null) { lp.close(); throw IllegalStateException("não é um resource pack") }
                val icon = lp.pack.icon()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                Triple(lp, list, icon) to lp.pack.resolution()
            }
            view?.post {
                if (_binding == null || gen != generation) { result.getOrNull()?.first?.first?.close(); return@post }
                result.onSuccess { (data, resolution) ->
                    val (lp, list, icon) = data
                    loaded?.let { old -> io.execute { old.close() } }
                    thumbCache.evictAll()
                    loaded = lp
                    entries = list
                    showHeader(lp, list.size, resolution, icon)
                    showList()
                }.onFailure {
                    loaded = null; entries = emptyList()
                    adapter.submit(emptyList())
                    showStatus(AppStrings.get(R.string.bl_tex_error), progress = false)
                }
            }
        }
    }

    private fun showHeader(lp: LoadedPack, count: Int, resolution: Int?, icon: Bitmap?) {
        val info = lp.pack.info
        binding.texSubtitle.text = lp.name
        refreshRows()
        binding.texPackTitle.text = lp.name
        binding.texPackTitle.visibility = View.VISIBLE
        binding.texPackDesc.text = info.description
        binding.texPackDesc.visibility = if (info.description.isEmpty()) View.GONE else View.VISIBLE
        binding.texPackInfo.text = AppStrings.get(R.string.bl_tex_info, count.toString(), resolution?.let { "${it}x" } ?: "?", info.packFormat?.toString() ?: "?")
        binding.texPackInfo.visibility = View.VISIBLE
        binding.texPackIcon.visibility = if (icon == null) View.GONE else View.VISIBLE
        if (icon != null) binding.texPackIcon.setImageBitmap(icon)
    }

    // ---------------------------------------------------------------- lista
    private fun showList() {
        if (_binding == null) return
        val list = entries.filter { it.category in group && (query.isEmpty() || it.id.path.contains(query, ignoreCase = true)) }
        adapter.submit(list)
        when {
            loaded == null -> showStatus(AppStrings.get(R.string.bl_tex_choose_hint), progress = false)
            list.isEmpty() -> showStatus(AppStrings.get(R.string.bl_tex_empty), progress = false)
            else -> { binding.texStatus.visibility = View.GONE; binding.texProgress.visibility = View.GONE }
        }
    }

    private fun showStatus(text: String, progress: Boolean) {
        binding.texStatus.text = text
        binding.texStatus.visibility = if (progress) View.GONE else View.VISIBLE
        binding.texProgress.visibility = if (progress) View.VISIBLE else View.GONE
    }

    private fun requestThumb(entry: TextureEntry, view: ImageView) {
        val key = entry.id.toString()
        thumbCache.get(key)?.let { view.setImageBitmap(it); return }
        view.setImageDrawable(null)
        view.tag = key
        val source = loaded?.source ?: return
        thumbExec.execute {
            val bmp = runCatching { PreviewScenes.thumbnail(source, entry, 96) }.getOrNull() ?: return@execute
            thumbCache.put(key, bmp)
            view.post { if (view.tag == key) view.setImageBitmap(bmp) }
        }
    }

    override fun onDestroyView() {
        generation++
        super.onDestroyView()
        _binding = null
    }

    override fun onDestroy() {
        super.onDestroy()
        thumbExec.shutdownNow()
        val old = loaded
        loaded = null
        io.execute { old?.close() }
        io.shutdown()
    }
}

/** Grade de miniaturas (as visões são criadas em código: uma imagem quadrada e o nome embaixo). */
private class TextureAdapter(
    private val onThumb: (TextureEntry, ImageView) -> Unit,
    private val onClick: (TextureEntry) -> Unit
) : RecyclerView.Adapter<TextureAdapter.Holder>() {
    private var items: List<TextureEntry> = emptyList()

    class Holder(root: View, val image: ImageView, val name: TextView) : RecyclerView.ViewHolder(root)

    fun submit(list: List<TextureEntry>) { items = list; notifyDataSetChanged() }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val ctx = parent.context
        val dp = ctx.resources.displayMetrics.density
        val image = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (84 * dp).toInt())
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
        }
        val name = TextView(ctx).apply {
            textSize = 9f; maxLines = 1; alpha = 0.8f; gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_selectable_card)
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            layoutParams = RecyclerView.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins((3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt())
            }
            addView(image); addView(name)
        }
        return Holder(root, image, name)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = items[position]
        holder.name.text = entry.id.path.substringAfterLast('/')
        onThumb(entry, holder.image)
        holder.itemView.setOnClickListener { onClick(entry) }
    }
}
