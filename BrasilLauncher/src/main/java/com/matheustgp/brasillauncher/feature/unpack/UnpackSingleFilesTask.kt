package com.matheustgp.brasillauncher.feature.unpack

import android.content.Context
import com.matheustgp.brasillauncher.utils.Logging.e
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.io.IOException

class UnpackSingleFilesTask(val context: Context) : AbstractUnpackTask() {
    override fun isNeedUnpack(): Boolean = true

    override fun run() {
        runCatching {
            copyFromAssets(context)
            Tools.copyAssetFile(context, "resolv.conf", PathManager.DIR_DATA, false)
        }.getOrElse { e("AsyncAssetManager", "Failed to unpack critical components !") }
    }

    @Throws(IOException::class)
    fun copyFromAssets(context: Context?) {
        // layout de controles padrão
        if (checkDirectoryEmpty(PathManager.DIR_CTRLMAP_PATH)) {
            Tools.copyAssetFile(context, "default.json", PathManager.DIR_CTRLMAP_PATH, false)
        }
        // Os layouts prontos (inclusive o Toque Horizon, o padrão) e os cursores já existem desde a primeira abertura,
        // também na lista de dentro do jogo (antes só apareciam depois de abrir as configurações)
        com.matheustgp.brasillauncher.controls.ControlsRepository.ensurePresets()
        com.matheustgp.brasillauncher.controls.MouseCursors.ensureDefaults()
    }

    private fun checkDirectoryEmpty(dir: String?): Boolean {
        val controlDir = dir?.let { File(it) }
        val files = controlDir?.listFiles()
        return files?.isEmpty() ?: true
    }
}