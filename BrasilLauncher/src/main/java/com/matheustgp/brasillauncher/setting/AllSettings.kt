package com.matheustgp.brasillauncher.setting

import com.matheustgp.brasillauncher.InfoDistributor
import com.matheustgp.brasillauncher.context.ContextExecutor
import com.matheustgp.brasillauncher.setting.unit.BooleanSettingUnit
import com.matheustgp.brasillauncher.setting.unit.IntSettingUnit
import com.matheustgp.brasillauncher.setting.unit.LongSettingUnit
import com.matheustgp.brasillauncher.setting.unit.StringSettingUnit
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.LauncherPreferences

// TODAS as configurações do app
class AllSettings {
    companion object {
        // Video
        @JvmStatic
        val renderer = StringSettingUnit("renderer", "opengles2")

        @JvmStatic
        val driver = StringSettingUnit("driver", "Turnip")

        @JvmStatic
        val ignoreNotch = BooleanSettingUnit("ignoreNotch", true)

        @JvmStatic
        val ignoreNotchLauncher = BooleanSettingUnit("ignoreNotchLauncher", true)

        @JvmStatic
        val resolutionRatio = IntSettingUnit("resolutionRatio", 100)

        /** Modo economia: menos calor e bateria (resolução e FPS limitados). Ver game/PowerSaver.kt */
        @JvmStatic
        val powerSaver = BooleanSettingUnit("powerSaver", false)

        @JvmStatic
        val powerSaverFps = StringSettingUnit("powerSaverFps", "45")

        /** Taxa de atualização pedida ao Android para a janela do jogo: "auto" (máxima da tela) ou um valor em Hz. */
        @JvmStatic
        val windowFrameRate = StringSettingUnit("windowFrameRate", "auto")

        @JvmStatic
        val sustainedPerformance = BooleanSettingUnit("sustainedPerformance", false)

        @JvmStatic
        val alternateSurface = BooleanSettingUnit("alternate_surface", false)

        /** Resolução personalizada da janela do jogo, centralizada na tela (experimental). */
        @JvmStatic
        val customResolutionEnabled = BooleanSettingUnit("customResolutionEnabled", false)

        @JvmStatic
        val customResolution = StringSettingUnit("customResolution", "1280x720")

        @JvmStatic
        val forceVsync = BooleanSettingUnit("force_vsync", false)

        @JvmStatic
        val vsyncInZink = BooleanSettingUnit("vsync_in_zink", true)

        @JvmStatic
        val zinkPreferSystemDriver = BooleanSettingUnit("zinkPreferSystemDriver", false)

        /** `mesa_glthread`: as chamadas OpenGL dos renderizadores do Mesa vão para outra thread (desligado por padrão). */
        @JvmStatic
        val mesaGlthread = BooleanSettingUnit("mesaGlthread", false)

        // Control
        @JvmStatic
        val disableGestures = BooleanSettingUnit("disableGestures", false)

        /** Miniaturas dos layouts em Configurações › Controles (desligar deixa a tela mais leve). */
        @JvmStatic
        val controlPreviews = BooleanSettingUnit("controlPreviews", true)

        @JvmStatic
        val disableDoubleTap = BooleanSettingUnit("disableDoubleTap", false)

        @JvmStatic
        val timeLongPressTrigger = IntSettingUnit("timeLongPressTrigger", 300)

        @JvmStatic
        val buttonScale = IntSettingUnit("buttonscale", 100)

        @JvmStatic
        val buttonAllCaps = BooleanSettingUnit("buttonAllCaps", false)

        @JvmStatic
        val mouseScale = IntSettingUnit("mousescale", 100)

        @JvmStatic
        val mouseSpeed = IntSettingUnit("mousespeed", 100)

        @JvmStatic
        val virtualMouseStart = BooleanSettingUnit("mouse_start", true)

        @JvmStatic
        val customMouse = StringSettingUnit("custom_mouse", "")

        @JvmStatic
        val enableGyro = BooleanSettingUnit("enableGyro", false)

        @JvmStatic
        val gyroSensitivity = IntSettingUnit("gyroSensitivity", 100)

        /** Opacidade dos popups do jogo (menu e gaveta de arquivos), de 30 a 100. */
        @JvmStatic
        val gamePopupOpacity = IntSettingUnit("gamePopupOpacity", 95)

        /** Opacidade geral dos controles na tela (botões do Pojav e Toque Horizon), de 10 a 100; multiplica a de cada botão. */
        @JvmStatic
        val controlsOpacity = IntSettingUnit("controlsOpacity", 100)

        @JvmStatic
        val gyroSampleRate = IntSettingUnit("gyroSampleRate", 16)

        @JvmStatic
        val gyroSmoothing = BooleanSettingUnit("gyroSmoothing", true)

        @JvmStatic
        val gyroInvertX = BooleanSettingUnit("gyroInvertX", false)

        @JvmStatic
        val gyroInvertY = BooleanSettingUnit("gyroInvertY", false)

        @JvmStatic
        val deadZoneScale = IntSettingUnit("gamepad_deadzone_scale", 100)

        // Game
        @JvmStatic
        val versionIsolation = BooleanSettingUnit("versionIsolation", true)

        @JvmStatic
        val versionCustomInfo = StringSettingUnit("versionCustomInfo", "${InfoDistributor.LAUNCHER_NAME}[br_version]")

        @JvmStatic
        val autoSetGameLanguage = BooleanSettingUnit("autoSetGameLanguage", true)

        /** GIF animado na tela de carregamento do jogo; desligado mostra só o ícone parado (mais leve). */
        @JvmStatic
        val loadingAnimation = BooleanSettingUnit("loadingAnimation", true)

        /** O usuário já tocou em "Concordar e instalar" uma vez: as atualizações seguintes dos componentes começam sozinhas. */
        @JvmStatic
        val componentsInstallAccepted = BooleanSettingUnit("componentsInstallAccepted", false)

        /** Caixinha com dicas na tela de carregamento do jogo. */
        @JvmStatic
        val loadingTips = BooleanSettingUnit("loadingTips", true)

        @JvmStatic
        val gameLanguageOverridden = BooleanSettingUnit("gameLanguageOverridden", false)

        @JvmStatic
        val setGameLanguage = StringSettingUnit("setGameLanguage", "system")

        @JvmStatic
        val selectRuntimeMode = StringSettingUnit("selectRuntimeMode", "auto")

        @JvmStatic
        val javaArgs = StringSettingUnit("javaArgs", "")

        @JvmStatic
        val ramAllocation = lazy {
            // Depende do Context: precisa ser lazy
            IntSettingUnit("allocation", LauncherPreferences.findBestRAMAllocation(ContextExecutor.getApplication()))
        }

        /** Otimizador: instância nova (sem options.txt) é ajustada para o aparelho ao abrir pela primeira vez */
        @JvmStatic
        val autoOptimizeInstances = BooleanSettingUnit("autoOptimizeInstances", true)

        @JvmStatic
        val javaSandbox = BooleanSettingUnit("java_sandbox", true)

        @JvmStatic
        val gameMenuShowMemory = BooleanSettingUnit("gameMenuShowMemory", false)

        @JvmStatic
        val gameMenuShowFPS = BooleanSettingUnit("gameMenuShowFPS", false)

        @JvmStatic
        val gameMenuMemoryText = StringSettingUnit("gameMenuMemoryText", "M:")

        @JvmStatic
        val gameMenuLocation = StringSettingUnit("gameMenuLocation", "right_or_top")

        @JvmStatic
        val gameMenuInfoRefreshRate = IntSettingUnit("gameMenuInfoRefreshRate", 1000)

        @JvmStatic
        val gameMenuAlpha = IntSettingUnit("gameMenuAlpha", 100)

        // Launcher
        /** Nome do arquivo (em PathManager.DIR_BACKGROUND) usado como fundo da Home; vazio = fundo padrão */
        @JvmStatic
        val homeBackground = StringSettingUnit("homeBackground", "")

        /** Cenário da Home (céu que muda com a hora + chão de grama); desligado, volta ao fundo simples */
        @JvmStatic
        val homeScenery = BooleanSettingUnit("homeScenery", true)

        /** Personagem da Home: "full" = skin completa em 3D (gira com o dedo); "face" = só o rosto, sem OpenGL (mais leve) */
        @JvmStatic
        val homePlayerStyle = StringSettingUnit("homePlayerStyle", "full")

        @JvmStatic
        val checkLibraries = BooleanSettingUnit("checkLibraries", true)

        @JvmStatic
        val verifyManifest = BooleanSettingUnit("verifyManifest", true)

        @JvmStatic
        val resourceImageCache = BooleanSettingUnit("resourceImageCache", false)

        @JvmStatic
        val addFullResourceName = BooleanSettingUnit("addFullResourceName", true)

        @JvmStatic
        val downloadSource = StringSettingUnit("downloadSource", "default")

        @JvmStatic
        val maxDownloadThreads = IntSettingUnit("maxDownloadThreads", 64)

        @JvmStatic
        val launcherTheme = StringSettingUnit("launcherTheme", "system")

        @JvmStatic
        val themeColor = StringSettingUnit("themeColor", "classic")

        /**
         * Procura renderizadores e drivers extras (plugins instalados como APK ou importados) ao abrir o launcher.
         * Desligado por padrão: a busca lista todos os apps do aparelho e atrasa a abertura. Ver PluginLoader.
         */
        @JvmStatic
        val loadPlugins = BooleanSettingUnit("loadPlugins", false)

        /** Usa a fonte estilo Minecraft (Monocraft) em todo o app. Ver ThemeManager.apply */
        @JvmStatic
        val minecraftFont = BooleanSettingUnit("minecraftFont", false)
        /** API gráfica do Minecraft 26+: opengl (padrão), vulkan (só em aparelhos com suporte) ou default (o jogo escolhe) */
        val graphicsBackend = StringSettingUnit("graphicsBackend", "opengl")

        // MobileGlues: opções do renderizador, gravadas no config.json dele ao iniciar o jogo (padrões do ZalithLauncher2)
        /** Backend ANGLE: 0 desligar se possível, 1 ligar se possível, 2 forçar desligado, 3 forçar ligado */
        @JvmStatic
        val mgAngle = StringSettingUnit("mgAngle", "0")
        /** Tratamento de erros de GL: 0 automático, 1 não ignorar, 2 ignorar shaders, 3 também framebuffer */
        @JvmStatic
        val mgNoError = StringSettingUnit("mgNoError", "0")
        @JvmStatic
        val mgAngleDepthFix = BooleanSettingUnit("mgAngleDepthFix", false)
        /** Versão de OpenGL informada ao jogo (0 = automática; 46 = 4.6 ... 32 = 3.2) */
        @JvmStatic
        val mgGlVersion = StringSettingUnit("mgGlVersion", "0")
        /** Cache de shaders em MiB (0 = sem cache) */
        @JvmStatic
        val mgGlslCache = IntSettingUnit("mgGlslCache", 32)
        @JvmStatic
        val mgTimerQuery = BooleanSettingUnit("mgTimerQuery", true)
        @JvmStatic
        val mgComputeShader = BooleanSettingUnit("mgComputeShader", false)
        @JvmStatic
        val mgDsa = BooleanSettingUnit("mgDsa", false)
        /**
         * Multidraw sem o caminho "indirect" do MobileGlues: o driver Adreno caiu (SIGSEGV em libGLESv2_adreno) dentro
         * do glMultiDrawElementsBaseVertex do Sodium convertido em desenho indireto. Desligado por padrão (custa um pouco de FPS).
         */
        @JvmStatic
        val mgMultidrawSafe = BooleanSettingUnit("mgMultidrawSafe", false)
        /** Roda o MobileGlues por trás do SimpleFPEWrapper em todas as versões (ligado por padrão; chave nova para valer também para quem tinha a opção antiga desligada) */
        @JvmStatic
        val mgSfpew = BooleanSettingUnit("mgSfpewAll", true)
        /** Pré-ajuste FSR1: 0 desligado, 1 ultra qualidade ... 4 desempenho */
        @JvmStatic
        val mgFsr1 = StringSettingUnit("mgFsr1", "0")

        @JvmStatic
        val animation = BooleanSettingUnit("animation", true)

        @JvmStatic
        val animationSpeed = IntSettingUnit("animationSpeed", 600)

        @JvmStatic
        val pageOpacity = IntSettingUnit("pageOpacity", 100)

        @JvmStatic
        val enableLogOutput = BooleanSettingUnit("enableLogOutput", false)

        @JvmStatic
        val quitLauncher = BooleanSettingUnit("quitLauncher", false)

        @JvmStatic
        val acceptPreReleaseUpdates = BooleanSettingUnit("acceptPreReleaseUpdates", false)

        /** Ao abrir o launcher, procura versão nova nos Releases do GitHub (LauncherUpdater). */
        @JvmStatic
        val checkLauncherUpdates = BooleanSettingUnit("checkLauncherUpdates", true)

        // Experimental
        /** Segura o multicast lock durante o jogo, para o Minecraft ver mundos LAN da rede (jogar de perto). */
        @JvmStatic
        val lanDiscovery = BooleanSettingUnit("lanDiscovery", false)

        @JvmStatic
        val dumpShaders = BooleanSettingUnit("dump_shaders", false)

        @JvmStatic
        val bigCoreAffinity = BooleanSettingUnit("bigCoreAffinity", false)

        @JvmStatic
        val tcVibrateDuration = IntSettingUnit("tcVibrateDuration", 100)

        // Other
        @JvmStatic
        val currentAccount = StringSettingUnit("currentAccount", "")

        @JvmStatic
        val launcherProfile = StringSettingUnit("launcherProfile", "default")

        @JvmStatic
        val defaultCtrl = StringSettingUnit("defaultCtrl", "${PathManager.DIR_CTRLMAP_PATH}/${com.matheustgp.brasillauncher.horizontouch.HorizonTouch.FILE_NAME}")

        @JvmStatic
        val defaultRuntime = StringSettingUnit("defaultRuntime", "")

        @JvmStatic
        val notificationPermissionRequest = BooleanSettingUnit("notification_permission_request", false)

        @JvmStatic
        val skipNotificationPermissionCheck = BooleanSettingUnit("skipNotificationPermissionCheck", false)

        @JvmStatic
        val localAccountReminders = BooleanSettingUnit("localAccountReminders", true)

        @JvmStatic
        val updateCheck = LongSettingUnit("updateCheck", 0L)

        @JvmStatic
        val ignoreUpdate = StringSettingUnit("ignoreUpdate", "")

        @JvmStatic
        val noticeCheck = LongSettingUnit("noticeCheck", 0L)

        @JvmStatic
        val noticeNumbering = IntSettingUnit("noticeNumbering", 0)

        @JvmStatic
        val noticeDefault = BooleanSettingUnit("noticeDefault", false)

        @JvmStatic
        val buttonSnapping = BooleanSettingUnit("buttonSnapping", true)

        @JvmStatic
        val buttonSnappingDistance = IntSettingUnit("buttonSnappingDistance", 8)

        @JvmStatic
        val hotbarType = StringSettingUnit("hotbarType", "auto")

        @JvmStatic
        val hotbarWidth = lazy {
            IntSettingUnit("hotbarWidth", Tools.currentDisplayMetrics.widthPixels / 3)
        }

        @JvmStatic
        val hotbarHeight = lazy {
            IntSettingUnit("hotbarHeight", Tools.currentDisplayMetrics.heightPixels / 4)
        }
    }
}