package com.matheustgp.brasillauncher.utils.path

import android.content.Context
import android.os.Build.VERSION
import android.os.Environment
import com.matheustgp.brasillauncher.InfoDistributor
import org.apache.commons.io.FileUtils
import java.io.File

/**
 * Todos os diretórios e arquivos do launcher, num lugar só.
 *
 * - O NOME do launcher (pastas de metadados, pasta em armazenamento antigo, nome do APK...) vem de
 *   `InfoDistributor.LAUNCHER_NAME`, gerado do `launcher_name` em `gradle.properties`: para trocar de nome, mude lá.
 * - Os NOMES das pastas e arquivos ficam em [Names]: para renomear uma pasta, mude só aqui.
 * - Os CAMINHOS são montados em [initContextConstants], chamado uma vez quando o app inicia.
 *
 * Duas raízes de dados do launcher:
 *   DIR_GAME_HOME = armazenamento externo do app (`.../Android/data/<pacote>/files`): cursores, fundos, skins, logs...
 *   DIR_DATA      = armazenamento interno do app (`/data/user/0/<pacote>`): contas, configurações, runtimes.
 * A pasta `.minecraft` (versões, bibliotecas, mundos) NÃO é uma destas: ela é escolhida em
 * `ProfilePathManager` / `ProfilePathHome` (por padrão fica dentro de DIR_GAME_HOME e pode ser movida pelo usuário).
 */
class PathManager {
    /** Nomes de pastas e arquivos. */
    object Names {
        // Pasta do jogo
        const val MINECRAFT = ".minecraft"
        const val VERSIONS = "versions"
        const val LIBRARIES = "libraries"
        const val ASSETS = "assets"
        const val RESOURCES = "resources"

        // Armazenamento externo (DIR_GAME_HOME)
        const val JNA = "jna_dir"
        const val LAUNCHER_LOG = "launcher_log"
        const val CONTROL_MAPS = "controlmap"
        const val CONTROL_DEFAULT = "default.json"
        const val MOUSE_CURSORS = "mouse"
        const val BACKGROUNDS = "backgrounds"
        const val INSTANCE_ICONS = "instance_icons"
        const val SKINS = "skins"
        const val OTHER_LOGIN = "other_login"
        const val CACIOCAVALLO_8 = "caciocavallo"
        const val CACIOCAVALLO_17 = "caciocavallo17"
        const val LWJGL3 = "lwjgl3"
        const val LATEST_LOG = "latestlog.txt"
        const val CUSTOM_ENV = "custom_env.txt"

        // Armazenamento interno (DIR_DATA / DIR_FILE / DIR_CACHE)
        const val MULTIRT = "runtimes"
        const val ACCOUNTS = "accounts"
        const val USER_SKIN = "user_skin"
        const val RENDERER_PLUGINS = "renderer_plugins"
        const val RUNTIME_MOD = "runtime_mod"
        const val STRING_CACHE = "string_cache"
        const val ADDONS_INFO_CACHE = "addons_info_cache"
        const val SETTINGS_FILE = "launcher_settings.json"
        const val PROFILE_PATH_FILE = "profile_path.json"
        const val VERSION_LIST_FILE = "version_list.json"
    }

    companion object {
        // ---- Armazenamento interno / do sistema ----

        /** Bibliotecas nativas do app (`/data/app/<pacote>/lib/<abi>`). */
        lateinit var DIR_NATIVE_LIB: String

        /** `/data/user/0/<pacote>/files` */
        lateinit var DIR_FILE: File

        /** `/data/user/0/<pacote>` */
        lateinit var DIR_DATA: String

        /** `/data/user/0/<pacote>/cache` */
        lateinit var DIR_CACHE: File

        /** Java embutidos (`<DIR_DATA>/runtimes`). */
        lateinit var DIR_MULTIRT_HOME: String

        /** Contas salvas (`<DIR_FILE>/accounts`). */
        lateinit var DIR_ACCOUNT_NEW: String

        lateinit var DIR_CACHE_STRING: String
        lateinit var DIR_ADDONS_INFO_CACHE: String

        /** Cache em armazenamento externo (`.../Android/data/<pacote>/cache`). */
        lateinit var DIR_APP_CACHE: File

        /** Skins das contas offline, por conta (`<DIR_FILE>/user_skin`). */
        lateinit var DIR_USER_SKIN: File

        lateinit var DIR_INSTALLED_RENDERER_PLUGIN: File

        @JvmField
        var DIR_RUNTIME_MOD: File? = null

        lateinit var FILE_SETTINGS: File
        lateinit var FILE_PROFILE_PATH: File
        lateinit var FILE_VERSION_LIST: String

        // ---- Armazenamento externo do launcher (DIR_GAME_HOME) ----

        /** Raiz de dados do launcher em armazenamento externo. Antes da inicialização vale o caminho antigo (`games/<nome>`). */
        @JvmField
        var DIR_GAME_HOME: String =
            Environment.getExternalStorageDirectory().absolutePath + "/games/${InfoDistributor.LAUNCHER_NAME}"

        lateinit var DIR_JNA: File
        lateinit var DIR_LAUNCHER_LOG: String

        /** Layouts de controles. */
        lateinit var DIR_CTRLMAP_PATH: String
        lateinit var FILE_CTRLDEF_FILE: String

        /** Imagens de cursor do mouse virtual. */
        lateinit var DIR_CUSTOM_MOUSE: String

        /** Fundos da Home escolhidos pelo usuário. */
        lateinit var DIR_BACKGROUND: File

        /** Ícones que o usuário pode aplicar às instâncias. */
        lateinit var DIR_VERSION_ICONS: File

        /** Biblioteca de skins da conta Microsoft (a ativa + as importadas). */
        lateinit var DIR_SKINS: File

        lateinit var DIR_OTHER_LOGIN: File
        lateinit var DIR_CACIOCAVALLO_8: File
        lateinit var DIR_CACIOCAVALLO_17: File

        /** Bibliotecas LWJGL extraídas por versão (`<DIR_GAME_HOME>/lwjgl3/<versão>`). */
        lateinit var DIR_LWJGL3: File

        lateinit var FILE_LATEST_LOG: File
        lateinit var FILE_CUSTOM_ENV: File

        /** As pastas não mudam durante o processo: calcula uma vez só (era chamado em cada Activity, várias vezes ao abrir). */
        @Volatile
        private var contextConstantsReady = false

        @JvmStatic
        fun initContextConstants(context: Context) {
            if (contextConstantsReady) return
            DIR_NATIVE_LIB = context.applicationInfo.nativeLibraryDir
            DIR_FILE = context.filesDir
            DIR_DATA = DIR_FILE.parent!!
            DIR_CACHE = context.cacheDir
            DIR_APP_CACHE = context.externalCacheDir!!

            DIR_MULTIRT_HOME = "$DIR_DATA/${Names.MULTIRT}"
            DIR_ACCOUNT_NEW = "$DIR_FILE/${Names.ACCOUNTS}"
            DIR_CACHE_STRING = "$DIR_CACHE/${Names.STRING_CACHE}"
            DIR_ADDONS_INFO_CACHE = "$DIR_CACHE/${Names.ADDONS_INFO_CACHE}"
            DIR_USER_SKIN = File(DIR_FILE, Names.USER_SKIN)
            DIR_INSTALLED_RENDERER_PLUGIN = File(DIR_FILE, Names.RENDERER_PLUGINS)
            DIR_RUNTIME_MOD = context.getDir(Names.RUNTIME_MOD, 0)?.also { it.mkdirs() }
            FILE_SETTINGS = File(DIR_FILE, Names.SETTINGS_FILE)
            FILE_PROFILE_PATH = File(DIR_DATA, Names.PROFILE_PATH_FILE)
            FILE_VERSION_LIST = "$DIR_DATA/${Names.VERSION_LIST_FILE}"

            DIR_GAME_HOME = getExternalStorageRoot(context).absolutePath
            DIR_JNA = File(DIR_GAME_HOME, Names.JNA)
            DIR_LAUNCHER_LOG = "$DIR_GAME_HOME/${Names.LAUNCHER_LOG}"
            DIR_CTRLMAP_PATH = "$DIR_GAME_HOME/${Names.CONTROL_MAPS}"
            FILE_CTRLDEF_FILE = "$DIR_CTRLMAP_PATH/${Names.CONTROL_DEFAULT}"
            DIR_CUSTOM_MOUSE = "$DIR_GAME_HOME/${Names.MOUSE_CURSORS}"
            DIR_BACKGROUND = File(DIR_GAME_HOME, Names.BACKGROUNDS)
            DIR_VERSION_ICONS = File(DIR_GAME_HOME, Names.INSTANCE_ICONS)
            DIR_SKINS = File(DIR_GAME_HOME, Names.SKINS)
            DIR_OTHER_LOGIN = File(DIR_GAME_HOME, Names.OTHER_LOGIN)
            DIR_CACIOCAVALLO_8 = File(DIR_GAME_HOME, Names.CACIOCAVALLO_8)
            DIR_CACIOCAVALLO_17 = File(DIR_GAME_HOME, Names.CACIOCAVALLO_17)
            DIR_LWJGL3 = File(DIR_GAME_HOME, Names.LWJGL3)
            FILE_LATEST_LOG = File(DIR_GAME_HOME, Names.LATEST_LOG)
            FILE_CUSTOM_ENV = File(DIR_GAME_HOME, Names.CUSTOM_ENV)

            runCatching {
                // Locais antigos de arquivos que hoje ficam em outra pasta: limpa se sobraram
                FileUtils.deleteQuietly(File(DIR_DATA, Names.ACCOUNTS))
                FileUtils.deleteQuietly(File(DIR_DATA, Names.USER_SKIN))
            }
            contextConstantsReady = true
        }

        /** Pasta de metadados do launcher dentro de uma versão (`versions/<nome>/<launcher_name>`). */
        @JvmStatic
        fun versionMetaDir(versionFolder: File): File = File(versionFolder, InfoDistributor.LAUNCHER_NAME)

        @JvmStatic
        fun getExternalStorageRoot(ctx: Context): File {
            return if (VERSION.SDK_INT >= 29) {
                ctx.getExternalFilesDir(null)!!
            } else {
                File(Environment.getExternalStorageDirectory(), "games/${InfoDistributor.LAUNCHER_NAME}")
            }
        }
    }
}
