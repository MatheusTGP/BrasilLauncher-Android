package com.matheustgp.brasillauncher.modloader

import androidx.annotation.DrawableRes
import com.matheustgp.brasillauncher.R

/** Mod loaders que o BrasilLauncher sabe instalar. A ordem é a ordem em que aparecem na tela. */
enum class ModLoader(val displayName: String, @DrawableRes val icon: Int) {
    FORGE("Forge", R.drawable.ic_anvil),
    NEOFORGE("NeoForge", R.drawable.ic_neoforge),
    OPTIFINE("OptiFine", R.drawable.ic_optifine),
    FABRIC("Fabric", R.drawable.ic_fabric),
    QUILT("Quilt", R.drawable.ic_quilt),
    /** Cliente LabyMod 4 (experimental): ver LabyModSource */
    LABYMOD("LabyMod", R.drawable.ic_labymod)
}

/**
 * Uma versão instalável de um [ModLoader] para uma versão específica do Minecraft.
 *
 * @param id identificador completo da versão no repositório de origem (ex.: `1.20.1-47.2.0` no Forge)
 * @param label texto mostrado ao usuário
 * @param isStable `false` para versões beta/snapshot do loader (quando a origem informa isso)
 * @param downloadUrl URL de download, quando a origem a fornece junto com a versão (OptiFine)
 * @param legacyArchive `true` no Forge antigo, que não tem instalador: o arquivo baixado é um `.zip` aplicado ao `minecraft.jar`
 * @param forgeRequirement só no OptiFine: a coluna "Forge" do site (ex.: `Forge 47.2.18`, `Forge #2847`, `Forge N/A`),
 * com que versão do Forge essa build foi testada
 */
data class ModLoaderVersion(
    val loader: ModLoader,
    val minecraftVersion: String,
    val id: String,
    val label: String = id,
    val isStable: Boolean = true,
    val downloadUrl: String? = null,
    val legacyArchive: Boolean = false,
    val forgeRequirement: String? = null
)
