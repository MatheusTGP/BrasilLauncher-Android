package com.matheustgp.brasillauncher.feature.version

import android.os.Parcel
import android.os.Parcelable
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.mod.parser.ModChecker
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import java.io.File


// Versão do Minecraft, diferenciada pelo nome da versão
class Version(
    private val versionsFolder: String,
    private val versionPath: String,
    private val versionConfig: VersionConfig,
    private val isValid: Boolean
) :Parcelable {
    /** Abre o jogo tratando a conta atual como offline. */
    var offlineAccountLogin: Boolean = false

    var modCheckResult: ModChecker.ModCheckResult? = null

    fun getVersionsFolder(): String = versionsFolder

    fun getVersionPath(): File = File(versionPath)

    fun getVersionName(): String = getVersionPath().name

    fun getVersionConfig() = versionConfig

    fun isValid() = isValid && getVersionPath().exists()

    fun isIsolation() = versionConfig.isIsolation()

    fun getGameDir(): File {
        return if (versionConfig.isIsolation()) versionConfig.getVersionPath()
        // Sem isolamento: usa a pasta personalizada ou, se não houver, a .minecraft padrão
        else if (versionConfig.getCustomPath().isNotEmpty()) File(versionConfig.getCustomPath())
        else File(ProfilePathHome.getGameHome())
    }

    private fun String.getValueOrDefault(default: String): String = this.takeIf { it.isNotEmpty() } ?: default

    fun getRenderer(): String = versionConfig.getRenderer().getValueOrDefault(AllSettings.renderer.getValue())

    fun getDriver(): String = versionConfig.getDriver().getValueOrDefault(AllSettings.driver.getValue())

    fun getJavaDir(): String = versionConfig.getJavaDir().getValueOrDefault(AllSettings.defaultRuntime.getValue())

    /** RAM do Java em MB: a da instância (otimizador ou tela da instância) ou, se não tiver, a global. */
    fun getRamAllocation(): Int = versionConfig.getRamAllocation().takeIf { it > 0 } ?: AllSettings.ramAllocation.value.getValue()

    fun getJavaArgs(): String = versionConfig.getJavaArgs().getValueOrDefault(AllSettings.javaArgs.getValue())

    fun getControl(): String {
        val configControl = versionConfig.getControl().removeSuffix("./")
        return if (configControl.isNotEmpty()) File(PathManager.DIR_CTRLMAP_PATH, configControl).absolutePath
        else File(AllSettings.defaultCtrl.getValue()).absolutePath
    }

    fun getCustomInfo(): String = versionConfig.getCustomInfo().getValueOrDefault(AllSettings.versionCustomInfo.getValue())
        .replace("[br_version]", ZHTools.getVersionName()).replace("[zl_version]", ZHTools.getVersionName())

    /**
     * Informações da versão (Minecraft e loaders), do `VersionInfo.json`. É chamado várias vezes por tela (ordenação,
     * seletor, lançamento...), então o resultado fica em memória e só é lido de novo se o arquivo mudar.
     */
    fun getVersionInfo(): VersionInfo? {
        val infoFile = File(VersionsManager.getBrasilVersionPath(this), "VersionInfo.json")
        return VersionInfoCache.get(infoFile)
    }

    private fun Boolean.getInt(): Int = if (this) 1 else 0

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeStringList(listOf(versionsFolder, versionPath))
        dest.writeParcelable(versionConfig, flags)
        dest.writeInt(isValid.getInt())
        dest.writeInt(offlineAccountLogin.getInt())
        dest.writeParcelable(modCheckResult, flags)
    }

    companion object CREATOR : Parcelable.Creator<Version> {
        private fun Int.toBoolean(): Boolean = this != 0

        override fun createFromParcel(parcel: Parcel): Version {
            val stringList = ArrayList<String>()
            parcel.readStringList(stringList)
            val versionConfig = parcel.readParcelable<VersionConfig>(VersionConfig::class.java.classLoader)!!
            val isValid = parcel.readInt().toBoolean()
            val offlineAccount = parcel.readInt().toBoolean()
            val modCheckResult = parcel.readParcelable<ModChecker.ModCheckResult>(ModChecker.ModCheckResult::class.java.classLoader)

            return Version(stringList[0], stringList[1], versionConfig, isValid).apply {
                offlineAccountLogin = offlineAccount
                this.modCheckResult = modCheckResult
            }
        }

        override fun newArray(size: Int): Array<Version?> {
            return arrayOfNulls(size)
        }
    }
}
/** Cache do `VersionInfo.json` de cada versão, validado pelo tamanho e pela data do arquivo. */
private object VersionInfoCache {
    private class Entry(val size: Long, val modified: Long, val info: VersionInfo?)

    private val entries = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    fun get(file: File): VersionInfo? {
        val size = file.length()
        val modified = file.lastModified()
        val path = file.absolutePath
        entries[path]?.let { if (it.size == size && it.modified == modified) return it.info }
        val info = runCatching { Tools.GLOBAL_GSON.fromJson(Tools.read(file), VersionInfo::class.java) }.getOrNull()
        entries[path] = Entry(size, modified, info)
        return info
    }
}
