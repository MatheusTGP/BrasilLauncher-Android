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

import com.matheustgp.brasillauncher.utils.AppStrings
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.matheustgp.brasillauncher.controls.ControlsRepository
import com.matheustgp.brasillauncher.ui.navigateToTopLevel
import com.matheustgp.brasillauncher.versions.InstanceIcons
import com.matheustgp.brasillauncher.versions.OptionsFile
import com.matheustgp.brasillauncher.versions.QuickPlay
import com.matheustgp.brasillauncher.versions.ServersFile
import com.matheustgp.brasillauncher.versions.Worlds
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.modpack.JarModStack
import com.matheustgp.brasillauncher.utils.file.OpenFolder
import com.matheustgp.brasillauncher.databinding.FragmentVersionEditBinding
import com.matheustgp.brasillauncher.databinding.ItemVersionEditRowBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionConfig
import com.matheustgp.brasillauncher.feature.version.VersionConfig.IsolationType
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.feature.version.VersionIconUtils
import com.matheustgp.brasillauncher.game.OptionsModes
import com.matheustgp.brasillauncher.game.PerfLevel
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.game.optimizer.DeviceProfile
import com.matheustgp.brasillauncher.game.optimizer.DeviceTier
import com.matheustgp.brasillauncher.game.optimizer.InstanceOptimizer
import com.matheustgp.brasillauncher.plugins.driver.DriverPluginManager
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.shortcut.InstanceShortcuts
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import net.kdt.pojavlaunch.multirt.MultiRTUtils
import java.io.File

/**
 * Edição do perfil de uma instância (versão instalada): nome, descrição, ícone, Java, renderizador, arquivos...
 * Tudo vai para o [VersionConfig] da versão, que o lançamento do jogo já consulta.
 * As alterações só valem ao tocar em "Salvar".
 */
class VersionEditFragment : Fragment(R.layout.fragment_version_edit) {
    private var _binding: FragmentVersionEditBinding? = null
    private val binding get() = requireNotNull(_binding)

    private lateinit var version: Version
    private lateinit var config: VersionConfig
    private lateinit var backup: VersionConfig

    private var pendingIcon: File? = null
    private var pendingIconReset = false
    private var makeDefault = false
    private var currentSection = 0

    private val importIconLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importIcon)
    }

    private val sections: List<Pair<String, (ViewGroup) -> Unit>> by lazy {
        listOf(
            AppStrings.get(R.string.bl_geral) to ::buildGeneral,
            AppStrings.get(R.string.bl_modificacoes) to ::buildMods,
            AppStrings.get(R.string.bl_servidores) to ::buildServers,
            AppStrings.get(R.string.bl_mundos) to ::buildWorlds,
            "Options.txt" to ::buildOptions,
            AppStrings.get(R.string.bl_desempenho) to ::buildPerformance,
            AppStrings.get(R.string.bl_java_e_jvm) to ::buildJava,
            AppStrings.get(R.string.bl_renderizador) to ::buildRenderer,
            AppStrings.get(R.string.bl_arquivos) to ::buildFiles,
            AppStrings.get(R.string.bl_avancado) to ::buildAdvanced
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentVersionEditBinding.bind(view)
        val name = arguments?.getString(ARG_VERSION_NAME)
        val found = VersionsManager.getVersions().find { it.getVersionName() == name }
        if (found == null) {
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_versao_nao_encontrada), Toast.LENGTH_SHORT).show()
            findNavController().navigateUp()
            return
        }
        version = found
        config = found.getVersionConfig()
        backup = config.copy()
        InstanceIcons.ensureDefaults(requireContext())

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        binding.editBack.setOnClickListener { leave() }
        binding.editSave.setOnClickListener {
            save()
            findNavController().navigateUp()
        }
        binding.editPlay.setOnClickListener {
            makeDefault = true
            save()
            navigateToTopLevel(R.id.homeFragment)
        }

        bindHero()
        bindSectionTabs()
        showSection(0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // ---------- estrutura da tela ----------

    private fun bindHero() {
        binding.editHeroName.text = version.getVersionName()
        val chips = binding.editHeroChips
        chips.removeAllViews()
        val info = version.getVersionInfo()
        info?.minecraftVersion?.takeIf { it.isNotBlank() }?.let { chips.addView(chip(it)) }
        info?.loaderInfo?.forEach { chips.addView(chip(listOf(it.name, it.version).filter(String::isNotBlank).joinToString(" "))) }
        if (config.getDescription().isNotBlank()) chips.addView(chip(AppStrings.get(R.string.bl_perfil_personalizado)))
        refreshHeroIcon()
    }

    private fun chip(text: String) = TextView(requireContext()).apply {
        this.text = text
        textSize = 10f
        setBackgroundResource(R.drawable.bg_pill_accent)
        setTextColor(context.getColor(R.color.accent_primary))
        val h = resources.getDimensionPixelSize(R.dimen._8sdp)
        val v = resources.getDimensionPixelSize(R.dimen._2sdp)
        setPadding(h, v, h, v)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = resources.getDimensionPixelSize(R.dimen._4sdp) }
    }

    private fun refreshHeroIcon() {
        val icon = binding.editHeroIcon
        when {
            pendingIcon != null -> Glide.with(icon).load(pendingIcon).diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true).into(icon)
            pendingIconReset -> icon.setImageResource(R.drawable.ic_minecraft)
            else -> VersionIconUtils(version).start(icon)
        }
    }

    private fun bindSectionTabs() {
        val container = binding.editSections
        container.removeAllViews()
        sections.forEachIndexed { index, (title, _) ->
            container.addView(TextView(requireContext()).apply {
                text = title
                textSize = 12f
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_selectable_card)
                val pad = resources.getDimensionPixelSize(R.dimen._8sdp)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = resources.getDimensionPixelSize(R.dimen._3sdp) }
                setOnClickListener { showSection(index) }
            })
        }
    }

    private fun showSection(index: Int) {
        currentSection = index
        for (i in 0 until binding.editSections.childCount) {
            val tab = binding.editSections.getChildAt(i) as TextView
            tab.isSelected = i == index
            tab.setTypeface(null, if (i == index) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        sectionToken++ // cancela carregamentos/linhas pendentes da seção anterior
        binding.editContent.removeAllViews()
        binding.editListHost.removeAllViews()
        binding.editListHost.visibility = View.GONE
        binding.editScroll.visibility = View.VISIBLE
        sections[index].second(binding.editContent)
    }

    private var sectionToken = 0

    /** Lê arquivos fora da thread da UI e entrega o resultado só se a seção ainda for a mesma. */
    private fun <T> loadAsync(work: () -> T, done: (T) -> Unit) {
        val token = sectionToken
        Thread {
            val result = work()
            activity?.runOnUiThread { if (_binding != null && token == sectionToken) done(result) }
        }.start()
    }

    /** Cria as linhas aos poucos (uma leva por quadro) para a lista grande não travar o clique. */
    private fun <T> addBatched(items: List<T>, alive: () -> Boolean, batch: Int = 8, add: (T) -> Unit) {
        fun step(from: Int) {
            if (_binding == null || !alive()) return
            val to = minOf(from + batch, items.size)
            for (i in from until to) add(items[i])
            if (to < items.size) binding.editContent.post { step(to) }
        }
        step(0)
    }

    private fun leave() {
        val changed = config.checkDifferent(backup) || pendingIcon != null || pendingIconReset || makeDefault
        if (!changed) {
            findNavController().navigateUp()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle(AppStrings.get(R.string.bl_descartar_alteracoes))
            .setMessage(AppStrings.get(R.string.bl_ha_alteracoes_que_ainda_nao_foram))
            .setPositiveButton(AppStrings.get(R.string.bl_descartar)) { _, _ ->
                restoreConfig()
                findNavController().navigateUp()
            }
            .setNegativeButton(AppStrings.get(R.string.bl_continuar_editando), null)
            .show()
    }

    /** A [VersionConfig] é a mesma instância usada pela lista de versões: desfaz o que foi editado em memória. */
    private fun restoreConfig() {
        config.setIsolationType(backup.getIsolationType())
        config.setJavaDir(backup.getJavaDir())
        config.setJavaArgs(backup.getJavaArgs())
        config.setRenderer(backup.getRenderer())
        config.setDriver(backup.getDriver())
        config.setControl(backup.getControl())
        config.setCustomPath(backup.getCustomPath())
        config.setCustomInfo(backup.getCustomInfo())
        config.setDescription(backup.getDescription())
        config.setRamAllocation(backup.getRamAllocation())
    }

    private fun save() {
        config.save()
        backup = config.copy()
        when {
            pendingIcon != null -> runCatching { InstanceIcons.apply(version, pendingIcon!!) }
                .onFailure { Tools.showErrorRemote(it) }
            pendingIconReset -> InstanceIcons.reset(version)
        }
        pendingIcon = null
        pendingIconReset = false
        // Se já existe atalho desta instância, ele acompanha o ícone novo sem precisar tocar em Atualizar
        if (InstanceShortcuts.exists(requireContext(), version.getVersionName())) InstanceShortcuts.createOrUpdate(requireContext(), version)
        if (makeDefault) VersionsManager.selectCurrentVersion(version.getVersionName())
        makeDefault = false
        Toast.makeText(requireContext(), AppStrings.get(R.string.bl_perfil_salvo), Toast.LENGTH_SHORT).show()
    }

    // ---------- Geral ----------

    private fun buildGeneral(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_informacoes_basicas))
        choiceRow(parent, AppStrings.get(R.string.bl_nome_da_instalacao), AppStrings.get(R.string.bl_toque_para_renomear_a_pasta_da), version.getVersionName(), null) { _ ->
            VersionsManager.openRenameDialog(requireContext(), version) {
                view?.post { if (_binding != null) findNavController().navigateUp() }
            }
        }
        editRow(parent, AppStrings.get(R.string.bl_descricao_opcional), AppStrings.get(R.string.bl_uma_anotacao_sobre_esta_instalacao), config.getDescription()) {
            config.setDescription(it)
        }

        header(parent, AppStrings.get(R.string.bl_icone_da_instalacao))
        iconStrip(parent)

        header(parent, AppStrings.get(R.string.bl_tipo_de_instalacao))
        val info = version.getVersionInfo()
        val loader = info?.loaderInfo?.firstOrNull()
        // Forge + OptiFine aparecem os dois
        val loaderNames = info?.loaderInfo?.map { it.name }?.filter { it.isNotBlank() }?.joinToString(" + ")
        infoRow(parent, AppStrings.get(R.string.bl_carregador_de_mods), loaderNames?.takeIf { it.isNotBlank() } ?: AppStrings.get(R.string.bl_nenhum_vanilla))
        loader?.version?.takeIf { it.isNotBlank() }?.let { infoRow(parent, AppStrings.get(R.string.bl_versao_do_carregador), it) }
        infoRow(parent, AppStrings.get(R.string.bl_versao_do_minecraft), info?.minecraftVersion ?: AppStrings.get(R.string.bl_desconhecida))

        header(parent, AppStrings.get(R.string.bl_atalho_na_tela_inicial))
        shortcutRow(parent)

        header(parent, AppStrings.get(R.string.bl_opcoes_rapidas))
        val isDefault = VersionsManager.getCurrentVersion()?.getVersionName() == version.getVersionName()
        val options = listOf(AppStrings.get(R.string.bl_sim), AppStrings.get(R.string.bl_nao))
        choiceRow(parent, AppStrings.get(R.string.bl_usar_esta_versao_como_padrao), AppStrings.get(R.string.bl_e_a_versao_que_o_botao),
            options[if (makeDefault || isDefault) 0 else 1], options) { makeDefault = it == 0 }
    }

    /** "Criar launcher": fixa na tela inicial do Android um atalho que abre o jogo direto nesta instância. */
    private fun shortcutRow(parent: ViewGroup) {
        val context = requireContext()
        if (!InstanceShortcuts.isSupported(context)) {
            infoRow(parent, AppStrings.get(R.string.bl_criar_launcher), AppStrings.get(R.string.bl_o_launcher_do_seu_android_nao))
            return
        }
        val exists = InstanceShortcuts.exists(context, version.getVersionName())
        val subtitle = if (exists) AppStrings.get(R.string.bl_ja_existe_um_atalho_desta_instancia) else AppStrings.get(R.string.bl_cria_um_atalho_na_tela_inicial)
        listRow(parent, AppStrings.get(R.string.bl_criar_launcher), subtitle, listOf((if (exists) AppStrings.get(R.string.bl_atualizar) else AppStrings.get(R.string.bl_criar_launcher)) to {
            when (InstanceShortcuts.createOrUpdate(context, version, pendingIcon, pendingIconReset)) {
                InstanceShortcuts.Result.CREATED -> toast(AppStrings.get(R.string.bl_confirme_o_atalho_na_janela_do))
                InstanceShortcuts.Result.UPDATED -> toast(AppStrings.get(R.string.bl_atalho_atualizado))
                InstanceShortcuts.Result.UNSUPPORTED -> toast(AppStrings.get(R.string.bl_o_launcher_do_seu_android_nao))
                InstanceShortcuts.Result.FAILED -> toast(AppStrings.get(R.string.bl_nao_foi_possivel_criar_o_atalho))
            }
            // O pedido de atalho é confirmado numa janela do sistema; relê o estado ao voltar
            view?.postDelayed({ if (_binding != null && currentSection == 0) showSection(0) }, 1500)
        }))
    }

    /** Fileira com os ícones da pasta de ícones; o último botão importa uma imagem nova. */
    private fun iconStrip(parent: ViewGroup) {
        val context = requireContext()
        val size = resources.getDimensionPixelSize(R.dimen._40sdp)
        val gap = resources.getDimensionPixelSize(R.dimen._4sdp)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tiles = mutableListOf<Pair<View, File>>()

        fun markSelected(selected: View?) = tiles.forEach { (tile, _) -> tile.isSelected = tile === selected }

        InstanceIcons.list().forEach { file ->
            val tile = ImageView(context).apply {
                setBackgroundResource(R.drawable.bg_selectable_card)
                val pad = resources.getDimensionPixelSize(R.dimen._4sdp)
                setPadding(pad, pad, pad, pad)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = gap }
                Glide.with(this).load(file).into(this)
                setOnClickListener {
                    pendingIcon = file
                    pendingIconReset = false
                    markSelected(this)
                    refreshHeroIcon()
                }
            }
            tiles += tile to file
            row.addView(tile)
        }
        row.addView(TextView(context).apply {
            text = "…"
            textSize = 18f
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_selectable_card)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { importIconLauncher.launch(arrayOf("image/*")) }
        })
        parent.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })

        parent.addView(TextView(context).apply {
            text = AppStrings.get(R.string.bl_usar_o_icone_automatico)
            textSize = 11f
            setTextColor(context.getColor(R.color.accent_primary))
            val pad = resources.getDimensionPixelSize(R.dimen._6sdp)
            setPadding(0, pad, 0, pad)
            setOnClickListener {
                pendingIcon = null
                pendingIconReset = true
                markSelected(null)
                refreshHeroIcon()
            }
        })
        parent.addView(TextView(context).apply {
            text = AppStrings.get(R.string.bl_para_ter_mais_icones_coloque_imagens, InstanceIcons.directory().absolutePath)
            textSize = 9f
            alpha = 0.6f
        })
    }

    /** Copia a imagem escolhida para a pasta de ícones (reduzida a no máximo 256 px) e a seleciona. */
    private fun importIcon(uri: Uri) {
        val context = requireContext()
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
        if (bitmap == null) {
            Toast.makeText(context, AppStrings.get(R.string.bl_o_arquivo_escolhido_nao_e_uma), Toast.LENGTH_SHORT).show()
            return
        }
        val scale = 256f / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true) else bitmap
        val file = File(InstanceIcons.directory(), "icone-${System.currentTimeMillis()}.png")
        runCatching { file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            .onFailure { Tools.showErrorRemote(it); return }
        pendingIcon = file
        pendingIconReset = false
        refreshHeroIcon()
        if (_binding != null && currentSection == 0) showSection(0)
        Toast.makeText(context, AppStrings.get(R.string.bl_icone_adicionado_a_pasta_de_icones), Toast.LENGTH_SHORT).show()
    }

    // ---------- Modificações ----------

    private fun buildMods(parent: ViewGroup) {
        buildJarMods(parent)
        header(parent, AppStrings.get(R.string.bl_mods_instalados))
        val modsDir = File(version.getGameDir(), "mods")
        val token = sectionToken
        loadAsync({
            modsDir.listFiles { f ->
                val n = f.name.lowercase().removeSuffix(".disabled")
                f.isFile && (n.endsWith(".jar") || n.endsWith(".zip") || n.endsWith(".litemod"))
            }
                ?.sortedBy { it.name.lowercase() }?.map { it.name to "${it.length() / 1024} KB" }.orEmpty()
        }) { mods ->
            if (mods.isEmpty()) {
                infoRow(parent, AppStrings.get(R.string.bl_nenhum_mod_encontrado), AppStrings.get(R.string.bl_pasta, modsDir.absolutePath))
            } else {
                addBatched(mods, { token == sectionToken }) { (name, size) ->
                    infoRow(parent, name, size + if (name.endsWith(".disabled")) " · desativado" else "")
                }
            }
        }
    }

    /** Instância importada do MultiMC: os jar mods (dentro do jar do jogo) podem ser ligados/desligados um a um. */
    private fun buildJarMods(parent: ViewGroup) {
        val stack = JarModStack.load(version.getVersionPath()) ?: return
        val on = AppStrings.get(R.string.bl_jarmod_on)
        val off = AppStrings.get(R.string.bl_jarmod_off)
        header(parent, AppStrings.get(R.string.bl_jarmods_header))
        stack.layers.forEach { layer ->
            if (layer.forge) {
                infoRow(parent, layer.label, AppStrings.get(R.string.bl_jarmod_required))
                return@forEach
            }
            choiceRow(parent, layer.label, AppStrings.get(R.string.bl_jarmod_desc), if (layer.enabled) on else off, listOf(on, off)) { which ->
                if (which < 0) return@choiceRow
                toast(AppStrings.get(R.string.bl_jarmod_rebuilding))
                val activity = activity ?: return@choiceRow
                Thread {
                    val result = runCatching {
                        JarModStack.setEnabled(version.getVersionPath(), version.getVersionName(), setOf(layer.file), enabled = which == 0)
                    }
                    activity.runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        result.onFailure { toast(it.message ?: "?") }
                        showSection(currentSection)
                    }
                }.start()
            }
        }
    }

    // ---------- Servidores ----------

    private fun buildServers(parent: ViewGroup) {
        val servers = ServersFile(version.getGameDir())
        header(parent, AppStrings.get(R.string.bl_adicionar_servidor))
        var name = ""
        var address = ""
        editRow(parent, AppStrings.get(R.string.bl_nome), AppStrings.get(R.string.bl_como_aparece_na_lista_de_servidores), "") { name = it }
        editRow(parent, AppStrings.get(R.string.bl_endereco), AppStrings.get(R.string.bl_exemplo_play_servidor_com_ou_192), "") { address = it }
        parent.addView(actionButton(AppStrings.get(R.string.bl_adicionar_servidor)) {
            if (name.isBlank() || address.isBlank()) {
                toast(AppStrings.get(R.string.bl_preencha_o_nome_e_o_endereco))
                return@actionButton
            }
            runCatching { servers.add(name, address) }
                .onSuccess { toast(AppStrings.get(R.string.bl_servidor_adicionado)); showSection(currentSection) }
                .onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_gravar_o_servers)) }
        })

        header(parent, AppStrings.get(R.string.bl_servidores_salvos))
        val list = runCatching { servers.list() }.getOrDefault(emptyList())
        if (list.isEmpty()) infoRow(parent, AppStrings.get(R.string.bl_nenhum_servidor), AppStrings.get(R.string.bl_os_servidores_adicionados_aparecem_aqui_e))
        list.forEachIndexed { index, server ->
            listRow(parent, server.name.ifBlank { AppStrings.get(R.string.bl_sem_nome) }, server.address, listOf(
                AppStrings.get(R.string.bl_entrar) to { quickLaunch { QuickPlay.requestServer(server.address) } },
                AppStrings.get(R.string.bl_remover) to {
                    runCatching { servers.remove(index) }
                    showSection(currentSection)
                }
            ))
        }
    }

    // ---------- Mundos ----------

    private fun buildWorlds(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_mundos))
        if (!QuickPlay.supports(minecraftVersionOf())) {
            infoRow(parent, AppStrings.get(R.string.bl_abrir_direto), AppStrings.get(R.string.bl_entrar_direto_no_mundo_precisa_do))
        }
        val worlds = Worlds.list(version.getGameDir())
        if (worlds.isEmpty()) infoRow(parent, AppStrings.get(R.string.bl_nenhum_mundo), AppStrings.get(R.string.bl_pasta, File(version.getGameDir(), "saves").absolutePath))
        val format = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
        worlds.forEach { world ->
            listRow(parent, world.folder, AppStrings.get(R.string.bl_ultimo_uso, format.format(java.util.Date(world.lastModified))), listOf(
                AppStrings.get(R.string.bl_jogar_2) to { quickLaunch { QuickPlay.requestWorld(world.folder) } }
            ))
        }
    }

    private fun minecraftVersionOf() = version.getVersionInfo()?.minecraftVersion ?: version.getVersionName()

    /** Seleciona esta versão e inicia o jogo direto no mundo/servidor pedido (Quick Play do Minecraft 1.20+). */
    private fun quickLaunch(request: () -> Unit) {
        if (!QuickPlay.supports(minecraftVersionOf())) {
            toast(AppStrings.get(R.string.bl_entrar_direto_precisa_do_minecraft_1))
            return
        }
        request()
        VersionsManager.selectCurrentVersion(version.getVersionName())
        navigateToTopLevel(R.id.homeFragment)
    }

    // ---------- Desempenho ----------

    /** Três níveis (Baixa, Média, Alta) que ajustam o options.txt e, com OptiFine, o optionsof.txt. */
    private fun buildPerformance(parent: ViewGroup) {
        buildOptimizer(parent)
        val current = OptionsModes.detect(version)
        val hasOptions = File(version.getGameDir(), "options.txt").exists()
        val optifine = OptionsModes.usesOptiFine(version)

        header(parent, AppStrings.get(R.string.bl_desempenho_e_qualidade))
        infoRow(parent, AppStrings.get(R.string.bl_nivel_atual), current?.label ?: if (hasOptions) AppStrings.get(R.string.bl_personalizado) else AppStrings.get(R.string.bl_o_options_txt_ainda_nao_existe_2))
        infoRow(parent, "OptiFine", if (optifine) AppStrings.get(R.string.bl_detectado_o_optionsof_txt_tambem_sera) else AppStrings.get(R.string.bl_nao_usado_nesta_instancia))

        header(parent, AppStrings.get(R.string.bl_escolha_um_nivel))
        PerfLevel.entries.forEach { level ->
            val title = if (level == current) "${level.label}  ✓ atual" else level.label
            listRow(parent, title, level.summary, listOf(AppStrings.get(R.string.bl_aplicar) to { applyPerformance(level) }))
        }

        header(parent, AppStrings.get(R.string.bl_presets))
        infoRow(parent, AppStrings.get(R.string.bl_arquivo_de_presets_editavel), OptionsModes.ensureFile().absolutePath)
        listRow(parent, AppStrings.get(R.string.bl_restaurar_padroes), AppStrings.get(R.string.bl_volta_os_presets_ao_padrao_do), listOf(AppStrings.get(R.string.bl_restaurar) to {
            OptionsModes.ensureFile(force = true)
            toast(AppStrings.get(R.string.bl_presets_restaurados))
            if (_binding != null) showSection(currentSection)
        }))
    }

    // ---------- Otimizador ----------

    /** "Otimizar para este aparelho": perfil do aparelho, estado da instância, botões aplicar/desfazer. */
    private fun buildOptimizer(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_otimizador_titulo))
        val holder = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        parent.addView(holder)
        infoRow(holder, AppStrings.get(R.string.bl_otimizador_seu_aparelho), "…")
        val appContext = requireContext().applicationContext
        loadAsync({ DeviceProfile.get(appContext) to InstanceOptimizer.lastApplied(version) }) { (device, applied) ->
            holder.removeAllViews()
            infoRow(holder, AppStrings.get(R.string.bl_otimizador_seu_aparelho), AppStrings.get(R.string.bl_otimizador_perfil, device.tier.label))
            newRow(holder, device.summary(), null)
            val state = applied?.let {
                val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(it.appliedAt))
                val tierLabel = runCatching { DeviceTier.valueOf(it.tier).label }.getOrDefault(it.tier)
                AppStrings.get(if (it.auto) R.string.bl_otimizador_estado_auto else R.string.bl_otimizador_estado_manual, tierLabel, date)
            } ?: AppStrings.get(R.string.bl_otimizador_estado_nunca)
            infoRow(holder, AppStrings.get(R.string.bl_otimizador_estado), state)
            listRow(holder, AppStrings.get(R.string.bl_otimizador_otimizar), AppStrings.get(R.string.bl_otimizador_otimizar_desc),
                listOf(AppStrings.get(R.string.bl_otimizador_ver_e_aplicar) to { showOptimizerPlan() }))
            if (applied != null) {
                listRow(holder, AppStrings.get(R.string.bl_otimizador_desfazer), AppStrings.get(R.string.bl_otimizador_desfazer_desc),
                    listOf(AppStrings.get(R.string.bl_otimizador_desfazer_botao) to { undoOptimizer() }))
            }
        }
    }

    private fun showOptimizerPlan() {
        val context = requireContext()
        loadAsync({ runCatching { InstanceOptimizer.plan(context.applicationContext, version) } }) { result ->
            val plan = result.getOrElse {
                toast(AppStrings.get(R.string.bl_nao_foi_possivel_aplicar_2, it.message))
                return@loadAsync
            }
            if (plan.isEmpty) {
                toast(AppStrings.get(R.string.bl_otimizador_ja_otimizada))
                return@loadAsync
            }
            val lines = buildString {
                append(AppStrings.get(R.string.bl_otimizador_perfil, plan.device.tier.label)).append('\n')
                append(plan.device.summary()).append("\n\n")
                (listOfNotNull(plan.renderer, plan.ram) + plan.options).forEach {
                    append("• ").append(it.label).append(": ").append(it.beforeText).append(" → ").append(it.afterText).append('\n')
                }
                if (plan.optifine.isNotEmpty()) append("• ").append(AppStrings.get(R.string.bl_otimizador_optifine, plan.optifine.size)).append('\n')
                append('\n').append(AppStrings.get(R.string.bl_otimizador_aviso_desfazer))
            }
            AlertDialog.Builder(context)
                .setTitle(AppStrings.get(R.string.bl_otimizador_otimizar))
                .setMessage(lines)
                .setPositiveButton(AppStrings.get(R.string.bl_aplicar)) { _, _ ->
                    val applied = runCatching { InstanceOptimizer.apply(context.applicationContext, version, plan) }
                    applied.onSuccess {
                        // apply() já salvou a config da instância (com o que estava sendo editado junto)
                        backup = config.copy()
                        toast(AppStrings.get(R.string.bl_otimizador_aplicado, plan.all.size))
                    }.onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_aplicar_2, it.message)) }
                    if (_binding != null) showSection(currentSection)
                }
                .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
                .show()
        }
    }

    private fun undoOptimizer() {
        AlertDialog.Builder(requireContext())
            .setTitle(AppStrings.get(R.string.bl_otimizador_desfazer))
            .setMessage(AppStrings.get(R.string.bl_otimizador_desfazer_desc))
            .setPositiveButton(AppStrings.get(R.string.bl_otimizador_desfazer_botao)) { _, _ ->
                runCatching { InstanceOptimizer.undo(version) }
                    .onSuccess {
                        backup = config.copy()
                        toast(AppStrings.get(R.string.bl_otimizador_desfeito, it))
                    }
                    .onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_aplicar_2, it.message)) }
                if (_binding != null) showSection(currentSection)
            }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private fun applyPerformance(level: PerfLevel) {
        val result = runCatching { OptionsModes.apply(version, level) }
        result.onSuccess {
            val parts = buildList {
                if (it.optionsApplied) add(AppStrings.get(R.string.bl_opcoes_do_jogo, it.optionsCount))
                if (it.optifineApplied) add("OptiFine")
            }
            toast(
                if (parts.isEmpty()) it.note ?: AppStrings.get(R.string.bl_nada_foi_alterado)
                else AppStrings.get(R.string.bl_nivel_aplicado, level.label, parts.joinToString(", ")) + (it.note?.let { n -> " $n" } ?: "")
            )
        }.onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_aplicar_2, it.message)) }
        if (_binding != null) showSection(currentSection)
    }

    // ---------- Options.txt ----------

    private fun buildOptions(parent: ViewGroup) {
        // Seção própria (fora do ScrollView): cabeçalho fixo + RecyclerView, que só cria as linhas visíveis
        val host = binding.editListHost
        binding.editScroll.visibility = View.GONE
        host.visibility = View.VISIBLE
        loadAsync({ OptionsFile(version.getGameDir()).load() }) { options ->
            header(host, AppStrings.get(R.string.bl_opcoes_do_minecraft_options_txt))
            if (!options.exists()) {
                infoRow(host, AppStrings.get(R.string.bl_arquivo), options.file.absolutePath)
                infoRow(host, AppStrings.get(R.string.bl_ainda_nao_existe), AppStrings.get(R.string.bl_abra_o_jogo_uma_vez_para))
                return@loadAsync
            }
            val adapter = OptionsAdapter(options)
            editRow(host, AppStrings.get(R.string.bl_procurar), AppStrings.get(R.string.bl_filtra_pelo_nome_da_opcao), "") { adapter.filter(it) }
            host.addView(actionButton(AppStrings.get(R.string.bl_salvar_options_txt)) {
                runCatching { options.save() }
                    .onSuccess { toast(AppStrings.get(R.string.bl_options_txt_salvo)) }
                    .onFailure { toast(AppStrings.get(R.string.bl_nao_foi_possivel_gravar_o_options)) }
            })
            host.addView(androidx.recyclerview.widget.RecyclerView(requireContext()).apply {
                layoutManager = androidx.recyclerview.widget.LinearLayoutManager(requireContext())
                this.adapter = adapter
                setHasFixedSize(false)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            })
        }
    }

    /** Lista virtualizada do options.txt: cada linha é um título + (valor true/false que abre escolha, ou texto editável). */
    private inner class OptionsAdapter(private val options: OptionsFile) :
        androidx.recyclerview.widget.RecyclerView.Adapter<OptionsAdapter.Holder>() {
        private val all = options.entries().toList()
        private var shown = all

        fun filter(text: String) {
            shown = if (text.isEmpty()) all else all.filter { (key, _) ->
                key.contains(text, true) || OPTION_LABELS[key]?.contains(text, true) == true
            }
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        inner class Holder(val row: ItemVersionEditRowBinding) : androidx.recyclerview.widget.RecyclerView.ViewHolder(row.root) {
            var watcher: TextWatcher? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemVersionEditRowBinding.inflate(layoutInflater, parent, false))

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val (key, value) = shown[position]
            val row = holder.row
            row.rowTitle.text = OPTION_LABELS[key] ?: key
            row.rowDescription.visibility = View.VISIBLE
            row.rowDescription.text = key
            holder.watcher?.let { row.rowEdit.removeTextChangedListener(it) }
            holder.watcher = null
            if (value == "true" || value == "false") {
                row.rowEdit.visibility = View.GONE
                row.rowValue.visibility = View.VISIBLE
                row.rowValue.text = value
                row.rowValue.setOnClickListener {
                    val items = listOf("true", "false")
                    AlertDialog.Builder(requireContext())
                        .setTitle(row.rowTitle.text)
                        .setSingleChoiceItems(items.toTypedArray(), items.indexOf(row.rowValue.text.toString()).coerceAtLeast(0)) { dialog, which ->
                            row.rowValue.text = items[which]
                            options.set(key, items[which])
                            dialog.dismiss()
                        }
                        .show()
                }
            } else {
                row.rowValue.visibility = View.GONE
                row.rowEdit.visibility = View.VISIBLE
                row.rowEdit.setText(value)
                val w = object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) = options.set(key, s?.toString().orEmpty().trim())
                }
                row.rowEdit.addTextChangedListener(w)
                holder.watcher = w
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()

    private fun actionButton(text: String, onClick: () -> Unit) = TextView(requireContext()).apply {
        this.text = text
        textSize = 11f
        gravity = Gravity.CENTER
        setTextColor(0xFFFFFFFF.toInt())
        setTypeface(null, android.graphics.Typeface.BOLD)
        setBackgroundResource(R.drawable.bg_button_accent)
        val pad = resources.getDimensionPixelSize(R.dimen._12sdp)
        setPadding(pad, 0, pad, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen._30sdp))
            .apply { topMargin = resources.getDimensionPixelSize(R.dimen._6sdp); bottomMargin = resources.getDimensionPixelSize(R.dimen._4sdp) }
        setOnClickListener { onClick() }
    }

    /** Linha de lista: título, subtítulo e botões de ação à direita. */
    private fun listRow(parent: ViewGroup, title: String, subtitle: String, actions: List<Pair<String, () -> Unit>>) {
        val context = requireContext()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_selectable_card)
            val pad = resources.getDimensionPixelSize(R.dimen._6sdp)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = resources.getDimensionPixelSize(R.dimen._3sdp) }
        }
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply { text = title; textSize = 12f; setTypeface(null, android.graphics.Typeface.BOLD); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(TextView(context).apply { text = subtitle; textSize = 10f; alpha = 0.7f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        })
        actions.forEach { (label, action) ->
            row.addView(TextView(context).apply {
                text = label
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.accent_primary))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_pill_accent)
                val h = resources.getDimensionPixelSize(R.dimen._10sdp)
                setPadding(h, 0, h, 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, resources.getDimensionPixelSize(R.dimen._24sdp))
                    .apply { marginStart = resources.getDimensionPixelSize(R.dimen._4sdp) }
                setOnClickListener { action() }
            })
        }
        parent.addView(row)
    }

    // ---------- Java e JVM ----------

    private fun buildJava(parent: ViewGroup) {
        header(parent, "Java")
        val runtimes = MultiRTUtils.getRuntimes()
        val names = runtimes.map { "${it.name} - ${it.versionString ?: "corrompido"}" } + AppStrings.get(R.string.bl_automatico)
        val selectedName = config.getJavaDir().removePrefix(Tools.LAUNCHERPROFILES_RTPREFIX)
        val current = runtimes.indexOfFirst { it.name == selectedName }.takeIf { it >= 0 && config.getJavaDir().isNotEmpty() } ?: (names.size - 1)
        choiceRow(parent, AppStrings.get(R.string.bl_ambiente_java), AppStrings.get(R.string.bl_qual_java_executa_esta_instalacao), names[current], names) { index ->
            if (index == names.size - 1) config.setJavaDir("")
            else runtimes[index].let { config.setJavaDir(if (it.versionString == null) "" else Tools.LAUNCHERPROFILES_RTPREFIX + it.name) }
        }
        editRow(parent, AppStrings.get(R.string.bl_argumentos_da_jvm), AppStrings.get(R.string.bl_em_branco_usa_os_argumentos_globais), config.getJavaArgs()) { config.setJavaArgs(it) }
        ramRow(parent)
    }

    /** RAM só desta instância: "Padrão do launcher" ou um valor da lista (até o máximo das configurações). */
    private fun ramRow(parent: ViewGroup) {
        val deviceRam = Tools.getTotalDeviceMemory(requireContext())
        val max = if (net.kdt.pojavlaunch.Architecture.is32BitsDevice() || deviceRam < 2048) minOf(1024, deviceRam)
            else deviceRam - (if (deviceRam < 3064) 800 else 1024)
        val values = (listOf(512, 768) + (1024..max step 256).toList()).filter { it <= max }.toMutableList()
        val current = config.getRamAllocation()
        if (current > 0 && current !in values) { values += current; values.sort() }
        val names = listOf(AppStrings.get(R.string.bl_otimizador_ram_global, AllSettings.ramAllocation.value.getValue())) + values.map { "$it MB" }
        val selected = if (current > 0) values.indexOf(current) + 1 else 0
        choiceRow(parent, AppStrings.get(R.string.bl_otimizador_ram), AppStrings.get(R.string.bl_otimizador_ram_desc), names[selected], names) { index ->
            config.setRamAllocation(if (index <= 0) 0 else values[index - 1])
        }
    }

    // ---------- Renderizador ----------

    private fun buildRenderer(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_graficos))
        val renderers = Renderers.getCompatibleRenderers(requireContext()).first
        val ids = renderers.rendererIdentifier.toList()
        val rendererNames = renderers.rendererNames.toList() + AppStrings.get(R.string.bl_padrao_do_launcher)
        val rendererIndex = ids.indexOf(config.getRenderer()).takeIf { it >= 0 } ?: (rendererNames.size - 1)
        choiceRow(parent, AppStrings.get(R.string.bl_renderizador), AppStrings.get(R.string.bl_so_para_esta_instalacao), rendererNames[rendererIndex], rendererNames) { index ->
            config.setRenderer(if (index == rendererNames.size - 1) "" else ids[index])
        }

        val drivers = DriverPluginManager.getSelectableDriverNameList().toList()
        // GPU que não é Adreno nem Mali com PanVK: não há driver do launcher para escolher
        if (drivers.isEmpty()) return
        val driverNames = drivers.map { DriverPluginManager.displayName(it) } + AppStrings.get(R.string.bl_padrao_do_launcher)
        val driverIndex = drivers.indexOf(config.getDriver()).takeIf { it >= 0 } ?: (driverNames.size - 1)
        choiceRow(parent, AppStrings.get(R.string.bl_driver), AppStrings.get(R.string.bl_driver_grafico_para_esta_instalacao), driverNames[driverIndex], driverNames) { index ->
            config.setDriver(if (index == driverNames.size - 1) "" else drivers[index])
        }
    }

    // ---------- Arquivos ----------

    private fun buildFiles(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_pastas_e_controles))
        newRow(parent, AppStrings.get(R.string.bl_abrir_pasta_da_instancia), AppStrings.get(R.string.bl_abrir_pasta_desc))
        parent.addView(actionButton(AppStrings.get(R.string.bl_abrir_pasta)) { OpenFolder.open(requireContext(), version.getGameDir()) })
        val isolation = IsolationType.entries
        val isolationNames = isolation.map { VersionConfig.getIsolationString(requireContext(), it) }
        choiceRow(parent, AppStrings.get(R.string.bl_isolamento_de_versao), AppStrings.get(R.string.bl_separa_mods_saves_e_opcoes_desta),
            isolationNames[isolation.indexOf(config.getIsolationType())], isolationNames) { config.setIsolationType(isolation[it]) }

        val layouts = ControlsRepository.entries()
        val layoutNames = layouts.map { it.title } + AppStrings.get(R.string.bl_padrao_do_launcher)
        val selectedLayout = layouts.indexOfFirst { it.file.name == config.getControl().removeSuffix("./") }.takeIf { it >= 0 } ?: (layoutNames.size - 1)
        choiceRow(parent, AppStrings.get(R.string.bl_layout_dos_controles), AppStrings.get(R.string.bl_layout_usado_so_nesta_instalacao), layoutNames[selectedLayout], layoutNames) { index ->
            config.setControl(if (index == layoutNames.size - 1) "" else layouts[index].file.name)
        }

        editRow(parent, AppStrings.get(R.string.bl_pasta_do_jogo_personalizada), AppStrings.get(R.string.bl_so_vale_com_o_isolamento_desligado), config.getCustomPath()) {
            config.setCustomPath(it)
        }
    }

    // ---------- Avançado ----------

    private fun buildAdvanced(parent: ViewGroup) {
        header(parent, AppStrings.get(R.string.bl_avancado))
        editRow(parent, AppStrings.get(R.string.bl_informacao_personalizada), AppStrings.get(R.string.bl_texto_mostrado_no_jogo_em_branco), config.getCustomInfo()) { config.setCustomInfo(it) }

        header(parent, AppStrings.get(R.string.bl_zona_de_perigo))
        infoRow(parent, AppStrings.get(R.string.bl_excluir_esta_versao), AppStrings.get(R.string.bl_apaga_a_versao_inteira_do_launcher))
        parent.addView(actionButton(AppStrings.get(R.string.bl_excluir_versao)) { confirmDelete() }.apply {
            setBackgroundResource(R.drawable.bg_button_neutral)
            setTextColor(0xFFFF5252.toInt())
        })
    }

    /** Pede confirmação e apaga a pasta da versão (`versions/<nome>`). */
    private fun confirmDelete() {
        val name = version.getVersionName()
        val extra = if (version.isIsolation()) {
            AppStrings.get(R.string.bl_como_o_isolamento_esta_ligado_mundos)
        } else {
            AppStrings.get(R.string.bl_mundos_e_mods_ficam_na_pasta)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(AppStrings.get(R.string.bl_excluir, name))
            .setMessage(AppStrings.get(R.string.bl_a_pasta_versions_sera_apagada_isso, name, extra))
            .setPositiveButton(AppStrings.get(R.string.bl_excluir_2)) { _, _ -> deleteVersion() }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private fun deleteVersion() {
        val folder = version.getVersionPath()
        val name = version.getVersionName()
        val activity = requireActivity()
        Thread {
            val deleted = runCatching { FileUtils.deleteDirectory(folder) }.isSuccess
            // A lista só é trocada no fim do refresh: sem isto a versão excluída ainda aparecia ao voltar para Instâncias
            if (deleted) VersionsManager.forgetVersion(name)
            VersionsManager.refresh("VersionEditFragment:delete")
            activity.runOnUiThread {
                Toast.makeText(
                    activity,
                    if (deleted) AppStrings.get(R.string.bl_versao_excluida, name) else AppStrings.get(R.string.bl_nao_foi_possivel_excluir_tudo_de, name),
                    Toast.LENGTH_SHORT
                ).show()
                if (_binding != null) findNavController().navigateUp()
            }
        }.start()
    }

    // ---------- componentes ----------

    private fun header(parent: ViewGroup, text: String) {
        parent.addView(TextView(requireContext()).apply {
            this.text = text
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(context.getColor(R.color.accent_primary))
            val top = resources.getDimensionPixelSize(R.dimen._8sdp)
            setPadding(0, top, 0, resources.getDimensionPixelSize(R.dimen._2sdp))
        })
    }

    private fun newRow(parent: ViewGroup, title: String, description: String?): ItemVersionEditRowBinding {
        val row = ItemVersionEditRowBinding.inflate(layoutInflater, parent, false)
        row.rowTitle.text = title
        row.rowDescription.visibility = if (description.isNullOrBlank()) View.GONE else View.VISIBLE
        row.rowDescription.text = description
        parent.addView(row.root)
        return row
    }

    private fun infoRow(parent: ViewGroup, title: String, value: String) {
        val row = newRow(parent, title, null)
        row.rowValue.visibility = View.VISIBLE
        row.rowValue.text = value
    }

    /** Linha que mostra o valor atual; se [options] existir, tocar abre uma lista para escolher; senão [onClick]. */
    private fun choiceRow(
        parent: ViewGroup, title: String, description: String, value: String,
        options: List<String>?, onPick: (Int) -> Unit
    ) {
        val row = newRow(parent, title, description)
        row.rowValue.visibility = View.VISIBLE
        row.rowValue.text = value
        row.rowValue.setOnClickListener {
            val items = options ?: return@setOnClickListener onPick(-1)
            val current = items.indexOf(row.rowValue.text.toString()).coerceAtLeast(0)
            AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(items.toTypedArray(), current) { dialog, which ->
                    row.rowValue.text = items[which]
                    onPick(which)
                    dialog.dismiss()
                }
                .show()
        }
    }

    private fun editRow(parent: ViewGroup, title: String, description: String, value: String, onChange: (String) -> Unit) {
        val row = newRow(parent, title, description)
        row.rowEdit.visibility = View.VISIBLE
        row.rowEdit.setText(value)
        row.rowEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty().trim())
        })
    }

    companion object {
        const val ARG_VERSION_NAME = "version_name"

        /** Nomes em português das opções mais usadas; as demais aparecem com o nome original. */
        private val OPTION_LABELS = mapOf(
            "fov" to AppStrings.get(R.string.bl_campo_de_visao_fov),
            "renderDistance" to AppStrings.get(R.string.bl_distancia_de_renderizacao),
            "simulationDistance" to AppStrings.get(R.string.bl_distancia_de_simulacao),
            "gamma" to AppStrings.get(R.string.bl_brilho),
            "guiScale" to AppStrings.get(R.string.bl_escala_da_interface_0_automatica),
            "maxFps" to AppStrings.get(R.string.bl_fps_maximo),
            "lang" to AppStrings.get(R.string.bl_idioma),
            "fullscreen" to AppStrings.get(R.string.bl_tela_cheia),
            "enableVsync" to "VSync",
            "particles" to AppStrings.get(R.string.bl_particulas_0_todas_1_menos_2),
            "graphicsMode" to AppStrings.get(R.string.bl_graficos_0_rapido_1_detalhado_2),
            "fancyGraphics" to AppStrings.get(R.string.bl_graficos_detalhados),
            "mouseSensitivity" to AppStrings.get(R.string.bl_sensibilidade_do_mouse),
            "soundCategory_master" to AppStrings.get(R.string.bl_volume_geral),
            "soundCategory_music" to AppStrings.get(R.string.bl_volume_da_musica),
            "autoJump" to AppStrings.get(R.string.bl_pulo_automatico),
            "viewBobbing" to AppStrings.get(R.string.bl_balanco_da_camera)
        )
    }
}
