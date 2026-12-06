package com.matheustgp.brasillauncher.feature.accounts

import android.content.Context
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.login.AuthResult
import com.matheustgp.brasillauncher.feature.login.OtherLoginApi
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.util.Objects

class OtherLoginHelper(
    private val baseUrl: String,
    private val serverName: String,
    private val email: String,
    private val password: String,
    private val listener: OnLoginListener
) {
    private fun login(context: Context, loginListener: LoginAccountListener) {
        Task.runTask {
            OtherLoginApi.setBaseUrl(baseUrl)
            OtherLoginApi.login(context, email, password,
                object : OtherLoginApi.Listener {
                    override fun onSuccess(authResult: AuthResult) {
                        when {
                            !Objects.isNull(authResult.selectedProfile) -> loginListener.onlyOneRole(authResult)
                            !authResult.availableProfiles.isNullOrEmpty() -> loginListener.hasMultipleRoles(authResult)
                            // Sem nenhum perfil: antes não respondia e o login ficava carregando para sempre
                            else -> TaskExecutors.runInUIThread {
                                listener.unLoading()
                                listener.onFailed(context.getString(R.string.other_login_role_not_found))
                            }
                        }
                    }

                    override fun onFailed(error: String) {
                        TaskExecutors.runInUIThread {
                            listener.unLoading()
                            listener.onFailed(error)
                        }
                    }
                })
        }.beforeStart(TaskExecutors.getAndroidUI()) {
            listener.onLoading()
        }.onThrowable { e ->
            val message = "An exception was encountered while performing the login task."
            Logging.e("Other Login", message, e)
            TaskExecutors.runInUIThread {
                listener.onFailed(e.message ?: message)
            }
        }.execute()
    }

    /** Grava os dados na conta (separado para servir também ao login de uma conta que já existe). */
    private fun writeAccount(
        account: MinecraftAccount,
        authResult: AuthResult,
        userName: String,
        profileId: String,
        updateSkin: Boolean = true,
    ) {
        account.apply {
            this.accessToken = authResult.accessToken
            this.clientToken = authResult.clientToken
            this.otherBaseUrl = baseUrl
            this.otherAccount = email
            this.otherPassword = password
            this.accountType = serverName
            this.username = userName
            this.profileId = profileId
        }
        if (updateSkin) account.updateOtherSkin()
    }

    fun justLogin(context: Context, account: MinecraftAccount) {
        fun roleNotFound() {
            TaskExecutors.runInUIThread {
                listener.onFailed(context.getString(R.string.other_login_role_not_found))
            }
        }

        login(context, object : LoginAccountListener {
            override fun onlyOneRole(authResult: AuthResult) {
                if (authResult.selectedProfile.id != account.profileId) {
                    roleNotFound()
                    return
                }
                writeAccount(account, authResult, authResult.selectedProfile.name, authResult.selectedProfile.id)
                TaskExecutors.runInUIThread {
                    listener.unLoading()
                    listener.onSuccess(account)
                }
            }

            override fun hasMultipleRoles(authResult: AuthResult) {
                authResult.availableProfiles.forEach { profile ->
                    if (profile.id == account.profileId) {
                        writeAccount(account, authResult, profile.name, profile.id)
                        TaskExecutors.runInUIThread {
                            listener.unLoading()
                            listener.onSuccess(account)
                        }
                        return
                    }
                }
                roleNotFound()
            }
        })
    }

    /**
     * Entra com usuário e senha e devolve uma conta NOVA em [OnLoginListener.onSuccess] (ainda não salva).
     * Usado para adicionar contas Ely.by. Se o servidor devolver vários perfis, usa o primeiro.
     */
    fun createAccount(context: Context) {
        fun done(authResult: AuthResult, name: String, id: String) {
            val account = MinecraftAccount()
            writeAccount(account, authResult, name, id)
            TaskExecutors.runInUIThread {
                listener.unLoading()
                listener.onSuccess(account)
            }
        }

        login(context, object : LoginAccountListener {
            override fun onlyOneRole(authResult: AuthResult) =
                done(authResult, authResult.selectedProfile.name, authResult.selectedProfile.id)

            override fun hasMultipleRoles(authResult: AuthResult) {
                val profile = authResult.availableProfiles.first()
                done(authResult, profile.name, profile.id)
            }
        })
    }

    private fun refresh(context: Context, account: MinecraftAccount) {
        Task.runTask {
            OtherLoginApi.setBaseUrl(baseUrl)
            OtherLoginApi.refresh(context, account, true, object : OtherLoginApi.Listener {
                override fun onSuccess(authResult: AuthResult) {
                    account.accessToken = authResult.accessToken
                    account.updateOtherSkin()
                    TaskExecutors.runInUIThread {
                        listener.unLoading()
                        listener.onSuccess(account)
                    }
                }

                override fun onFailed(error: String) {
                    TaskExecutors.runInUIThread {
                        listener.unLoading()
                        listener.onFailed(error)
                    }
                }
            })
        }.beforeStart(TaskExecutors.getAndroidUI()) {
            listener.onLoading()
        }.onThrowable { e ->
            val message = "An exception was encountered while performing the refresh task."
            Logging.e("Other Login", message, e)
            TaskExecutors.runInUIThread {
                listener.onFailed(e.message ?: message)
            }
        }.execute()
    }

    interface OnLoginListener {
        fun onLoading()
        fun unLoading()
        fun onSuccess(account: MinecraftAccount)
        fun onFailed(error: String)
    }

    /** O que fazer conforme a quantidade de perfis que a conta tem. */
    private interface LoginAccountListener {
        fun onlyOneRole(authResult: AuthResult)

        fun hasMultipleRoles(authResult: AuthResult)
    }
}