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

package com.matheustgp.brasillauncher.feature.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.BuildConfig
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.NetworkUtils
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.path.UrlManager
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Verificador de atualizações do launcher pelos Releases do GitHub.
 *
 * - Ao abrir o app ([checkOnStart]) consulta a API pública de releases no máximo a cada [CHECK_INTERVAL_MS], só em
 *   builds de release e com a opção ligada. Uma versão marcada como "ignorar" não é oferecida de novo nesse modo.
 * - Pelas configurações ([checkNow]) consulta na hora e avisa também quando já está tudo em dia.
 * - Compara a tag do release com o versionName instalado ([LauncherVersion]); pré-lançamentos só entram com a opção
 *   [AllSettings.acceptPreReleaseUpdates] ou quando a versão instalada já é um pré-lançamento.
 * - Baixa o APK da arquitetura em que o app está rodando (cai no universal se não houver), confere com o
 *   SHA256SUMS.txt do release quando existe e abre o instalador do Android.
 */
object LauncherUpdater {
    private const val TAG = "LauncherUpdater"
    private const val REPO = "MatheusTGP/BrasilLauncher-Android"
    private const val RELEASES_API = "https://api.github.com/repos/$REPO/releases?per_page=15"
    private const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    private const val MAX_NOTES_CHARS = 2500

    private val checking = AtomicBoolean(false)
    private val downloading = AtomicBoolean(false)

    /** APK baixado esperando a permissão de "instalar apps desconhecidos" (o usuário foi às configurações). */
    @Volatile
    private var pendingInstall: File? = null

    data class Release(
        val tag: String,
        val version: LauncherVersion,
        val title: String,
        val notes: String,
        val pageUrl: String,
        val preRelease: Boolean,
        val apkName: String?,
        val apkUrl: String?,
        val apkSize: Long,
        val sumsUrl: String?
    )

    private val currentVersion: LauncherVersion? get() = LauncherVersion.parse(BuildConfig.VERSION_NAME)

    /** Chamado ao abrir a tela principal. Silencioso: só aparece algo se houver versão nova. */
    @JvmStatic
    fun checkOnStart(activity: Activity) {
        // Build de teste (pacote .debug) nunca recebe a oferta: o APK de release é outro app
        if (BuildConfig.DEBUG) return
        if (!AllSettings.checkLauncherUpdates.getValue()) return
        val now = System.currentTimeMillis()
        if (now - AllSettings.updateCheck.getValue() in 0 until CHECK_INTERVAL_MS) return
        if (!NetworkUtils.isNetworkAvailable(activity)) return
        check(activity, manual = false)
    }

    /** Verificação pedida pelo usuário: ignora o intervalo e a versão ignorada, e sempre dá uma resposta. */
    @JvmStatic
    fun checkNow(activity: Activity) {
        Toast.makeText(activity, AppStrings.get(R.string.bl_update_verificando), Toast.LENGTH_SHORT).show()
        check(activity, manual = true)
    }

    /** Chamado no onResume da tela principal: termina uma instalação que esperava a permissão. */
    @JvmStatic
    fun onResume(activity: Activity) {
        val file = pendingInstall ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) return
        pendingInstall = null
        if (file.isFile) install(activity, file)
    }

    private fun check(activity: Activity, manual: Boolean) {
        if (!checking.compareAndSet(false, true)) return
        val ref = WeakReference(activity)
        TaskExecutors.getDefault().execute {
            val result = runCatching { findUpdate(manual) }
            checking.set(false)
            if (result.isSuccess) AllSettings.updateCheck.put(System.currentTimeMillis()).save()
            TaskExecutors.runInUIThread {
                val act = ref.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return@runInUIThread
                result.onSuccess { release ->
                    when {
                        release != null -> showUpdateDialog(act, release, manual)
                        manual -> Toast.makeText(act, AppStrings.get(R.string.bl_update_em_dia, BuildConfig.VERSION_NAME), Toast.LENGTH_LONG).show()
                    }
                }.onFailure { e ->
                    Logging.w(TAG, "Update check failed: $e")
                    if (manual) Toast.makeText(act, AppStrings.get(R.string.bl_update_falhou, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** A versão mais nova que serve para este aparelho, ou null se a instalada já é a mais recente. */
    private fun findUpdate(manual: Boolean): Release? {
        val current = currentVersion ?: return null
        val acceptPre = AllSettings.acceptPreReleaseUpdates.getValue() || current.isPreRelease
        val ignored = if (manual) "" else AllSettings.ignoreUpdate.getValue()
        return fetchReleases()
            .filter { !it.preRelease || acceptPre }
            .filter { it.version > current }
            .maxByOrNull { it.version }
            ?.takeIf { it.tag != ignored }
    }

    private fun fetchReleases(): List<Release> {
        val conn = UrlManager.createHttpConnection(URL(RELEASES_API))
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                // 403/429: limite de 60 consultas por hora por IP da API sem token
                throw IOException("GitHub HTTP $code")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val array = JSONArray(text)
            return (0 until array.length()).mapNotNull { parseRelease(array.getJSONObject(it)) }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(json: JSONObject): Release? {
        if (json.optBoolean("draft")) return null
        val tag = json.optString("tag_name")
        val version = LauncherVersion.parse(tag) ?: return null
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        val apk = pickApk(apks)
        val sums = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").equals("SHA256SUMS.txt", ignoreCase = true) }
        return Release(
            tag = tag,
            version = version,
            title = json.optString("name").ifBlank { tag },
            notes = cleanNotes(json.optString("body")),
            pageUrl = json.optString("html_url", "https://github.com/$REPO/releases"),
            preRelease = json.optBoolean("prerelease") || version.isPreRelease,
            apkName = apk?.optString("name"),
            apkUrl = apk?.optString("browser_download_url"),
            apkSize = apk?.optLong("size") ?: 0L,
            sumsUrl = sums?.optString("browser_download_url")
        )
    }

    /**
     * Escolhe o APK do ABI em que o processo está rodando (um app 32 bits num aparelho 64 bits continua 32 bits),
     * depois os outros ABIs suportados, e por fim o universal (nome sem sufixo de ABI).
     */
    private fun pickApk(apks: List<JSONObject>): JSONObject? {
        val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        for (abi in abis) {
            apks.firstOrNull { it.optString("name").endsWith("-$abi.apk", ignoreCase = true) }?.let { return it }
        }
        val known = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        return apks.firstOrNull { asset -> known.none { asset.optString("name").endsWith("-$it.apk", ignoreCase = true) } }
    }

    /** Deixa as notas do release (Markdown) legíveis como texto simples, inclusive tabelas e `código`. */
    private fun cleanNotes(body: String): String {
        val tableSeparator = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")
        val out = mutableListOf<String>()
        var previousWasTableRow = false
        for (raw in body.replace("\r\n", "\n").lines()) {
            var line = raw.trim()
            if (line.startsWith("|") && tableSeparator.matches(line)) {
                // A linha antes do separador é o cabeçalho da tabela: some junto
                if (previousWasTableRow) out.removeAt(out.size - 1)
                continue
            }
            val isTableRow = line.startsWith("|") && line.endsWith("|") && line.length > 1
            if (isTableRow) {
                val cells = line.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }
                line = "• " + cells.joinToString(" — ")
            } else {
                line = raw.trimEnd()
                line = line.replace(Regex("^#{1,6}\\s*"), "")
                line = line.replace(Regex("^\\s*[*-]\\s+"), "• ")
                // "by @fulano in https://github.com/.../pull/12" das notas automáticas
                line = line.replace(Regex("\\s+by @\\S+ in https?://\\S+"), "")
            }
            line = line.replace("**", "").replace("__", "").replace("`", "")
            line = line.replace(Regex("\\[([^]]+)]\\((https?://[^)]+)\\)"), "$1")
            out.add(line)
            previousWasTableRow = isTableRow
        }
        val text = out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        return if (text.length > MAX_NOTES_CHARS) text.take(MAX_NOTES_CHARS).trimEnd() + "…" else text
    }

    private fun showUpdateDialog(activity: Activity, release: Release, manual: Boolean) {
        val message = buildString {
            append(AppStrings.get(R.string.bl_update_mensagem, release.version.toString(), BuildConfig.VERSION_NAME))
            if (release.preRelease) append(" ").append(AppStrings.get(R.string.bl_update_pre_lancamento))
            if (BuildConfig.DEBUG) append("\n\n").append(AppStrings.get(R.string.bl_update_aviso_debug))
            if (release.notes.isNotBlank()) append("\n\n").append(release.notes)
        }
        var downloadChosen = false
        TipDialog.Builder(activity)
            .setTitle(AppStrings.get(R.string.bl_update_disponivel))
            .setMessage(message)
            .setCenterMessage(false)
            .setSelectable(true)
            .setConfirm(AppStrings.get(R.string.bl_update_baixar))
            .setCancel(AppStrings.get(R.string.bl_update_depois))
            // Na verificação automática dá para calar esta versão; na manual não faz sentido
            .setShowCheckBox(!manual)
            .setCheckBox(AppStrings.get(R.string.bl_update_ignorar_versao))
            .setCancelClickListener { /* fecha e pergunta de novo na próxima verificação */ }
            .setConfirmClickListener { _ ->
                downloadChosen = true
                startDownload(activity, release)
            }
            .buildDialog()
            .apply {
                // A caixa "ignorar" vale tanto para "Depois" quanto para fechar o diálogo
                if (!manual) {
                    setOnDismissListener { dialog ->
                        val box = (dialog as? TipDialog)?.findViewById<android.widget.CheckBox>(R.id.check_box)
                        if (!downloadChosen && box?.isChecked == true) AllSettings.ignoreUpdate.put(release.tag).save()
                    }
                }
            }
            .show()
    }

    private fun startDownload(activity: Activity, release: Release) {
        val url = release.apkUrl
        val name = release.apkName
        if (url.isNullOrBlank() || name.isNullOrBlank()) {
            Toast.makeText(activity, AppStrings.get(R.string.bl_update_sem_apk), Toast.LENGTH_LONG).show()
            ZHTools.openLink(activity, release.pageUrl)
            return
        }
        if (!downloading.compareAndSet(false, true)) return
        val app = activity.applicationContext
        val ref = WeakReference(activity)
        val dir = File(app.externalCacheDir ?: app.cacheDir, "launcher_update")
        val target = File(dir, name)
        val key = ProgressKeeper.uniqueKey(ProgressLayout.INSTALL_RESOURCE)
        TaskExecutors.getDefault().execute {
            val result = runCatching {
                // Restos de atualizações anteriores
                dir.listFiles()?.filter { it.name != target.name && !it.name.startsWith(target.name) }?.forEach { it.delete() }
                ProgressKeeper.submitProgress(key, 0, R.string.bl_update_baixando, release.version.toString())
                if (!target.isFile || (release.apkSize > 0 && target.length() != release.apkSize)) {
                    target.delete()
                    var lastPercent = -1
                    DownloadUtils.downloadFileMonitored(url, target, null) { curr, max ->
                        val total = if (max > 0) max else release.apkSize
                        val percent = if (total > 0) (curr * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != lastPercent) {
                            lastPercent = percent
                            ProgressKeeper.submitProgress(key, percent, R.string.bl_update_baixando, release.version.toString())
                        }
                    }
                }
                verifyChecksum(release, target)
                target
            }
            ProgressKeeper.submitProgress(key, -1, -1)
            downloading.set(false)
            TaskExecutors.runInUIThread {
                val act = ref.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                result.onSuccess { file ->
                    if (act != null) install(act, file) else pendingInstall = file
                }.onFailure { e ->
                    Logging.e(TAG, "Update download failed", e)
                    target.delete()
                    Toast.makeText(app, AppStrings.get(R.string.bl_update_download_falhou, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Confere o APK com a linha dele no SHA256SUMS.txt do release (gerado pelo workflow). Sem o arquivo, não confere. */
    private fun verifyChecksum(release: Release, file: File) {
        val sumsUrl = release.sumsUrl ?: return
        val expected = runCatching { DownloadUtils.downloadString(sumsUrl) }.getOrNull()
            ?.lines()
            ?.map { it.trim().split(Regex("\\s+"), limit = 2) }
            ?.firstOrNull { it.size == 2 && it[1].trimStart('*') == file.name }
            ?.get(0)?.lowercase()
            ?: return
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            file.delete()
            throw IOException(AppStrings.get(R.string.bl_update_soma_invalida))
        }
    }

    private fun install(activity: Activity, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            // Leva à tela "Instalar apps desconhecidos" deste app; o onResume continua a instalação na volta
            pendingInstall = file
            Toast.makeText(activity, AppStrings.get(R.string.bl_update_permitir_instalacao), Toast.LENGTH_LONG).show()
            runCatching {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                )
            }
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Logging.e(TAG, "No package installer", e)
            Toast.makeText(activity, AppStrings.get(R.string.bl_update_download_falhou, e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}
