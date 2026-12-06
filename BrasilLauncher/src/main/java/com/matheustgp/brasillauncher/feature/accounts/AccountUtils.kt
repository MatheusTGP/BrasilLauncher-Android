package com.matheustgp.brasillauncher.feature.accounts

import android.content.Context
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.task.Task
import net.kdt.pojavlaunch.authenticator.listener.DoneListener
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.net.URL
import java.util.Objects

class AccountUtils {
    companion object {
        @JvmStatic
        fun microsoftLogin(context: Context, account: MinecraftAccount, doneListener: DoneListener, errorListener: ErrorListener) {
            MicrosoftBackgroundLogin(true, account.msaRefreshToken)
                .performLogin(context, account, doneListener, errorListener)
        }

        @JvmStatic
        fun otherLogin(context: Context, account: MinecraftAccount, doneListener: DoneListener, errorListener: ErrorListener) {
            fun clearProgress() = ProgressLayout.clearProgress(ProgressLayout.LOGIN_ACCOUNT)

            Task.runTask {
                OtherLoginHelper(account.otherBaseUrl, account.accountType, account.otherAccount, account.otherPassword,
                    object : OtherLoginHelper.OnLoginListener {
                        override fun onLoading() {
                            ProgressLayout.setProgress(ProgressLayout.LOGIN_ACCOUNT, 0, R.string.account_login_start)
                        }

                        override fun unLoading() {}

                        override fun onSuccess(account: MinecraftAccount) {
                            account.save()
                            clearProgress()
                            doneListener.onLoginDone(account)
                        }

                        override fun onFailed(error: String) {
                            clearProgress()
                            errorListener.onLoginError(RuntimeException(error))
                            ProgressLayout.clearProgress(ProgressLayout.LOGIN_ACCOUNT)
                        }
                    }).justLogin(context, account)
            }.onThrowable { t -> errorListener.onLoginError(RuntimeException(t.message)) }.execute()
        }

        @JvmStatic
        fun isOtherLoginAccount(account: MinecraftAccount): Boolean {
            return !Objects.isNull(account.otherBaseUrl) && account.otherBaseUrl != "0"
        }

        /**
         * ID do servidor do "Passaporte Unificado" (nide8auth), tirado da URL. A barra no fim da URL fazia o ID ir com
         * ela para o agente e o jogo não abria (correção equivalente à do ZalithLauncher2).
         */
        @JvmStatic
        fun getPassportServerId(url: String): String =
            url.replace("https://auth.mc-user.com:233/", "").trimEnd('/')

        @JvmStatic
        fun isMicrosoftAccount(account: MinecraftAccount): Boolean {
            return account.accountType == AccountType.MICROSOFT.type
        }

        @JvmStatic
        fun isNoLoginRequired(account: MinecraftAccount?): Boolean {
            return account == null || account.accountType == AccountType.LOCAL.type
        }

        /**
         * Dá para abrir o jogo sem refazer o login agora? Vale para conta local/offline e, na conta Microsoft, quando o login
         * automático está desligado ou o token salvo ainda não expirou (confere a data e hora, sem chamar a API da Microsoft).
         */
        @JvmStatic
        fun canSkipLoginAtLaunch(account: MinecraftAccount?): Boolean {
            if (isNoLoginRequired(account)) return true
            if (account == null || !isMicrosoftAccount(account)) return false
            if (!account.isAutoLoginEnabled) return true
            return account.isAccessTokenValid
        }

        @JvmStatic
        fun getAccountTypeName(context: Context, account: MinecraftAccount): String {
            return if (isMicrosoftAccount(account)) {
                context.getString(R.string.account_microsoft_account)
            } else if (isOtherLoginAccount(account)) {
                account.accountType
            } else {
                context.getString(R.string.account_local_account)
            }
        }
    }
}
