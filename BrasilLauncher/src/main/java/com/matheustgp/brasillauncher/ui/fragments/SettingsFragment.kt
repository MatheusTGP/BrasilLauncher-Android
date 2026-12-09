package com.matheustgp.brasillauncher.ui.fragments

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.Bundle
import com.matheustgp.brasillauncher.utils.DownloadNotifier
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.ui.adapters.SettingsAdapter
import com.matheustgp.brasillauncher.ui.navigateToTopLevel
import com.matheustgp.brasillauncher.ui.fragments.SettingCategory
import com.matheustgp.brasillauncher.ui.fragments.SettingsCatalog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentSettingsBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingsCategoryBinding
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.controls.CursorShapesDialog
import com.matheustgp.brasillauncher.controls.MouseCursors
import com.matheustgp.brasillauncher.ui.dialog.SelectMouseDialog
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.file.FileTools
import com.matheustgp.brasillauncher.utils.image.ImageUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.File

/**
 * Tela de configurações: categorias à esquerda e as opções da categoria escolhida à direita.
 * As opções vêm de [SettingsCatalog] e são salvas na hora nas unidades de [com.matheustgp.brasillauncher.setting.AllSettings].
 */
class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = requireNotNull(_binding)

    private lateinit var categories: List<SettingCategory>
    private lateinit var openImageLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var runJarLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var itemsAdapter: SettingsAdapter
    private lateinit var micPermissionLauncher: ActivityResultLauncher<String>
    private var micDeniedOnce = false
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>
    private var notificationDeniedOnce = false

    private fun createItemsAdapter() = SettingsAdapter { action ->
        when (action) {
            SettingsCatalog.ACTION_OPEN_RENDERER -> navigateToTopLevel(R.id.rendererFragment)
            SettingsCatalog.ACTION_MOUSE_PICK -> {
                MouseCursors.ensureDefaults()
                SelectMouseDialog(requireActivity(), object : SelectMouseDialog.MouseSelectedListener {
                    override fun onSelectedListener() {
                        if (_binding != null) itemsAdapter.refreshMousePreview()
                    }
                }).show()
            }
            SettingsCatalog.ACTION_MOUSE_IMPORT -> openImageLauncher.launch(arrayOf("image/*"))
            SettingsCatalog.ACTION_MOUSE_SHAPES -> CursorShapesDialog.show(requireActivity())
            SettingsCatalog.ACTION_MIC_PERMISSION -> requestMicrophone()
            SettingsCatalog.ACTION_NOTIFICATION_PERMISSION -> requestNotifications()
            SettingsCatalog.ACTION_RUN_JAR -> runJarLauncher.launch(arrayOf("*/*"))
            SettingsCatalog.ACTION_CLEANER -> com.matheustgp.brasillauncher.cleaner.CacheCleanerDialog.show(requireActivity())
            // "*/*": JSON e ZIP aparecem com tipos diferentes conforme o app de arquivos
            SettingsCatalog.ACTION_CONTROLS_IMPORT -> importControlsLauncher.launch(arrayOf("*/*"))
            SettingsCatalog.ACTION_CHECK_UPDATES -> com.matheustgp.brasillauncher.feature.update.LauncherUpdater.checkNow(requireActivity())
        }
    }

    private lateinit var importControlsLauncher: ActivityResultLauncher<Array<String>>

    /** Importa um layout de controles (Pojav/Zalith, Mojo ou Toque Horizon) e já o seleciona. */
    private fun importControls(uri: Uri) {
        val context = requireActivity()
        val dialog = ZHTools.createTaskRunningDialog(context)
        Task.runTask {
            com.matheustgp.brasillauncher.controls.ControlImporter.import(context, uri)
        }.beforeStart(TaskExecutors.getAndroidUI()) {
            dialog.show()
        }.ended(TaskExecutors.getAndroidUI()) { result ->
            val message = when (result) {
                is com.matheustgp.brasillauncher.controls.ControlImporter.Result.Layout -> {
                    AllSettings.defaultCtrl.put(result.file.absolutePath).save()
                    AppStrings.get(R.string.bl_controles_importado, result.file.nameWithoutExtension)
                }
                is com.matheustgp.brasillauncher.controls.ControlImporter.Result.Horizon -> {
                    com.matheustgp.brasillauncher.controls.ControlsRepository.entries()
                        .firstOrNull { com.matheustgp.brasillauncher.horizontouch.HorizonTouch.isHorizonLayout(it.path) }
                        ?.let { com.matheustgp.brasillauncher.controls.ControlsRepository.select(it) }
                    AppStrings.get(R.string.bl_controles_importado_horizon)
                }
                else -> null
            }
            if (_binding != null) itemsAdapter.refreshControls()
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }.onThrowable { e ->
            com.matheustgp.brasillauncher.utils.Logging.e("ControlImporter", "Import failed: ${e.message}")
            TaskExecutors.getAndroidUI().execute {
                Toast.makeText(context, AppStrings.get(R.string.bl_controles_importar_falhou), Toast.LENGTH_LONG).show()
            }
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.execute()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        itemsAdapter = createItemsAdapter()
        notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            notificationDeniedOnce = !granted
            if (_binding != null) itemsAdapter.refreshMic()
        }
        micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            micDeniedOnce = !granted
            if (_binding != null) itemsAdapter.refreshMic()
        }
        // Executar .jar: o arquivo escolhido abre na tela Java GUI (a mesma dos instaladores de mod loaders)
        runJarLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { Tools.launchModInstaller(requireActivity(), it) }
        }
        openImageLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { importMouseImage(it) }
        }
        importControlsLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { importControls(it) }
        }
    }

    /** Copia a imagem escolhida para a pasta de cursores do launcher e já a seleciona. */
    private fun importMouseImage(uri: Uri) {
        val context = requireActivity()
        val dialog = ZHTools.createTaskRunningDialog(context)
        Task.runTask {
            val folder = File(PathManager.DIR_CUSTOM_MOUSE).also { if (!it.exists()) it.mkdirs() }
            val file = FileTools.copyFileInBackground(context, uri, folder.absolutePath)
            if (ImageUtils.isImage(file)) {
                AllSettings.customMouse.put(file.name).save()
                true
            } else {
                FileUtils.deleteQuietly(file)
                false
            }
        }.beforeStart(TaskExecutors.getAndroidUI()) {
            dialog.show()
        }.ended(TaskExecutors.getAndroidUI()) { imported ->
            if (_binding != null) itemsAdapter.refreshMousePreview()
            Toast.makeText(
                context,
                if (imported == true) AppStrings.get(R.string.bl_cursor_importado_e_selecionado) else AppStrings.get(R.string.bl_o_arquivo_escolhido_nao_e_uma),
                Toast.LENGTH_SHORT
            ).show()
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.execute()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        categories = SettingsCatalog.categories(requireContext())
        selectedIndex = selectedIndex.coerceIn(categories.indices)

        val categoryAdapter = CategoryAdapter()
        binding.settingsCategories.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = categoryAdapter
            itemAnimator = null
        }
        binding.settingsItems.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = itemsAdapter
            itemAnimator = null
        }
        showCategory(selectedIndex)
    }

    private fun showCategory(index: Int) {
        val category = categories[index]
        binding.settingsPanelTitle.text = category.title
        itemsAdapter.setItems(category.items)
        binding.settingsItems.scrollToPosition(0)
    }

    private inner class CategoryAdapter : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {
        override fun getItemCount() = categories.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemSettingsCategoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val category = categories[position]
            holder.binding.categoryTitle.text = category.title
            holder.binding.categorySummary.text = category.summary
            holder.binding.categoryIcon.setImageResource(category.icon)
            holder.binding.categoryCard.isSelected = position == selectedIndex
            holder.itemView.setOnClickListener {
                val clicked = holder.bindingAdapterPosition
                if (clicked == RecyclerView.NO_POSITION || clicked == selectedIndex) return@setOnClickListener
                val previous = selectedIndex
                selectedIndex = clicked
                notifyItemChanged(previous)
                notifyItemChanged(clicked)
                showCategory(clicked)
            }
        }

        inner class ViewHolder(val binding: ItemSettingsCategoryBinding) : RecyclerView.ViewHolder(binding.root)
    }

    /** Pede a permissão do microfone; se o Android não deixa mais perguntar, abre as configurações do app. */
    private fun requestMicrophone() {
        val context = requireContext()
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        when {
            granted -> itemsAdapter.refreshMic()
            micDeniedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> {
                Toast.makeText(context, AppStrings.get(R.string.bl_ative_o_microfone_nas_permissoes_do), Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
            else -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /**
     * Pede a permissão de notificações (Android 13+). Se já foi negada, ou o sistema não pergunta mais (ou é um Android
     * mais antigo, em que só existe a chave geral do app), abre as configurações de notificação do app.
     */
    private fun requestNotifications() {
        val context = requireContext()
        if (DownloadNotifier.areEnabled(context)) {
            Toast.makeText(context, AppStrings.get(R.string.bl_as_notificacoes_ja_estao_permitidas), Toast.LENGTH_SHORT).show()
            return
        }
        val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationDeniedOnce &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (canAsk) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            Toast.makeText(context, AppStrings.get(R.string.bl_ative_as_notificacoes_do_app), Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // Voltando das configurações do app, a permissão pode ter mudado
        if (_binding != null) itemsAdapter.refreshMic()
    }

    override fun onStop() {
        super.onStop()
        itemsAdapter.stopMicTest()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        /** Lembra a categoria aberta ao sair e voltar para a tela. */
        @SuppressLint("StaticFieldLeak")
        var selectedIndex = 0
    }
}
