package com.matheustgp.brasillauncher.feature.mod.parser

interface ModParserListener {
    fun onProgress(recentlyParsedModInfo: ModInfo, totalFileCount: Int)

    fun onParseEnded(modInfoList: List<ModInfo>)
}