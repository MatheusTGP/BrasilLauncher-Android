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

package com.matheustgp.brasillauncher.shortcut

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.event.RefreshVersionsEvent
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.game.GameLauncher
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.activity.BaseActivity
import com.matheustgp.brasillauncher.ui.activity.SplashActivity
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.versions.QuickPlay
import org.greenrobot.eventbus.Subscribe
import java.io.File

/**
 * Entrada dos atalhos de instância: inicia o jogo da instância pedida usando a mesma sequência do botão
 * Jogar da tela inicial ([GameLauncher.preLaunch] e o resto), sem abrir o launcher. Mostra só uma tela
 * de "Iniciando…" e se fecha quando o jogo abre.
 */
class ShortcutLaunchActivity : BaseActivity() {
    private var versionName: String? = null
    private var started = false
    private var launching = false
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        versionName = intent.getStringExtra(InstanceShortcuts.EXTRA_VERSION)
        buildScreen()
        if (versionName.isNullOrBlank()) finish()
    }

    override fun onResume() {
        super.onResume()
        if (started || versionName.isNullOrBlank()) return
        started = true
        begin()
    }

    /** O jogo já foi iniciado (esta tela perdeu o foco): não há mais o que fazer aqui. */
    override fun onStop() {
        super.onStop()
        if (launching && !isFinishing) finish()
    }

    private fun buildScreen() {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_game_splash)
            setPadding(dp(24f), dp(24f), dp(24f), dp(24f))
        }
        val animated = com.matheustgp.brasillauncher.setting.AllSettings.loadingAnimation.getValue()
        root.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_minecraft_loading)
            contentDescription = null
            if (animated) {
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                com.bumptech.glide.Glide.with(this@ShortcutLaunchActivity).asGif().load(R.raw.bl_loading_world).into(this)
            }
        }, if (animated) LinearLayout.LayoutParams(dp(150f), dp(150f)) else LinearLayout.LayoutParams(dp(56f), dp(56f)))
        root.addView(TextView(this).apply {
            text = "Iniciando ${versionName.orEmpty()}"
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14f) })
        statusText = TextView(this).apply {
            text = AppStrings.get(R.string.bl_preparando)
            setTextColor(0xB3FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
        }
        root.addView(statusText, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6f) })
        root.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }, LinearLayout.LayoutParams(dp(140f), dp(3f)).apply { topMargin = dp(16f) })
        setContentView(root)
    }

    private fun begin() {
        // O launcher nunca terminou a instalação (Java e componentes): segue o caminho normal, pela tela de instalação.
        if (!runtimeReady()) {
            toast(AppStrings.get(R.string.bl_abra_o_brasillauncher_uma_vez_para))
            startActivity(Intent(this, SplashActivity::class.java))
            finish()
            return
        }
        if (isGameRunning()) {
            toast(AppStrings.get(R.string.bl_o_jogo_ja_esta_aberto_feche))
            finish()
            return
        }
        // A lista de versões só existe depois de uma leitura; se ainda está vazia, lê agora e espera o aviso.
        if (VersionsManager.getVersions().isEmpty()) {
            statusText.text = AppStrings.get(R.string.bl_lendo_as_instancias)
            VersionsManager.refresh("InstanceShortcut", true)
            window.decorView.postDelayed({ if (!launching && !isFinishing) launch() }, REFRESH_TIMEOUT_MS)
        } else {
            launch()
        }
    }

    @Subscribe
    fun onVersionsRefreshed(event: RefreshVersionsEvent) {
        if (event.mode == RefreshVersionsEvent.MODE.END && started && !launching) runOnUiThread { launch() }
    }

    private fun launch() {
        if (launching || isFinishing) return
        val name = versionName ?: return
        val version: Version? = VersionsManager.getVersions().firstOrNull { it.getVersionName() == name }
        if (version == null || !version.isValid()) {
            toast(AppStrings.get(R.string.bl_a_instancia_nao_foi_encontrada_ou, name))
            finish()
            return
        }

        val launcher = GameLauncher.getInstance()
        Renderers.setCurrentRenderer(this, AllSettings.renderer.getValue())
        launching = true
        statusText.text = AppStrings.get(R.string.bl_verificando_arquivos_do_jogo)
        // Confere os arquivos do launcher que o jogo usa e extrai de novo os que sumiram; se não der, mostra o que fazer
        com.matheustgp.brasillauncher.game.GameEnvironment.ensureReady(this, onGaveUp = { finish() }) { startLaunch(launcher, name, version) }
    }

    private fun startLaunch(launcher: GameLauncher, name: String, version: Version) {
        statusText.text = AppStrings.get(R.string.bl_verificando_arquivos_do_jogo)
        QuickPlay.clear()
        // Mantém a escolha do launcher coerente com o que está sendo jogado
        VersionsManager.selectCurrentVersion(name)

        launcher.preLaunch(
            context = this,
            version = version,
            callback = object : GameLauncher.PreLaunchCallback {
                // O preLaunch já baixa o que falta e inicia a GameActivity; esta tela se fecha ao perder o foco.
                override fun onSuccess() {}

                override fun onError(message: String) = fail(AppStrings.get(R.string.bl_erro_no_pre_launch, message))

                override fun onNetworkError() {}

                override fun onLoginRequired() {
                    TaskExecutors.runInUIThread { if (!isFinishing) statusText.text = AppStrings.get(R.string.bl_fazendo_login) }
                }
            }
        )
    }

    private fun fail(message: String) {
        TaskExecutors.runInUIThread {
            if (isFinishing) return@runInUIThread
            toast(message)
            finish()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Java e componentes já foram descompactados pela tela de instalação? */
    private fun runtimeReady(): Boolean = runCatching {
        File(PathManager.DIR_MULTIRT_HOME).list()?.isNotEmpty() == true
    }.getOrDefault(false)

    private fun isGameRunning(): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return manager.runningAppProcesses.orEmpty().any { it.processName.endsWith(":game") }
    }

    private companion object {
        const val REFRESH_TIMEOUT_MS = 6000L
    }
}
