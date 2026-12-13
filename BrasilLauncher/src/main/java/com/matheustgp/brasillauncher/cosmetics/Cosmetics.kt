package com.matheustgp.brasillauncher.cosmetics

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.path.LibPath
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/**
 * Cosméticos (chapéus e pets) desenhados no jogo pelo agente Java BrasilCosmetics.jar (código em /CosmeticsAgent).
 *
 * O launcher só guarda a escolha e, ao abrir o jogo, escreve um .properties e passa
 * `-javaagent:BrasilCosmetics.jar=<arquivo>`. Os modelos (.bbmodel) vão dentro do jar; um .bbmodel com o mesmo id em
 * [modelsDir] substitui o do jar (para testar itens novos sem trocar o agente).
 * Por enquanto só o próprio jogador vê (não há servidor de cosméticos) e só 1.20.1 e 26.x são suportadas.
 */
object Cosmetics {
    enum class Slot { HAT, PET }

    data class Item(val id: String, val slot: Slot, @StringRes val name: Int, @DrawableRes val thumb: Int)

    val catalog = listOf(
        Item("chapeu_palha", Slot.HAT, R.string.bl_cosmetico_chapeu_palha, R.drawable.cosmetico_chapeu_palha),
        Item("arara", Slot.PET, R.string.bl_cosmetico_arara, R.drawable.cosmetico_arara),
    )

    private const val PREFS = "cosmetics"

    fun items(slot: Slot) = catalog.filter { it.slot == slot }

    fun selected(context: Context, slot: Slot): Item? {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(slot.name, null)
        return catalog.firstOrNull { it.id == id && it.slot == slot }
    }

    fun select(context: Context, slot: Slot, item: Item?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(slot.name, item?.id).apply()
    }

    /** Versões em que o agente sabe desenhar (os nomes internos mudam a cada versão). */
    fun isSupported(mcVersion: String): Boolean = mcVersion == "1.20.1" || mcVersion.startsWith("26.")

    val modelsDir: File get() = File(PathManager.DIR_GAME_HOME, "cosmetics")

    /**
     * Argumento `-javaagent` para esta partida, ou null se não houver cosmético escolhido, a versão não for
     * suportada ou o agente não tiver sido extraído.
     */
    fun javaAgentArg(context: Context, mcVersion: String): String? = runCatching {
        if (!isSupported(mcVersion) || !LibPath.COSMETICS_AGENT.isFile) return null
        val hat = selected(context, Slot.HAT)
        val pet = selected(context, Slot.PET)
        if (hat == null && pet == null) return null
        val config = File(PathManager.DIR_DATA, "cosmetics/cosmetics.properties")
        config.parentFile?.mkdirs()
        config.writeText(
            buildString {
                appendLine("mc=$mcVersion")
                hat?.let { appendLine("chapeu=${it.id}") }
                pet?.let { appendLine("pet=${it.id}") }
                appendLine("pasta=" + modelsDir.absolutePath.replace("\\", "\\\\"))
            }
        )
        "-javaagent:${LibPath.COSMETICS_AGENT.absolutePath}=${config.absolutePath}"
    }.getOrNull()
}
