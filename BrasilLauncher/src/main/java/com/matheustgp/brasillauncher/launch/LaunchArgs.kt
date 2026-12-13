package com.matheustgp.brasillauncher.launch

import androidx.collection.ArrayMap
import com.matheustgp.brasillauncher.InfoDistributor
import com.matheustgp.brasillauncher.feature.accounts.AccountType
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome.Companion.getLibrariesHome
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.skins.LocalSkinServer
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.path.LibPath
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.AWTCanvasView
import net.kdt.pojavlaunch.JMinecraftVersionList
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.multirt.Runtime
import net.kdt.pojavlaunch.utils.JSONUtils.insertJSONValueList
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.jackhuang.hmcl.util.versioning.VersionNumber
import java.io.File

// Classe dos argumentos do Launcher
class LaunchArgs(
    private val account: MinecraftAccount,
    private val gameDirPath: File,
    private val minecraftVersion: Version,
    private val versionInfo: JMinecraftVersionList.Version,
    private val runtime: Runtime,
    private val launchClassPath: String,
    /** URL do servidor local de skin (conta offline com skin PNG); null se não houver skin */
    private val skinApiUrl: String? = null,
    /** `-javaagent` dos cosméticos (chapéu/pet), já montado por Cosmetics.javaAgentArg; null se não houver */
    private val cosmeticsAgent: String? = null
) {
    fun buildAllArgs(): List<String> {
        val argsList: MutableList<String> = ArrayList()
        argsList.addAll(getJavaArgs())
        argsList.addAll(getMinecraftJVMArgs())

        if (runtime.javaVersion > 8) {
            argsList.add("--add-exports")
            val pkg: String = versionInfo.mainClass.substring(0, versionInfo.mainClass.lastIndexOf("."))
            argsList.add("$pkg/$pkg=ALL-UNNAMED")
        }

        argsList.add(versionInfo.mainClass) // Add the main class from Minecraft
        argsList.addAll(getMinecraftClientArgs())
        // Modo demo oficial: marcado na caixa "Demo" da instância. Nas versões 1.13+ o JSON só traz
        // o --demo dentro de uma regra (is_demo_user), que é ignorada aqui, então ele entra sempre por este ponto.
        if (minecraftVersion.getVersionConfig().isDemoMode() && "--demo" !in argsList) {
            argsList.add("--demo")
        }
        argsList.addAll(com.matheustgp.brasillauncher.versions.QuickPlay.consumeArgs())
        argsList.addAll(com.matheustgp.brasillauncher.game.GraphicsBackend.args(minecraftVersion))
        return argsList
    }

    private fun getJavaArgs(): List<String> {
        val argsList: MutableList<String> = ArrayList()

        if (AccountUtils.isOtherLoginAccount(account)) {
            if (account.otherBaseUrl!!.contains("auth.mc-user.com")) {
                argsList.add("-javaagent:${LibPath.NIDE_8_AUTH.absolutePath}=${AccountUtils.getPassportServerId(account.otherBaseUrl!!)}")
                argsList.add("-Dnide8auth.client=true")
            } else {
                argsList.add("-javaagent:${LibPath.AUTHLIB_INJECTOR.absolutePath}=${account.otherBaseUrl}")
            }
        }

        // Skin PNG da conta offline: o authlib-injector aponta para o servidor local de skin
        if (skinApiUrl != null && !AccountUtils.isOtherLoginAccount(account) && LibPath.AUTHLIB_INJECTOR.exists()) {
            argsList.add("-javaagent:${LibPath.AUTHLIB_INJECTOR.absolutePath}=$skinApiUrl")
        }

        // Minecraft anterior à 1.7.2: a skin vem de uma URL fixa (http://s3.amazonaws.com/MinecraftSkins/<nome>.png). O
        // servidor local de skin passa a ser o proxy HTTP do jogo e entrega a skin da conta (veja LocalSkinServer.handleProxy)
        if (skinApiUrl != null && LocalSkinServer.hasSkin() && !AccountUtils.isOtherLoginAccount(account) && usesFixedSkinUrl()) {
            val port = skinApiUrl.substringAfterLast(':').trimEnd('/')
            argsList.add("-Dhttp.proxyHost=127.0.0.1")
            argsList.add("-Dhttp.proxyPort=$port")
            argsList.add("-Dhttp.nonProxyHosts=localhost|127.0.0.1")
        }

        jnaNativeDir()?.let { argsList.add("-Djna.boot.library.path=${it.absolutePath}") }

        argsList.addAll(getCacioJavaArgs(runtime.javaVersion == 8))

        // O MioLibPatcher (correções de mods no Android: Create, Sable, Veil ImGui, Axiom...) precisa ser registrado
        // depois do agente do cacio e antes do -cp, como no ZalithLauncher2 (o JREUtils não o repete)
        argsList.add("-javaagent:${LibPath.MIO_LIB_PATCHER.absolutePath}")
        // Cosméticos (chapéu e pet): agente próprio que desenha no modelo do jogador, sem modloader
        cosmeticsAgent?.let { argsList.add(it) }
        val is7 = VersionNumber.compare(VersionNumber.asVersion(versionInfo.id ?: "0.0").canonical, "1.12") < 0
        val configFilePath = if (is7) LibPath.LOG4J_XML_1_7 else LibPath.LOG4J_XML_1_12
        argsList.add("-Dlog4j.configurationFile=${configFilePath.absolutePath}")

        return argsList
    }

    /**
     * Pasta com o libjnidispatch.so da mesma versão do JNA que o jogo usa, ou null para ficar no padrão
     * (jna.boot.library.path = pasta de bibliotecas do app, que tem o libjnidispatch do JNA 5.17/5.18).
     *
     * Cada versão do jar do JNA exige a sua versão do libjnidispatch: o Minecraft 1.20.1 usa o JNA 5.13 (espera a
     * nativa 6.1.6) e com a 7.0.2 do app o JNA nem inicializava ("incompatible JNA native library"), levando junto o
     * OSHI e qualquer mod que use JNA. O launcher traz uma nativa por versão (assets/components/jna, extraídas em
     * jna_dir/jna/<versão>), mas no armazenamento externo, onde o Android não deixa carregar .so (noexec): a da versão
     * do jogo é copiada para a pasta interna antes de abrir.
     */
    private fun jnaNativeDir(): File? = runCatching {
        // "5.19.1-mojang" (build da Mojang) usa a mesma nativa da "5.19.1"
        val version = Regex("/net/java/dev/jna/jna/([^/]+)/jna-").find(launchClassPath)?.groupValues?.get(1)
            ?.removeSuffix("-mojang") ?: return null
        val source = File(PathManager.DIR_JNA, "jna/$version/libjnidispatch.so")
        if (!source.isFile) return null
        val targetDir = File(PathManager.DIR_DATA, "jna/$version")
        val target = File(targetDir, "libjnidispatch.so")
        if (!target.isFile || target.length() != source.length()) {
            targetDir.mkdirs()
            source.copyTo(target, overwrite = true)
        }
        targetDir
    }.getOrNull()

    /** Minecraft 1.6.x ou anterior (sem sistema de perfil; a skin vem de uma URL fixa)? Usa a versão detectada da instância. */
    private fun usesFixedSkinUrl(): Boolean {
        val mc = minecraftVersion.getVersionInfo()?.minecraftVersion ?: versionInfo.id ?: return false
        val parts = mc.split('.').mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        if (parts.size < 2 || parts[0] != 1) return false
        return parts[1] < 7 || (parts[1] == 7 && (parts.getOrNull(2) ?: 0) < 2)
    }

    private fun getMinecraftJVMArgs(): Array<String> {
        // Só os argumentos da própria versão (sem herdar da vanilla): são os "jvm" do JSON do Forge/Fabric etc.
        val versionInfo = Tools.getVersionInfo(minecraftVersion, true)
        val varArgMap: MutableMap<String, String?> = android.util.ArrayMap()
        // O classpath precisa vir da versão COM herança (launchClassPath): o JSON de Forge, OptiFine, Fabric e Quilt
        // não traz as bibliotecas do LWJGL, que ficam no JSON da versão vanilla da qual eles herdam.
        val fullClassPath = launchClassPath
        var hasClasspath = false

        varArgMap["classpath_separator"] = ":"
        varArgMap["library_directory"] = getLibrariesHome()
        varArgMap["version_name"] = versionInfo.id
        varArgMap["natives_directory"] = Tools.lwjglNativesDir

        fun Any.processJvmArg(): String? = (this as? String)?.let { argument ->
            if (argument.startsWith("-Djava.library.path=")) {
                return@let "-Djava.library.path=${PathManager.DIR_NATIVE_LIB}${File.pathSeparator}${Tools.lwjglNativesDir}"
            }
            when {
                argument.startsWith("-DignoreList=") -> { "$argument,${minecraftVersion.getVersionName()}.jar" }
                argument.contains("-Dio.netty.native.workdir") ||
                argument.contains("-Djna.tmpdir") ||
                argument.contains("-Dorg.lwjgl.system.SharedLibraryExtractPath") -> {
                    // Usa uma pasta que o jogo consegue ler
                    argument.replace($$"${natives_directory}", PathManager.DIR_CACHE.absolutePath)
                }
                argument == $$"${classpath}" -> {
                    hasClasspath = true
                    fullClassPath
                }
                else -> argument
            }
        }

        val jvmArgs = versionInfo.arguments?.jvm
            ?.mapNotNull { it.processJvmArg() }
            ?.toTypedArray()
            ?: emptyArray()

        val replacedArgs = insertJSONValueList(jvmArgs, varArgMap)
        return if (hasClasspath) {
            replacedArgs
        } else {
            // Sem ${classpath} nos argumentos: adiciona aqui
            replacedArgs + arrayOf("-cp", launchClassPath)
        }
    }

    private fun getMinecraftClientArgs(): Array<String> {
        val verArgMap: MutableMap<String, String> = ArrayMap()
        verArgMap["auth_session"] = account.accessToken
        verArgMap["auth_access_token"] = account.accessToken
        verArgMap["auth_player_name"] = account.username
        // Conta offline: o UUID offline do nome (a conta guarda só zeros), o mesmo que o servidor local de skin responde
        verArgMap["auth_uuid"] = if (skinApiUrl != null && account.accountType == AccountType.LOCAL.type && !AccountUtils.isOtherLoginAccount(account))
            LocalSkinServer.gameUuid(account.profileId, account.username)
        else account.profileId.replace("-", "")
        verArgMap["auth_xuid"] = account.xuid
        verArgMap["assets_root"] = ProfilePathHome.getAssetsHome()
        verArgMap["assets_index_name"] = versionInfo.assets
        verArgMap["game_assets"] = ProfilePathHome.getAssetsHome()
        verArgMap["game_directory"] = gameDirPath.absolutePath
        verArgMap["user_properties"] = "{}"
        verArgMap["user_type"] = "msa"
        verArgMap["version_name"] = versionInfo.inheritsFrom ?: versionInfo.id
        // Info from launcher
        verArgMap["launcher_name"] = InfoDistributor.LAUNCHER_NAME
        verArgMap["launcher_version"] = ZHTools.getVersionName()
        verArgMap["version_type"] = minecraftVersion.getCustomInfo()
            .takeIf { it.isNotEmpty() && it.isNotBlank() }
            ?: versionInfo.type

        val minecraftArgs: MutableList<String> = ArrayList()
        versionInfo.arguments?.apply {
            // Support Minecraft 1.13+
            game.forEach { if (it is String) minecraftArgs.add(it) }
        }

        return insertJSONValueList(
            splitAndFilterEmpty(
                versionInfo.minecraftArguments ?:
                Tools.fromStringArray(minecraftArgs.toTypedArray())
            ), verArgMap
        )
    }

    private fun splitAndFilterEmpty(arg: String): Array<String> {
        val list: MutableList<String> = ArrayList()
        arg.split(" ").forEach {
            if (it.isNotEmpty()) list.add(it)
        }
        return list.toTypedArray()
    }

    companion object {
        @JvmStatic
        fun getCacioJavaArgs(isJava8: Boolean): List<String> {
            val argsList: MutableList<String> = ArrayList()

            // Caciocavallo config AWT-enabled version
            argsList.add("-Djava.awt.headless=false")
            argsList.add("-Dcacio.managed.screensize=" + AWTCanvasView.AWT_CANVAS_WIDTH + "x" + AWTCanvasView.AWT_CANVAS_HEIGHT)
            argsList.add("-Dcacio.font.fontmanager=sun.awt.X11FontManager")
            argsList.add("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler")
            argsList.add("-Dswing.defaultlaf=javax.swing.plaf.nimbus.NimbusLookAndFeel")
            if (isJava8) {
                argsList.add("-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit")
                argsList.add("-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment")
            } else {
                argsList.add("-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit")
                argsList.add("-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment")
                argsList.add("-javaagent:" + LibPath.CACIO_17_AGENT.absolutePath)
                argsList.add("--add-exports=java.desktop/java.awt=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.java2d=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED")
                argsList.add("--add-exports=java.desktop/sun.font=ALL-UNNAMED")
                argsList.add("--add-exports=java.base/sun.security.action=ALL-UNNAMED")
                argsList.add("--add-opens=java.base/java.util=ALL-UNNAMED")
                argsList.add("--add-opens=java.desktop/java.awt=ALL-UNNAMED")
                argsList.add("--add-opens=java.desktop/sun.font=ALL-UNNAMED")
                argsList.add("--add-opens=java.desktop/sun.java2d=ALL-UNNAMED")
                argsList.add("--add-opens=java.base/java.lang.reflect=ALL-UNNAMED")

                // Opens the java.net package to Arc DNS injector on Java 9+
                argsList.add("--add-opens=java.base/java.net=ALL-UNNAMED")
            }

            val cacioClassPath = StringBuilder()
            cacioClassPath.append("-Xbootclasspath/").append(if (isJava8) "p" else "a")
            val cacioFiles = if (isJava8) LibPath.CACIO_8 else LibPath.CACIO_17
            cacioFiles.listFiles()?.onEach {
                if (it.name.endsWith(".jar")) cacioClassPath.append(":").append(it.absolutePath)
            }

            argsList.add(cacioClassPath.toString())
            return argsList
        }
    }
}
