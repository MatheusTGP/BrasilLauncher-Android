/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.matheustgp.brasillauncher.ui.fragments

import com.matheustgp.brasillauncher.utils.AppStrings
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.home.Changelog
import com.matheustgp.brasillauncher.home.ChangelogData
import com.matheustgp.brasillauncher.home.ChangelogLine
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.matheustgp.brasillauncher.home.BackgroundPickerPanel
import com.matheustgp.brasillauncher.home.HomePlayerView
import java.util.Calendar
import com.matheustgp.brasillauncher.ui.navigateToTopLevel
import com.matheustgp.brasillauncher.game.GameLauncher
import com.matheustgp.brasillauncher.game.RustGames
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentHomeBinding
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.versions.QuickPlay
import com.matheustgp.brasillauncher.event.RefreshVersionsEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager.currentAccount
import com.matheustgp.brasillauncher.utils.Logging.e
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionIconUtils
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.versions.VersionPickerDialog
import com.matheustgp.brasillauncher.renderer.Renderers
import java.io.File
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.skins.SkinLoader
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class HomeFragment : Fragment(R.layout.fragment_home) {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = requireNotNull(_binding)

    private val gameLauncher = GameLauncher.getInstance()
    private var selectedVersionName: String? = null

    // Sobrevive à troca de fragments: depois do primeiro refresh, "vazio" significa vazio de verdade.
    // Chave (conta + skin) do rosto já desenhado na view atual; zera quando a view é recriada
    private var avatarKey: String? = null

    private var versionsLoaded = VersionsManager.getVersions().isNotEmpty()

    private var backgroundPanel: BackgroundPickerPanel? = null
    private var player: HomePlayerView? = null
    private var changelogFull: CharSequence? = null
    private lateinit var pickBackgroundImage: ActivityResultLauncher<Array<String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickBackgroundImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) backgroundPanel?.onImagePicked(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        // Só dispara um novo refresh se ainda não há versões carregadas;
        // o refresh esvazia a lista e faria o spinner piscar a cada troca de fragment.
        if (VersionsManager.getVersions().isEmpty() && VersionsManager.canRefresh()) {
            VersionsManager.refresh("VersionsLoading", true)
        }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.buttonPlay.setOnClickListener {
            QuickPlay.clear()
            launchGame()
        }
        binding.buttonRustEngine.setOnClickListener {
            // Versões em Rust (Horizon e motor próprio): as mesmas da aba "Rust" da lista de versões
            val context = requireContext()
            val items = RustGames.items()
            androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(R.string.bl_motor_rust)
                .setItems(items.map { it.title }.toTypedArray()) { _, which -> RustGames.launch(context, items[which]) }
                .show()
        }
        binding.imageView2.setOnClickListener { navigateToTopLevel(R.id.settingsFragment) }
        binding.homeAccountChip.setOnClickListener { navigateToTopLevel(R.id.accountsFragment) }
        binding.homeRendererChip.setOnClickListener { navigateToTopLevel(R.id.rendererFragment) }
        val scenery = AllSettings.homeScenery.getValue()
        binding.homeGround.visibility = if (scenery) View.VISIBLE else View.GONE
        if (scenery) binding.homeGround.addView(com.matheustgp.brasillauncher.home.HomeGroundView(requireContext()), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        player = HomePlayerView(requireContext()).also {
            binding.homePlayer.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        backgroundPanel = BackgroundPickerPanel(this, binding, { pickBackgroundImage.launch(arrayOf("image/*")) }) { shown ->
            player?.setSurfaceVisible(!shown)
        }.also { it.attach() }
        binding.changelogCard.setOnClickListener { showChangelogDialog() }
        setupVersionSpinner()
        bindHomeInfo()
        bindChangelog()
    }

    /** Preenche o card "Novidades" com o `Changelog.txt` (e, se houver endereço na rede, atualiza em segundo plano). */
    private fun bindChangelog() {
        val context = requireContext().applicationContext
        // Ler o arquivo (assets, cópia baixada) e interpretar o texto sai da thread principal: o card preenche logo depois
        TaskExecutors.getDefault().execute {
            val current = Changelog.load(context)
            TaskExecutors.runInUIThread { if (_binding != null) renderChangelog(current) }
            if (Changelog.refreshFromNetwork(context)) {
                val fresh = Changelog.load(context)
                TaskExecutors.runInUIThread { if (_binding != null) renderChangelog(fresh) }
            }
        }
    }

    private fun renderChangelog(data: ChangelogData) {
        binding.changelogVersion.apply {
            text = data.version?.let { if (it.startsWith("v", ignoreCase = true)) it else "v$it" }
            visibility = if (data.version.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        binding.changelogDate.apply {
            text = listOfNotNull(data.title, data.date).filter { it.isNotBlank() }.joinToString(" · ")
            visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }

        val accent = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val builder = SpannableStringBuilder()
        data.lines.forEach { line ->
            if (builder.isNotEmpty()) builder.append('\n')
            val start = builder.length
            when (line) {
                is ChangelogLine.Section -> {
                    builder.append(line.text)
                    builder.setSpan(StyleSpan(Typeface.BOLD), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    builder.setSpan(ForegroundColorSpan(accent), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is ChangelogLine.Item -> builder.append("• ").append(line.text)
                is ChangelogLine.Text -> builder.append(line.text)
                ChangelogLine.Blank -> {}
            }
        }
        val text: CharSequence = if (builder.isEmpty()) AppStrings.get(R.string.bl_sem_novidades_por_enquanto) else builder
        binding.changelogText.text = text
        changelogFull = text
    }

    /** O cartão mostra só duas linhas: o toque abre as novidades completas. */
    private fun showChangelogDialog() {
        val text = changelogFull ?: return
        val context = requireContext()
        val pad = resources.getDimensionPixelSize(R.dimen._12sdp)
        val body = android.widget.TextView(context).apply {
            this.text = text
            setPadding(pad, pad / 2, pad, pad)
            setTextIsSelectable(true)
        }
        val version = binding.changelogVersion.text?.toString()?.takeIf { it.isNotBlank() }
        androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle(listOfNotNull(AppStrings.get(R.string.bl_novidades), version).joinToString(" "))
            .setView(android.widget.ScrollView(context).apply { addView(body) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        player?.onResume()
        bindGreeting()
    }

    override fun onPause() {
        player?.onPause()
        super.onPause()
    }

    /** "Bom dia, Fulano" pela hora do aparelho; sem conta, só a saudação. */
    private fun bindGreeting() {
        val binding = _binding ?: return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val name = AccountsManager.currentAccount?.username
        binding.homeGreeting.text = if (name.isNullOrBlank()) {
            AppStrings.get(when (hour) { in 5..11 -> R.string.bl_saudacao_manha; in 12..17 -> R.string.bl_saudacao_tarde; else -> R.string.bl_saudacao_noite })
        } else {
            AppStrings.get(when (hour) { in 5..11 -> R.string.bl_saudacao_manha_nome; in 12..17 -> R.string.bl_saudacao_tarde_nome; else -> R.string.bl_saudacao_noite_nome }, name)
        }
    }

    override fun onStart() {
        super.onStart()
        EventBus.getDefault().register(this)
        // Pode ter havido um refresh enquanto o fragment estava parado.
        if (_binding != null) {
            renderVersions()
            bindHomeInfo()
            // Vindo do editor de instância com "jogar este mundo/servidor": inicia o jogo direto.
            if (QuickPlay.takeLaunchRequest()) binding.root.post { if (_binding != null) launchGame() }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onAccountUpdated(event: AccountUpdateEvent) {
        if (_binding != null) bindHomeInfo()
    }

    /** Preenche a conta ativa, o renderizador atual e a pílula "Pronto para jogar". */
    private fun bindHomeInfo() {
        val binding = _binding ?: return
        val context = requireContext()

        val account = AccountsManager.currentAccount
        binding.homeAccountName.text = account?.username ?: AppStrings.get(R.string.bl_nenhuma_conta)
        player?.bindSkin(account)
        bindGreeting()
        if (account != null) bindAvatar(account) else {
            avatarKey = null
            binding.homeAccountAvatar.setImageResource(R.drawable.ic_help)
        }

        Renderers.init()
        val renderers = Renderers.getCompatibleRenderers(context).second
        val saved = AllSettings.renderer.getValue()
        val renderer = renderers.firstOrNull { it.getUniqueIdentifier() == saved } ?: renderers.firstOrNull()
        binding.homeRendererName.text = renderer?.let { RendererFragment.displayName(it) } ?: AppStrings.get(R.string.bl_nenhum)

        updateReadyPill()
    }

    /**
     * Desenha o rosto da skin. Decodificar o PNG e montar o bitmap custa na thread principal, e isso acontecia a cada
     * volta à Home: agora vai para segundo plano e só se repete quando a conta ou o arquivo da skin mudam.
     */
    private fun bindAvatar(account: MinecraftAccount) {
        val skin = File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png")
        val key = "${account.uniqueUUID}:${skin.lastModified()}:${skin.length()}"
        if (key == avatarKey) return
        avatarKey = key
        // Já desenhado antes (outra visita à Home): mostra na hora, sem piscar o ícone padrão
        avatarCache?.takeIf { it.first == key }?.let { binding.homeAccountAvatar.setImageDrawable(it.second.constantState?.newDrawable(resources) ?: it.second); return }
        val appContext = requireContext().applicationContext
        val size = resources.getDimensionPixelSize(R.dimen._30sdp)
        TaskExecutors.getDefault().execute {
            runCatching { SkinLoader.getAvatarDrawable(appContext, account, size) }
                .onSuccess { drawable ->
                    TaskExecutors.runInUIThread {
                        avatarCache = key to drawable
                        if (_binding != null && avatarKey == key) binding.homeAccountAvatar.setImageDrawable(drawable)
                    }
                }
                .onFailure { t -> e("HomeFragment", "Failed to load avatar: ${t.message}") }
        }
    }

    /** "Último jogo: há 2 horas" (com a versão), a partir da última partida iniciada por este botão Jogar. */
    private fun bindLastPlayed() {
        val binding = _binding ?: return
        val prefs = requireContext().getSharedPreferences("br_home", android.content.Context.MODE_PRIVATE)
        val at = prefs.getLong("last_play_at", 0L)
        if (at <= 0L) { binding.homeLastPlayed.visibility = View.GONE; return }
        val ago = android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
        val name = prefs.getString("last_play_version", null)
        binding.homeLastPlayed.text = AppStrings.get(R.string.bl_home_last_played, if (name.isNullOrBlank()) ago else "$ago · $name")
        binding.homeLastPlayed.visibility = View.VISIBLE
    }

    private fun updateReadyPill() {
        val binding = _binding ?: return
        val version = selectedVersionName
        // Sem versão instalada o aviso some (o seletor ao lado já diz isso)
        binding.homeReadyPill.visibility = if (version.isNullOrBlank()) View.GONE else View.VISIBLE
        if (!version.isNullOrBlank()) binding.homeReadyPill.text = AppStrings.get(R.string.bl_pronto_para_jogar, version)
        bindLastPlayed()
    }

    override fun onStop() {
        super.onStop()
        EventBus.getDefault().unregister(this)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onVersionsRefreshed(event: RefreshVersionsEvent) {
        if (event.mode == RefreshVersionsEvent.MODE.END) {
            versionsLoaded = true
            if (_binding != null) renderVersions()
        }
    }

    /**
     * Configura o seletor de versões da barra inferior: o toque abre a janela de escolha
     * ([VersionPickerDialog]) e o estado atual é desenhado sem esperar pelo refresh assíncrono.
     */
    private fun setupVersionSpinner() {
        binding.hotbarVersion.setOnClickListener {
            VersionPickerDialog.show(requireContext(), VersionsManager.getVersions(), selectedVersionName) { version ->
                selectedVersionName = version.getVersionName()
                VersionsManager.selectCurrentVersion(version.getVersionName())
                renderVersions()
            }
        }
        renderVersions()
    }

    /** Sincroniza o seletor com a lista atual de versões. */
    private fun renderVersions() {
        renderSelector()
        updateReadyPill()
    }

    private fun renderSelector() {
        val binding = _binding ?: return
        val versions = VersionsManager.getVersions()

        if (versions.isEmpty()) {
            // Enquanto o primeiro refresh não termina, não afirma que não há versões.
            selectedVersionName = null
            showSelector(
                name = getString(if (versionsLoaded) R.string.home_versions_none else R.string.home_versions_loading),
                info = null,
                version = null
            )
            return
        }
        versionsLoaded = true

        val chosen = VersionsManager.getCurrentVersion()?.takeIf { it.isValid() }
            ?: versions.firstOrNull { it.getVersionName() == selectedVersionName }
            ?: versions.first()
        selectedVersionName = chosen.getVersionName()

        val info = chosen.getVersionInfo()
        val loaders = info?.loaderInfo?.joinToString(" · ") { listOf(it.name, it.version).filter(String::isNotBlank).joinToString(" ") }
        showSelector(
            name = chosen.getVersionName(),
            // Sem repetir o que o nome já diz (ex.: "1.21.1" + "Minecraft 1.21.1" sem loader)
            info = info?.let { listOfNotNull("Minecraft ${it.minecraftVersion}", loaders?.takeIf(String::isNotBlank)).joinToString(" · ") }
                ?.takeUnless { it == "Minecraft ${chosen.getVersionName()}" },
            version = chosen
        )
        binding.hotbarVersion.contentDescription = getString(R.string.home_version_picker_title)
    }

    /** Caixa "Demo" da instância: mostra o valor salvo dela e grava a mudança no VersionConfig. */
    private fun bindDemoCheckbox(version: Version?) {
        val checkBox = _binding?.hotbarDemo ?: return
        checkBox.setOnCheckedChangeListener(null)
        checkBox.visibility = if (version == null) View.GONE else View.VISIBLE
        if (version == null) return
        val config = version.getVersionConfig()
        checkBox.isChecked = config.isDemoMode()
        checkBox.setOnCheckedChangeListener { _, checked ->
            config.setDemoMode(checked)
            TaskExecutors.getDefault().execute { config.save() }
        }
    }

    private fun showSelector(name: String, info: String?, version: Version?) {
        val binding = _binding ?: return
        binding.hotbarVersionName.text = name
        binding.hotbarVersionInfo.text = info
        binding.hotbarVersionInfo.visibility = if (info.isNullOrBlank()) View.GONE else View.VISIBLE
        bindDemoCheckbox(version)
        if (version != null) VersionIconUtils(version).start(binding.hotbarVersionIcon)
        else binding.hotbarVersionIcon.setImageResource(R.drawable.ic_minecraft)
    }

    private fun launchGame() {
        if (selectedVersionName.isNullOrBlank()) {
            showToast(AppStrings.get(R.string.bl_por_favor_selecione_uma_versao_primeiro))
            return
        }

        val version = VersionsManager.getCurrentVersion()
        if (version == null || !version.isValid()) {
            showToast(
                AppStrings.get(R.string.bl_a_versao_nao_esta_instalada_ou, selectedVersionName) +
                        AppStrings.get(R.string.bl_instale_a_antes_de_jogar)
            )
            return
        }

        // Renderizador escolhido na tela Renderizador; sem escolha válida, cai no primeiro compatível (Krypton).
        Renderers.setCurrentRenderer(requireContext(), AllSettings.renderer.getValue())
        // Confere os arquivos do launcher que o jogo usa e extrai de novo os que sumiram; se não der, mostra o que fazer
        com.matheustgp.brasillauncher.game.GameEnvironment.ensureReady(requireActivity()) {
            if (isAdded && _binding != null) startLaunch(version)
        }
    }

    private fun startLaunch(version: Version) {
        requireContext().getSharedPreferences("br_home", android.content.Context.MODE_PRIVATE).edit()
            .putLong("last_play_at", System.currentTimeMillis()).putString("last_play_version", version.getVersionName()).apply()
        gameLauncher.preLaunch(
            context = requireContext(),
            version = version,
            callback = object : GameLauncher.PreLaunchCallback {
                override fun onSuccess() {
                    TaskExecutors.runInUIThread {
                        if (!isAdded || _binding == null) return@runInUIThread
                        // O GameLauncher.preLaunch já inicia o download e a GameActivity (proceedLaunch);
                        // iniciar de novo aqui abria duas GameActivity (o Android recriava uma ao sair).
                    }
                }

                override fun onError(message: String) {
                    TaskExecutors.runInUIThread {
                        if (isAdded) {
                            showToast(AppStrings.get(R.string.bl_erro_no_pre_launch, message))
                        }
                    }
                }

                override fun onNetworkError() {
                    TaskExecutors.runInUIThread {
                        if (isAdded) {
                            showToast(AppStrings.get(R.string.bl_sem_conexao_com_a_internet))
                        }
                    }
                }

                override fun onLoginRequired() {
                    TaskExecutors.runInUIThread {
                        if (isAdded) {
                            showToast(AppStrings.get(R.string.bl_fazendo_login_2))
                        }
                    }
                }
            }
        )
    }

    private fun showToast(message: String) {
        context?.let {
            Toast.makeText(it, message, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        /** O rosto da conta já montado (chave conta + skin): a Home é recriada a cada troca de tela no menu. */
        var avatarCache: Pair<String, android.graphics.drawable.Drawable>? = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        backgroundPanel = null
        player = null
        changelogFull = null
        avatarKey = null
        _binding = null
    }
}
