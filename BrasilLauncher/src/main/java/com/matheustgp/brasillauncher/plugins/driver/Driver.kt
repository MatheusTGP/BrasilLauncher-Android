package com.matheustgp.brasillauncher.plugins.driver

/**
 * Driver Vulkan que o launcher pode carregar no lugar do driver do sistema.
 * [vkLib]: nome do .so do driver dentro de [path] ("" = usar o driver do sistema); [gpu]: "adreno" ou "mali".
 */
data class Driver(
    val driver: String,
    val path: String,
    val vkLib: String = "libvulkan_freedreno.so",
    val gpu: String = "adreno"
)
