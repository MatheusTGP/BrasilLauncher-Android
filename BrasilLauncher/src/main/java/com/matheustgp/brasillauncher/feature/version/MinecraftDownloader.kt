package com.matheustgp.brasillauncher.feature.version

import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader
import net.kdt.pojavlaunch.tasks.AsyncVersionList
import net.kdt.pojavlaunch.tasks.MinecraftDownloader

class MinecraftDownloader {
    /**
     * Baixa uma versão do manifesto oficial (completa).
     * Se a versão não existir no manifesto, [listener] recebe `onDownloadFailed`.
     */
    fun downloadVersion(version: String, listener: AsyncMinecraftDownloader.DoneListener) {
        AsyncVersionList().getVersionList(
            { versionList ->
                val listedVersion = versionList.versions.find { it.id == version }
                if (listedVersion == null) {
                    listener.onDownloadFailed(IllegalArgumentException("Minecraft version $version was not found in the manifest"))
                    return@getVersionList
                }
                MinecraftDownloader().start(listedVersion, version, listener)
            }, false
        )
    }
}
