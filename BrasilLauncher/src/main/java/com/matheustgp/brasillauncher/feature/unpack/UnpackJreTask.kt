package com.matheustgp.brasillauncher.feature.unpack

import android.content.Context
import android.content.res.AssetManager
import com.matheustgp.brasillauncher.utils.Logging
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.multirt.MultiRTUtils

class UnpackJreTask(val context: Context, val jre: Jre) : AbstractUnpackTask() {
    private lateinit var assetManager: AssetManager
    private lateinit var launcherRuntimeVersion: String
    private var isCheckFailed: Boolean = false
    private val binPath = jre.jrePath + "/bin-" + Architecture.archAsString(Tools.DEVICE_ARCHITECTURE) + ".tar.xz"

    init {
        runCatching {
            assetManager = context.assets
            launcherRuntimeVersion = Tools.read(assetManager.open(jre.jrePath + "/version"))
            // APK sem este Java para a arquitetura do aparelho: não há o que instalar (antes tentava e falhava a cada abertura)
            assetManager.open(binPath).close()
        }.getOrElse {
            isCheckFailed = true
        }
    }

    fun isCheckFailed() = isCheckFailed

    override fun isNeedUnpack(): Boolean {
        if (isCheckFailed) return false

        runCatching {
            val installedRuntimeVersion = MultiRTUtils.readInternalRuntimeVersion(jre.jreName)
            return launcherRuntimeVersion != installedRuntimeVersion
        }.getOrElse { e ->
            Logging.e("CheckInternalRuntime", Tools.printToString(e))
            return false
        }
    }

    override fun run() {
        listener?.onTaskStart()
        runCatching {
            MultiRTUtils.installRuntimeNamedBinpack(
                assetManager.open(jre.jrePath + "/universal.tar.xz"),
                assetManager.open(binPath),
                jre.jreName, launcherRuntimeVersion
            )
            MultiRTUtils.postPrepare(jre.jreName)
        }.getOrElse { e -> Logging.e("UnpackJREAuto", "Internal JRE unpack failed", e) }
        listener?.onTaskEnd()
    }
}