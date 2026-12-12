package com.matheustgp.brasillauncher.mods.ui

import com.matheustgp.brasillauncher.utils.AppStrings
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.modpack.ModpackInstaller
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.mods.ModApi
import com.matheustgp.brasillauncher.mods.ModApiException
import com.matheustgp.brasillauncher.mods.ModCategory
import com.matheustgp.brasillauncher.mods.ModFile
import com.matheustgp.brasillauncher.mods.ModImage
import com.matheustgp.brasillauncher.mods.ModInstaller
import com.matheustgp.brasillauncher.mods.ModKind
import com.matheustgp.brasillauncher.mods.ModLoaderFilter
import com.matheustgp.brasillauncher.mods.ModPlatform
import com.matheustgp.brasillauncher.mods.ModProject
import com.matheustgp.brasillauncher.mods.ModQuery
import com.matheustgp.brasillauncher.mods.ResolvedDependency
import com.matheustgp.brasillauncher.mods.ModSort
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogModFilesBinding
import com.matheustgp.brasillauncher.databinding.DialogModImageViewerBinding
import com.matheustgp.brasillauncher.databinding.FragmentBrasilModsBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Instalação de mods, texturas e shaders (Modrinth e CurseForge) na pasta da instância escolhida.
 * Os filtros de versão do Minecraft e de loader vêm da própria instância.
 */
class ModsFragment : Fragment(R.layout.fragment_brasil_mods) {
    private var _binding: FragmentBrasilModsBinding? = null
    private val binding get() = requireNotNull(_binding)

    private var scope: CoroutineScope? = null
    private var searchJob: Job? = null

    private var platform = ModPlatform.MODRINTH
    private var kind = ModKind.MOD
    private var instance: Version? = null
    private var loader = ModLoaderFilter.ANY
    private var sort = ModSort.DOWNLOADS
    private var text = ""
    /** Categoria escolhida nos chips (null = todas). Volta a null ao trocar de plataforma ou tipo. */
    private var category: ModCategory? = null
    private var categoriesRequest = 0

    private var page = 0
    private var loading = false
    private var endReached = false
    private var requestId = 0

    private val adapter = ModProjectAdapter(
        onSelect = { project -> openPage(project, 0) },
        onInstall = { project -> openPage(project, 1) },
        onEndReached = { loadNextPage() }
    )

    /** Página do projeto aberta por cima da lista (null = fechada). O "voltar" do Android fecha a página. */
    private var modPage: ModPage? = null
    private val pageBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { modPage?.close() }
    }

    /** Seletor de arquivo para importar um modpack (.mrpack do Modrinth ou .zip do CurseForge) do aparelho. */
    private val modpackPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importModpackFile(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentBrasilModsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, pageBack)

        binding.modsList.layoutManager = LinearLayoutManager(requireContext())
        binding.modsList.adapter = adapter

        ModPlatform.entries.forEach { binding.modsPlatformTab.addTab(binding.modsPlatformTab.newTab().setText(it.displayName)) }
        ModKind.entries.forEach { binding.modsKindTab.addTab(binding.modsKindTab.newTab().setText(it.displayName)) }
        binding.modsPlatformTab.addOnTabSelectedListener(tabListener { platform = ModPlatform.entries[it]; loadCategories(); restart() })
        binding.modsKindTab.addOnTabSelectedListener(tabListener {
            kind = ModKind.entries[it]
            updateFilterLabels()
            loadCategories()
            restart()
        })

        binding.modsInstance.setOnClickListener {
            if (kind == ModKind.MODPACK) modpackPicker.launch(arrayOf("*/*")) else pickInstance()
        }
        binding.modsLoader.setOnClickListener {
            popup(binding.modsLoader, ModLoaderFilter.entries.map { it.displayName }) { loader = ModLoaderFilter.entries[it]; updateFilterLabels(); restart() }
        }
        binding.modsSort.setOnClickListener {
            popup(binding.modsSort, ModSort.entries.map { it.displayName }) { sort = ModSort.entries[it]; updateFilterLabels(); restart() }
        }
        binding.modsSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { text = binding.modsSearch.text.toString().trim(); restart(); true } else false
        }
        binding.modsSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val value = s?.toString()?.trim().orEmpty()
                if (value == text) return
                searchJob?.cancel()
                searchJob = scope?.launch { delay(450); text = value; restart() }
            }
        })

        instance = VersionsManager.getCurrentVersion() ?: VersionsManager.getVersions().firstOrNull()
        applyInstanceLoader()
        updateFilterLabels()
        loadCategories()
        restart()
    }

    /**
     * Busca as categorias da plataforma/tipo atuais e monta os chips ("Todas" + uma por categoria). Se a plataforma não
     * responder (sem rede, CurseForge sem chave), a fileira some e a busca continua sem esse filtro.
     */
    private fun loadCategories() {
        val b = _binding ?: return
        val id = ++categoriesRequest
        category = null
        b.modsCategories.removeAllViews()
        b.modsCategoriesScroll.visibility = View.GONE
        val api = ModApi.of(platform)
        val currentKind = kind
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.categories(currentKind) } }
            if (id != categoriesRequest || _binding == null) return@launch
            result.onSuccess { showCategories(it) }
                .onFailure { Logging.e(TAG, "Categorias indisponíveis (${platform.displayName}, $currentKind)", it) }
        }
    }

    private fun showCategories(list: List<ModCategory>) {
        val b = _binding ?: return
        b.modsCategories.removeAllViews()
        if (list.isEmpty()) return
        val all = listOf<ModCategory?>(null) + list
        all.forEach { item ->
            val chip = android.widget.TextView(requireContext()).apply {
                text = item?.label ?: getString(R.string.bl_mod_categoria_todas)
                gravity = android.view.Gravity.CENTER
                maxLines = 1
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen._9ssp))
                val padH = resources.getDimensionPixelSize(R.dimen._10sdp)
                setPadding(padH, 0, padH, 0)
                tag = item
                setOnClickListener {
                    if (category == item) return@setOnClickListener
                    category = item
                    styleCategoryChips()
                    restart()
                }
            }
            val params = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, resources.getDimensionPixelSize(R.dimen._24sdp)
            ).apply { marginEnd = resources.getDimensionPixelSize(R.dimen._6sdp) }
            b.modsCategories.addView(chip, params)
        }
        styleCategoryChips()
        b.modsCategoriesScroll.scrollTo(0, 0)
        b.modsCategoriesScroll.visibility = View.VISIBLE
    }

    /** Chip escolhido com a cor de destaque, os outros neutros. */
    private fun styleCategoryChips() {
        val b = _binding ?: return
        for (i in 0 until b.modsCategories.childCount) {
            val chip = b.modsCategories.getChildAt(i) as android.widget.TextView
            val selected = chip.tag == category
            chip.setBackgroundResource(if (selected) R.drawable.bg_button_accent else R.drawable.bg_button_neutral)
            if (selected) chip.setTextColor(android.graphics.Color.WHITE)
            else chip.setTextColor(androidx.core.content.ContextCompat.getColorStateList(requireContext(), R.color.primary_text))
            chip.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun tabListener(onSelect: (Int) -> Unit) = object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab) = onSelect(tab.position)
        override fun onTabUnselected(tab: TabLayout.Tab) {}
        override fun onTabReselected(tab: TabLayout.Tab) {}
    }

    private fun popup(anchor: View, entries: List<String>, onPick: (Int) -> Unit) {
        PopupMenu(requireContext(), anchor).apply {
            entries.forEachIndexed { index, name -> menu.add(0, index, index, name) }
            setOnMenuItemClickListener { onPick(it.itemId); true }
        }.show()
    }

    private fun pickInstance() {
        val versions = VersionsManager.getVersions()
        if (versions.isEmpty()) {
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_nenhuma_versao_instalada), Toast.LENGTH_SHORT).show()
            return
        }
        popup(binding.modsInstance, versions.map { it.getVersionName() }) {
            instance = versions[it]
            applyInstanceLoader()
            updateFilterLabels()
            restart()
        }
    }

    /** O loader da instância (Fabric, Forge...) vira o filtro de loader; instância sem loader = qualquer. */
    private fun applyInstanceLoader() {
        loader = instance?.getVersionInfo()?.loaderInfo
            ?.map { ModLoaderFilter.fromName(it.name) }
            ?.firstOrNull { it != ModLoaderFilter.ANY }
            ?: ModLoaderFilter.ANY
    }

    private fun mcVersion(): String? = instance?.getVersionInfo()?.minecraftVersion?.takeIf { it.isNotBlank() }

    private fun updateFilterLabels() {
        val version = instance
        binding.modsInstance.text = if (kind == ModKind.MODPACK) AppStrings.get(R.string.bl_importar_modpack_ou_multimc)
        else if (version == null) AppStrings.get(R.string.bl_instancia_nenhuma)
        else AppStrings.get(R.string.bl_instancia, version.getVersionName())
        binding.modsLoader.text = "Loader: ${loader.displayName}"
        binding.modsLoader.visibility = if (kind == ModKind.MOD) View.VISIBLE else View.GONE
        binding.modsSort.text = sort.displayName
    }

    private fun setStatus(message: String?, error: Boolean = false) {
        binding.modsError.visibility = if (error) View.VISIBLE else View.GONE
        binding.modsStatus.text = message.orEmpty()
        binding.modsStatus.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun restart() {
        if (_binding == null) return
        requestId++
        page = 0
        endReached = false
        loading = false
        adapter.replace(emptyList())
        loadNextPage()
    }

    private fun loadNextPage() {
        if (_binding == null || loading || endReached) return
        loading = true
        val id = requestId
        // Modpack traz a própria versão e loader: nada de filtrar pela instância escolhida
        val modpack = kind == ModKind.MODPACK
        val query = ModQuery(text, kind, if (modpack) null else mcVersion(), if (modpack) ModLoaderFilter.ANY else loader, sort, page, category)
        val api = ModApi.of(platform)
        if (page == 0) setStatus(AppStrings.get(R.string.bl_buscando_em, platform.displayName))
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.search(query) } }
            if (id != requestId || _binding == null) return@launch
            loading = false
            result.onSuccess { list ->
                if (list.size < ModApi.PAGE_SIZE) endReached = true
                if (page == 0) adapter.replace(list) else adapter.append(list)
                page++
                setStatus(if (adapter.itemCount == 0) AppStrings.get(R.string.bl_nada_encontrado) else null)
            }.onFailure { e ->
                Logging.e(TAG, "Busca falhou (${platform.displayName}, ${query.kind}, mc=${query.mcVersion}, loader=${query.loader}, categoria=${query.category?.slug})", e)
                endReached = true
                if (page == 0) setStatus(null, error = true)
                else Toast.makeText(requireContext(), e.message ?: AppStrings.get(R.string.bl_erro_ao_buscar), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---- Página do projeto (Sobre / Versões / Imagens) ----

    /** Abre a página de [project] na aba [tab] (0 = Sobre, 1 = Versões, 2 = Imagens). */
    private fun openPage(project: ModProject, tab: Int) {
        val currentScope = scope ?: return
        modPage?.close()
        val version = instance
        val page = ModPage(
            host = binding.modsPageHost,
            scope = currentScope,
            project = project,
            kind = kind,
            instanceName = version?.getVersionName(),
            instanceMc = mcVersion(),
            initialLoader = loader,
            callbacks = object : ModPage.Callbacks {
                override fun install(
                    files: DialogModFilesBinding, file: ModFile, mcVersion: String?,
                    loader: ModLoaderFilter, onDone: () -> Unit
                ) {
                    val close = { modPage?.close(); Unit }
                    if (kind == ModKind.MODPACK) {
                        installModpack(close, files, file, onDone)
                        return
                    }
                    if (version == null) {
                        Toast.makeText(requireContext(), AppStrings.get(R.string.bl_escolha_uma_instancia_para_instalar), Toast.LENGTH_SHORT).show()
                        onDone()
                        return
                    }
                    confirmLoader(version, file, onCancel = onDone) {
                        install(close, files, version, file, ModApi.of(project.platform), mcVersion, loader, onDone)
                    }
                }

                override fun openImage(images: List<ModImage>, index: Int) = openImageViewer(images, index)

                override fun onClosed() {
                    modPage = null
                    pageBack.isEnabled = false
                }
            }
        )
        modPage = page
        pageBack.isEnabled = true
        page.show(tab)
    }

    /** Visualizador em tela cheia: desliza entre as imagens, pinça/toque duplo para o zoom. */
    private fun openImageViewer(images: List<ModImage>, start: Int) {
        val viewer = DialogModImageViewerBinding.inflate(layoutInflater)
        val dialog = android.app.Dialog(requireContext(), android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(viewer.root)
        viewer.viewerPager.adapter = ModImagePagerAdapter(images)
        fun updateInfo(position: Int) {
            viewer.viewerCaption.text = images[position].title
            viewer.viewerCaption.visibility = if (images[position].title.isBlank()) View.GONE else View.VISIBLE
            viewer.viewerCounter.text = "${position + 1} / ${images.size}"
        }
        viewer.viewerPager.registerOnPageChangeCallback(object : androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = updateInfo(position)
        })
        viewer.viewerPager.setCurrentItem(start, false)
        updateInfo(start)
        viewer.viewerClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /**
     * Mod de Fabric/Forge/... numa instância sem esse loader (ex.: a 1.20.1 pura) nunca carrega, e o jogador só via
     * "o mod não funciona". Antes de baixar, avisa qual loader falta; dá para instalar mesmo assim.
     */
    private fun confirmLoader(version: Version, file: ModFile, onCancel: () -> Unit, proceed: () -> Unit) {
        if (kind != ModKind.MOD) return proceed()
        val instanceLoaders = version.getVersionInfo()?.loaderInfo
            ?.map { ModLoaderFilter.fromName(it.name) }?.filter { it != ModLoaderFilter.ANY }.orEmpty()
        val fileLoaders = file.loaders.map { ModLoaderFilter.fromName(it) }.filter { it != ModLoaderFilter.ANY }
        // Quilt carrega mods de Fabric
        val compatible = fileLoaders.isEmpty() || fileLoaders.any { it in instanceLoaders } ||
            (ModLoaderFilter.QUILT in instanceLoaders && ModLoaderFilter.FABRIC in fileLoaders)
        if (compatible) return proceed()
        val needed = fileLoaders.distinct().joinToString(" / ") { it.displayName }
        val has = instanceLoaders.joinToString(" / ") { it.displayName }.ifEmpty { AppStrings.get(R.string.bl_mod_sem_loader) }
        Logging.i(TAG, "Mod ${file.fileName} pede $needed; instância ${version.getVersionName()} tem $has")
        AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_mod_loader_incompativel_titulo))
            .setMessage(AppStrings.get(R.string.bl_mod_loader_incompativel_msg, file.name, needed, version.getVersionName(), has))
            .setPositiveButton(AppStrings.get(R.string.bl_mod_instalar_mesmo_assim)) { _, _ -> proceed() }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar)) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .show()
    }

    /**
     * Instala [file]. Para mods, antes confere se ele exige outros mods e, se faltar algum, pergunta se pode
     * baixá-los também (a pergunta lista tudo o que seria baixado).
     */
    private fun install(
        close: () -> Unit, dialogBinding: DialogModFilesBinding, version: Version,
        file: ModFile, api: ModApi, mc: String?, currentLoader: ModLoaderFilter, onDone: () -> Unit
    ) {
        dialogBinding.filesList.alpha = 0.4f
        dialogBinding.filesProgress.visibility = View.VISIBLE
        dialogBinding.filesProgress.isIndeterminate = true
        dialogBinding.filesStatus.visibility = View.VISIBLE

        if (kind != ModKind.MOD || file.dependencies.isEmpty()) {
            downloadAll(close, dialogBinding, version, listOf(file), onDone)
            return
        }

        dialogBinding.filesStatus.text = AppStrings.get(R.string.bl_verificando_dependencias)
        scope?.launch {
            val missing = withContext(Dispatchers.IO) {
                runCatching { collectMissingDependencies(api, file, version, mc, currentLoader) }.getOrDefault(emptyList())
            }
            if (_binding == null) return@launch
            if (missing.isEmpty()) {
                downloadAll(close, dialogBinding, version, listOf(file), onDone)
                return@launch
            }

            val names = missing.joinToString("\n") { "• ${it.title}  (${it.file.fileName})" }
            AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
                .setTitle(AppStrings.get(R.string.bl_este_mod_precisa_de_outros_mods))
                .setMessage(AppStrings.get(R.string.bl_so_funciona_com_baixar_tambem, file.name, names))
                .setPositiveButton(AppStrings.get(R.string.bl_baixar_tudo)) { _, _ ->
                    downloadAll(close, dialogBinding, version, missing.map { it.file } + file, onDone)
                }
                .setNeutralButton(AppStrings.get(R.string.bl_so_o_mod)) { _, _ ->
                    downloadAll(close, dialogBinding, version, listOf(file), onDone)
                }
                .setNegativeButton(AppStrings.get(R.string.bl_cancelar)) { _, _ ->
                    dialogBinding.filesProgress.visibility = View.GONE
                    dialogBinding.filesStatus.visibility = View.GONE
                    dialogBinding.filesList.alpha = 1f
                    onDone()
                }
                .setOnCancelListener {
                    dialogBinding.filesProgress.visibility = View.GONE
                    dialogBinding.filesStatus.visibility = View.GONE
                    dialogBinding.filesList.alpha = 1f
                    onDone()
                }
                .show()
        }
    }

    /**
     * Dependências obrigatórias (e as delas, até 2 níveis) que ainda não estão na pasta de mods da instância.
     * Bloqueante: rode fora da thread principal.
     */
    private fun collectMissingDependencies(
        api: ModApi, file: ModFile, version: Version, mc: String?, loader: ModLoaderFilter
    ): List<ResolvedDependency> {
        val modsDir = ModInstaller.targetDir(version, ModKind.MOD)
        val found = LinkedHashMap<String, ResolvedDependency>()
        var level = listOf(file)
        repeat(2) {
            val next = ArrayList<ModFile>()
            level.forEach { current ->
                api.dependencies(current, mc, loader).forEach { dep ->
                    val key = dep.file.id
                    val installed = java.io.File(modsDir, java.io.File(dep.file.fileName).name).exists()
                    if (!installed && dep.file.id != file.id && key !in found) {
                        found[key] = dep
                        next += dep.file
                    }
                }
            }
            level = next
        }
        return found.values.toList()
    }

    /** Baixa os [files] em sequência para a pasta de mods (dependências primeiro) mostrando o andamento. */
    private fun downloadAll(
        close: () -> Unit, dialogBinding: DialogModFilesBinding, version: Version,
        files: List<ModFile>, onDone: () -> Unit
    ) {
        scope?.launch {
            val saved = ArrayList<String>()
            var failure: Throwable? = null
            for ((index, file) in files.withIndex()) {
                dialogBinding.filesStatus.text =
                    AppStrings.get(R.string.bl_baixando, file.fileName) + if (files.size > 1) "  (${index + 1}/${files.size})" else ""
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        ModInstaller.install(version, kind, file) { percent ->
                            dialogBinding.filesProgress.post {
                                dialogBinding.filesProgress.isIndeterminate = percent < 0
                                if (percent >= 0) dialogBinding.filesProgress.progress = percent
                            }
                        }
                    }
                }
                result.onSuccess { saved += it.name }.onFailure {
                    Logging.e(TAG, "Download falhou: ${file.downloadUrl}", it)
                    failure = it
                }
                if (failure != null) break
            }
            onDone()
            val context = context ?: return@launch
            val error = failure
            if (error == null) {
                val text = if (saved.size == 1) AppStrings.get(R.string.bl_instalado_em, kind.folder, saved[0])
                else AppStrings.get(R.string.bl_arquivos_instalados_em_o_mod_e, saved.size, kind.folder)
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                close()
            } else {
                dialogBinding.filesProgress.visibility = View.GONE
                dialogBinding.filesList.alpha = 1f
                val done = if (saved.isNotEmpty()) AppStrings.get(R.string.bl_ja_instalados, saved.joinToString()) else ""
                dialogBinding.filesStatus.text =
                    ((error as? ModApiException)?.message ?: AppStrings.get(R.string.bl_falha_ao_baixar_2, error.message)) + done
            }
        }
    }

    // ---- Modpacks ----

    /** Baixa o arquivo do modpack escolhido e entrega ao [ModpackInstaller], que cria a instância. */
    private fun installModpack(close: () -> Unit, dialogBinding: DialogModFilesBinding, file: ModFile, onDone: () -> Unit) {
        dialogBinding.filesList.alpha = 0.4f
        dialogBinding.filesProgress.visibility = View.VISIBLE
        dialogBinding.filesProgress.isIndeterminate = true
        dialogBinding.filesStatus.visibility = View.VISIBLE
        dialogBinding.filesStatus.text = AppStrings.get(R.string.bl_baixando, file.fileName)
        val activity = requireActivity()
        scope?.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cache = File(activity.cacheDir, "modpack-${System.currentTimeMillis()}.zip")
                    ModInstaller.download(file, cache) { percent ->
                        dialogBinding.filesProgress.post {
                            dialogBinding.filesProgress.isIndeterminate = percent < 0
                            if (percent >= 0) dialogBinding.filesProgress.progress = percent
                        }
                    }
                    cache
                }
            }
            onDone()
            if (context == null) return@launch
            result.onSuccess { archive ->
                close()
                startModpackInstall(activity, archive)
            }.onFailure { e ->
                dialogBinding.filesProgress.visibility = View.GONE
                dialogBinding.filesList.alpha = 1f
                dialogBinding.filesStatus.text = (e as? ModApiException)?.message ?: AppStrings.get(R.string.bl_falha_ao_baixar_2, e.message)
            }
        }
    }

    /** Copia o arquivo escolhido no aparelho para o cache e instala. */
    private fun importModpackFile(uri: android.net.Uri) {
        val activity = requireActivity()
        Toast.makeText(activity, AppStrings.get(R.string.bl_lendo_o_modpack), Toast.LENGTH_SHORT).show()
        TaskExecutors.getDefault().execute {
            val copy = runCatching {
                val cache = File(activity.cacheDir, "modpack-${System.currentTimeMillis()}.zip")
                activity.contentResolver.openInputStream(uri)?.use { input -> cache.outputStream().use { input.copyTo(it) } }
                    ?: error(AppStrings.get(R.string.bl_nao_foi_possivel_abrir_o_arquivo))
                cache
            }
            TaskExecutors.runInUIThread {
                copy.onSuccess { startModpackInstall(activity, it) }
                    .onFailure { Toast.makeText(activity, AppStrings.get(R.string.bl_falha_ao_ler_o_arquivo, it.message), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun startModpackInstall(activity: android.app.Activity, archive: File) {
        ModpackInstaller.install(activity, archive) { archive.delete() }
    }

    private companion object {
        const val TAG = "ModsFragment"
    }

    override fun onDestroyView() {
        modPage = null
        searchJob?.cancel()
        scope?.cancel()
        scope = null
        super.onDestroyView()
        _binding = null
    }
}
