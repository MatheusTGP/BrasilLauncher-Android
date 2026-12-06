package com.matheustgp.brasillauncher.ui.gamemenu

import com.matheustgp.brasillauncher.R

enum class HotbarType(val nameId: Int, val valueName: String) {
    /** Calcula a largura e a altura pela resolução e pela escala da GUI (pode não ser exato). */
    AUTO(R.string.option_hotbar_type_auto, "auto"),

    MANUALLY(R.string.option_hotbar_type_manually, "manually")
}