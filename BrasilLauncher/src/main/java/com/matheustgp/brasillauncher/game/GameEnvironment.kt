package com.matheustgp.brasillauncher.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.unpack.Components
import com.matheustgp.brasillauncher.feature.unpack.UnpackComponentsTask
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.activity.SplashActivity
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/**
 * Confere e conserta os arquivos do launcher que o jogo precisa (Caciocavallo, authlib-injector, componentes do log4j...)
 * antes de abrir o jogo.
 *
 * Antes, um arquivo desses faltando dava só "Erro: ambiente de jogo não configurado" e o jogo nunca mais abria: a tela de
 * instalação só olha o arquivo `version` de cada componente, então uma pasta apagada pela metade (limpador do celular,
 * "limpar cache", cópia da pasta Android/data, extração interrompida) nunca era extraída de novo.
 * Agora os componentes quebrados são extraídos de novo do APK e o jogo segue; se não der, aparece o que falta e o que fazer.
 */
object GameEnvironment {
    private const val TAG = "GameEnvironment"

    /** Componentes que o jogo usa ao abrir; os outros (LWJGL, Java) têm verificação própria. */
    private val LAUNCH_COMPONENTS = listOf(
        Components.OTHER_LOGIN,
        Components.CACIOCAVALLO,
        Components.CACIOCAVALLO17,
        Components.COMPONENTS
    )

    /** Um problema achado: o componente a extrair de novo, ou null quando o próprio app está danificado. */
    data class Problem(val component: Components?, val description: String)

    /** Lista o que falta. Lê a lista de arquivos do APK: chamar fora da thread da interface. */
    fun findProblems(context: Context): List<Problem> {
        val problems = mutableListOf<Problem>()
        if (!File(PathManager.DIR_NATIVE_LIB).isDirectory) {
            problems += Problem(null, AppStrings.get(R.string.bl_ambiente_bibliotecas_do_app))
        }
        LAUNCH_COMPONENTS.forEach { component ->
            val missing = missingFiles(context, component)
            if (missing.isNotEmpty()) {
                problems += Problem(component, "${component.displayName}: ${missing.joinToString(", ")}")
            }
        }
        return problems
    }

    /** Arquivos do componente que existem no APK e não estão (ou estão vazios) na pasta extraída. */
    private fun missingFiles(context: Context, component: Components): List<String> {
        val dir = File(if (component.privateDirectory) PathManager.DIR_DATA else PathManager.DIR_GAME_HOME, component.component)
        val assetFiles = runCatching { context.assets.list("components/${component.component}") }.getOrNull()
            ?.filter { it != "version" }
            ?: return emptyList()
        return assetFiles.filter { name ->
            val file = File(dir, name)
            !file.isFile || file.length() == 0L
        }
    }

    /** Cria as pastas que podem sumir e extrai de novo os componentes quebrados. Devolve o que ainda falta. */
    fun repair(context: Context, problems: List<Problem>): List<Problem> {
        // O sistema e os "limpadores" podem apagar a pasta de cache inteira com o app aberto.
        runCatching { PathManager.DIR_CACHE.mkdirs() }
        problems.mapNotNull { it.component }.distinct().forEach { component ->
            runCatching {
                Logging.i(TAG, "Extraindo de novo: ${component.component}")
                UnpackComponentsTask(context, component).run()
            }.onFailure { Logging.e(TAG, "Falha ao extrair de novo ${component.component}", it) }
        }
        return findProblems(context)
    }

    /**
     * Confere o ambiente em segundo plano, conserta o que der e chama [onReady] na thread da interface se o jogo pode abrir.
     * Se não der para consertar, mostra um aviso com o que falta e a opção de reinstalar os componentes; [onGaveUp] é
     * chamado quando esse aviso fecha.
     */
    fun ensureReady(activity: Activity, onGaveUp: () -> Unit = {}, onReady: () -> Unit) {
        // Dois toques em Jogar durante a conferência não abrem o jogo duas vezes
        if (checking) return
        checking = true
        val appContext = activity.applicationContext
        TaskExecutors.getDefault().execute {
            try {
                check(activity, appContext, onGaveUp, onReady)
            } finally {
                checking = false
            }
        }
    }

    @Volatile
    private var checking = false

    private fun check(activity: Activity, appContext: Context, onGaveUp: () -> Unit, onReady: () -> Unit) {
        val found = runCatching { findProblems(appContext) }.getOrElse {
            Logging.e(TAG, "Falha ao conferir o ambiente", it)
            emptyList()
        }
        val cacheOk = PathManager.DIR_CACHE.isDirectory || PathManager.DIR_CACHE.mkdirs()
        if (found.isEmpty() && cacheOk) {
            TaskExecutors.runInUIThread { if (!activity.isFinishing) onReady() }
            return
        }
        Logging.e(TAG, "Ambiente com problemas: ${found.joinToString("; ") { it.description }}")
        val left = repair(appContext, found)
        TaskExecutors.runInUIThread {
            if (activity.isFinishing || activity.isDestroyed) return@runInUIThread
            if (left.isEmpty()) {
                Toast.makeText(activity, AppStrings.get(R.string.bl_ambiente_reparado), Toast.LENGTH_SHORT).show()
                onReady()
            } else {
                Logging.e(TAG, "Não foi possível reparar: ${left.joinToString("; ") { it.description }}")
                showUnrepairable(activity, left, onGaveUp)
            }
        }
    }

    private fun showUnrepairable(activity: Activity, problems: List<Problem>, onGaveUp: () -> Unit) {
        val appDamaged = problems.any { it.component == null }
        val message = buildString {
            append(AppStrings.get(R.string.bl_ambiente_faltando))
            append("\n\n")
            problems.forEach { append("• ").append(it.description).append('\n') }
            append('\n')
            append(
                AppStrings.get(
                    if (appDamaged) R.string.bl_ambiente_reinstale_o_app else R.string.bl_ambiente_sem_espaco_ou_permissao
                )
            )
        }
        val builder = TipDialog.Builder(activity)
            .setTitle(R.string.bl_erro_ambiente_de_jogo_nao_configurado)
            .setMessage(message)
            .setSelectable(true)
            .setWarning()
            .setDialogDismissListener { onGaveUp(); true }
        if (appDamaged) {
            builder.setShowCancel(false).showDialog()
        } else {
            // Leva à tela de instalação com os componentes zerados: ela mostra o progresso e o erro de cada um.
            builder.setConfirm(R.string.bl_ambiente_reinstalar_componentes)
                .setConfirmClickListener { reinstallComponents(activity, problems) }
                .showDialog()
        }
    }

    private fun reinstallComponents(activity: Activity, problems: List<Problem>) {
        problems.mapNotNull { it.component }.distinct().forEach { component ->
            val root = if (component.privateDirectory) PathManager.DIR_DATA else PathManager.DIR_GAME_HOME
            runCatching { File(root, "${component.component}/version").delete() }
        }
        activity.startActivity(Intent(activity, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        activity.finish()
    }
}
