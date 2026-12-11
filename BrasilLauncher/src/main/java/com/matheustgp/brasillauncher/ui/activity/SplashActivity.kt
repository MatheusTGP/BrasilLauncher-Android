package com.matheustgp.brasillauncher.ui.activity

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.matheustgp.brasillauncher.ui.MainActivity
import com.matheustgp.brasillauncher.InfoCenter
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ActivitySplashBinding
import com.matheustgp.brasillauncher.databinding.ActivitySplashBrandBinding
import com.matheustgp.brasillauncher.feature.unpack.Components
import com.matheustgp.brasillauncher.feature.unpack.Jre
import com.matheustgp.brasillauncher.feature.unpack.UnpackComponentsTask
import com.matheustgp.brasillauncher.feature.unpack.UnpackJnaTask
import com.matheustgp.brasillauncher.feature.unpack.UnpackJreTask
import com.matheustgp.brasillauncher.feature.unpack.UnpackSingleFilesTask
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.Task
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.StoragePermissionsUtils
import net.kdt.pojavlaunch.MissingStorageActivity
import net.kdt.pojavlaunch.Tools

@SuppressLint("CustomSplashScreen")
class SplashActivity : BaseActivity() {
    private var isStarted: Boolean = false
    private lateinit var binding: ActivitySplashBinding
    private lateinit var installableAdapter: InstallableAdapter
    private val items: MutableList<InstallableItem> = ArrayList()
    /** Zera quando a extração dos nativos do LWJGL (em segundo plano) termina, com ou sem erro. */
    private val nativesReady = java.util.concurrent.CountDownLatch(1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initItems()

        // Abertura rápida: nada para instalar (o normal, depois da primeira vez) -> direto para a tela principal, sem montar
        // a tela de preparação (inflar a lista e a animação custava mais que o resto da splash inteira)
        if (Tools.checkStorageRoot() && !needsStoragePermission() && items.none { it.task.isNeedUnpack() }) {
            Task.runTask { UnpackSingleFilesTask(this).run() }.execute()
            showBrandSplash()
            return
        }

        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(this@SplashActivity)
            adapter = installableAdapter
        }
        installableAdapter.progressListener = { done, total ->
            binding.installBlocks.progress = if (total == 0) 0f else done.toFloat() / total
            binding.installCount.text = "$done/$total"
        }
        binding.installCount.text = "0/${items.size}"

        binding.startButton.apply {
            // O AnimButton define o próprio fundo no init; aqui volta ao laranja dos botões principais
            setBackgroundResource(R.drawable.bg_button_accent)
            setOnClickListener {
                if (isStarted) return@setOnClickListener
                isStarted = true
                AllSettings.componentsInstallAccepted.put(true).save()
                binding.splashText.setText(R.string.splash_screen_installing)
                installableAdapter.startAllTasks()
            }
            isClickable = false
        }

        if (!Tools.checkStorageRoot()) {
            startActivity(Intent(this, MissingStorageActivity::class.java))
            finish()
            return
        }

        // Android 9 ou anterior: pede a permissão de armazenamento (garante criar arquivos e pastas), mas não obriga
        if (needsStoragePermission()) {
            TipDialog.Builder(this)
                .setTitle(R.string.generic_warning)
                .setMessage(InfoCenter.replaceName(this, R.string.permissions_write_external_storage))
                .setWarning()
                .setConfirmClickListener { requestStoragePermissions() }
                .setCancelClickListener { checkEnd() }
                .showDialog()
        } else {
            checkEnd()
        }
    }

    /** Splash curta de toda abertura: a logo e a barra de blocos enchendo, e então a tela principal. */
    private fun showBrandSplash() {
        val brand = ActivitySplashBrandBinding.inflate(layoutInflater)
        setContentView(brand.root)
        brand.splashVersion.text = "v" + com.matheustgp.brasillauncher.utils.ZHTools.getVersionName()
        brand.splashBlocks.fill(BRAND_SPLASH_MS)
        brand.root.postDelayed({ if (!isFinishing) navigateToMain() }, BRAND_SPLASH_MS + 150)
    }

    private fun requestStoragePermissions() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            STORAGE_PERMISSION_REQUEST_CODE
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_PERMISSION_REQUEST_CODE) {
            // Termina a checagem mesmo sem a permissão: o app não a exige
            checkEnd()
        }
    }


    private fun initItems() {
        // Inicializa as tarefas de instalação dos componentes.
        Components.entries.forEach { component ->
            val unpackComponentsTask = UnpackComponentsTask(this, component)
            if (!unpackComponentsTask.isCheckFailed()) {
                items.add(
                    InstallableItem(
                        component.displayName,
                        component.summary?.let { getString(it) },
                        unpackComponentsTask
                    )
                )
            }
        }

        // Descompacta os nativos do LWJGL apenas uma vez. Em segundo plano: na thread da tela, a cópia da primeira
        // abertura (ou depois de uma atualização) deixava a tela preta até o "não está respondendo" em celular lento, e
        // um erro de disco (memória cheia) derrubava o launcher em toda abertura, sem nunca chegar à tela principal.
        val lwjgl3Task = UnpackComponentsTask(this, Components.LWJGL3_3_3)
        if (!lwjgl3Task.isCheckFailed()) {
            TaskExecutors.getDefault().execute {
                try {
                    lwjgl3Task.unpackLwjglNatives()
                } catch (e: Throwable) {
                    Logging.e("SplashActivity", "LWJGL natives extraction failed", e)
                } finally {
                    nativesReady.countDown()
                }
            }
        } else {
            nativesReady.countDown()
        }

        // Inicializa as tarefas do Java.
        Jre.entries.forEach { jre ->
            val unpackJreTask = UnpackJreTask(this, jre)
            if (!unpackJreTask.isCheckFailed()) {
                items.add(
                    InstallableItem(
                        jre.jreName,
                        getString(jre.summary),
                        unpackJreTask
                    )
                )
            }
        }

        items.add(
            InstallableItem(
                "JNA",
                "A JNA oferece acesso a bibliotecas nativas compartilhadas",
                UnpackJnaTask(this)
            )
        )

        items.sort()
        installableAdapter = InstallableAdapter(items) {
            navigateToMain()
        }
    }


    private fun checkEnd() {
        installableAdapter.checkAllTask()
        Task.runTask {
            UnpackSingleFilesTask(this).run()
        }.execute()

        binding.startButton.isClickable = true

        // Já aceitou antes e só há atualização dos componentes (o Java ou o LWJGL mudaram com o app): instala sozinho
        if (AllSettings.componentsInstallAccepted.getValue() && items.any { !it.isFinished }) {
            binding.startButton.performClick()
        }
    }

    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !StoragePermissionsUtils.hasStoragePermissions(this)

    private fun navigateToMain() {
        // O jogo precisa dos nativos do LWJGL: só segue quando a extração (em segundo plano) terminou
        if (nativesReady.count > 0L) {
            // Thread própria: esperar dentro do pool poderia ocupar a vaga que a extração precisa
            Thread({
                nativesReady.await()
                TaskExecutors.runInUIThread { if (!isFinishing && !isDestroyed) navigateToMain() }
            }, "WaitLwjglNatives").start()
            return
        }
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val STORAGE_PERMISSION_REQUEST_CODE: Int = 100
        private const val BRAND_SPLASH_MS = 900L
    }
}