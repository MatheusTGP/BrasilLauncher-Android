package com.matheustgp.brasillauncher.feature.customprofilepath

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfileItem
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.utils.StoragePermissionsUtils
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.io.FileWriter

object ProfilePathManager {
    private val defaultPath: String = PathManager.DIR_GAME_HOME
    private var profilePathData: MutableList<ProfileItem> = mutableListOf()

    fun refreshPath() {
        val configFile = PathManager.FILE_PROFILE_PATH
        if (!configFile.exists()) return

        val json = Tools.read(configFile).takeIf { it.isNotEmpty() } ?: return
        profilePathData = parseProfileData(json)
    }

    private fun parseProfileData(json: String): MutableList<ProfileItem> {
        val jsonObject = JsonParser.parseString(json).asJsonObject
        return jsonObject.entrySet().mapNotNull { (key, value) ->
            runCatching {
                val profilePath = Tools.GLOBAL_GSON.fromJson(value, ProfilePathJsonObject::class.java)
                ProfileItem(key, profilePath.title, profilePath.path)
            }.onFailure { e ->
                Logging.e("parseProfileItem", "Failed to parse profile item: $key", e)
            }.getOrNull()
        }.toMutableList()
    }

    fun getCurrentPath(): String {
        if (!StoragePermissionsUtils.checkPermissions()) return defaultPath

        val profileId = AllSettings.launcherProfile.getValue()
        val path = if (profileId == "default") defaultPath else findProfilePath(profileId) ?: defaultPath

        createNoMediaFile(path)
        return path
    }

    private fun findProfilePath(profileId: String): String? {
        if (profilePathData.isEmpty()) refreshPath()
        return profilePathData.firstOrNull { it.id == profileId }?.path
    }

    /** Pastas em que o .nomedia já foi conferido neste processo (getCurrentPath é chamado milhares de vezes ao conferir os assets). */
    private val noMediaChecked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun createNoMediaFile(path: String) {
        if (!noMediaChecked.add(path)) return
        val noMediaFile = File(path, ".nomedia")
        if (!noMediaFile.exists()) {
            runCatching { noMediaFile.createNewFile() }
                .onFailure { e -> Logging.e("createNoMedia", "Failed to create .nomedia in $path", e) }
        }
    }

    // ---- Pastas do jogo escolhidas pelo usuário ----
    // Cada pasta é a PAI de um `.minecraft` (o jogo fica em `<pasta>/.minecraft`), com as próprias versões, mundos e
    // mods. Por baixo usa o mecanismo de perfis de caminho de sempre: cada pasta salva é um perfil (id + nome + caminho)
    // e o perfil "default" é a pasta do app. Versões antigas guardavam só uma, com o id "custom", que continua valendo.

    const val DEFAULT_ID = "default"

    /** Pasta padrão (dentro do armazenamento do app); o jogo fica em `<padrão>/.minecraft`. */
    fun getDefaultRoot(): String = defaultPath

    /** Id da pasta em uso ([DEFAULT_ID] = pasta do app). */
    fun getCurrentId(): String {
        val id = AllSettings.launcherProfile.getValue()
        return if (id != DEFAULT_ID && findProfilePath(id) != null) id else DEFAULT_ID
    }

    /** `true` quando uma pasta escolhida pelo usuário está em uso. */
    fun isCustom(): Boolean = getCurrentId() != DEFAULT_ID

    /** Pasta escolhida em uso (pai do `.minecraft`), ou `null` se usa a padrão. */
    fun getCustomRoot(): String? = getCurrentId().takeIf { it != DEFAULT_ID }?.let { findProfilePath(it) }

    /** Pastas salvas pelo usuário (sem a padrão), na ordem em que foram adicionadas. */
    fun getFolders(): List<ProfileItem> {
        if (profilePathData.isEmpty()) refreshPath()
        return profilePathData.filter { it.id != DEFAULT_ID }.map { ProfileItem(it.id, it.title, it.path) }
    }

    /**
     * Salva [path] na lista (ou reaproveita a entrada que já tem esse caminho) e passa a usá-la. Cria a pasta se preciso.
     * @return o id da pasta, ou `null` se não der para gravar nela.
     */
    fun addFolder(path: String, title: String? = null): String? {
        val dir = File(path)
        if (!dir.exists() && !dir.mkdirs()) return null
        if (!dir.isDirectory || !dir.canWrite()) return null
        if (profilePathData.isEmpty()) refreshPath()
        val existing = profilePathData.firstOrNull { File(it.path).absolutePath == dir.absolutePath }
        val id = existing?.id ?: "dir-${System.currentTimeMillis()}"
        if (existing == null) {
            val name = title?.takeIf { it.isNotBlank() } ?: dir.name.ifBlank { AppStrings.get(R.string.bl_pasta_escolhida) }
            profilePathData.add(ProfileItem(id, name, dir.absolutePath))
            save()
        }
        useFolder(id)
        return id
    }

    /** Passa a usar a pasta salva [id] (ou a padrão, com [DEFAULT_ID]). */
    fun useFolder(id: String) {
        AllSettings.launcherProfile.put(if (id == DEFAULT_ID || findProfilePath(id) == null) DEFAULT_ID else id).save()
    }

    /** Volta para a pasta padrão do app (as pastas salvas continuam na lista). */
    fun useDefaultRoot() = useFolder(DEFAULT_ID)

    fun renameFolder(id: String, title: String) {
        val item = profilePathData.firstOrNull { it.id == id } ?: return
        item.title = title.trim().ifEmpty { item.title }
        save()
    }

    /** Tira a pasta da lista; os arquivos dela ficam onde estão. Se estava em uso, volta para a padrão. */
    fun removeFolder(id: String) {
        if (id == DEFAULT_ID) return
        val wasCurrent = getCurrentId() == id
        profilePathData.removeAll { it.id == id }
        save()
        if (wasCurrent) useDefaultRoot()
    }

    /**
     * Converte a pasta escolhida no seletor de pastas do Android (`content://com.android.externalstorage.documents/tree/...`)
     * em um caminho de arquivo. Só entende armazenamento interno (`primary`) e cartões SD/USB (volumes `XXXX-XXXX`).
     */
    fun pathFromTreeUri(uri: android.net.Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val documentId = runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val volume = documentId.substringBefore(':')
        val subPath = documentId.substringAfter(':', "")
        val root = if (volume.equals("primary", ignoreCase = true)) android.os.Environment.getExternalStorageDirectory().absolutePath
        else "/storage/$volume"
        return if (subPath.isEmpty()) root else "$root/$subPath"
    }

    fun save() {
        save(profilePathData)
    }

    fun save(items: List<ProfileItem>) {
        val jsonObject = JsonObject()

        items.forEach { item ->
            if (item.id == "default") return@forEach
            val profilePathJsonObject = ProfilePathJsonObject(item.title, item.path)
            jsonObject.add(item.id, Tools.GLOBAL_GSON.toJsonTree(profilePathJsonObject))
        }

        runCatching {
            FileWriter(PathManager.FILE_PROFILE_PATH).use { writer ->
                Tools.GLOBAL_GSON.toJson(jsonObject, writer)
            }
        }.onFailure { e ->
            Logging.e("Write Profile", "Failed to write to game path configuration", e)
        }
    }
}
