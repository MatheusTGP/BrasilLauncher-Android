package com.matheustgp.brasillauncher.cosmetics

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.path.LibPath
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/**
 * Cosméticos (chapéus, rosto, costas, pulso e pets) desenhados no jogo pelo agente Java BrasilCosmetics.jar (código em /CosmeticsAgent).
 *
 * O launcher só guarda a escolha e, ao abrir o jogo, escreve um .properties e passa
 * `-javaagent:BrasilCosmetics.jar=<arquivo>`. Os modelos (.bbmodel) vão dentro do jar; um .bbmodel com o mesmo id em
 * [modelsDir] substitui o do jar (para testar itens novos sem trocar o agente).
 * Por enquanto só o próprio jogador vê (não há servidor de cosméticos) e as versões suportadas são da 1.17 até a 26.x.
 */
object Cosmetics {
    /** Tipos de item; [key] é a chave no arquivo que o agente lê (um item por tipo). */
    enum class Slot(val key: String) { HAT("chapeu"), FACE("rosto"), BACK("costas"), WRIST("pulso"), PET("pet") }

    data class Item(val id: String, val slot: Slot, @StringRes val name: Int, @DrawableRes val thumb: Int)

    val catalog = listOf(
        Item("chapeu_palha", Slot.HAT, R.string.bl_cosmetico_chapeu_palha, R.drawable.cosmetico_chapeu_palha),
        Item("coroa", Slot.HAT, R.string.bl_cosmetico_coroa, R.drawable.cosmetico_coroa),
        Item("bone", Slot.HAT, R.string.bl_cosmetico_bone, R.drawable.cosmetico_bone),
        Item("oculos_escuros", Slot.FACE, R.string.bl_cosmetico_oculos_escuros, R.drawable.cosmetico_oculos_escuros),
        Item("bigode", Slot.FACE, R.string.bl_cosmetico_bigode, R.drawable.cosmetico_bigode),
        Item("asas", Slot.BACK, R.string.bl_cosmetico_asas, R.drawable.cosmetico_asas),
        Item("mochila", Slot.BACK, R.string.bl_cosmetico_mochila, R.drawable.cosmetico_mochila),
        Item("pulseira_dourada", Slot.WRIST, R.string.bl_cosmetico_pulseira_dourada, R.drawable.cosmetico_pulseira_dourada),
        Item("pulseira_micangas", Slot.WRIST, R.string.bl_cosmetico_pulseira_micangas, R.drawable.cosmetico_pulseira_micangas),
        Item("arara", Slot.PET, R.string.bl_cosmetico_arara, R.drawable.cosmetico_arara),
        Item("abelha", Slot.PET, R.string.bl_cosmetico_abelha, R.drawable.cosmetico_abelha),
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
    fun isSupported(mcVersion: String): Boolean = SUPPORTED.matches(mcVersion)

    /** 1.17 até 1.21.11 (o agente traz uma tabela de nomes para cada) e 26.x em diante (sem ofuscação). */
    private val SUPPORTED = Regex("""1\.(17|18|19|20|21)(\.\d+)?|(2[6-9]|[3-9]\d)\.\d+(\.\d+)?""")

    val modelsDir: File get() = File(PathManager.DIR_GAME_HOME, "cosmetics")

    /**
     * Argumento `-javaagent` para esta partida, ou null se não houver cosmético escolhido, a versão não for
     * suportada ou o agente não tiver sido extraído.
     */
    fun javaAgentArg(context: Context, mcVersion: String): String? = runCatching {
        if (!isSupported(mcVersion) || !LibPath.COSMETICS_AGENT.isFile) return null
        val chosen = Slot.entries.mapNotNull { slot -> selected(context, slot)?.let { slot to it } }
        if (chosen.isEmpty()) return null
        val config = File(PathManager.DIR_DATA, "cosmetics/cosmetics.properties")
        config.parentFile?.mkdirs()
        config.writeText(
            buildString {
                appendLine("mc=$mcVersion")
                chosen.forEach { (slot, item) -> appendLine("${slot.key}=${item.id}") }
                appendLine("pasta=" + modelsDir.absolutePath.replace("\\", "\\\\"))
            }
        )
        "-javaagent:${LibPath.COSMETICS_AGENT.absolutePath}=${config.absolutePath}"
    }.getOrNull()
}
