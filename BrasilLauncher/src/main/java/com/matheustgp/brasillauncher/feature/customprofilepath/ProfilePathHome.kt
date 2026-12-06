package com.matheustgp.brasillauncher.feature.customprofilepath

import com.matheustgp.brasillauncher.utils.path.PathManager.Names

//  IMPORTANTE
/** Pastas da instalação do Minecraft. A raiz (`.minecraft`) fica dentro da pasta escolhida em [ProfilePathManager]. */
class ProfilePathHome {
    companion object {
        @JvmStatic
        fun getGameHome(): String = "${ProfilePathManager.getCurrentPath()}/${Names.MINECRAFT}"

        @JvmStatic
        fun getVersionsHome(): String = "${getGameHome()}/${Names.VERSIONS}"

        @JvmStatic
        fun getLibrariesHome(): String = "${getGameHome()}/${Names.LIBRARIES}"

        @JvmStatic
        fun getAssetsHome(): String = "${getGameHome()}/${Names.ASSETS}"

        @JvmStatic
        fun getResourcesHome(): String = "${getGameHome()}/${Names.RESOURCES}"
    }
}
