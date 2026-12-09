package com.matheustgp.brasillauncher.feature.accounts

import android.content.Context
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.context.ContextExecutor
import com.matheustgp.brasillauncher.context.ContextExecutor.Companion.showToast
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils.Companion.isMicrosoftAccount
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils.Companion.isNoLoginRequired
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils.Companion.isOtherLoginAccount
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils.Companion.microsoftLogin
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils.Companion.otherLogin
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.authenticator.listener.DoneListener
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener
import net.kdt.pojavlaunch.authenticator.microsoft.PresentedException
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

// Gerenciador de conta é esse!
object AccountsManager {
    private val accountsLock = Any()
    private val accounts = CopyOnWriteArrayList<MinecraftAccount>()
    private var accountsSignature: String? = null

    val doneListener by lazy {
        DoneListener { account ->
            TaskExecutors.runInUIThread {
                showToast(R.string.account_login_done, Toast.LENGTH_SHORT)
            }

            synchronized(accountsLock) {
                if (accounts.any { it.uniqueUUID == account.uniqueUUID }) {
                    EventBus.getDefault().post(AccountUpdateEvent())
                    return@DoneListener
                }

                reloadInternal()
                if (accounts.isEmpty()) currentAccount = account
                else EventBus.getDefault().post(AccountUpdateEvent())
            }
        }
    }

    val errorListener by lazy {
        ErrorListener { error ->
            ContextExecutor.executeTaskWithAllContext { context ->
                when (error) {
                    is PresentedException -> handlePresentedException(context, error)
                    else -> Tools.showError(context, error)
                }
            }
        }
    }

    @JvmOverloads
    fun performLogin(
        context: Context,
        minecraftAccount: MinecraftAccount,
        doneListener1: DoneListener = doneListener,
        errorListener1: ErrorListener = errorListener
    ) {
        when {
            isNoLoginRequired(minecraftAccount) -> doneListener1.onLoginDone(minecraftAccount)
            isOtherLoginAccount(minecraftAccount) -> otherLogin(context, minecraftAccount, doneListener1, errorListener1)
            isMicrosoftAccount(minecraftAccount) -> microsoftLogin(context, minecraftAccount, doneListener1, errorListener1)
            // Tipo desconhecido (conta antiga/importada, ex.: "Mojang", sem servidor de login): antes nenhum ramo rodava,
            // ninguém era avisado e o "Jogar" ficava com a barra de progresso parada para sempre. Entra como offline.
            else -> doneListener1.onLoginDone(minecraftAccount)
        }
    }

    fun reload() {
        synchronized(accountsLock) {
            reloadInternal()
        }
    }

    /**
     * Como [reload], mas só relê as contas se a pasta de contas mudou (arquivo novo, apagado ou alterado). Serve para
     * quando a tela volta ao primeiro plano: o app lia e interpretava o JSON de todas as contas a cada volta, na thread
     * principal, mesmo sem nada ter mudado.
     */
    fun reloadIfChanged() {
        synchronized(accountsLock) {
            if (accountsSignature == null || accountsSignature != folderSignature()) reloadInternal()
        }
    }

    /** Nome, tamanho e data de cada arquivo de conta: muda sempre que uma conta é criada, apagada ou regravada. */
    private fun folderSignature(): String {
        val files = File(PathManager.DIR_ACCOUNT_NEW).takeIf { it.isDirectory }?.listFiles() ?: return ""
        return files.sortedBy { it.name }.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
    }

    var currentAccount: MinecraftAccount?
        get() = synchronized(accountsLock) {
            MinecraftAccount.loadFromUniqueUUID(AllSettings.currentAccount.getValue())
                ?: run {
                    // A conta salva não existe mais e a lista ainda não foi lida (ela só era lida na tela Contas): lê agora,
                    // senão a tela inicial e o "Jogar" diziam "Nenhuma conta" com contas salvas
                    if (accounts.isEmpty()) reloadInternal()
                    accounts.firstOrNull()?.also { currentAccount = it }
                }
        }
        set(value) {
            requireNotNull(value) { "Account cannot be null" }
            AllSettings.currentAccount.put(value.uniqueUUID).save()
            EventBus.getDefault().post(AccountUpdateEvent())
        }

    val allAccounts: List<MinecraftAccount>
        get() = synchronized(accountsLock) { accounts.toList() }

    fun hasMicrosoftAccount(): Boolean = synchronized(accountsLock) {
        accounts.any(::isMicrosoftAccount)
    }

    private fun reloadInternal() {
        // Assinatura tirada antes de ler: se um arquivo mudar durante a leitura, a próxima conferência relê
        val signature = folderSignature()
        accounts.clear()
        File(PathManager.DIR_ACCOUNT_NEW).takeIf { it.exists() && it.isDirectory }
            ?.listFiles()
            // ".<uuid>.tmp" é a gravação em andamento de MinecraftAccount.save(): não é uma conta
            ?.filter { !it.name.startsWith(".") }
            ?.forEach { file ->
                try {
                    MinecraftAccount.parseFromJson(Tools.read(file))?.let {
                        if (!accounts.contains(it)) accounts.add(it)
                    }
                } catch (e: IOException) {
                    Logging.e("AccountsManager", "Failed to read account file: ${file.name}", e)
                } catch (e: Exception) {
                    Logging.e("AccountsManager", "Invalid account format in file: ${file.name}", e)
                }
            }
        accountsSignature = signature
        Logging.i("AccountsManager", "Reloaded ${accounts.size} accounts")
    }

    private fun handlePresentedException(activity: Context, exception: PresentedException) {
        exception.cause?.let {
            Tools.showError(activity, exception.toString(activity), it)
        } ?: run {
            TipDialog.Builder(activity)
                .setTitle(R.string.generic_error)
                .setMessage(exception.toString(activity))
                .setWarning()
                .setConfirm(android.R.string.ok)
                .setShowCancel(false)
                .showDialog()
        }
    }
}