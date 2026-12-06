package com.matheustgp.brasillauncher.modloader.install

import android.content.Intent
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.utils.path.LibPath
import net.kdt.pojavlaunch.JavaGUILauncherActivity
import java.io.File

/**
 * Como executar um instalador de mod loader na tela Java GUI do launcher
 * ([JavaGUILauncherActivity]): os argumentos da JVM e algumas opções da tela.
 */
class GuiInstall private constructor(
    private val javaArgs: String,
    private val closeWhenFinished: Boolean = true,
    private val showLog: Boolean = false,
    private val disableSecurityManager: Boolean = false
) {
    /** Copia as opções para o [intent] que abre a [JavaGUILauncherActivity]. */
    fun applyTo(intent: Intent) {
        intent.putExtra("javaArgs", javaArgs)
        // Todos os instaladores terminam sozinhos: a tela observa o fim da JVM e se encerra (sem isso, o fim do
        // instalador aparece como uma tela de erro)
        if (closeWhenFinished) intent.putExtra(JavaGUILauncherActivity.SUBSCRIBE_JVM_EXIT_EVENT, true)
        if (showLog) intent.putExtra(JavaGUILauncherActivity.FORCE_SHOW_LOG, true)
        if (disableSecurityManager) intent.putExtra("disableSecurityManager", true)
    }

    companion object {
        /** Instalador do Forge, com o agente que o deixa funcionar sem o launcher oficial. */
        fun forge(installer: File, forgeVersion: String) = GuiInstall(
            "-javaagent:${LibPath.FORGE_INSTALLER.absolutePath}=\"$forgeVersion\" -jar ${installer.absolutePath}"
        )

        /**
         * Forge do Minecraft 26.x em diante: o instalador novo tem outra janela (o agente que clica nos botões não a
         * reconhece), então roda em modo "instalar cliente", sem janela, como o NeoForge.
         */
        fun forgeHeadless(installer: File) = GuiInstall(
            "-jar ${installer.absolutePath} --installClient \"${ProfilePathHome.getGameHome()}\"",
            showLog = true,
            disableSecurityManager = true
        )

        /** Instalador do NeoForge, em modo "instalar cliente" (termina sozinho). */
        fun neoForge(installer: File) = GuiInstall(
            "-jar ${installer.absolutePath} --installClient \"${ProfilePathHome.getGameHome()}\"",
            showLog = true, // instalação sem janela: o log mostra o andamento
            disableSecurityManager = true
        )


        /** Instalador do OptiFine; o agente "renamer" grava a versão com o nome escolhido. */
        fun optiFine(installer: File, customName: String) = GuiInstall(
            "-javaagent:${LibPath.FORGE_INSTALLER.absolutePath}=OFNPS " +
                    "-javaagent:${LibPath.OPTIFINE_RENAMER.absolutePath}=\"$customName\" " +
                    "-jar ${installer.absolutePath}"
        )
    }
}
