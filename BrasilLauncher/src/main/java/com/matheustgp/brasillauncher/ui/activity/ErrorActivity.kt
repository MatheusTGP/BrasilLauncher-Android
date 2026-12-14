package com.matheustgp.brasillauncher.ui.activity

import com.matheustgp.brasillauncher.utils.AppStrings
import android.content.Context
import android.content.Intent
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.matheustgp.brasillauncher.modloader.OptiFineForgeLimits
import com.matheustgp.brasillauncher.crash.CrashAnalysis
import com.matheustgp.brasillauncher.crash.CrashAnalyzer
import com.matheustgp.brasillauncher.crash.CrashFixer
import com.matheustgp.brasillauncher.crash.CrashIssue
import com.matheustgp.brasillauncher.crash.JvmFatalReport
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.crash.ModDependencies
import com.matheustgp.brasillauncher.crash.ModJarInfo
import com.matheustgp.brasillauncher.crash.ModJarReader
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.modpack.JarModStack
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.InfoCenter
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ActivityErrorBinding
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Tools

// Atividade quando algum erro do lançador ser emitido
class ErrorActivity : BaseActivity() {
    private lateinit var binding: ActivityErrorBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityErrorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val extras = intent.extras
        extras ?: run {
            finish()
            return
        }

        binding.errorConfirm.setOnClickListener { finish() }
        binding.errorRestart.setOnClickListener { startActivity(Intent(this@ErrorActivity, SplashActivity::class.java)) }
        binding.shareLog.setOnClickListener { ZHTools.shareTextLogs(this) }
        binding.errorCopy.setOnClickListener {
            // Copia o erro completo (o texto que está na tela)
            StringUtils.copyText("error", binding.errorText.text.toString(), this)
            binding.errorCopy.text = AppStrings.get(R.string.bl_copiado_2)
        }

        if (extras.getBoolean(BUNDLE_IS_LAUNCHER_CRASH, false)) {
            showLauncherCrash(extras)
            return
        }
        if (extras.getBoolean(BUNDLE_IS_GAME_CRASH, false)) {
            // Se não for uma falha do aplicativo, essa página não permite capturas de tela
            if (!com.matheustgp.brasillauncher.BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            showGameCrash(extras)
            return
        }
        finish()
    }

    private fun showLauncherCrash(extras: Bundle) {
        val context = this
        val throwable = extras.getSerializable(BUNDLE_THROWABLE) as Throwable?
        val stackTrace = if (throwable != null) Tools.printToString(throwable) else "<null>"
        val strSavePath = extras.getString(BUNDLE_SAVE_PATH)
        val errorText = "$strSavePath :\r\n\r\n$stackTrace"

        binding.apply {
            this.errorTitle.text = InfoCenter.replaceName(context, R.string.error_fatal)
            this.errorText.text = errorText

            this.topView.setBackgroundColor(ContextCompat.getColor(context, R.color.background_menu_top_error))
            this.background.setBackgroundColor(ContextCompat.getColor(context, R.color.background_app_error))
        }
    }

    private fun showGameCrash(extras: Bundle) {
        val code = extras.getInt(BUNDLE_CODE, 0)
        val customMessage = extras.getString(BUNDLE_MESSAGE)
        if (code == 0 && customMessage == null) {
            finish()
            return
        }
        val errorText = if (extras.getBoolean(BUNDLE_IS_SIGNAL)) R.string.game_singnal_message else R.string.game_exit_message
        val isHang = extras.getBoolean(BUNDLE_IS_HANG)
        val context = this

        binding.apply {
            this.errorTitle.setText(R.string.generic_wrong_tip)
            this.errorText.apply {
                text = customMessage ?: if (isHang) getString(R.string.bl_crash_hang_message) else getString(errorText, code)
                textSize = 14f
            }
            this.errorTip.visibility = View.VISIBLE
            this.errorNoScreenshot.visibility = View.VISIBLE

            this.topView.setBackgroundColor(ContextCompat.getColor(context, R.color.background_menu_top))
            this.background.setBackgroundColor(ContextCompat.getColor(context, R.color.background_app))
        }
        appendGameLog(binding.errorText.text.toString(), extras.getBoolean(BUNDLE_IS_SIGNAL))
    }

    /** Lê o final do latestlog.txt (stacktrace completo do jogo/JVM) e o mostra abaixo da mensagem de saída. */
    private fun appendGameLog(header: String, isSignal: Boolean = false) {
        Thread {
            var analysis: CrashAnalysis? = null
            var fatal = FatalHints()
            val text = runCatching {
                val file = runCatching { PathManager.FILE_LATEST_LOG }.getOrNull()
                    ?.takeIf { it.isFile }
                    ?: File(PathManager.getExternalStorageRoot(this), PathManager.Names.LATEST_LOG)
                if (!file.isFile) return@runCatching null
                val full = file.readText()
                analysis = runCatching {
                    val first = CrashAnalyzer.analyze(full)
                    CrashAnalyzer.analyze(full, CrashFixer.modJarNames(first.gameDir))
                }.getOrNull()
                val lines = full.lines()
                val tail = if (lines.size > MAX_LOG_LINES) lines.takeLast(MAX_LOG_LINES) else lines
                buildString {
                    append(header).append("\n\n---- ").append(file.name).append(" ----\n")
                    if (lines.size > MAX_LOG_LINES) append("[...] (").append(lines.size - MAX_LOG_LINES).append(" lines omitted)\n")
                    append(tail.joinToString("\n"))
                    // Sinal fatal: a causa está no hs_err da JVM, não no latestlog (que para no meio do jogo)
                    if (isSignal) fatal = appendFatalReport(this)
                }
            }.onFailure { e -> Logging.e("ErrorActivity", "reading log failed", e) }.getOrNull() ?: return@Thread
            val fixes = ArrayList<Fix>()
            if (fatal.nativeOom) fixes += Fix(getString(R.string.bl_crash_native_oom), null) { }
            if (fatal.adrenoMultiDraw && !AllSettings.mgMultidrawSafe.getValue()) {
                val msg = getString(R.string.bl_crash_adreno_multidraw)
                fixes += Fix(msg, getString(R.string.bl_crash_btn_multidraw_safe)) { row ->
                    AllSettings.mgMultidrawSafe.put(true).save()
                    row.message.text = getString(R.string.bl_crash_multidraw_safe_done)
                    row.button.visibility = View.GONE
                }
            }
            if (fatal.lowMemoryMb >= 0) fixes += Fix(getString(R.string.bl_crash_low_memory, fatal.lowMemoryMb.toString()), null) { }
            fixes += analysis?.let { runCatching { buildFixes(it) }.onFailure { e -> Logging.e("ErrorActivity", "buildFixes failed", e) }.getOrNull() }.orEmpty()
            Logging.i("ErrorActivity", "crash analysis: " + analysis + ", fixes=" + fixes.size)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                binding.errorText.text = text
                if (fixes.isNotEmpty()) showFixes(fixes)
                binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }.start()
    }

    /**
     * Anexa a [out] o resumo do hs_err_pid*.log desta queda e o final do gc.log (heap antes do crash).
     * Devolve o que o hs_err indica (falta de memória nativa, driver Adreno no multidraw, aparelho sem RAM livre).
     */
    private fun appendFatalReport(out: StringBuilder): FatalHints {
        val since = System.currentTimeMillis() - FATAL_REPORT_WINDOW_MS
        var hints = FatalHints()
        runCatching {
            val report = JvmFatalReport.latest(PathManager.DIR_FILE, since) ?: return@runCatching
            val summary = JvmFatalReport.summary(report)
            val nativeOom = JvmFatalReport.isNativeOutOfMemory(summary)
            // Driver de vídeo quebrando com o aparelho quase sem RAM livre: costuma ser alocação do driver que falhou
            val available = if (nativeOom) -1L else JvmFatalReport.memAvailableMb(report)
            hints = FatalHints(
                nativeOom = nativeOom,
                adrenoMultiDraw = JvmFatalReport.isAdrenoMultiDrawCrash(summary),
                lowMemoryMb = if (available in 0 until LOW_MEMORY_MB && JvmFatalReport.isGpuDriverCrash(summary)) available else -1L
            )
            out.append("\n\n---- ").append(report.name).append(" ----\n").append(summary)
        }.onFailure { e -> Logging.e("ErrorActivity", "reading hs_err failed", e) }
        runCatching {
            JvmFatalReport.gcTail(File(PathManager.DIR_FILE, "gc.log"), since)?.let {
                out.append("\n\n---- gc.log ----\n").append(it)
            }
        }
        return hints
    }

    private data class FatalHints(val nativeOom: Boolean = false, val adrenoMultiDraw: Boolean = false, val lowMemoryMb: Long = -1L)

    /** Uma correção sugerida: o texto explicando e a ação do botão. */
    private class Fix(val message: String, val buttonText: String?, val action: (FixRow) -> Unit)

    private class FixRow(val message: TextView, val button: TextView)

    /** Roda fora da thread principal (lê jars e confere `mods/`). */
    private fun buildFixes(analysis: CrashAnalysis): List<Fix> {
        val gameDir = analysis.gameDir
        val fixes = ArrayList<Fix>()
        val offered = HashSet<String>()
        // Os jars de mods/ (ids, versão, OptiFine): para os duplicados e para os erros de mixin
        val modJars = gameDir?.let { runCatching { ModJarReader.readDir(CrashFixer.modsDir(it)) }.getOrNull() }.orEmpty()
        // O mesmo mod em mais de um arquivo: vem primeiro, porque sozinho já derruba o jogo
        if (gameDir != null) {
            for (dup in ModJarReader.duplicates(modJars)) {
                val older = dup.older.map { it.fileName }
                val msg = getString(R.string.bl_crash_duplicate_mod, dup.label, dup.newest.fileName, older.joinToString(", "))
                fixes += Fix(msg, getString(R.string.bl_crash_btn_disable_n, older.size.toString())) { row ->
                    toggleManyDisabled(gameDir, older, row, msg, disable = true)
                }
                older.forEach { offered += "disable:$it" }
            }
        }
        val optiFine = modJars.firstOrNull { it.isOptiFine }
        for (issue in analysis.issues) {
            if (issue is CrashIssue.MissingClass) {
                val msg = issue.culprit?.let { getString(R.string.bl_crash_missing_class, it, issue.className) }
                    ?: getString(R.string.bl_crash_missing_class_simple, issue.className)
                // Tenta achar no Modrinth o mod/módulo dono da classe (pelo pacote) para oferecer o download
                val found = if (gameDir == null) null else runCatching {
                    CrashFixer.findModForClass(issue.className, analysis.minecraftVersion, analysis.loader)
                }.getOrNull()
                if (found == null || gameDir == null) {
                    fixes += Fix(msg, null) { }
                } else {
                    val (project, file) = found
                    // Várias classes do mesmo módulo: uma explicação e um botão bastam; e se já está instalado, não é ele
                    if (!offered.add(project.id) || CrashFixer.hasFile(gameDir, file.fileName)) continue
                    fixes += Fix(msg, getString(R.string.bl_crash_btn_download, project.title)) { row ->
                        downloadFile(gameDir, file, project.title, row)
                    }
                }
                continue
            }
            if (issue is CrashIssue.ModInitFailed) {
                val msg = getString(R.string.bl_crash_mod_init_failed, issue.modClass, issue.reason)
                val file = gameDir?.let { runCatching { CrashFixer.findFileWithClass(it, issue.modClass) }.getOrNull() }
                val instanceDir = analysis.versionName?.let { runCatching { VersionsManager.getVersionPath(it) }.getOrNull() }
                val jarLayer = if (file == null) instanceDir?.let { runCatching { JarModStack.layerWithClass(it, issue.modClass) }.getOrNull() } else null
                if (gameDir != null && file != null) {
                    fixes += disableFix(gameDir, file, msg)
                } else if (instanceDir != null && jarLayer != null) {
                    // Mod embutido no jar da instância (importada do MultiMC): desativa a camada e os plugins que dependem dela
                    val dependents = runCatching { JarModStack.dependentsOf(instanceDir, jarLayer) }.getOrDefault(emptyList())
                    val files = (listOf(jarLayer) + dependents).map { it.file }.toSet()
                    val label = jarLayer.label + if (dependents.isNotEmpty()) " (+${dependents.size})" else ""
                    val versionName = analysis.versionName!!
                    fixes += Fix(msg, getString(R.string.bl_crash_btn_disable_jarmod, label)) { row ->
                        toggleJarMods(instanceDir, versionName, files, label, row, msg, disable = true)
                    }
                } else {
                    // Dentro do jar principal da instância (jar mod) e sem como desativar: só dá para explicar
                    fixes += Fix(msg + " " + getString(R.string.bl_crash_mod_init_jarmod), null) { }
                }
                continue
            }
            if (gameDir == null) continue
            when (issue) {
                is CrashIssue.MissingDependency -> {
                    if (CrashFixer.isInstalled(gameDir, issue.depId)) continue
                    val msg = issue.requestedBy?.let { getString(R.string.bl_crash_missing_dep, it, issue.depId) }
                        ?: getString(R.string.bl_crash_missing_dep_simple, issue.depId)
                    fixes += Fix(msg, getString(R.string.bl_crash_btn_download, issue.depId)) { row ->
                        downloadDependency(gameDir, analysis, issue.depId, row)
                    }
                    // Alternativa: a dependência pode não funcionar no Android (biblioteca nativa); então desativa quem pede
                    val requester = issue.requestedBy
                    val requesterJar = requester?.let { CrashFixer.findJarByModId(gameDir, it) }
                    if (requester != null && requesterJar != null) {
                        fixes += disableFix(gameDir, requesterJar, getString(R.string.bl_crash_or_disable_requester, requester))
                    }
                }
                is CrashIssue.NativeMod -> {
                    logNativeLibrary(issue.jarName, issue.library)
                    fixes += disableWithDependentsFix(gameDir, issue.jarName, nativeMessage(issue.jarName, issue.library))
                }
                is CrashIssue.NativeModIds -> {
                    // A pilha só trouxe ids de módulo: o primeiro que for um arquivo de mods/ é o culpado
                    val jar = issue.modIds.firstNotNullOfOrNull { CrashFixer.findJarByModId(gameDir, it) } ?: continue
                    logNativeLibrary(jar, issue.library)
                    if (offered.add("native:$jar")) fixes += disableWithDependentsFix(gameDir, jar, nativeMessage(jar, issue.library))
                }
                is CrashIssue.NeedsNewerJava -> {
                    val name = issue.modId ?: issue.jarName ?: "?"
                    val message = getString(R.string.bl_crash_needs_java, name, issue.requiredMajor.toString())
                    val versionName = analysis.versionName
                    val runtime = CrashFixer.findRuntime(issue.requiredMajor)
                    val jar = issue.jarName ?: issue.modId?.let { CrashFixer.findJarByModId(gameDir, it) }
                    val canSwitch = versionName != null && runtime != null
                    if (canSwitch) {
                        fixes += Fix(message, getString(R.string.bl_crash_btn_use_java, runtime!!.javaVersion.toString())) { row ->
                            useJava(versionName!!, runtime, row, message)
                        }
                    }
                    if (jar != null) {
                        val disableMessage = if (canSwitch) getString(R.string.bl_crash_or_disable_mod, name)
                        else message + " " + getString(R.string.bl_crash_no_java, issue.requiredMajor.toString())
                        fixes += disableFix(gameDir, jar, disableMessage)
                    }
                }
                is CrashIssue.MixinFailed -> {
                    val jar = CrashFixer.findJarByModId(gameDir, issue.modId) ?: continue
                    if (!offered.add("disable:$jar")) continue
                    fixes += disableFix(gameDir, jar, getString(R.string.bl_crash_mixin_failed, issue.modId))
                }
                is CrashIssue.MixinConfigFailed -> mixinConfigFixes(gameDir, issue, modJars, optiFine, offered, fixes)
                is CrashIssue.MinecraftMemberMissing -> memberMissingFixes(gameDir, analysis, issue, optiFine, offered, fixes)
                is CrashIssue.ModFailed -> {
                    val jar = CrashFixer.findJarByModId(gameDir, issue.modId) ?: continue
                    fixes += disableFix(gameDir, jar, getString(R.string.bl_crash_mod_failed, issue.modId))
                }
                is CrashIssue.MissingClass, is CrashIssue.ModInitFailed -> Unit // já tratados acima
            }
        }
        return fixes
    }

    /**
     * Mixin do Forge/NeoForge que não se aplicou: diz qual mod é (pelo jar que traz o config) e onde falhou. Com o OptiFine
     * na pasta e o alvo sendo uma classe do Minecraft, a causa quase certa é o OptiFine, que reescreve essas classes.
     */
    private fun mixinConfigFixes(
        gameDir: String,
        issue: CrashIssue.MixinConfigFailed,
        modJars: List<ModJarInfo>,
        optiFine: ModJarInfo?,
        offered: MutableSet<String>,
        fixes: MutableList<Fix>
    ) {
        // Com duplicados, o config está nos dois jars: o que conta é o que vai ficar (o mais novo, ainda não oferecido)
        val candidates = runCatching { ModJarReader.findJarsWithMixinConfig(CrashFixer.modsDir(gameDir), issue.config) }.getOrDefault(emptyList())
        val jarFile = candidates.firstOrNull { "disable:${it.name}" !in offered } ?: candidates.firstOrNull()
        val mod = jarFile?.let { f -> modJars.firstOrNull { it.fileName == f.name } }
        val modLabel = mod?.label ?: issue.config.removeSuffix(".json").removeSuffix(".mixins").substringBefore('.')
        val target = issue.target?.substringAfterLast('.') ?: issue.mixin?.substringAfterLast('.') ?: issue.config
        val where = if (issue.member != null) "$target (${issue.member})" else target
        val targetsMinecraft = issue.target == null || issue.target.startsWith("net.minecraft.") || issue.target.startsWith("com.mojang.")
        val optiFineIsCulprit = optiFine != null && targetsMinecraft && mod?.isOptiFine != true
        if (!offered.add("mixin:${issue.config}")) return
        val modOffered = jarFile == null || "disable:${jarFile.name}" in offered
        jarFile?.let { offered += "disable:${it.name}" }

        if (optiFineIsCulprit) {
            val msg = if (jarFile == null) getString(R.string.bl_crash_mixin_optifine_nojar, issue.config, where)
            else getString(R.string.bl_crash_mixin_optifine, modLabel, jarFile.name, where)
            // Primeiro tirar o OptiFine (o mod é o que o jogador quer); depois, a alternativa de tirar o mod
            if (offered.add("disable:${optiFine!!.fileName}")) {
                fixes += Fix(msg, getString(R.string.bl_crash_btn_disable_optifine)) { row ->
                    toggleDisabled(gameDir, optiFine.fileName, row, msg, disable = true)
                }
                if (!modOffered) fixes += disableWithDependentsFix(gameDir, jarFile!!.name, getString(R.string.bl_crash_or_disable_mod, modLabel))
            } else if (!modOffered) {
                fixes += disableWithDependentsFix(gameDir, jarFile!!.name, msg)
            } else {
                fixes += Fix(msg, null) { }
            }
            return
        }
        when {
            jarFile == null -> fixes += Fix(getString(R.string.bl_crash_mixin_config_nojar, issue.config, where), null) { }
            modOffered -> fixes += Fix(getString(R.string.bl_crash_mixin_config, modLabel, jarFile.name, where), null) { }
            else -> fixes += disableWithDependentsFix(gameDir, jarFile.name, getString(R.string.bl_crash_mixin_config, modLabel, jarFile.name, where))
        }
    }

    /**
     * `NoSuchMethodError`/`NoSuchFieldError` numa classe do Minecraft com o OptiFine na pasta: o OptiFine troca a classe
     * pela versão dele, mais antiga que a do Forge. Se é um par conhecido (tabela [OptiFineForgeLimits]), diz até qual
     * Forge ele funciona. Sem OptiFine, não há o que oferecer (é um mod feito para outra versão do jogo/loader).
     */
    private fun memberMissingFixes(
        gameDir: String,
        analysis: CrashAnalysis,
        issue: CrashIssue.MinecraftMemberMissing,
        optiFine: ModJarInfo?,
        offered: MutableSet<String>,
        fixes: MutableList<Fix>
    ) {
        if (optiFine == null || !offered.add("disable:${optiFine.fileName}")) return
        val member = (issue.owner?.substringAfterLast('.')?.plus(".") ?: "") + issue.member
        val ofName = OptiFineForgeLimits.edition(optiFine.fileName)?.let { "OptiFine $it" } ?: optiFine.fileName
        val isForge = analysis.loader?.equals("Forge", ignoreCase = true) == true
        val limit = if (isForge) OptiFineForgeLimits.limitFor(analysis.minecraftVersion, optiFine.fileName, analysis.loaderVersion) else null
        val msg = if (limit != null) {
            getString(R.string.bl_crash_forge_novo_para_optifine, analysis.loaderVersion, ofName, member, limit.lastGoodForge)
        } else {
            getString(R.string.bl_crash_optifine_metodo_ausente, member, ofName)
        }
        fixes += Fix(msg, getString(R.string.bl_crash_btn_disable_optifine)) { row ->
            toggleDisabled(gameDir, optiFine.fileName, row, msg, disable = true)
        }
    }

    /** Mensagem de mod com nativa: com o nome da biblioteca quando o log traz. */
    private fun nativeMessage(jar: String, library: String?): String =
        if (library != null) getString(R.string.bl_crash_native_mod_lib, jar, library)
        else getString(R.string.bl_crash_native_mod, jar)

    /**
     * Registra no log do launcher qual biblioteca nativa faltou e para qual mod. É o dado para decidir quais bibliotecas
     * valem uma substituição por versão Android (ou um stub), em vez de montar uma lista no escuro.
     */
    private fun logNativeLibrary(jar: String, library: String?) {
        com.matheustgp.brasillauncher.utils.Logging.i("CrashNative", "Biblioteca nativa faltando: ${library ?: "(nome desconhecido)"} (mod $jar)")
    }

    /** Desativa [jar] e os mods de mods/ que dependem dele (senão o jogo falharia de novo por dependência ausente). */
    private fun disableWithDependentsFix(gameDir: String, jar: String, message: String): Fix {
        val deps = runCatching { ModDependencies.dependentsInDir(CrashFixer.modsDir(gameDir), jar) }.getOrDefault(emptyList())
        if (deps.isEmpty()) return disableFix(gameDir, jar, message)
        val all = listOf(jar) + deps
        val full = message + " " + getString(R.string.bl_crash_also_disables, deps.joinToString(", "))
        return Fix(full, getString(R.string.bl_crash_btn_disable_n, all.size.toString())) { row -> toggleManyDisabled(gameDir, all, row, full, disable = true) }
    }

    private fun toggleManyDisabled(gameDir: String, jars: List<String>, row: FixRow, original: String, disable: Boolean) {
        val ok = jars.map { if (disable) CrashFixer.disable(gameDir, it) else CrashFixer.enable(gameDir, it) }
        if (ok.none { it }) return
        if (disable) {
            row.message.text = getString(R.string.bl_crash_disabled, jars.joinToString(", "))
            row.button.text = getString(R.string.bl_crash_btn_undo)
            row.button.setOnClickListener { toggleManyDisabled(gameDir, jars, row, original, disable = false) }
        } else {
            row.message.text = original
            row.button.text = getString(R.string.bl_crash_btn_disable_n, jars.size.toString())
            row.button.setOnClickListener { toggleManyDisabled(gameDir, jars, row, original, disable = true) }
        }
    }

    private fun disableFix(gameDir: String, jar: String, message: String) =
        Fix(message, getString(R.string.bl_crash_btn_disable)) { row -> toggleDisabled(gameDir, jar, row, message, disable = true) }

    private fun toggleDisabled(gameDir: String, jar: String, row: FixRow, original: String, disable: Boolean) {
        val ok = if (disable) CrashFixer.disable(gameDir, jar) else CrashFixer.enable(gameDir, jar)
        if (!ok) return
        if (disable) {
            row.message.text = getString(R.string.bl_crash_disabled, jar)
            row.button.text = getString(R.string.bl_crash_btn_undo)
            row.button.setOnClickListener { toggleDisabled(gameDir, jar, row, original, disable = false) }
        } else {
            row.message.text = original
            row.button.text = getString(R.string.bl_crash_btn_disable)
            row.button.setOnClickListener { toggleDisabled(gameDir, jar, row, original, disable = true) }
        }
    }

    /** Liga/desliga jar mods embutidos no jar da instância e refaz o jar (leva alguns segundos). */
    private fun toggleJarMods(instanceDir: File, versionName: String, files: Set<String>, label: String, row: FixRow, original: String, disable: Boolean) {
        row.button.isEnabled = false
        row.message.text = getString(R.string.bl_jarmod_rebuilding)
        Thread {
            val result = runCatching { JarModStack.setEnabled(instanceDir, versionName, files, enabled = !disable) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                row.button.isEnabled = true
                if (result.isFailure) {
                    row.message.text = result.exceptionOrNull()?.message ?: "?"
                    return@runOnUiThread
                }
                if (disable) {
                    row.message.text = getString(R.string.bl_crash_jarmod_disabled, label)
                    row.button.text = getString(R.string.bl_crash_btn_undo)
                    row.button.setOnClickListener { toggleJarMods(instanceDir, versionName, files, label, row, original, disable = false) }
                } else {
                    row.message.text = original
                    row.button.text = getString(R.string.bl_crash_btn_disable_jarmod, label)
                    row.button.setOnClickListener { toggleJarMods(instanceDir, versionName, files, label, row, original, disable = true) }
                }
            }
        }.start()
    }

    /** Troca o Java da instância para [runtime]; "Desfazer" volta ao que estava antes. */
    private fun useJava(versionName: String, runtime: net.kdt.pojavlaunch.multirt.Runtime, row: FixRow, original: String) {
        val previous = runCatching { CrashFixer.getInstanceJavaDir(versionName) }.getOrDefault("")
        val ok = runCatching { CrashFixer.setInstanceJava(versionName, runtime.name) }.isSuccess
        if (!ok) return
        row.message.text = getString(R.string.bl_crash_java_set, runtime.javaVersion.toString())
        row.button.text = getString(R.string.bl_crash_btn_undo)
        row.button.setOnClickListener {
            runCatching {
                val prevName = previous.removePrefix(net.kdt.pojavlaunch.Tools.LAUNCHERPROFILES_RTPREFIX).ifEmpty { null }
                CrashFixer.setInstanceJava(versionName, prevName)
            }
            row.message.text = original
            row.button.text = getString(R.string.bl_crash_btn_use_java, runtime.javaVersion.toString())
            row.button.setOnClickListener { useJava(versionName, runtime, row, original) }
        }
    }

    /** Baixa um arquivo já escolhido (o mod que tem a classe ausente). */
    private fun downloadFile(gameDir: String, file: com.matheustgp.brasillauncher.mods.ModFile, title: String, row: FixRow) {
        row.button.isEnabled = false
        row.message.text = getString(R.string.bl_crash_downloading, title)
        Thread {
            val result = runCatching { CrashFixer.downloadFile(gameDir, file) { } }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.isFailure) {
                    row.message.text = getString(R.string.bl_crash_download_failed, title, result.exceptionOrNull()?.message ?: "")
                    row.button.isEnabled = true
                } else {
                    row.message.text = getString(R.string.bl_crash_downloaded, result.getOrNull())
                    row.button.visibility = View.GONE
                }
            }
        }.start()
    }

    private fun downloadDependency(gameDir: String, analysis: CrashAnalysis, depId: String, row: FixRow) {
        row.button.isEnabled = false
        row.message.text = getString(R.string.bl_crash_downloading, depId)
        Thread {
            val result = runCatching {
                CrashFixer.downloadDependency(gameDir, depId, analysis.minecraftVersion, analysis.loader) { }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val name = result.getOrNull()
                when {
                    result.isFailure -> {
                        row.message.text = getString(R.string.bl_crash_download_failed, depId, result.exceptionOrNull()?.message ?: "")
                        row.button.isEnabled = true
                    }
                    name == null -> {
                        row.message.text = getString(R.string.bl_crash_dep_not_found, depId)
                        row.button.visibility = View.GONE
                    }
                    else -> {
                        row.message.text = getString(R.string.bl_crash_downloaded, name)
                        row.button.visibility = View.GONE
                    }
                }
            }
        }.start()
    }

    private fun showFixes(fixes: List<Fix>) {
        val container = binding.crashFixes
        container.removeAllViews()
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val textColor = ContextCompat.getColor(this, R.color.black_or_white)
        container.addView(TextView(this).apply {
            text = getString(R.string.bl_crash_fixes_title)
            setTextColor(textColor)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        })
        for (fix in fixes) {
            val message = TextView(this).apply {
                text = fix.message
                setTextColor(textColor)
                textSize = 14f
                setPadding(0, px(8), 0, px(4))
            }
            val button = TextView(this).apply {
                text = fix.buttonText.orEmpty()
                if (fix.buttonText == null) visibility = View.GONE
                setBackgroundResource(R.drawable.bg_button_accent)
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                textSize = 13f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(px(16), px(8), px(16), px(8))
            }
            val row = FixRow(message, button)
            button.setOnClickListener { fix.action(row) }
            container.addView(message)
            container.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        container.visibility = View.VISIBLE
    }

    companion object {
        private const val MAX_LOG_LINES = 2500
        /** Só vale o hs_err/gc.log escritos há pouco (a tela abre logo depois da queda). */
        private const val FATAL_REPORT_WINDOW_MS = 10 * 60 * 1000L
        /** Abaixo disso de RAM livre no aparelho, um crash no driver de vídeo provavelmente veio de falta de memória. */
        private const val LOW_MEMORY_MB = 600L
        private const val BUNDLE_IS_LAUNCHER_CRASH = "is_launcher_crash"
        private const val BUNDLE_IS_GAME_CRASH = "is_game_crash"
        private const val BUNDLE_IS_SIGNAL = "is_signal"
        private const val BUNDLE_IS_HANG = "is_hang"
        private const val BUNDLE_CODE = "code"
        private const val BUNDLE_THROWABLE = "throwable"
        private const val BUNDLE_SAVE_PATH = "save_path"
        private const val BUNDLE_MESSAGE = "message"

        /**
         * O jogo morreu sem passar por nenhuma tela de erro (o Android o encerrou por falta de memória, o driver gráfico
         * derrubou o processo...). Chamado pelo launcher com o motivo já explicado em [message]; o log do jogo vem junto.
         */
        @JvmStatic
        fun showSilentExit(ctx: Context, message: String) {
            val intent = Intent(ctx, ErrorActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra(BUNDLE_CODE, 0)
            intent.putExtra(BUNDLE_MESSAGE, message)
            intent.putExtra(BUNDLE_IS_LAUNCHER_CRASH, false)
            intent.putExtra(BUNDLE_IS_SIGNAL, false)
            intent.putExtra(BUNDLE_IS_GAME_CRASH, true)
            ctx.startActivity(intent)
        }

        @JvmStatic
        fun showLauncherCrash(ctx: Context, savePath: String?, th: Throwable?) {
            com.matheustgp.brasillauncher.game.GameExitWatch.markEnded()
            val intent = Intent(ctx, ErrorActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra(BUNDLE_THROWABLE, th)
            intent.putExtra(BUNDLE_SAVE_PATH, savePath)
            intent.putExtra(BUNDLE_IS_LAUNCHER_CRASH, true)
            ctx.startActivity(intent)
        }

        private const val SIGABRT = 6

        /**
         * O processo `:gui_installer` roda os instaladores de mod loader (Forge, OptiFine...) numa janela Swing/AWT.
         * Ao terminar, a JVM às vezes encerra com SIGABRT durante o desligamento, DEPOIS de o instalador já ter
         * concluído; o resultado real da instalação aparece na própria tela do instalador. Por isso esse sinal,
         * nesse processo, não deve virar uma tela de "o jogo foi abortado".
         */
        private fun isInstallerShutdownAbort(code: Int, isSignal: Boolean): Boolean {
            if (!isSignal || code != SIGABRT) return false
            val processName = runCatching { File("/proc/self/cmdline").readText().trim { it == Char(0) } }.getOrDefault("")
            return processName.endsWith(":gui_installer")
        }

        /**
         * O jogo não fechou, mas a thread principal do Minecraft morreu com uma exceção durante o carregamento
         * (ex.: mod antigo com classe ausente) e ele ficou parado na tela de carregamento da Mojang.
         * Abre a tela de erro com a causa provável (lida do latestlog.txt).
         */
        @JvmStatic
        fun showGameHang(ctx: Context) {
            com.matheustgp.brasillauncher.game.GameExitWatch.markEnded()
            val intent = Intent(ctx, ErrorActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra(BUNDLE_CODE, 1)
            intent.putExtra(BUNDLE_IS_LAUNCHER_CRASH, false)
            intent.putExtra(BUNDLE_IS_SIGNAL, false)
            intent.putExtra(BUNDLE_IS_HANG, true)
            intent.putExtra(BUNDLE_IS_GAME_CRASH, true)
            ctx.startActivity(intent)
        }

        @JvmStatic
        fun showExitMessage(
            ctx: Context,
            code: Int,
            isSignal: Boolean
        ) {
            com.matheustgp.brasillauncher.game.GameExitWatch.markEnded()
            if (isInstallerShutdownAbort(code, isSignal)) {
                Logging.i("ErrorActivity", "Ignoring SIGABRT while the mod loader installer was shutting down")
                return
            }
            val intent = Intent(ctx, ErrorActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra(BUNDLE_CODE, code)
            intent.putExtra(BUNDLE_IS_LAUNCHER_CRASH, false)
            intent.putExtra(BUNDLE_IS_SIGNAL, isSignal)
            intent.putExtra(BUNDLE_IS_GAME_CRASH, true)
            ctx.startActivity(intent)
        }
    }
}
