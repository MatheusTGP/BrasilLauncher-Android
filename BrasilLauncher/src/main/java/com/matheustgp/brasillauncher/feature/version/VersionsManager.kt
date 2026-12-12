package com.matheustgp.brasillauncher.feature.version

import com.matheustgp.brasillauncher.modloader.install.ForgeOptiFine
import android.content.Context
import com.matheustgp.brasillauncher.BuildConfig
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.event.RefreshVersionsEvent
import com.matheustgp.brasillauncher.event.RefreshVersionsEvent.MODE.END
import com.matheustgp.brasillauncher.event.RefreshVersionsEvent.MODE.START
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.FavoritesVersionUtils
import com.matheustgp.brasillauncher.feature.version.VersionInfoUtils
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.EditTextDialog
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.file.FileTools
import com.matheustgp.brasillauncher.utils.stringutils.SortStrings
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import org.greenrobot.eventbus.EventBus
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

object VersionsManager {
    private val versions = CopyOnWriteArrayList<Version>()

    lateinit var currentGameInfo: CurrentGameInfo
        private set

    /** Versões achadas pelo refresh em andamento: a lista pública só é trocada no fim, já ordenada e com a versão atual lida. */
    private val pendingVersions = ArrayList<Version>()

    private val coroutineScope = CoroutineScope(Dispatchers.IO + CoroutineName("VersionsManager"))
    private val refreshMutex = Mutex()
    private var isRefreshing: Boolean = false
    private var lastRefreshTime = 0L

    @JvmStatic
    fun canRefresh() = !isRefreshing && ZHTools.getCurrentTimeMillis() - lastRefreshTime > 500

    fun getVersions() = versions.toList()

    fun isVersionExists(versionName: String, checkJson: Boolean = false): Boolean {
        val folder = File(ProfilePathHome.getVersionsHome(), versionName)
        return if (checkJson) File(folder, "${folder.name}.json").exists()
        else folder.exists()
    }

    /**
     * Recarrega a lista em segundo plano; o RefreshVersionsEvent chega fora da thread de UI.
     * @param tag quem pediu o refresh (para o log)
     */
    fun refresh(tag: String, refreshVersionInfo: Boolean = false) {
        Logging.i("VersionsManager", "$tag initiated the refresh version task")
        coroutineScope.launch {
            refreshMutex.withLock {
                lastRefreshTime = ZHTools.getCurrentTimeMillis()
                handleRefreshOperation(refreshVersionInfo)
            }
        }
    }

    private fun handleRefreshOperation(refreshVersionInfo: Boolean) {
        isRefreshing = true
        EventBus.getDefault().post(RefreshVersionsEvent(START))

        pendingVersions.clear()

        // Forge + OptiFine: o OptiFine entra em "mods" quando o instalador do Forge já terminou
        runCatching { ForgeOptiFine.applyPending() }

        val versionsHome: String = ProfilePathHome.getVersionsHome()
        File(versionsHome).listFiles()?.forEach { versionFile ->
            runCatching {
                processVersionFile(versionsHome, versionFile, refreshVersionInfo)
            }
        }

        pendingVersions.sortWith { o1, o2 ->
            var sort = -SortStrings.compareClassVersions(
                o1.getVersionInfo()?.minecraftVersion ?: o1.getVersionName(),
                o2.getVersionInfo()?.minecraftVersion ?: o2.getVersionName()
            )
            if (sort == 0) sort = SortStrings.compareChar(o1.getVersionName(), o2.getVersionName())
            sort
        }

        // Depois da primeira passada completa do processo, os VersionInfo já estão no formato atual
        if (!BuildConfig.DEBUG) infoReaderChanged = false

        currentGameInfo = CurrentGameInfo.refreshCurrentInfo()
        // Antes a lista pública era esvaziada no começo e enchida aos poucos: o Início lia uma lista pela metade e pedia a
        // versão atual antes de currentGameInfo existir (UninitializedPropertyAccessException a cada abertura) e, sem ela,
        // salvava a primeira versão da lista como escolhida. Agora a troca acontece de uma vez, já com tudo pronto.
        versions.clear()
        versions.addAll(pendingVersions)
        pendingVersions.clear()

        EventBus.getDefault().post(RefreshVersionsEvent(END))
        isRefreshing = false
    }

    /** `null` até a primeira conferência do processo; depois, se o leitor do VersionInfo pode ter mudado (app atualizado). */
    @Volatile private var infoReaderChanged: Boolean? = null

    private fun isVersionInfoStale(jsonFile: File, infoFile: File): Boolean {
        if (!infoFile.exists()) return true
        if (infoReaderChanged == null) {
            val marker = File(PathManager.DIR_DATA, "versioninfo.schema")
            val current = ZHTools.getVersionCode().toString()
            // Em build de debug sempre refaz: quem desenvolve pode ter mudado a leitura sem mudar o número da versão
            val changed = BuildConfig.DEBUG || runCatching { marker.readText().trim() }.getOrNull() != current
            if (changed && !BuildConfig.DEBUG) runCatching { marker.writeText(current) }
            infoReaderChanged = changed
        }
        return infoReaderChanged == true || infoFile.lastModified() < jsonFile.lastModified()
    }

    private fun processVersionFile(versionsHome: String, versionFile: File, refreshVersionInfo: Boolean) {
        if (versionFile.exists() && versionFile.isDirectory) {
            var isVersion = false

            // É uma versão se tiver o .json
            val jsonFile = File(versionFile, "${versionFile.name}.json")
            if (jsonFile.exists() && jsonFile.isFile) {
                isVersion = true
                val versionInfoFile = File(getBrasilVersionPath(versionFile), "VersionInfo.json")
                // Refazer o VersionInfo.json (ler e interpretar o JSON inteiro da versão) para todas as versões a cada
                // abertura do app era trabalho jogado fora: só precisa se o JSON da versão mudou, ou se o app foi atualizado
                if (refreshVersionInfo && isVersionInfoStale(jsonFile, versionInfoFile)) FileUtils.deleteQuietly(versionInfoFile)
                if (!versionInfoFile.exists()) {
                    VersionInfoUtils.parseJson(jsonFile)?.save(versionFile)
                }
            }

            val versionConfig = VersionConfig.parseConfig(versionFile)

            val version = Version(
                versionsHome,
                versionFile.absolutePath,
                versionConfig,
                isVersion
            )
            pendingVersions.add(version)

            Logging.i("VersionsManager", "Identified and added version: ${version.getVersionName()}, " +
                    "Path: (${version.getVersionPath()}), " +
                    "Info: ${version.getVersionInfo()?.getInfoString()}")
        }
    }

    fun getCurrentVersion(): Version? {
        // Sem a versão escolhida lida (primeiro refresh ainda rodando) não dá para saber qual é: não escolhe a primeira
        if (versions.isEmpty() || !::currentGameInfo.isInitialized) return null

        // Não grava a primeira como escolhida: a salva pode só não estar na lista ainda (versão recém-baixada, com o
        // refresh em andamento) e seria trocada para sempre pela primeira da lista
        fun returnVersionByFirst(): Version? = versions.find { it.isValid() }

        return runCatching {
            val versionString = currentGameInfo.version
            getVersion(versionString) ?: run {
                return returnVersionByFirst()
            }
        }.getOrElse { e ->
            Logging.e("Get Current Version", Tools.printToString(e))
            returnVersionByFirst()
        }
    }

    /** Tira [versionName] da lista na hora (versão excluída), sem esperar o refresh que roda em segundo plano. */
    fun forgetVersion(versionName: String) {
        versions.removeAll { it.getVersionName() == versionName }
    }

    fun getBrasilVersionPath(version: Version) = PathManager.versionMetaDir(version.getVersionPath())

    fun getBrasilVersionPath(folder: File) = PathManager.versionMetaDir(folder)

    fun getVersionIconFile(version: Version) = File(getBrasilVersionPath(version), "VersionIcon.png")

    fun getVersionPath(name: String) = File(ProfilePathHome.getVersionsHome(), name)

    fun selectCurrentVersion(versionName: String) {
        runCatching {
            currentGameInfo.apply {
                version = versionName
                saveCurrentInfo()
            }
        }.onFailure { e -> Logging.e("Save Current Version", Tools.printToString(e)) }
    }

    private fun validateVersionName(
        context: Context,
        newName: String,
        versionInfo: VersionInfo?
    ): String? {
        return when {
            isVersionExists(newName, true) ->
                context.getString(R.string.version_install_exists)
            versionInfo?.loaderInfo?.takeIf { it.isNotEmpty() }?.let {
                // Com mod loader, não deixa usar o nome da versão vanilla (daria conflito)
                newName == versionInfo.minecraftVersion
            } ?: false ->
                context.getString(R.string.version_install_cannot_use_mc_name)
            else -> null
        }
    }

    /** Abre o diálogo de renomear (chamar na thread de UI). */
    fun openRenameDialog(context: Context, version: Version, beforeRename: (() -> Unit)? = null) {
        EditTextDialog.Builder(context)
            .setTitle(R.string.version_manager_rename)
            .setEditText(version.getVersionName())
            .setAsRequired()
            .setConfirmListener { editText, _ ->
                val string = editText.text.toString()

                if (string == version.getVersionName()) return@setConfirmListener true

                if (FileTools.isFilenameInvalid(editText)) {
                    return@setConfirmListener false
                }

                val error = validateVersionName(context, string, version.getVersionInfo())
                error?.let {
                    editText.error = it
                    return@setConfirmListener false
                }

                beforeRename?.invoke()
                renameVersion(version, string)

                true
            }.showDialog()
    }

    /** Não valida o nome: quem chama já validou. */
    private fun renameVersion(version: Version, name: String) {
        val currentVersionName = getCurrentVersion()?.getVersionName()
        if (version.getVersionName() == currentVersionName) selectCurrentVersion(name)

        FavoritesVersionUtils.renameVersion(version.getVersionName(), name)

        val versionFolder = version.getVersionPath()
        val renameFolder = File(ProfilePathHome.getVersionsHome(), name)

        // Se já existe uma pasta com o novo nome, ela precisa ser apagada antes
        FileUtils.deleteQuietly(renameFolder)

        val originalName = versionFolder.name

        FileTools.renameFile(versionFolder, renameFolder)

        val versionJsonFile = File(renameFolder, "$originalName.json")
        val versionJarFile = File(renameFolder, "$originalName.jar")
        val renameJsonFile = File(renameFolder, "$name.json")
        val renameJarFile = File(renameFolder, "$name.jar")

        FileTools.renameFile(versionJsonFile, renameJsonFile)
        FileTools.renameFile(versionJarFile, renameJarFile)

        FileUtils.deleteQuietly(versionFolder)

        refresh("VersionsManager:renameVersion")
    }

    fun openCopyDialog(context: Context, version: Version) {
        val dialog = ZHTools.createTaskRunningDialog(context)
        EditTextDialog.Builder(context)
            .setTitle(R.string.version_manager_copy)
            .setMessage(R.string.version_manager_copy_tip)
            .setCheckBoxText(R.string.version_manager_copy_all)
            .setShowCheckBox(true)
            .setEditText(version.getVersionName())
            .setAsRequired()
            .setConfirmListener { editText, checked ->
                val string = editText.text.toString()

                if (string == version.getVersionName()) return@setConfirmListener true

                if (FileTools.isFilenameInvalid(editText)) {
                    return@setConfirmListener false
                }

                val error = validateVersionName(context, string, version.getVersionInfo())
                error?.let {
                    editText.error = it
                    return@setConfirmListener false
                }

                Task.runTask {
                    copyVersion(version, string, checked)
                }.beforeStart(TaskExecutors.getAndroidUI()) {
                    dialog.show()
                }.onThrowable { e ->
                    Tools.showErrorRemote(e)
                }.finallyTask(TaskExecutors.getAndroidUI()) {
                    dialog.dismiss()
                    refresh("VersionsManager:openCopyDialog")
                }.execute()
                true
            }.showDialog()
    }

    private fun copyVersion(version: Version, name: String, copyAllFile: Boolean) {
        val versionsFolder = version.getVersionsFolder()
        val newVersion = File(versionsFolder, name)

        val originalName = version.getVersionName()

        val newJsonFile = File(newVersion, "$name.json")
        val newJarFile = File(newVersion, "$name.jar")

        val originalVersionFolder = version.getVersionPath()
        if (copyAllFile) {
            FileUtils.copyDirectory(originalVersionFolder, newVersion)
            val jsonFile = File(newVersion, "$originalName.json")
            val jarFile = File(newVersion, "$originalName.jar")
            if (jsonFile.exists()) jsonFile.renameTo(newJsonFile)
            if (jarFile.exists()) jarFile.renameTo(newJarFile)
        } else {
            val originalJsonFile = File(originalVersionFolder, "$originalName.json")
            val originalJarFile = File(originalVersionFolder, "$originalName.jar")
            newVersion.mkdirs()
            // versions/1.21.3/1.21.3.json -> versions/name/name.json
            if (originalJsonFile.exists()) originalJsonFile.copyTo(newJsonFile)
            // versions/1.21.3/1.21.3.jar -> versions/name/name.jar
            if (originalJarFile.exists()) originalJarFile.copyTo(newJarFile)
        }

        version.getVersionConfig().copy().let { config ->
            config.setVersionPath(newVersion)
            config.setIsolationType(VersionConfig.IsolationType.ENABLE)
            config.saveWithThrowable()
        }
    }

    private fun getVersion(name: String?): Version? {
        name?.let { versionName ->
            return versions.find { it.getVersionName() == versionName }?.takeIf { it.isValid() }
        }
        return null
    }
}