package com.matheustgp.brasillauncher.feature.unpack

import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.path.PathManager.Names

/** Componentes que vêm no APK (`assets/components/<component>`) e são extraídos para a pasta de mesmo nome. */
enum class Components(
    val component: String,
    val displayName: String,
    val summary: Int?,
    val privateDirectory: Boolean,
    val task: AbstractUnpackTask? = null
) {
    OTHER_LOGIN(Names.OTHER_LOGIN, "authlib-injector", R.string.splash_screen_authlib_injector, false),
    CACIOCAVALLO(Names.CACIOCAVALLO_8, "caciocavallo", R.string.splash_screen_cacio, false),
    CACIOCAVALLO17(Names.CACIOCAVALLO_17, "caciocavallo 17", R.string.splash_screen_cacio, false),
    LWJGL3_3_3("${Names.LWJGL3}/3.3.3", "LWJGL 3.3.3", R.string.splash_screen_lwjgl, false),
    LWJGL3_3_4_1("${Names.LWJGL3}/3.4.1", "LWJGL 3.4.1", R.string.splash_screen_lwjgl, false),
    COMPONENTS("components", "Launcher Components", R.string.splash_screen_components, true)
}