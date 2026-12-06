package com.matheustgp.brasillauncher.game

import com.matheustgp.brasillauncher.utils.AppStrings
import android.content.Context
import android.widget.Toast
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.game.PathUtils
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.NetworkUtils
import net.kdt.pojavlaunch.authenticator.microsoft.PresentedException
import net.kdt.pojavlaunch.lifecycle.ContextAwareDoneListener
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader
import net.kdt.pojavlaunch.tasks.MinecraftDownloader
import org.greenrobot.eventbus.EventBus

/**
 * GameLauncher - pré-lançamento do jogo (a execução da JVM fica em [com.matheustgp.brasillauncher.launch.LaunchGame]).
 *
 * - [preLaunch]: login da conta, download dos arquivos do Minecraft e avisos de rede;
 * - [validateEnvironment]: confere se as bibliotecas e agentes necessários existem antes de abrir o jogo.
 */
class GameLauncher private constructor() {

    companion object {
        private val INSTANCE = GameLauncher()
        @JvmStatic
        fun getInstance() = INSTANCE
    }

    /**
     * Callback para notificar resultado do pré-launch.
     */
    interface PreLaunchCallback {
        fun onSuccess()
        fun onError(message: String)
        fun onNetworkError()
        fun onLoginRequired()
    }

    /**
     * Inicia o fluxo de pré-launch (login, download, validações).
     * Deve ser chamado da UI thread.
     */
    fun preLaunch(
        context: Context,
        version: Version,
        callback: PreLaunchCallback
    ) {
        // Sem nenhuma conta o jogo não pode abrir (antes isso virava um NullPointerException dentro do jogo)
        if (AccountsManager.currentAccount == null) {
            callback.onError(AppStrings.get(R.string.bl_adicione_uma_conta_antes_de_jogar))
            return
        }

        val networkAvailable = NetworkUtils.isNetworkAvailable(context)

        // Função interna que executa o launch real após login/download
        fun proceedLaunch(offlineAccount: Boolean = false) {
            version.offlineAccountLogin = offlineAccount
            val versionName = version.getVersionName()
            val mcVersion = AsyncMinecraftDownloader.getListedVersion(versionName)
            val listener = ContextAwareDoneListener(context, version)

            if (!networkAvailable) {
                listener.onDownloadDone()
            } else {
                MinecraftDownloader().start(mcVersion, versionName, listener)
            }

            // Notifica sucesso do pré-launch
            callback.onSuccess()
        }

        // Função para mostrar progresso
        fun setGameProgress(pull: Boolean) {
            if (pull) {
                ProgressKeeper.submitProgress(ProgressLayout.CHECKING_MODS, 0, R.string.mod_check_progress_message, 0, 0, 0)
                ProgressKeeper.submitProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_downloading_game_files, 0, 0, 0)
            } else {
                ProgressLayout.clearProgress(ProgressLayout.DOWNLOAD_MINECRAFT)
                ProgressLayout.clearProgress(ProgressLayout.CHECKING_MODS)
            }
        }

        // Sem rede: avisa mas permite jogar offline
        if (!networkAvailable) {
            TaskExecutors.runInUIThread {
                Toast.makeText(context, context.getString(R.string.account_login_no_network), Toast.LENGTH_SHORT).show()
            }
            callback.onNetworkError()
            proceedLaunch(true)
            return
        }

        // Conta não requer login (offline/local)
        if (AccountUtils.canSkipLoginAtLaunch(AccountsManager.currentAccount)) {
            proceedLaunch()
            return
        }

        // Precisa fazer login
        setGameProgress(true)
        callback.onLoginRequired()

        AccountsManager.performLogin(
            context, AccountsManager.currentAccount!!,
            { _ ->
                EventBus.getDefault().post(AccountUpdateEvent())
                TaskExecutors.runInUIThread {
                    Toast.makeText(context, context.getString(R.string.account_login_done), Toast.LENGTH_SHORT).show()
                }
                proceedLaunch()
            },
            { exception ->
                val errorMessage = if (exception is PresentedException) exception.toString(context)
                else exception.message

                TaskExecutors.runInUIThread {
                    TipDialog.Builder(context)
                        .setTitle(R.string.generic_error)
                        .setMessage("${context.getString(R.string.account_login_skip)}\r\n$errorMessage")
                        .setWarning()
                        .setConfirmClickListener { proceedLaunch(true) }
                        .setCenterMessage(false)
                        .showDialog()
                }
                setGameProgress(false)
                callback.onError(errorMessage ?: AppStrings.get(R.string.bl_erro_desconhecido_no_login))
            }
        )
    }

    /**
     * Valida paths críticos antes do launch.
     */
    fun validateEnvironment(): Boolean {
        if (!PathUtils.validateCriticalPaths()) {
            Logging.e("GameLauncher", "Critical paths missing: ${PathUtils.getMissingPaths().joinToString(", ")}")
            return false
        }
        return true
    }
}