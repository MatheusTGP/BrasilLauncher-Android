package com.matheustgp.brasillauncher.launch

import com.matheustgp.brasillauncher.skins.LocalSkinServer
import com.matheustgp.brasillauncher.skins.OfflineSkin
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import android.app.Activity
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kdt.ProgressLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountType
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.setting.AllStaticSettings
import com.matheustgp.brasillauncher.support.touch_controller.ControllerProxy
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.LifecycleAwareTipDialog
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.NetworkUtils
import com.matheustgp.brasillauncher.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.JMinecraftVersionList
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.authenticator.microsoft.PresentedException
import net.kdt.pojavlaunch.lifecycle.ContextAwareDoneListener
import net.kdt.pojavlaunch.multirt.MultiRTUtils
import net.kdt.pojavlaunch.FFmpegPlugin
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.services.GameService
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader
import net.kdt.pojavlaunch.tasks.MinecraftDownloader
import net.kdt.pojavlaunch.utils.JREUtils
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus

class LaunchGame {
    companion object {
        /**
         * O que roda antes de abrir o jogo:
         * - faz o login (e já atualiza os dados da conta);
         * - copia o options.txt para a pasta do jogo.
         */
        @JvmStatic
        fun preLaunch(context: Context, version: Version) {
            // Driver Vulkan do sistema antigo demais para o Zink/26.x: avisa antes (e oferece o Turnip nos Adreno)
            com.matheustgp.brasillauncher.game.VulkanDriverCheck.checkBeforeLaunch(context, version) {
                preLaunchChecked(context, version)
            }
        }

        private fun preLaunchChecked(context: Context, version: Version) {
            val networkAvailable = NetworkUtils.isNetworkAvailable(context)

            fun launch(setOfflineAccount: Boolean = false) {
                version.offlineAccountLogin = setOfflineAccount

                val versionName = version.getVersionName()
                val mcVersion = AsyncMinecraftDownloader.getListedVersion(versionName)
                val listener = ContextAwareDoneListener(context, version)
                // Sem internet: pula os downloads e abre direto
                if (!networkAvailable) {
                    listener.onDownloadDone()
                } else {
                    MinecraftDownloader().start(mcVersion, versionName, listener)
                }
            }

            fun setGameProgress(pull: Boolean) {
                if (pull) {
                    ProgressKeeper.submitProgress(ProgressLayout.CHECKING_MODS, 0, R.string.mod_check_progress_message, 0, 0, 0)
                    ProgressKeeper.submitProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_downloading_game_files, 0, 0, 0)
                } else {
                    ProgressLayout.clearProgress(ProgressLayout.DOWNLOAD_MINECRAFT)
                    ProgressLayout.clearProgress(ProgressLayout.CHECKING_MODS)
                }
            }

            if (!networkAvailable) {
                // Sem internet não dá para fazer login, mas o jogo abre mesmo assim (com uma conta offline temporária de mesmo nome)
                Toast.makeText(context, context.getString(R.string.account_login_no_network), Toast.LENGTH_SHORT).show()
                launch(true)
                return
            }

            if (AccountUtils.canSkipLoginAtLaunch(AccountsManager.currentAccount)) {
                launch()
                return
            }

            AccountsManager.performLogin(
                context, AccountsManager.currentAccount!!,
                { _ ->
                    EventBus.getDefault().post(AccountUpdateEvent())
                    TaskExecutors.runInUIThread {
                        Toast.makeText(context, context.getString(R.string.account_login_done), Toast.LENGTH_SHORT).show()
                    }
                    launch()
                },
                { exception ->
                    val errorMessage = if (exception is PresentedException) exception.toString(context)
                    else exception.message

                    TaskExecutors.runInUIThread {
                        TipDialog.Builder(context)
                            .setTitle(R.string.generic_error)
                            .setMessage("${context.getString(R.string.account_login_skip)}\r\n$errorMessage")
                            .setWarning()
                            .setConfirmClickListener { launch(true) }
                            .setCenterMessage(false)
                            .showDialog()
                    }

                    setGameProgress(false)
                }
            )
            setGameProgress(true)
        }

        @Throws(Throwable::class)
        @JvmStatic
        fun runGame(activity: AppCompatActivity, minecraftVersion: Version, version: JMinecraftVersionList.Version) {
            // (a instância pode ter renderizador próprio e o "Auto" depende da versão do Minecraft)
            Renderers.setCurrentRendererFor(activity, minecraftVersion)
            com.matheustgp.brasillauncher.game.GameExitWatch.updateRenderer(Renderers.getCurrentRenderer().getRendererName())

            var account = AccountsManager.currentAccount
                ?: throw IllegalStateException(com.matheustgp.brasillauncher.utils.AppStrings.get(R.string.bl_adicione_uma_conta_antes_de_jogar))
            // Skin PNG da conta offline (a conta é recriada abaixo; a skin é procurada pela conta original)
            val skinFile = File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png").takeIf {
                it.isFile && account.accountType != AccountType.MICROSOFT.type && !AccountUtils.isOtherLoginAccount(account)
            }
            // Capa da conta offline (<uuid>.cape.png), entregue junto com a skin pelo servidor local
            val capeFile = File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".cape.png").takeIf {
                it.isFile && account.accountType != AccountType.MICROSOFT.type && !AccountUtils.isOtherLoginAccount(account)
            }
            // Modelo da skin (braços finos/clássicos) quando a galeria ou a busca sabem; null = detectar pela imagem
            val skinSlim = skinFile?.let { OfflineSkin.savedModel(account.uniqueUUID) }
            if (minecraftVersion.offlineAccountLogin) {
                account = MinecraftAccount().apply {
                    this.username = account.username
                    this.accountType = AccountType.LOCAL.type
                }
            }

            ProgressKeeper.submitProgress(ProgressLayout.CHECKING_MODS, 0, R.string.mod_check_progress_message, 0, 0, 0)
            ProgressKeeper.submitProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_downloading_game_files, 0, 0, 0)
            
            val customArgs = minecraftVersion.getJavaArgs().takeIf { it.isNotBlank() } ?: ""
            val javaRuntime = getRuntime(activity, minecraftVersion, version.javaVersion?.majorVersion ?: 8)

            printLauncherInfo(
                minecraftVersion,
                customArgs.takeIf { it.isNotBlank() } ?: "NONE",
                javaRuntime,
                account
            )

            minecraftVersion.modCheckResult?.let { modCheckResult ->
                if (modCheckResult.hasTouchController) {
                    Logger.appendToLog("Mod Perception: TouchController Mod found, attempting to automatically enable control proxy!")
                    ControllerProxy.startProxy(activity)
                    AllStaticSettings.useControllerProxy = true
                }

                if (modCheckResult.hasSodiumOrEmbeddium) {
                    Logger.appendToLog("Mod Perception: Sodium or Embeddium Mod found, attempting to load the disable warning tool later!")
                }
            }

            JREUtils.redirectAndPrintJRELog()
            launch(activity, account, minecraftVersion, javaRuntime, customArgs, skinFile, capeFile, skinSlim)

            //Note that we actually stall in the above function, even if the game crashes. But let's be safe.
            GameService.setActive(false)
        }

        private fun getRuntime(activity: Activity, version: Version, targetJavaVersion: Int): String {
            val versionRuntime = version.getJavaDir()
                .takeIf { it.isNotEmpty() && it.startsWith(Tools.LAUNCHERPROFILES_RTPREFIX) }
                ?.removePrefix(Tools.LAUNCHERPROFILES_RTPREFIX)
                ?: ""

            if (versionRuntime.isNotEmpty()) return versionRuntime

            // Se a versão não tem Java escolhido, escolhe um compatível
            var runtime = AllSettings.defaultRuntime.getValue()
            val pickedRuntime = MultiRTUtils.read(runtime)
            if (pickedRuntime.javaVersion == 0 || pickedRuntime.javaVersion < targetJavaVersion) {
                runtime = MultiRTUtils.getNearestJreName(targetJavaVersion) ?: run {
                    activity.runOnUiThread {
                        Toast.makeText(activity, activity.getString(R.string.game_autopick_runtime_failed), Toast.LENGTH_SHORT).show()
                    }
                    return runtime
                }
            }
            return runtime
        }

        private fun printLauncherInfo(
            minecraftVersion: Version,
            javaArguments: String,
            javaRuntime: String,
            account: MinecraftAccount
        ) {
            var mcInfo = minecraftVersion.getVersionName()
            minecraftVersion.getVersionInfo()?.let { info ->
                mcInfo = info.getInfoString()
            }

            Logger.appendToLog("--------- Start launching the game")
            Logger.appendToLog("Info: Launcher version: ${ZHTools.getVersionName()} (${ZHTools.getVersionCode()})")
            Logger.appendToLog("Info: Architecture: ${Architecture.archAsString(Tools.DEVICE_ARCHITECTURE)}")
            Logger.appendToLog("Info: Device model: ${StringUtils.insertSpace(Build.MANUFACTURER, Build.MODEL)}")
            Logger.appendToLog("Info: API version: ${Build.VERSION.SDK_INT}")
            Logger.appendToLog("Info: Renderer: ${Renderers.getCurrentRenderer().getRendererName()}")
            Logger.appendToLog("Info: Selected Minecraft version: ${minecraftVersion.getVersionName()}")
            Logger.appendToLog("Info: Minecraft Info: $mcInfo")
            Logger.appendToLog("Info: Game Path: ${minecraftVersion.getGameDir().absolutePath} (Isolation: ${minecraftVersion.isIsolation()})")
            Logger.appendToLog("Info: Custom Java arguments: $javaArguments")
            Logger.appendToLog("Info: Java Runtime: $javaRuntime")
            Logger.appendToLog("Info: Account: ${account.username} (${account.accountType})")
            Logger.appendToLog("---------\r\n")
        }

        @Throws(Throwable::class)
        @JvmStatic
        private fun launch(
            activity: AppCompatActivity,
            account: MinecraftAccount,
            minecraftVersion: Version,
            javaRuntime: String,
            customArgs: String,
            skinFile: File? = null,
            capeFile: File? = null,
            skinSlim: Boolean? = null
        ) {
            // A tela do jogo foi fechada enquanto o aviso de memória estava aberto: não abre o Java numa tela que já saiu
            if (!checkMemory(activity, minecraftVersion)) return

            val runtime = MultiRTUtils.forceReread(javaRuntime)
            val versionInfo = Tools.getVersionInfo(minecraftVersion)
            val gameDirPath = minecraftVersion.getGameDir()

            Tools.disableSplash(gameDirPath)
            // Versões ≤1.5.2 leem os sons de <pasta do jogo>/resources: copia da pasta global (senão ficam mudas)
            com.matheustgp.brasillauncher.game.LegacyResources.sync(versionInfo.assets, gameDirPath)

            val launchClassPath = Tools.generateLaunchClassPath(versionInfo, minecraftVersion)

            // Skin local: sobe o servidor de skin e passa a URL para o authlib-injector
            // Conta offline sem skin também usa o servidor local, só para a sessão: sem isso o "join" vai para a Mojang com
            // um token falso e o jogo mostra "Sessão inválida" ao entrar em mundos LAN ou servidores.
            val isOfflineAccount = account.accountType == AccountType.LOCAL.type && !AccountUtils.isOtherLoginAccount(account)
            val skinApiUrl = runCatching {
                when {
                    skinFile != null || capeFile != null -> LocalSkinServer.start(account.profileId, account.username, skinFile, capeFile, skinSlim)
                    isOfflineAccount -> LocalSkinServer.startSessionOnly()
                    else -> null
                }
            }.onFailure { e -> Logging.e("LaunchGame", "Could not start the local skin server: ${e.message}") }.getOrNull()
            // Cosméticos escolhidos na tela Cosméticos (só nas versões que o agente conhece)
            val mcVersion = minecraftVersion.getVersionInfo()?.minecraftVersion ?: versionInfo.id.orEmpty()
            val cosmeticsAgent = com.matheustgp.brasillauncher.cosmetics.Cosmetics.javaAgentArg(activity, mcVersion)
            val launchArgs = LaunchArgs(
                account,
                gameDirPath,
                minecraftVersion,
                versionInfo,
                runtime,
                launchClassPath,
                skinApiUrl,
                cosmeticsAgent
            ).buildAllArgs()

            FFmpegPlugin.discover(activity)
            JREUtils.launchWithUtils(activity, runtime, minecraftVersion, launchArgs, customArgs)
        }

        /** Avisa quando a RAM escolhida passa da memória livre. Devolve false se a tela fechou durante o aviso. */
        private fun checkMemory(activity: AppCompatActivity, version: Version): Boolean {
            val ramMb = version.getRamAllocation()
            var freeDeviceMemory = Tools.getFreeDeviceMemory(activity)
            val freeAddressSpace =
                if (Architecture.is32BitsDevice())
                    Tools.getMaxContinuousAddressSpaceSize()
                else -1
            Logging.i("MemStat", "Free RAM: $freeDeviceMemory Addressable: $freeAddressSpace")

            val stringId: Int = if (freeDeviceMemory > freeAddressSpace && freeAddressSpace != -1) {
                freeDeviceMemory = freeAddressSpace
                R.string.address_memory_warning_msg
            } else R.string.memory_warning_msg

            if (ramMb > freeDeviceMemory) {
                val builder = TipDialog.Builder(activity)
                    .setTitle(R.string.generic_warning)
                    .setMessage(activity.getString(stringId, freeDeviceMemory, ramMb))
                    .setWarning()
                    .setCenterMessage(false)
                    .setShowCancel(false)
                // If the dialog's lifecycle has ended, return without
                // actually launching the game, thus giving us the opportunity
                // to start after the activity is shown again
                // (antes o return só saía desta função e o jogo abria mesmo assim)
                if (LifecycleAwareTipDialog.haltOnDialog(activity.lifecycle, builder)) return false
            }
            return true
        }
    }
}