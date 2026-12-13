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

package com.matheustgp.brasillauncher.ui

import android.os.Bundle
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.matheustgp.brasillauncher.modloader.ModLoaders
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.databinding.ActivityMainBinding
import com.matheustgp.brasillauncher.ui.activity.BaseActivity

class MainActivity : BaseActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Com "ignorar notch" ligado a tela se estende por baixo do recorte da câmera. A barra de navegação e o
        // conteúdo ganham um afastamento do tamanho do recorte, então nada fica atrás da câmera e a faixa do recorte
        // fica na cor da navegação (o fundo da janela e das barras do sistema usam a mesma cor).
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val cutout: Insets = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            binding.navigationContainer.updatePadding(left = cutout.left, top = cutout.top, bottom = cutout.bottom)
            binding.navHost.updatePadding(right = cutout.right, top = cutout.top, bottom = 0)
            binding.progressLayout.updatePadding(right = cutout.right)
            insets
        }
        setupNavigation()

        // Player de música: com o launcher aberto, o serviço sabe que o app está em uso (sem nenhuma tela, ele fecha).
        // Só liga se a música já estiver tocando; senão o serviço sobe quando a primeira música tocar.
        com.matheustgp.brasillauncher.media.client.MusicClient.register(this)
        com.matheustgp.brasillauncher.media.client.MusicClient.connectIfRunning(this)

        // Pré-carrega, em segundo plano e com a tela já aberta, o que o "Jogar" vai precisar: o registro dos arquivos já
        // conferidos (milhares de linhas) e as contas. Assim o toque em "Jogar" não espera por eles.
        binding.root.postDelayed({
            com.matheustgp.brasillauncher.task.TaskExecutors.getDefault().execute {
                runCatching { com.matheustgp.brasillauncher.feature.version.VerifiedFiles.load() }
                runCatching { com.matheustgp.brasillauncher.feature.accounts.AccountsManager.reloadIfChanged() }
                // A lista de versões da Mojang: a tela Versões abre já com ela pronta
                runCatching { net.kdt.pojavlaunch.tasks.AsyncVersionList().getVersionList(null, false) }
            }
        }, 800)

        // Versão nova do launcher nos Releases do GitHub (no máximo a cada 6 h, só no release, dá para desligar)
        if (savedInstanceState == null) {
            binding.root.postDelayed({
                if (!isFinishing) com.matheustgp.brasillauncher.feature.update.LauncherUpdater.checkOnStart(this)
            }, 2500)
        }
    }

    private fun setupNavigation() {
        val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
        val navController = navHost.navController
        binding.navigationView.setupWithNavController(navController)
        // Sem barra de rolagem no menu lateral (ela aparecia a cada navegação)
        binding.navigationView.isVerticalScrollBarEnabled = false
        (binding.navigationView.getChildAt(0) as? android.view.View)?.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
        }
        setupNavigationToggle()
    }

    /**
     * Menu lateral recolhível: o botão do topo encolhe a barra até ficar só com os ícones (o nome vira dica ao segurar)
     * e expande de volta. A escolha fica salva e vale na próxima abertura, sem animação.
     */
    private fun setupNavigationToggle() {
        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        val menu = binding.navigationView.menu
        val titles = (0 until menu.size()).associate { menu.getItem(it).itemId to menu.getItem(it).title }
        val density = resources.displayMetrics.density
        val expandedWidth = (180 * density).toInt()
        val collapsedWidth = (56 * density).toInt()
        var collapsed = prefs.getBoolean(KEY_NAV_COLLAPSED, false)
        var animator: android.animation.ValueAnimator? = null

        fun setTitlesVisible(visible: Boolean) {
            binding.navigationTitle.visibility = if (visible) android.view.View.VISIBLE else android.view.View.GONE
            for (i in 0 until menu.size()) {
                val item = menu.getItem(i)
                val title = titles[item.itemId]
                item.title = if (visible) title else ""
                androidx.core.view.MenuItemCompat.setTooltipText(item, if (visible) null else title)
            }
        }

        fun setWidth(width: Int) {
            binding.navigationView.layoutParams = binding.navigationView.layoutParams.apply { this.width = width }
        }

        fun applyToggleLook() {
            val label = getString(if (collapsed) R.string.bl_menu_expandir else R.string.bl_menu_recolher)
            binding.navigationToggle.contentDescription = label
            androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.navigationToggle, label)
        }

        // Estado salvo, já aplicado antes do primeiro desenho
        if (collapsed) { setTitlesVisible(false); setWidth(collapsedWidth) }
        applyToggleLook()

        binding.navigationToggle.setOnClickListener {
            collapsed = !collapsed
            prefs.edit().putBoolean(KEY_NAV_COLLAPSED, collapsed).apply()
            animator?.cancel()
            // Recolhendo, os nomes somem antes (a barra encolhe só com os ícones); expandindo, voltam no fim
            if (collapsed) setTitlesVisible(false)
            animator = android.animation.ValueAnimator.ofInt(binding.navigationView.width, if (collapsed) collapsedWidth else expandedWidth).apply {
                duration = NAV_ANIM_MS
                interpolator = androidx.interpolator.view.animation.FastOutSlowInInterpolator()
                addUpdateListener { setWidth(it.animatedValue as Int) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (!collapsed) setTitlesVisible(true)
                    }
                })
                start()
            }
            applyToggleLook()
        }
    }

    override fun onResume() {
        super.onResume()
        // Voltando de uma instalação de mod loader: a lista de versões precisa ser relida
        if (ModLoaders.consumeVersionsChanged()) VersionsManager.refresh("ModLoaderInstalled", true)
        // Voltando da permissão de instalar apps: segue com a atualização baixada
        com.matheustgp.brasillauncher.feature.update.LauncherUpdater.onResume(this)
        // A última partida sumiu sem tela de erro (falta de memória, crash do driver...)? Mostra o motivo
        com.matheustgp.brasillauncher.game.GameExitWatch.checkLastSession(this)
    }

    private companion object {
        const val UI_PREFS = "brasil_ui"
        const val KEY_NAV_COLLAPSED = "nav_collapsed"
        const val NAV_ANIM_MS = 220L
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.progressLayout.clearListener()
        com.matheustgp.brasillauncher.media.client.MusicClient.unregister(this)
    }
}