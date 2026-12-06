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
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathManager
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.utils.StoragePermissionsUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.ui.adapters.VersionCardAdapter
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.file.OpenFolder
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import java.io.File
import com.matheustgp.brasillauncher.databinding.FragmentVersionsBinding
import com.matheustgp.brasillauncher.feature.version.VersionType
import net.kdt.pojavlaunch.tasks.AsyncVersionList

/**
 * Tela de versões: abas por tipo (oficial, snapshot, beta, alpha), pesquisa e download.
 */
class VersionsFragment : Fragment(R.layout.fragment_versions) {
    private var _binding: FragmentVersionsBinding? = null
    private val binding get() = requireNotNull(_binding)

    private val adapter = VersionCardAdapter()
    private var versionsLoaded = false
    private var shownList: Any? = null
    private var lastTab = 0 // volta para a aba em que o usuário estava (ex.: depois de editar uma instância)

    private val tabTypes = listOf(
        R.string.generic_release to VersionType.RELEASE,
        R.string.version_snapshot to VersionType.SNAPSHOT,
        R.string.version_beta to VersionType.BETA,
        R.string.version_alpha to VersionType.ALPHA,
        R.string.bl_especiais to VersionType.SPECIAL,
        R.string.bl_rust_tab to VersionType.RUST
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickGameDir = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { onGameDirPicked(it) } }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVersionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.version.apply {
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(true) // o tamanho da lista não muda com os itens: evita refazer o layout da tela a cada atualização
            adapter = this@VersionsFragment.adapter
        }
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = updateEmptyState()
        })

        tabTypes.forEach { (title, _) ->
            binding.versionTab.addTab(binding.versionTab.newTab().setText(AppStrings.get(title)))
        }
        if (lastTab != 0) binding.versionTab.post { binding.versionTab.getTabAt(lastTab)?.select() }
        binding.versionTab.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                lastTab = tab.position
                adapter.setVersionType(tabTypes[tab.position].second)
                updateEmptyState()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        binding.searchVersion.doAfterTextChanged { text ->
            adapter.setSearchQuery(text?.toString().orEmpty())
            updateEmptyState()
        }

        updateEmptyState()
        binding.versionsGameDir.setOnClickListener { showGameDirDialog() }
        updateGameDirLabel()
        loadVersions()
    }


    // ---- Pasta do jogo (.minecraft) ----

    private lateinit var pickGameDir: ActivityResultLauncher<Uri?>
    private var pendingGameDir: String? = null

    private fun gameDirText(): String {
        val custom = ProfilePathManager.getCustomRoot()
        return if (custom != null) "$custom/${PathManager.Names.MINECRAFT}" else "${ProfilePathManager.getDefaultRoot()}/${PathManager.Names.MINECRAFT}"
    }

    private fun updateGameDirLabel() {
        val currentId = ProfilePathManager.getCurrentId()
        binding.versionsGameDirLabel.text = ProfilePathManager.getFolders().firstOrNull { it.id == currentId }?.title
            ?: AppStrings.get(R.string.bl_padrao_do_app)
    }

    /** Lista do diálogo: a pasta padrão do app e as salvas. Tocar numa usa ela; o ⋮ renomeia ou tira da lista. */
    private fun fillGameDirFolders(container: android.widget.LinearLayout, dialog: AlertDialog) {
        container.removeAllViews()
        val currentId = ProfilePathManager.getCurrentId()
        val rows = listOf(
            com.matheustgp.brasillauncher.feature.customprofilepath.ProfileItem(
                ProfilePathManager.DEFAULT_ID, AppStrings.get(R.string.bl_padrao_do_app), ProfilePathManager.getDefaultRoot()
            )
        ) + ProfilePathManager.getFolders()
        for (item in rows) {
            val row = layoutInflater.inflate(R.layout.item_game_dir_folder, container, false)
            val isCurrent = item.id == currentId
            row.findViewById<TextView>(R.id.gdf_title).text = item.title
            row.findViewById<TextView>(R.id.gdf_path).text = "${item.path}/${PathManager.Names.MINECRAFT}"
            row.findViewById<View>(R.id.gdf_current).visibility = if (isCurrent) View.VISIBLE else View.GONE
            row.setOnClickListener {
                if (isCurrent) return@setOnClickListener
                dialog.dismiss()
                switchGameDir(item.id)
            }
            val menuButton = row.findViewById<View>(R.id.gdf_menu)
            if (item.id == ProfilePathManager.DEFAULT_ID) {
                menuButton.visibility = View.INVISIBLE
            } else {
                menuButton.setOnClickListener { anchor ->
                    android.widget.PopupMenu(requireContext(), anchor).apply {
                        menu.add(0, 0, 0, AppStrings.get(R.string.bl_renomear_pasta))
                        menu.add(0, 1, 1, AppStrings.get(R.string.bl_tirar_da_lista))
                        setOnMenuItemClickListener { option ->
                            if (option.itemId == 0) renameGameDir(item) { fillGameDirFolders(container, dialog) }
                            else confirmRemoveGameDir(item) { dialog.dismiss(); afterGameDirChange() }
                            true
                        }
                    }.show()
                }
            }
            container.addView(row)
        }
    }

    private fun renameGameDir(item: com.matheustgp.brasillauncher.feature.customprofilepath.ProfileItem, onDone: () -> Unit) {
        val input = android.widget.EditText(requireContext()).apply {
            setText(item.title)
            setSelection(text.length)
            hint = AppStrings.get(R.string.bl_nome_da_pasta)
            isSingleLine = true
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(requireContext()).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_renomear_pasta))
            .setView(box)
            .setPositiveButton(AppStrings.get(R.string.bl_salvar)) { _, _ ->
                ProfilePathManager.renameFolder(item.id, input.text.toString())
                updateGameDirLabel()
                onDone()
            }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private fun confirmRemoveGameDir(item: com.matheustgp.brasillauncher.feature.customprofilepath.ProfileItem, onRemoved: () -> Unit) {
        AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_tirar_pasta_titulo, item.title))
            .setMessage(AppStrings.get(R.string.bl_tirar_pasta_msg))
            .setPositiveButton(AppStrings.get(R.string.bl_tirar_da_lista)) { _, _ ->
                ProfilePathManager.removeFolder(item.id)
                onRemoved()
            }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    /** Troca para outra pasta salva (ou a padrão) e recarrega as versões dela. */
    private fun switchGameDir(id: String) {
        ProfilePathManager.useFolder(id)
        afterGameDirChange()
    }

    private fun afterGameDirChange() {
        StoragePermissionsUtils.checkPermissions(requireContext())
        VersionsManager.refresh("GameDirChanged", true)
        updateGameDirLabel()
        toast(AppStrings.get(R.string.bl_pasta_do_jogo, gameDirText()))
    }

    private fun formatSize(bytes: Long): String = android.text.format.Formatter.formatFileSize(requireContext(), bytes)

    private fun showGameDirDialog() {
        val custom = ProfilePathManager.isCustom()
        val view = layoutInflater.inflate(R.layout.dialog_game_dir, null)
        val dialog = AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme).setView(view).create()

        val path = gameDirText()
        view.findViewById<TextView>(R.id.gd_chip).text = if (custom) AppStrings.get(R.string.bl_personalizada) else AppStrings.get(R.string.bl_padrao)
        view.findViewById<TextView>(R.id.gd_path).text = path
        // "Usar a padrão" agora é a primeira linha da lista de pastas
        view.findViewById<View>(R.id.gd_reset).visibility = View.GONE
        fillGameDirFolders(view.findViewById(R.id.gd_folders), dialog)
        view.findViewById<View>(R.id.gd_open).setOnClickListener { OpenFolder.open(requireContext(), File(ProfilePathHome.getGameHome())) }
        view.findViewById<View>(R.id.gd_close).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.gd_pick).setOnClickListener { dialog.dismiss(); pickGameDir.launch(null) }

        // Espaço do armazenamento e quanto o jogo ocupa: lido em segundo plano (a pasta pode ser grande)
        val bar = view.findViewById<ProgressBar>(R.id.gd_bar)
        val storage = view.findViewById<TextView>(R.id.gd_storage)
        val usage = view.findViewById<TextView>(R.id.gd_usage)
        storage.text = AppStrings.get(R.string.bl_calculando_espaco)
        usage.text = ""
        Thread {
            var existing: java.io.File? = java.io.File(path)
            while (existing != null && !existing.exists()) existing = existing.parentFile
            val total = existing?.let { runCatching { it.totalSpace }.getOrDefault(0L) } ?: 0L
            val free = existing?.let { runCatching { it.usableSpace }.getOrDefault(0L) } ?: 0L
            val used = runCatching { java.io.File(path).walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
            activity?.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                if (total > 0) {
                    bar.progress = (((total - free).toDouble() / total) * 1000).toInt()
                    storage.text = AppStrings.get(R.string.bl_livres_de, formatSize(free), formatSize(total))
                } else {
                    bar.visibility = View.GONE
                    storage.text = AppStrings.get(R.string.bl_espaco_indisponivel)
                }
                usage.text = AppStrings.get(R.string.bl_o_jogo_ocupa_aqui, formatSize(used))
            }
        }.start()
        dialog.show()
    }

    private fun onGameDirPicked(uri: Uri) {
        val path = ProfilePathManager.pathFromTreeUri(uri)
        if (path == null) {
            toast(AppStrings.get(R.string.bl_escolha_uma_pasta_do_armazenamento_do))
            return
        }
        val context = requireContext()
        val appStorage = context.getExternalFilesDir(null)?.parentFile?.absolutePath
        val insideApp = appStorage != null && path.startsWith(appStorage)
        if (!insideApp && !hasAllFilesAccess()) {
            // Fora da pasta do app o Android exige "acesso a todos os arquivos"; termina de aplicar ao voltar
            pendingGameDir = path
            toast(AppStrings.get(R.string.bl_permita_o_acesso_a_todos_os))
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            startActivity(intent)
            return
        }
        applyGameDir(path)
    }

    private fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else StoragePermissionsUtils.hasStoragePermissions(requireContext())

    /** [path] = nova pasta (pai do .minecraft); `null` volta para a pasta padrão do app. */
    private fun applyGameDir(path: String?) {
        if (path == null) {
            ProfilePathManager.useDefaultRoot()
        } else if (ProfilePathManager.addFolder(path) == null) {
            toast(AppStrings.get(R.string.bl_nao_foi_possivel_gravar_nessa_pasta))
            return
        }
        afterGameDirChange()
    }

    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()

    override fun onResume() {
        super.onResume()
        // Voltou das configurações de permissão: conclui a troca de pasta que ficou esperando
        val pending = pendingGameDir ?: return
        if (hasAllFilesAccess()) {
            pendingGameDir = null
            applyGameDir(pending)
        }
    }
    private fun loadVersions() {
        // Já carregada nesta sessão: preenche logo depois do primeiro quadro (a tela aparece antes, sem travar a troca)
        AsyncVersionList.getCached()?.let { cachedList ->
            binding.version.post {
                if (_binding == null) return@post
                versionsLoaded = true
                shownList = cachedList
                adapter.refreshVersions(cachedList.versions.toList())
                updateEmptyState()
            }
        }
        // Confere em segundo plano se há uma lista mais nova (no máximo uma vez por dia vai à rede)
        AsyncVersionList().getVersionList(
            { versionList ->
                activity?.runOnUiThread {
                    if (_binding == null) return@runOnUiThread
                    if (versionList == null) return@runOnUiThread
                    // A mesma lista já mostrada (do cache): não refaz os cards
                    if (shownList === versionList) return@runOnUiThread
                    shownList = versionList
                    versionsLoaded = true
                    adapter.refreshVersions(versionList.versions.toList())
                }
            },
            false
        )
    }

    private fun updateEmptyState() {
        val binding = _binding ?: return
        binding.versionEmpty.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
        // A aba Rust não depende do manifesto da Mojang: nunca fica "carregando"
        binding.versionEmpty.text =
            if (versionsLoaded || adapter.isRustTab) AppStrings.get(R.string.bl_nenhuma_versao_encontrada) else AppStrings.get(R.string.bl_carregando_versoes)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
