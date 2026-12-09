package com.matheustgp.brasillauncher.ui.fragments

import com.matheustgp.brasillauncher.skins.OfflineSkin
import com.matheustgp.brasillauncher.utils.AppStrings
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.core.os.bundleOf
import com.matheustgp.brasillauncher.skins.SkinsFragment
import com.matheustgp.brasillauncher.ui.adapters.AccountCardAdapter
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentAccountsBinding
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountType
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.feature.accounts.OtherLoginHelper
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.feature.accounts.LocalAccountUtils
import com.matheustgp.brasillauncher.feature.accounts.LocalAccountUtils.CheckResultListener
import com.matheustgp.brasillauncher.feature.accounts.LocalAccountUtils.Companion.checkUsageAllowed
import com.matheustgp.brasillauncher.feature.accounts.LocalAccountUtils.Companion.openDialog
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.EditTextDialog
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.NetworkUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.apache.commons.io.FileUtils
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.io.File
import java.util.regex.Pattern

/**
 * Tela de contas do BrasilLauncher: lista de contas, adicionar conta (offline) e entrada com a Microsoft.
 */
class AccountsFragment : Fragment(R.layout.fragment_accounts) {
    private var _binding: FragmentAccountsBinding? = null
    private val binding get() = requireNotNull(_binding)

    private val mLocalNamePattern = Pattern.compile("[^a-zA-Z0-9_]")

    private val accountListener = object : AccountCardAdapter.Listener {
        override fun onSelect(account: MinecraftAccount) {
            if (account.uniqueUUID == AccountsManager.currentAccount?.uniqueUUID) return
            AccountsManager.currentAccount = account
        }

        override fun onRefresh(account: MinecraftAccount) {
            val context = requireActivity()
            if (!NetworkUtils.isNetworkAvailable(context)) {
                Toast.makeText(context, R.string.account_login_no_network, Toast.LENGTH_SHORT).show()
                return
            }
            AccountsManager.performLogin(context, account)
        }

        override fun onSetSkin(account: MinecraftAccount) {
            skinTargetAccount = account
            skinPicker.launch(arrayOf("image/png"))
        }

        override fun onOpenSkins(account: MinecraftAccount) {
            findNavController().navigate(R.id.skinsFragment, bundleOf(SkinsFragment.ARG_ACCOUNT_UUID to account.uniqueUUID))
        }

        override fun onRemoveSkin(account: MinecraftAccount) {
            File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png").let { FileUtils.deleteQuietly(it) }
            OfflineSkin.saveModel(account.uniqueUUID, null)
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_skin_removida), Toast.LENGTH_SHORT).show()
            refreshList()
        }

        override fun onRemoveCape(account: MinecraftAccount) {
            File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".cape.png").let { FileUtils.deleteQuietly(it) }
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_galeria_capa_removida), Toast.LENGTH_SHORT).show()
            refreshList()
        }

        override fun onDelete(account: MinecraftAccount) {
            TipDialog.Builder(requireActivity())
                .setTitle(R.string.generic_warning)
                .setMessage(R.string.account_remove)
                .setConfirm(R.string.generic_delete)
                .setWarning()
                .setConfirmClickListener {
                    runCatching {
                        File(PathManager.DIR_ACCOUNT_NEW, account.uniqueUUID).takeIf { it.exists() }
                            ?.let { FileUtils.deleteQuietly(it) }
                        File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png").takeIf { it.exists() }
                            ?.let { FileUtils.deleteQuietly(it) }
                        File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".cape.png").takeIf { it.exists() }
                            ?.let { FileUtils.deleteQuietly(it) }
                        OfflineSkin.saveModel(account.uniqueUUID, null)
                    }
                    if (_binding != null) reloadAccounts()
                }.showDialog()
        }
    }
    private val accountAdapter = AccountCardAdapter(accountListener)

    // Skin PNG para conta offline
    private lateinit var skinPicker: ActivityResultLauncher<Array<String>>
    private var skinTargetAccount: MinecraftAccount? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        skinPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val account = skinTargetAccount
            skinTargetAccount = null
            if (uri != null && account != null) saveSkin(account, uri)
        }
    }

    /** Valida (PNG 64x64 ou 64x32, ou o dobro/quádruplo) e salva a skin da conta offline. */
    private fun saveSkin(account: MinecraftAccount, uri: Uri) {
        val context = requireContext()
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
        val validSize = bitmap != null && bitmap.width >= 64 && bitmap.width % 64 == 0 &&
                (bitmap.height == bitmap.width || bitmap.height == bitmap.width / 2)
        if (bitmap == null || !validSize) {
            Toast.makeText(context, AppStrings.get(R.string.bl_escolha_um_png_de_skin_valido), Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            PathManager.DIR_USER_SKIN.mkdirs()
            File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            // Skin escolhida dos arquivos: o modelo volta a ser detectado pela imagem
            OfflineSkin.saveModel(account.uniqueUUID, null)
        }.onSuccess {
            Toast.makeText(context, AppStrings.get(R.string.bl_skin_definida_ela_vale_em_qualquer), Toast.LENGTH_LONG).show()
            refreshList()
        }.onFailure {
            Toast.makeText(context, AppStrings.get(R.string.bl_nao_foi_possivel_salvar_a_skin), Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAccountsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.accountsRecycler.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = accountAdapter
            itemAnimator = null
        }
        binding.addAccountButton.setOnClickListener { showAddAccountMenu(it) }
        binding.accountSkinSearchButton.setOnClickListener {
            com.matheustgp.brasillauncher.skins.SkinSearchDialog(requireActivity()) {
                if (_binding != null) refreshList()
            }.show()
        }
        binding.microsoftLoginButton.setOnClickListener { microsoftLogin() }

        // Mostra o que já está carregado e atualiza em seguida.
        refreshList()
        reloadAccounts()
    }

    private fun showAddAccountMenu(anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, MENU_OFFLINE, 0, AppStrings.get(R.string.bl_conta_offline))
            menu.add(0, MENU_MICROSOFT, 1, AppStrings.get(R.string.bl_conta_microsoft_2))
            menu.add(0, MENU_ELYBY, 2, AppStrings.get(R.string.bl_conta_elyby))
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_OFFLINE -> nonMicrosoftLogin(R.string.account_no_microsoft_account_local) { localLogin() }
                    MENU_MICROSOFT -> microsoftLogin()
                    MENU_ELYBY -> elyByLogin()
                }
                true
            }
        }.show()
    }

    /** Abre a tela de login da Microsoft (WebView); o restante do login roda em segundo plano com progresso. */
    private fun microsoftLogin() {
        val context = requireContext()
        if (!NetworkUtils.isNetworkAvailable(context)) {
            Toast.makeText(context, R.string.account_login_no_network, Toast.LENGTH_SHORT).show()
            return
        }
        findNavController().navigate(R.id.microsoftLoginFragment)
    }

    /**
     * Conta Ely.by: usuário (ou e-mail) e senha do ely.by, mais o código de duas etapas quando a conta usa. O login e o
     * jogo usam o mesmo caminho das contas "authlib-injector" (OtherLoginHelper e -javaagent no LaunchArgs).
     */
    private fun elyByLogin() {
        val context = requireContext()
        if (!NetworkUtils.isNetworkAvailable(context)) {
            Toast.makeText(context, R.string.account_login_no_network, Toast.LENGTH_SHORT).show()
            return
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        fun field(hint: Int, type: Int) = android.widget.EditText(context).apply {
            this.hint = AppStrings.get(hint)
            inputType = type
            isSingleLine = true
        }
        val user = field(R.string.bl_elyby_usuario, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val password = field(R.string.bl_elyby_senha, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val code = field(R.string.bl_elyby_codigo, android.text.InputType.TYPE_CLASS_NUMBER)
        val hint = android.widget.TextView(context).apply {
            text = AppStrings.get(R.string.bl_elyby_dica)
            alpha = 0.7f
            setPadding(0, pad / 2, 0, 0)
        }
        val box = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(user); addView(password); addView(code); addView(hint)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_elyby_titulo))
            .setView(box)
            .setPositiveButton(R.string.generic_login, null)
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .create()
        dialog.setOnShowListener {
            // Botão tratado aqui para o diálogo não fechar quando falta preencher algo
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val login = user.text.toString().trim()
                val pass = password.text.toString()
                if (login.isEmpty() || pass.isEmpty()) {
                    Toast.makeText(context, AppStrings.get(R.string.bl_elyby_preencha), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                // Com duas etapas, o Ely.by recebe "senha:código" no campo da senha
                val totp = code.text.toString().trim()
                startElyByLogin(login, if (totp.isEmpty()) pass else "$pass:$totp", pass)
            }
        }
        dialog.show()
    }

    private fun startElyByLogin(login: String, loginPassword: String, savedPassword: String) {
        val activity = requireActivity()
        Task.runTask {
            OtherLoginHelper(ELYBY_AUTH_URL, ELYBY_NAME, login, loginPassword, object : OtherLoginHelper.OnLoginListener {
                override fun onLoading() {
                    ProgressLayout.setProgress(ProgressLayout.LOGIN_ACCOUNT, 0, R.string.account_login_start)
                }

                override fun unLoading() = ProgressLayout.clearProgress(ProgressLayout.LOGIN_ACCOUNT)

                override fun onSuccess(account: MinecraftAccount) {
                    // Guarda a senha sem o código de duas etapas (ele expira)
                    account.otherPassword = savedPassword
                    // Mesma conta já adicionada: atualiza a existente em vez de duplicar
                    val existing = AccountsManager.allAccounts.firstOrNull {
                        it.profileId == account.profileId && it.otherBaseUrl == ELYBY_AUTH_URL
                    }
                    val target = existing?.apply {
                        accessToken = account.accessToken
                        clientToken = account.clientToken
                        username = account.username
                        otherAccount = account.otherAccount
                        otherPassword = account.otherPassword
                    } ?: account
                    Task.runTask { target.save() }.ended(TaskExecutors.getAndroidUI()) {
                        AccountsManager.currentAccount = target
                        Toast.makeText(activity, AppStrings.get(R.string.bl_elyby_adicionada, target.username), Toast.LENGTH_LONG).show()
                        if (_binding != null) reloadAccounts()
                    }.execute()
                }

                override fun onFailed(error: String) {
                    ProgressLayout.clearProgress(ProgressLayout.LOGIN_ACCOUNT)
                    TipDialog.Builder(activity)
                        .setTitle(R.string.generic_warning)
                        .setMessage(AppStrings.get(R.string.bl_elyby_falhou, error))
                        .setWarning()
                        .showDialog()
                }
            }).createAccount(activity)
        }.execute()
    }

    private fun refreshList() {
        accountAdapter.submit(AccountsManager.allAccounts, AccountsManager.currentAccount?.uniqueUUID)
        _binding?.accountsEmpty?.visibility = if (AccountsManager.allAccounts.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun reloadAccounts() {
        Task.runTask {
            AccountsManager.reload()
        }.ended(TaskExecutors.getAndroidUI()) {
            if (_binding != null) refreshList()
        }.execute()
    }

    private fun nonMicrosoftLogin(message: Int, login: () -> Unit) {
        val context = requireActivity()
        checkUsageAllowed(object : CheckResultListener {
            override fun onUsageAllowed() {
                login()
            }

            override fun onUsageDenied() {
                if (!AllSettings.localAccountReminders.getValue()) {
                    login()
                } else {
                    openDialog(
                        context,
                        TipDialog.OnConfirmClickListener { checked ->
                            LocalAccountUtils.saveReminders(checked)
                            login()
                        },
                        getString(message) + getString(R.string.account_purchase_minecraft_account_tip),
                        R.string.account_no_microsoft_account_continue
                    )
                }
            }
        })
    }

    private fun SpannableString.spanText(start: Int, end: Int, what: Any) {
        this.setSpan(what, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun localLogin() {
        fun startLogin(name: String) {
            val offlineAccount = MinecraftAccount()
            offlineAccount.username = name
            // Tipo LOCAL: o jogo entra no modo offline ("non-premium").
            offlineAccount.accountType = AccountType.LOCAL.type
            // Falha de disco (sem espaço, armazenamento indisponível) não pode derrubar o launcher
            try {
                offlineAccount.save()
            } catch (e: Exception) {
                Tools.showError(requireActivity(), e)
                return
            }
            reloadAccounts()
        }

        EditTextDialog.Builder(requireActivity())
            .setTitle(R.string.account_login_local_name)
            .setConfirmText(R.string.generic_login)
            .setEmptyErrorText(R.string.account_local_account_empty)
            .setAsRequired()
            .setConfirmListener { editText, _ ->
                val string = editText.text.toString()
                if (string.length !in 3..16 || mLocalNamePattern.matcher(string).find()) {
                    TipDialog.Builder(requireContext())
                        .setTitle(R.string.generic_warning)
                        .setMessage(R.string.account_local_account_invalid)
                        .setWarning()
                        .setTextBeautifier { _, messageText ->
                            val text = messageText.text.toString()
                            val startTag = "[RED;BOLD]"
                            val endTag = "[/RED;BOLD]"

                            val startIndex = text.indexOf(startTag)
                            val endIndex = text.indexOf(endTag)

                            if (startIndex != -1 && endIndex != -1 && endIndex > startIndex) {
                                val styledText = text.substring(startIndex + startTag.length, endIndex)
                                val plainText = text.replace(startTag, "").replace(endTag, "")
                                val adjustedEndIndex = startIndex + styledText.length

                                val spannableString = SpannableString(plainText)
                                spannableString.spanText(startIndex, adjustedEndIndex, ForegroundColorSpan(Color.RED))
                                spannableString.spanText(startIndex, adjustedEndIndex, StyleSpan(Typeface.BOLD))

                                messageText.text = spannableString
                            }
                        }
                        .setCenterMessage(false)
                        .setConfirmClickListener { startLogin(string) }
                        .setCancelable(false)
                        .setConfirmButtonCountdown(3000L)
                        .showDialog()
                } else startLogin(string)

                true
            }.showDialog()
    }

    override fun onStart() {
        super.onStart()
        EventBus.getDefault().register(this)
    }

    override fun onStop() {
        super.onStop()
        EventBus.getDefault().unregister(this)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun event(event: AccountUpdateEvent) {
        if (_binding != null) refreshList()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val MENU_OFFLINE = 1
        const val MENU_MICROSOFT = 2
        const val MENU_ELYBY = 3

        /** API do Ely.by compatível com authlib-injector (login e skins no jogo). */
        const val ELYBY_AUTH_URL = "https://authserver.ely.by/api/authlib-injector"
        const val ELYBY_NAME = "Ely.by"
    }
}
