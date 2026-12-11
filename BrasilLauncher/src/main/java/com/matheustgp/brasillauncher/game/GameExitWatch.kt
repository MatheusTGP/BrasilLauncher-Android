package com.matheustgp.brasillauncher.game

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.ui.activity.ErrorActivity
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import java.util.Properties

/**
 * O jogo fechou sozinho, sem tela de erro?
 *
 * O processo `:game` pode morrer sem passar por nenhum código nosso: o Android o mata por falta de memória (o caso mais
 * comum em aparelhos de 3 a 4 GB, depois de um tempo longo de tela preta/branca carregando), o driver gráfico derruba o
 * processo (crash nativo fora da JVM) ou o sistema encerra o jogo por não responder (ANR). Nesses casos o usuário só via
 * o jogo sumir e voltar ao launcher.
 *
 * Como funciona: o processo do jogo grava um arquivo de sessão ao abrir e o apaga em toda saída que já é tratada (saída
 * normal, tela de erro, botão "Encerrar", tarefa removida). Se o launcher encontra o arquivo e o processo não existe
 * mais, o jogo morreu sem aviso: o motivo vem do [ApplicationExitInfo] (Android 11+) e a tela de erro é aberta com ele
 * e com o latestlog.txt.
 */
object GameExitWatch {
    private const val TAG = "GameExitWatch"
    private const val FILE_NAME = "game_session.properties"

    private fun sessionFile(): File? = runCatching { File(PathManager.DIR_FILE, FILE_NAME) }.getOrNull()

    /** Processo do jogo: começou uma partida. */
    @JvmStatic
    fun markStarted(versionName: String?, renderer: String?, ramMb: Int) {
        val file = sessionFile() ?: return
        runCatching {
            val props = Properties()
            props["pid"] = Process.myPid().toString()
            props["start"] = System.currentTimeMillis().toString()
            props["version"] = versionName.orEmpty()
            props["renderer"] = renderer.orEmpty()
            props["ram"] = ramMb.toString()
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.outputStream().use { props.store(it, null) }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { Logging.w(TAG, "Could not write the game session file: $it") }
    }

    /** Atualiza o renderizador da sessão (só é conhecido de vez quando o jogo vai abrir). */
    @JvmStatic
    fun updateRenderer(renderer: String?) {
        val props = read() ?: return
        if (props.getProperty("pid") != Process.myPid().toString()) return
        markStarted(props.getProperty("version"), renderer, props.getProperty("ram")?.toIntOrNull() ?: 0)
    }

    /**
     * Esta saída do jogo já foi tratada (ou é normal): o launcher não deve avisar nada. Só apaga a sessão deste
     * processo, para não apagar a de uma partida nova.
     */
    @JvmStatic
    fun markEnded() {
        runCatching {
            val file = sessionFile() ?: return
            if (!file.isFile) return
            val props = read() ?: run { file.delete(); return }
            if (props.getProperty("pid") == Process.myPid().toString()) file.delete()
        }
    }

    private fun read(): Properties? = runCatching {
        val file = sessionFile()?.takeIf { it.isFile } ?: return null
        Properties().apply { file.inputStream().use { load(it) } }
    }.getOrNull()

    /**
     * Launcher: a última partida morreu sem aviso? Se sim, abre a tela de erro com o motivo. Chamar no onResume
     * da tela principal (é para onde o usuário volta quando o jogo some).
     */
    @JvmStatic
    fun checkLastSession(activity: Activity) {
        val file = sessionFile()?.takeIf { it.isFile } ?: return
        val props = read()
        val pid = props?.getProperty("pid")?.toIntOrNull()
        if (props == null || pid == null) { file.delete(); return }
        if (isGameProcessAlive(activity, pid)) return
        file.delete()

        val start = props.getProperty("start")?.toLongOrNull() ?: 0L
        // Partida de antes de o celular reiniciar: o jogo morreu junto com o sistema, não há o que avisar
        if (start < System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()) return
        val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) describeWithExitInfo(activity, pid, start, props)
        else details(activity, activity.getString(R.string.bl_exit_unknown), props)
        if (reason == null) return
        Logging.w(TAG, "The game process ($pid) died without an error screen: $reason")
        ErrorActivity.showSilentExit(activity, reason)
    }

    private fun isGameProcessAlive(context: Context, pid: Int): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val running = runCatching { am.runningAppProcesses }.getOrNull() ?: return File("/proc/$pid").exists()
        return running.any { it.pid == pid && it.processName.endsWith(":game") }
    }

    /** Texto para o usuário, ou null quando a saída não precisa de aviso (o próprio usuário fechou, app atualizado...). */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun describeWithExitInfo(context: Context, pid: Int, start: Long, props: Properties): String? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        // Android 11+ guarda o motivo de toda morte de processo: sem registro não dá para afirmar nada
        // (histórico limpo por reinstalação, por exemplo)
        val info = runCatching {
            am.getHistoricalProcessExitReasons(context.packageName, pid, 5)
                .firstOrNull { it.pid == pid && it.processName.endsWith(":game") && it.timestamp >= start - 5_000 }
        }.getOrNull() ?: return null
        val ram = props.getProperty("ram")?.toIntOrNull() ?: 0
        val renderer = props.getProperty("renderer").orEmpty()
        val main = when (info.reason) {
            ApplicationExitInfo.REASON_EXIT_SELF -> if (info.status == 0) return null else context.getString(R.string.bl_exit_unknown)
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_DEPENDENCY_DIED,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> return null
            ApplicationExitInfo.REASON_LOW_MEMORY -> memoryText(context, ram)
            // SIGKILL sem passar pelo nosso código: em muitos aparelhos (MIUI, One UI...) é o matador de memória do
            // fabricante, que não se identifica como "pouca memória"
            ApplicationExitInfo.REASON_SIGNALED -> if (info.status == 9) memoryText(context, ram) + "\n\n" +
                    context.getString(R.string.bl_exit_signaled_hint) else context.getString(R.string.bl_exit_native, renderer)
            ApplicationExitInfo.REASON_CRASH_NATIVE -> context.getString(R.string.bl_exit_native, renderer)
            ApplicationExitInfo.REASON_ANR -> context.getString(R.string.bl_exit_anr, renderer)
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> context.getString(R.string.bl_exit_resources)
            else -> context.getString(R.string.bl_exit_unknown)
        }
        return details(context, main, props) + buildString {
            append("\nAndroid: reason=").append(info.reason).append(" status=").append(info.status)
            info.description?.takeIf { it.isNotBlank() }?.let { append(" (").append(it).append(')') }
            append(" pss=").append(info.pss / 1024).append("MB rss=").append(info.rss / 1024).append("MB")
        }
    }

    private fun details(context: Context, main: String, props: Properties): String {
        val ram = props.getProperty("ram")?.toIntOrNull() ?: 0
        val minutes = (System.currentTimeMillis() - (props.getProperty("start")?.toLongOrNull() ?: 0L)) / 60_000L
        return main + "\n\n" + context.getString(R.string.bl_exit_details, props.getProperty("version").orEmpty(),
            props.getProperty("renderer").orEmpty(), ram, minutes.toInt())
    }

    private fun memoryText(context: Context, ramMb: Int): String {
        val suggested = runCatching { net.kdt.pojavlaunch.LauncherPreferences.findBestRAMAllocation(context) }.getOrDefault(0)
        val deviceRam = runCatching { net.kdt.pojavlaunch.Tools.getTotalDeviceMemory(context) }.getOrDefault(0)
        return if (ramMb > suggested && suggested > 0) context.getString(R.string.bl_exit_low_memory_high, ramMb, deviceRam, suggested)
        else context.getString(R.string.bl_exit_low_memory, ramMb, deviceRam)
    }
}
