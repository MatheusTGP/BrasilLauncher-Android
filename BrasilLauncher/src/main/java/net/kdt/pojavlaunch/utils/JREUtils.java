package net.kdt.pojavlaunch.utils;

import static com.matheustgp.brasillauncher.utils.path.PathManager.DIR_NATIVE_LIB;
import static net.kdt.pojavlaunch.Architecture.ARCH_X86;
import static net.kdt.pojavlaunch.Architecture.archAsString;
import static net.kdt.pojavlaunch.Architecture.getDeviceArchitecture;
import static net.kdt.pojavlaunch.Architecture.is64BitsDevice;
import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;

import android.content.Context;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;
import android.util.ArrayMap;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.matheustgp.brasillauncher.InfoDistributor;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.event.JvmExitEvent;
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome;
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathManager;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.feature.version.Version;
import com.matheustgp.brasillauncher.feature.version.VersionInfo;
import com.matheustgp.brasillauncher.plugins.driver.DriverPluginManager;
import com.matheustgp.brasillauncher.plugins.renderer.RendererPluginManager;
import com.matheustgp.brasillauncher.plugins.renderer.RendererPlugin;
import com.matheustgp.brasillauncher.renderer.RendererInterface;
import com.matheustgp.brasillauncher.renderer.Renderers;
import com.matheustgp.brasillauncher.game.CustomResolution;
import com.matheustgp.brasillauncher.game.PowerSaver;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;
import com.matheustgp.brasillauncher.ui.activity.ErrorActivity;
import com.matheustgp.brasillauncher.utils.ZHTools;
import com.matheustgp.brasillauncher.utils.path.LibPath;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.oracle.dalvik.VMLauncher;

import net.kdt.pojavlaunch.Architecture;
import net.kdt.pojavlaunch.Logger;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;
import net.kdt.pojavlaunch.multirt.Runtime;
import net.kdt.pojavlaunch.FFmpegPlugin;

import org.greenrobot.eventbus.EventBus;
import org.lwjgl.glfw.CallbackBridge;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;

public final class JREUtils {
    private JREUtils() {}

    public static String LD_LIBRARY_PATH;
    public static String jvmLibraryPath;

    public static String findInLdLibPath(String libName) {
        if (Os.getenv("LD_LIBRARY_PATH")==null) {
            try {
                if (LD_LIBRARY_PATH != null) {
                    Os.setenv("LD_LIBRARY_PATH", LD_LIBRARY_PATH, true);
                }
            }catch (ErrnoException e) {
                Logging.e("JREUtils", Tools.printToString(e));
            }
            return libName;
        }
        for (String libPath : Os.getenv("LD_LIBRARY_PATH").split(":")) {
            File f = new File(libPath, libName);
            if (f.exists() && f.isFile()) {
                return f.getAbsolutePath();
            }
        }
        return libName;
    }

    public static ArrayList<File> locateLibs(File path) {
        ArrayList<File> returnValue = new ArrayList<>();
        File[] list = path.listFiles();
        if (list != null) {
            for(File f : list) {
                if (f.isFile() && f.getName().endsWith(".so")) {
                    returnValue.add(f);
                }else if (f.isDirectory()) {
                    returnValue.addAll(locateLibs(f));
                }
            }
        }
        return returnValue;
    }

    public static void initJavaRuntime(String jreHome) {
        dlopen(findInLdLibPath("libjli.so"));
        if (!dlopen("libjvm.so")) {
            Logging.w("DynamicLoader","Failed to load with no path, trying with full path");
            dlopen(jvmLibraryPath+"/libjvm.so");
        }
        dlopen(findInLdLibPath("libverify.so"));
        dlopen(findInLdLibPath("libjava.so"));
        // dlopen(findInLdLibPath("libjsig.so"));
        dlopen(findInLdLibPath("libnet.so"));
        dlopen(findInLdLibPath("libnio.so"));
        dlopen(findInLdLibPath("libawt.so"));
        dlopen(findInLdLibPath("libawt_headless.so"));
        dlopen(findInLdLibPath("libfreetype.so"));
        dlopen(findInLdLibPath("libfontmanager.so"));
        for (File f : locateLibs(new File(jreHome, Tools.DIRNAME_HOME_JRE))) {
            dlopen(f.getAbsolutePath());
        }
    }

    public static void redirectAndPrintJRELog() {
        Logging.v("jrelog","Log starts here");
        new Thread(new Runnable(){
            int failTime = 0;
            ProcessBuilder logcatPb;
            @Override
            public void run() {
                try {
                    if (logcatPb == null) {
                        logcatPb = new ProcessBuilder().command("logcat", /* "-G", "1mb", */ "-v", "brief", "-s", "jrelog:I", "LIBGL:I", "NativeInput").redirectErrorStream(true);
                    }

                    Logging.i("jrelog-logcat","Clearing logcat");
                    new ProcessBuilder().command("logcat", "-c").redirectErrorStream(true).start();
                    Logging.i("jrelog-logcat","Starting logcat");
                    Process p = logcatPb.start();

                    byte[] buf = new byte[1024];
                    int len;
                    while ((len = p.getInputStream().read(buf)) != -1) {
                        String currStr = new String(buf, 0, len);
                        Logger.appendToLog(currStr);
                    }

                    if (p.waitFor() != 0) {
                        Logging.e("jrelog-logcat", "Logcat exited with code " + p.exitValue());
                        failTime++;
                        Logging.i("jrelog-logcat", (failTime <= 10 ? "Restarting logcat" : "Too many restart fails") + " (attempt " + failTime + "/10");
                        if (failTime <= 10) {
                            run();
                        } else {
                            Logger.appendToLog("ERROR: Unable to get more Logging.");
                        }
                    }
                } catch (Throwable e) {
                    Logging.e("jrelog-logcat", "Exception on logging thread", e);
                    Logger.appendToLog("Exception on logging thread:\n" + Log.getStackTraceString(e));
                }
            }
        }).start();
        Logging.i("jrelog-logcat","Logcat thread started");

    }

    public static void relocateLibPath(Runtime runtime, String jreHome) {
        String JRE_ARCHITECTURE = runtime.arch;
        if (Architecture.archAsInt(JRE_ARCHITECTURE) == ARCH_X86){
            JRE_ARCHITECTURE = "i386/i486/i586";
        }

        for (String arch : JRE_ARCHITECTURE.split("/")) {
            File f = new File(jreHome, "lib/" + arch);
            if (f.exists() && f.isDirectory()) {
                Tools.DIRNAME_HOME_JRE = "lib/" + arch;
            }
        }

        String libName = is64BitsDevice() ? "lib64" : "lib";
        StringBuilder ldLibraryPath = new StringBuilder();
        if(FFmpegPlugin.isAvailable) {
            ldLibraryPath.append(FFmpegPlugin.libraryPath).append(":");
        }
        ldLibraryPath.append(jreHome)
                .append("/").append(Tools.DIRNAME_HOME_JRE)
                .append("/jli:").append(jreHome).append("/").append(Tools.DIRNAME_HOME_JRE)
                .append(":");
        ldLibraryPath.append("/system/").append(libName).append(":")
                .append("/vendor/").append(libName).append(":")
                .append("/vendor/").append(libName).append("/hw:")
                .append(DIR_NATIVE_LIB);
        // FIXME: Freetype is shipped inside lwjgl. We should ship it outside and use lwjgl native jars instead.
        ldLibraryPath.append(String.format(":%s/lwjgl-%s-natives/%s", PathManager.DIR_DATA, Tools.sLwjglVersion, archAsString(getDeviceArchitecture())));
        LD_LIBRARY_PATH = ldLibraryPath.toString();
    }

    private static void initLdLibraryPath(String jreHome) {
        File serverFile = new File(jreHome + "/" + Tools.DIRNAME_HOME_JRE + "/server/libjvm.so");
        jvmLibraryPath = jreHome + "/" + Tools.DIRNAME_HOME_JRE + "/" + (serverFile.exists() ? "server" : "client");
        Logging.d("DynamicLoader","Base LD_LIBRARY_PATH: " + LD_LIBRARY_PATH);
        Logging.d("DynamicLoader","Internal LD_LIBRARY_PATH: "+jvmLibraryPath + ":" + LD_LIBRARY_PATH);
        setLdLibraryPath(jvmLibraryPath + ":" + LD_LIBRARY_PATH);
    }

    private static void setJavaEnv(Map<String, String> envMap, String jreHome) {
        envMap.put("POJAV_NATIVEDIR", DIR_NATIVE_LIB);
        envMap.put("DRIVER_PATH", DriverPluginManager.preparedPath(DIR_NATIVE_LIB));
        // Qual .so abrir nessa pasta (Turnip ou PanVK; vazio = driver do sistema) e em qual GPU ele roda
        envMap.put("DRIVER_VK_LIB", DriverPluginManager.currentVkLib());
        envMap.put("DRIVER_GPU", DriverPluginManager.currentGpu());
        envMap.put("JAVA_HOME", jreHome);
        envMap.put("HOME", PathManager.DIR_GAME_HOME);
        envMap.put("TMPDIR", PathManager.DIR_CACHE.getAbsolutePath());
        envMap.put("LD_LIBRARY_PATH", LD_LIBRARY_PATH);
        // ffmpeg_bin (symlinks ffmpeg/ffprobe do plugin) primeiro, para mods que procuram o comando no PATH
        String ffmpegBin = FFmpegPlugin.isAvailable && FFmpegPlugin.binPath != null ? FFmpegPlugin.binPath + ":" : "";
        envMap.put("PATH", ffmpegBin + jreHome + "/bin:" + Os.getenv("PATH"));
        envMap.put("FORCE_VSYNC", String.valueOf(AllSettings.getForceVsync().getValue()));
        envMap.put("AWTSTUB_WIDTH", Integer.toString(CallbackBridge.windowWidth > 0 ? CallbackBridge.windowWidth : CallbackBridge.physicalWidth));
        envMap.put("AWTSTUB_HEIGHT", Integer.toString(CallbackBridge.windowHeight > 0 ? CallbackBridge.windowHeight : CallbackBridge.physicalHeight));
        envMap.put("MOD_ANDROID_RUNTIME", PathManager.DIR_RUNTIME_MOD != null ? PathManager.DIR_RUNTIME_MOD.getAbsolutePath() : "");

        if (AllSettings.getDumpShaders().getValue())
            envMap.put("LIBGL_VGPU_DUMP", "1");
        if (AllSettings.getZinkPreferSystemDriver().getValue())
            envMap.put("POJAV_ZINK_PREFER_SYSTEM_DRIVER", "1");
        if (AllSettings.getVsyncInZink().getValue())
            envMap.put("POJAV_VSYNC_IN_ZINK", "1");
        if (AllSettings.getBigCoreAffinity().getValue() && !PowerSaver.enabled())
            envMap.put("POJAV_BIG_CORE_AFFINITY", "1");
        if (FFmpegPlugin.isAvailable)
            envMap.put("POJAV_FFMPEG_PATH", FFmpegPlugin.executablePath);
    }

    private static void setRendererEnv(Map<String, String> envMap) {
        RendererInterface currentRenderer = Renderers.INSTANCE.getCurrentRenderer();
        String rendererId = currentRenderer.getRendererId();

        if (rendererId.startsWith("opengles2")) {
            envMap.put("LIBGL_ES", "2");
            envMap.put("LIBGL_MIPMAP", "3");
            envMap.put("LIBGL_NOERROR", "1");
            envMap.put("LIBGL_NOINTOVLHACK", "1");
            envMap.put("LIBGL_NORMALIZE", "1");
        }

        envMap.putAll(currentRenderer.getRendererEnv().getValue());

        String eglName = currentRenderer.getRendererEGL();
        if (eglName != null) envMap.put("POJAVEXEC_EGL", eglName);

        envMap.put("POJAV_RENDERER", rendererId);
        if (RendererPluginManager.getSelectedRendererPlugin() != null) return;

        // Renderizadores feitos com o Mesa (Zink, Kopper Zink, VirGL)
        boolean mesaBased = !rendererId.startsWith("opengles") || rendererId.contains("kopper");
        // Cache de shaders do Mesa (Zink e Turnip) numa pasta que o sistema não apaga sozinho (o cacheDir pode ser
        // limpo com pouco espaço). Vale para todos os renderizadores: o Turnip também é usado pelo backend Vulkan do
        // Minecraft 26.x, seja qual for o renderizador OpenGL escolhido. No Android o Mesa deixa esse cache DESLIGADO
        // por padrão (lá quem guarda é o EGL do sistema): sem MESA_SHADER_CACHE_DISABLE=false a pasta ficava vazia e
        // todo shader era compilado de novo a cada abertura. MESA_GLSL_CACHE_DIR abaixo é para Mesas antigos.
        File shaderCache = new File(PathManager.DIR_FILE, "mesa_shader_cache");
        //noinspection ResultOfMethodCallIgnored
        shaderCache.mkdirs();
        envMap.put("MESA_SHADER_CACHE_DIR", shaderCache.getAbsolutePath());
        envMap.put("MESA_SHADER_CACHE_DISABLE", "false");
        envMap.put("MESA_SHADER_CACHE_MAX_SIZE", "512M");
        if (mesaBased && AllSettings.getMesaGlthread().getValue()) envMap.put("mesa_glthread", "true");

        if (!rendererId.startsWith("opengles")) {
            envMap.put("MESA_LOADER_DRIVER_OVERRIDE", "zink");
            envMap.put("MESA_GLSL_CACHE_DIR", PathManager.DIR_CACHE.getAbsolutePath());
            envMap.put("force_glsl_extensions_warn", "true");
            envMap.put("allow_higher_compat_version", "true");
            envMap.put("allow_glsl_extension_directive_midshader", "true");
            envMap.put("LIB_MESA_NAME", loadGraphicsLibraryV2());
        }

        if (!envMap.containsKey("LIBGL_ES")) {
            int glesMajor = getDetectedVersion();
            Logging.i("glesDetect","GLES version detected: "+glesMajor);

            if (glesMajor < 3) {
                //fallback to 2 since it's the minimum for the entire app
                envMap.put("LIBGL_ES","2");
            } else if (rendererId.contains("kopper")) {
                envMap.put("LIBGL_ES", "3"); // o nome do Kopper Zink não segue o padrão "openglesN"
            } else if (rendererId.startsWith("opengles")) {
                envMap.put("LIBGL_ES", rendererId.replace("opengles", "").replace("_5", ""));
            } else {
                // TODO if can: other backends such as Vulkan.
                // Sure, they should provide GLES 3 support.
                envMap.put("LIBGL_ES", "3");
            }
        }
    }

    /** Nome da biblioteca se for o MobileGlues; senão, null. */
    private static String mobileGluesLibName(String graphicsLib) {
        if (graphicsLib == null) return null;
        if (graphicsLib.endsWith("libmobileglues.so")) return "libmobileglues.so";
        return null;
    }

    private static void setMobileGluesEnv(Map<String, String> envMap) {
        String graphicsLib = loadGraphicsLibraryV2();
        String lib = mobileGluesLibName(graphicsLib);
        if (lib == null) return;
        File mgDir = new File(PathManager.DIR_DATA, "MobileGlues");
        envMap.put("MG_DIR_PATH", mgDir.getAbsolutePath());
        // Mesmas variáveis que o Amethyst e o ZalithLauncher2 usam para o MobileGlues (ele é a própria biblioteca de EGL)
        envMap.put("LIBGL_ES", "3");
        envMap.put("LIBGL_EGL", lib);
        envMap.put("POJAVEXEC_EGL", lib);

        writeMobileGluesConfig(new File(mgDir, "config.json"));
    }

    /**
     * Grava o config.json do MobileGlues com as opções da tela Configurações → Gráficos (padrões do
     * ZalithLauncher2). Chaves que não são gerenciadas aqui (ex.: ordem do multidraw) são preservadas.
     */
    private static void writeMobileGluesConfig(File config) {
        try {
            config.getParentFile().mkdirs();
            org.json.JSONObject json;
            try {
                json = new org.json.JSONObject(config.exists() ? Tools.read(config.getAbsolutePath()) : "{}");
            } catch (Exception badJson) {
                json = new org.json.JSONObject();
            }
            json.put("enableANGLE", intOf(AllSettings.getMgAngle().getValue(), 0));
            json.put("enableNoError", intOf(AllSettings.getMgNoError().getValue(), 0));
            json.put("angleDepthClearFixMode", AllSettings.getMgAngleDepthFix().getValue() ? 1 : 0);
            json.put("customGLVersion", intOf(AllSettings.getMgGlVersion().getValue(), 0));
            // 0 MiB = cache desligado (-1 no MobileGlues)
            int cache = AllSettings.getMgGlslCache().getValue();
            json.put("maxGlslCacheSize", cache <= 0 ? -1 : cache);
            json.put("enableExtTimerQuery", AllSettings.getMgTimerQuery().getValue() ? 1 : 0);
            json.put("enableExtComputeShader", AllSettings.getMgComputeShader().getValue() ? 1 : 0);
            json.put("enableExtDirectStateAccess", AllSettings.getMgDsa().getValue() ? 1 : 0);
            json.put("fsr1Setting", intOf(AllSettings.getMgFsr1().getValue(), 0));
            // Multidraw sem desenho indireto: nomes do melhor ao pior separados por vírgula (o MobileGlues só aceita
            // "," ou ";" no config.json; o " > " do log é só exibição). Desligada, as chaves somem e ele volta à ordem dele.
            if (AllSettings.getMgMultidrawSafe().getValue()) {
                json.put("multidrawOrderElementsBaseVertex", "basevertex,unroll");
                json.put("multidrawOrderElements", "unroll");
            } else {
                json.remove("multidrawOrderElementsBaseVertex");
                json.remove("multidrawOrderElements");
            }
            Tools.write(config.getAbsolutePath(), json.toString());
        } catch (Exception e) {
            Logging.e("JREUtils", "Failed to write the MobileGlues config: " + e);
        }
    }

    private static int intOf(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    /** Caminho da camada SimpleFPEWrapper (libSimpleFPEWrapper.so, vem no AAR do launcher). */
    private static String sfpewLibrary() {
        return DIR_NATIVE_LIB + "/libSimpleFPEWrapper.so";
    }

    /**
     * O MobileGlues roda POR TRÁS do SimpleFPEWrapper (como no FoldCraftLauncher, no Amethyst e no ZalithLauncher2): a
     * biblioteca de OpenGL do jogo (LWJGL e SDL) é a da camada, que completa o OpenGL antigo (pipeline fixo) e fala com o
     * MobileGlues (SFPEW_EGL). Com isso o MobileGlues roda TODAS as versões, não só a 1.17+. Vale em qualquer versão,
     * ligado por padrão (Configurações › Gráficos); fica de fora com mods que já fazem esse trabalho (Angelica, Actinium),
     * como o FoldCraft faz. O MobileGlues Light tem o pipeline fixo próprio e não usa a camada.
     */
    private static boolean useSfpew(Version gameVersion) {
        if (gameVersion == null || !AllSettings.getMgSfpew().getValue()) return false;
        String lib = loadGraphicsLibraryV2();
        if (lib == null || !lib.endsWith("libmobileglues.so")) return false; // só o original; o Light não usa o SimpleFPEWrapper
        if (!new File(sfpewLibrary()).isFile()) return false;
        return !hasFpeEmulatorMod(gameVersion);
    }

    /** Mods que emulam o pipeline fixo sozinhos: com eles a camada só atrapalharia (mesma lista do FoldCraft). */
    private static final String[] FPE_EMULATOR_MODS = { "angelica", "actinium" };

    private static boolean hasFpeEmulatorMod(Version gameVersion) {
        File[] mods = new File(gameVersion.getGameDir(), "mods").listFiles();
        if (mods == null) return false;
        for (File mod : mods) {
            String name = mod.getName().toLowerCase(java.util.Locale.ROOT);
            if (!name.endsWith(".jar")) continue; // .disabled não conta
            for (String id : FPE_EMULATOR_MODS) {
                if (name.contains(id)) {
                    Logging.i("JREUtils", "Mod " + mod.getName() + " já emula o OpenGL antigo: SimpleFPEWrapper desligado");
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * O SDL (Minecraft 26.x em diante) escolhe sozinho a biblioteca de OpenGL/EGL, e no Android isso não
     * serve: precisa apontar para a mesma biblioteca do renderizador escolhido. Só define variáveis de
     * ambiente, então versões que usam GLFW não são afetadas.
     */
    private static void setSdlEnv(Map<String, String> envMap, boolean sfpew) {
        String graphicsLib = loadGraphicsLibraryV2();
        if (graphicsLib != null) envMap.put("SDL_OPENGL_LIBRARY", graphicsLib);
        String eglName = envMap.get("POJAVEXEC_EGL");
        String mgLib = mobileGluesLibName(graphicsLib);
        boolean isMobileGlues = mgLib != null;
        // O MobileGlues é o próprio EGL que oferece OpenGL de desktop ao SDL (como no Amethyst), mas aqui o
        // POJAVEXEC_EGL dele não é definido para não mudar o caminho das versões que usam GLFW.
        if (eglName == null && isMobileGlues) eglName = mgLib;
        if (eglName != null) envMap.put("SDL_EGL_LIBRARY", DIR_NATIVE_LIB + "/" + eglName);
        // O hint do SDL_hook (nativo) só vale com POJAVEXEC_EGL; o SDL também lê o hint direto do ambiente
        if (isMobileGlues) envMap.put("SDL_OPENGL_FORCE_SRGB_FRAMEBUFFER", "0");
        if (sfpew) {
            // Como no Amethyst: o SimpleFPEWrapper vira a biblioteca de GL e conversa com o MobileGlues.
            // Na versão nova da camada (a do ZalithLauncher2, que escolhe o modo de contexto EGL sozinha), o SDL também
            // cria os contextos por ela: o EGL "de verdade" (MobileGlues) vai para SFPEW_EGL e a camada vira o EGL do SDL.
            String realEgl = envMap.get("SDL_EGL_LIBRARY");
            envMap.put("SFPEW_EGL", realEgl != null ? realEgl : DIR_NATIVE_LIB + "/libmobileglues.so");
            envMap.put("SDL_OPENGL_LIBRARY", sfpewLibrary());
            envMap.put("SDL_EGL_LIBRARY", sfpewLibrary());
        }
    }

    private static void setCustomEnv(Map<String, String> envMap) throws Throwable {
        File customEnvFile = PathManager.FILE_CUSTOM_ENV;
        if (customEnvFile.exists() && customEnvFile.isFile()) {
            BufferedReader reader = new BufferedReader(new FileReader(customEnvFile));
            String line;
            while ((line = reader.readLine()) != null) {
                int index = line.indexOf("=");
                envMap.put(line.substring(0, index), line.substring(index + 1));
            }
            reader.close();
        }
    }

    private static void checkAndUsedJSPH(Map<String, String> envMap, final Runtime runtime) {
        boolean onUseJSPH = runtime.javaVersion > 11;
        if (!onUseJSPH) return;
        File dir = new File(DIR_NATIVE_LIB);
        if (!dir.isDirectory()) return;
        String jsphName = runtime.javaVersion == 17 ? "libjsph17" : "libjsph21";
        File[] files = dir.listFiles((dir1, name) -> name.startsWith(jsphName));
        if (files != null && files.length > 0) {
            String libName = DIR_NATIVE_LIB + "/" + jsphName + ".so";
            envMap.put("JSP", libName);
        }
    }

    private static void setEnv(String jreHome, final Runtime runtime, Version gameVersion) throws Throwable {
        Map<String, String> envMap = new ArrayMap<>();
        setJavaEnv(envMap, jreHome);
        setCustomEnv(envMap);

        if (gameVersion != null) {
            checkAndUsedJSPH(envMap, runtime);

            VersionInfo versionInfo = gameVersion.getVersionInfo();
            if (versionInfo != null && versionInfo.getLoaderInfo() != null) {
                for (VersionInfo.LoaderInfo loaderInfo : versionInfo.getLoaderInfo()) {
                    if (loaderInfo.getLoaderEnvKey() != null) {
                        envMap.put(loaderInfo.getLoaderEnvKey(), "1");
                    }
                }
            }

            if (Renderers.INSTANCE.isCurrentRendererValid()) {
                setRendererEnv(envMap);
                setMobileGluesEnv(envMap);
                boolean sfpew = useSfpew(gameVersion);
                setSdlEnv(envMap, sfpew);
                if (sfpew) {
                    // Versões com GLFW (até a 1.21): o egl_bridge nativo cria o contexto e mostra o quadro pela camada
                    // (egl_loader.c, SFPEW_LAYER) e ela acha o EGL de verdade (o MobileGlues) por SFPEW_EGL
                    envMap.put("SFPEW_LAYER", "1");
                    if (!envMap.containsKey("SFPEW_EGL")) envMap.put("SFPEW_EGL", DIR_NATIVE_LIB + "/libmobileglues.so");
                }
            }

            envMap.put("ZALITH_VERSION_CODE", String.valueOf(ZHTools.getVersionCode()));
        }

        for (Map.Entry<String, String> env : envMap.entrySet()) {
            Logger.appendToLog("Added custom env: " + env.getKey() + "=" + env.getValue());
            try {
                Os.setenv(env.getKey(), env.getValue(), true);
            }catch (NullPointerException exception){
                Logging.e("JREUtils", exception.toString());
            }
        }
    }

    private static void initGraphicAndSoundEngine(boolean renderer) {
        dlopen(DIR_NATIVE_LIB + "/libopenal.so");
        if (!renderer) return;

        String rendererLib = loadGraphicsLibraryV2();
        RendererPlugin customRenderer = RendererPluginManager.getSelectedRendererPlugin();

        if (customRenderer != null) {
            customRenderer.getDlopen().forEach(lib -> dlopen(customRenderer.getPath() + "/" + lib));
        }

        if (!dlopen(rendererLib) && !dlopen(findInLdLibPath(rendererLib))) {
            Logging.e("RENDER_LIBRARY", "Failed to load renderer " + rendererLib);
        }
    }

    private static void launchJavaVM(
            final AppCompatActivity activity,
            final Runtime runtime,
            String runtimeHome,
            Version gameVersion,
            final List<String> JVMArgs,
            final String userArgsString
    ) {
        List<String> userArgs = getJavaArgs(runtimeHome, userArgsString);
        //Remove arguments that can interfere with the good working of the launcher
        purgeArg(userArgs,"-Xms");
        purgeArg(userArgs,"-Xmx");
        purgeArg(userArgs,"-d32");
        purgeArg(userArgs,"-d64");
        purgeArg(userArgs, "-Xint");
        purgeArg(userArgs, "-XX:+UseTransparentHugePages");
        purgeArg(userArgs, "-XX:+UseLargePagesInMetaspace");
        purgeArg(userArgs, "-XX:+UseLargePages");
        purgeArg(userArgs, "-Dorg.lwjgl.opengl.libname");
        // Don't let the user specify a custom Freetype library (as the user is unlikely to specify a version compiled for Android)
        purgeArg(userArgs, "-Dorg.lwjgl.freetype.libname");
        // Overridden by us to specify the exact number of cores that the android system has
        purgeArg(userArgs, "-XX:ActiveProcessorCount");

        // No jogo o MioLibPatcher vem do LaunchArgs, depois do agente do cacio (a ordem que o MioLibPatcher atual pede);
        // aqui ele só entra quando os argumentos não o trazem (instaladores e outros .jar)
        boolean hasMioAgent = false;
        for (String a : JVMArgs) if (a.startsWith("-javaagent:") && a.contains("MioLibPatcher")) { hasMioAgent = true; break; }
        if (!hasMioAgent) userArgs.add("-javaagent:" + LibPath.MIO_LIB_PATCHER.getAbsolutePath());

        //Add automatically generated args
        // A instância pode ter RAM própria (otimizador / tela da instância); instaladores (sem versão) usam a global
        int ramMb = gameVersion != null ? gameVersion.getRamAllocation() : AllSettings.getRamAllocation().getValue().getValue();
        userArgs.add("-Xms" + ramMb + "M");
        userArgs.add("-Xmx" + ramMb + "M");
        if (Renderers.INSTANCE.isCurrentRendererValid()) userArgs.add("-Dorg.lwjgl.opengl.libname=" + (useSfpew(gameVersion) ? sfpewLibrary() : loadGraphicsLibraryV2()));

        // Force LWJGL to use the Freetype library intended for it, instead of using the one
        // that we ship with Java (since it may be older than what's needed)
        userArgs.add("-Dorg.lwjgl.freetype.libname="+ Tools.lwjglNativesDir + "/libfreetype.so");

        // Our spirv-cross is compiled shared, so it gets named shared.
        userArgs.add("-Dorg.lwjgl.spvc.libname=spirv-cross-c-shared");
        // We don't have jemalloc for our LWJGL so set the allocator to system to avoid error logs
        userArgs.add("-Dorg.lwjgl.system.allocator=system");

        // Some phones are not using the right number of cores, fix that
        userArgs.add("-XX:ActiveProcessorCount=" + java.lang.Runtime.getRuntime().availableProcessors());

        // Log das pausas do coletor de lixo (um arquivo de até 1 MB, gc.log, ao lado do latestlog.txt). Sem ele não dá
        // para saber se uma queda de FPS veio do GC; com ele cada pausa aparece com a duração. Não entra se o usuário já
        // definiu o próprio -Xlog nos argumentos.
        boolean hasXlog = false;
        boolean hasMetaspace = false;
        boolean hasErrorFile = false;
        for (String a : userArgs) {
            if (a.startsWith("-Xlog")) hasXlog = true;
            if (a.startsWith("-XX:MetaspaceSize")) hasMetaspace = true;
            if (a.startsWith("-XX:ErrorFile")) hasErrorFile = true;
        }
        // Coletor de lixo: fica no padrão do Java (G1 com meta de pausa de 200 ms), como nos outros launchers. A meta de
        // 40 ms com teto de 25% para a geração jovem só foi medida no Poco X3 Pro; em celulares mais fracos a cópia não
        // cabe em 40 ms, o G1 encolhe a geração jovem ao mínimo e passa a coletar várias vezes por segundo (travadinhas
        // constantes e menos FPS). Quem quiser ajustar ainda pode pôr as flags nos argumentos da JVM.
        // O Java 8 não conhece o -Xlog: sem isto ele se recusaria a abrir
        userArgs.add("-XX:+IgnoreUnrecognizedVMOptions");
        // Metaspace inicial maior: ao abrir, o Minecraft carrega dezenas de milhares de classes e o Metaspace pequeno do
        // padrão disparava 6 a 8 coletas "Metadata GC Threshold" (ciclos concorrentes inteiros) só durante o carregamento
        if (!hasMetaspace) userArgs.add("-XX:MetaspaceSize=256m");
        // Relatório de erro fatal da JVM (hs_err) num lugar fixo: todo "sinal fatal 6" é a JVM chamando abort() depois
        // de escrever esse arquivo, e sem ele não dá para saber se foi falta de memória nativa ou um .so que quebrou.
        // A tela de erro mostra o resumo dele. Só os 3 mais novos ficam (cada um passa fácil de 100 KB).
        if (!hasErrorFile) {
            com.matheustgp.brasillauncher.crash.JvmFatalReport.prune(PathManager.DIR_FILE, 3);
            userArgs.add("-XX:ErrorFile=" + new File(PathManager.DIR_FILE, "hs_err_pid%p.log").getAbsolutePath());
        }
        if (!hasXlog) userArgs.add("-Xlog:gc:file=" + new File(PathManager.DIR_FILE, "gc.log").getAbsolutePath() + ":uptime:filecount=1,filesize=1048576");

        userArgs.addAll(JVMArgs);
        activity.runOnUiThread(() -> Toast.makeText(activity, activity.getString(R.string.autoram_info_msg, AllSettings.getRamAllocation().getValue().getValue()), Toast.LENGTH_SHORT).show());
        System.out.println(JVMArgs);
        for (int i = 0; i < userArgs.size(); i++) {
            String arg = userArgs.get(i);
            if (arg.startsWith("--accessToken")) {
                i += 1;
            }
            Logger.appendToLog("JVMArg: " + arg);
        }

        setupExitMethod(activity.getApplication());
        initializeGameExitHook();
        chdir(gameVersion == null ? ProfilePathHome.getGameHome() : gameVersion.getGameDir().getAbsolutePath());
        userArgs.add(0,"java"); //argv[0] is the program name according to C standard.

        final int exitCode = VMLauncher.launchJVM(userArgs.toArray(new String[0]));
        Logger.appendToLog("Java Exit code: " + exitCode);
        // A JVM terminou por conta própria (com ou sem erro, que é mostrado logo abaixo): não é um fechamento sem aviso
        com.matheustgp.brasillauncher.game.GameExitWatch.markEnded();
        if (exitCode != 0) {
            ErrorActivity.showExitMessage(activity, exitCode, false);
        }
        EventBus.getDefault().post(new JvmExitEvent(exitCode));
        if (activity instanceof com.matheustgp.brasillauncher.GameActivity) {
            // Minecraft 26.2+ sai terminando o main (sem System.exit), então o hook de exit() não dispara e o
            // processo do jogo ficava vivo na última imagem. Remove a Activity do sistema e encerra o processo
            // (SIGKILL: sem rodar o exit() completo, que abortava por mutex já destruído).
            com.matheustgp.brasillauncher.GameActivity.finishForProcessExit();
            android.os.Process.killProcess(android.os.Process.myPid());
        }
    }

    public static void launchWithUtils(
            final AppCompatActivity activity,
            final Runtime runtime,
            Version gameVersion,
            final List<String> JVMArgs,
            final String userArgsString
    ) throws Throwable {
        String runtimeHome = MultiRTUtils.getRuntimeHome(runtime.name).getAbsolutePath();

        relocateLibPath(runtime, runtimeHome);

        initLdLibraryPath(runtimeHome);

        setEnv(runtimeHome, runtime, gameVersion);

        initJavaRuntime(runtimeHome);

        initGraphicAndSoundEngine(gameVersion != null);

        launchJavaVM(activity, runtime, runtimeHome, gameVersion, JVMArgs, userArgsString);
    }

    /**
     *  Gives an argument list filled with both the user args
     *  and the auto-generated ones (eg. the window resolution).
     * @return A list filled with args.
     */
    // java arguments
    public static List<String> getJavaArgs(
            String runtimeHome,
            String userArgumentsString
    ) {
        List<String> userArguments = parseJavaArguments(userArgumentsString);
        String resolvFile;
        resolvFile = new File(PathManager.DIR_DATA,"resolv.conf").getAbsolutePath();

        Map<String, String> overridableArguments = new LinkedHashMap<>();
        overridableArguments.put("java.home", runtimeHome);
        overridableArguments.put("java.io.tmpdir", PathManager.DIR_CACHE.getAbsolutePath());
        overridableArguments.put("jna.boot.library.path", DIR_NATIVE_LIB);
        overridableArguments.put("user.home", ProfilePathManager.INSTANCE.getCurrentPath());
        overridableArguments.put("user.timezone", TimeZone.getDefault().getID());
        overridableArguments.put("os.name", "Linux");
        overridableArguments.put("os.version", "Android-" + Build.VERSION.RELEASE);
        overridableArguments.put("pojav.path.minecraft", ProfilePathHome.getGameHome());
        overridableArguments.put("pojav.path.private.account", PathManager.DIR_ACCOUNT_NEW);
        overridableArguments.put("org.lwjgl.vulkan.libname", "libvulkan.so");
        // Pasta de natives da versão, para o jogo 3.4.x carregar a liblwjgl.so certa
        overridableArguments.put("org.lwjgl.librarypath", Tools.lwjglNativesDir);
        if (CustomResolution.isActive()) {
            // Resolução personalizada (experimental): a janela do jogo tem o tamanho escolhido
            overridableArguments.put("glfwstub.windowWidth", String.valueOf(AllStaticSettings.customWidth));
            overridableArguments.put("glfwstub.windowHeight", String.valueOf(AllStaticSettings.customHeight));
        } else {
            overridableArguments.put("glfwstub.windowWidth", String.valueOf(
                    Tools.getDisplayFriendlyRes(
                            currentDisplayMetrics.widthPixels,
                            PowerSaver.ratio() / 100F)
                    )
            );

            overridableArguments.put("glfwstub.windowHeight", String.valueOf(
                    Tools.getDisplayFriendlyRes(
                            currentDisplayMetrics.heightPixels,
                            PowerSaver.ratio() / 100F
                    ))
            );
        }
        overridableArguments.put("glfwstub.initEgl", "false");
        overridableArguments.put("ext.net.resolvPath", resolvFile);

        // Segurança Log4j
        overridableArguments.put("log4j2.formatMsgNoLookups", "true");
        overridableArguments.put("java.rmi.server.useCodebaseOnly", "true");
        overridableArguments.put("com.sun.jndi.rmi.object.trustURLCodebase", "false");
        overridableArguments.put("com.sun.jndi.cosnaming.object.trustURLCodebase", "false");
        overridableArguments.put("net.minecraft.clientmodname", InfoDistributor.LAUNCHER_NAME);

        // Forge/FML
        overridableArguments.put("fml.earlyprogresswindow", "false");
        overridableArguments.put("fml.ignoreInvalidMinecraftCertificates", "true");
        overridableArguments.put("fml.ignorePatchDiscrepancies", "true");
        overridableArguments.put("loader.disable_forked_guis", "true");
        overridableArguments.put("jdk.lang.Process.launchMechanism", "FORK");
        overridableArguments.put("sodium.checks.issue2561", "false");
        // Texto do jogo sempre em UTF-8 (Android não tem locale de JVM definido; mods da linha FTB não iniciavam). Como no
        // ZalithLauncher2 (commit 07550b01). O log do jogo já é lido como UTF-8 (stdio_is.c).
        overridableArguments.put("file.encoding", "UTF-8");
        overridableArguments.put("sun.stdout.encoding", "UTF-8");
        overridableArguments.put("sun.stderr.encoding", "UTF-8");

        List<String> additionalArguments = new ArrayList<>();
        for (Map.Entry<String, String> entry : overridableArguments.entrySet()) {
            String arg = "-D" + entry.getKey() + "=" + entry.getValue();
            String strippedArg = arg.substring(0, arg.indexOf('='));

            boolean overridden = false;
            for (String userArg : userArguments) {
                if (userArg.startsWith(strippedArg)) {
                    overridden = true;
                    break;
                }
            }

            if (overridden) {
                Logging.i("ArgProcessor", "Arg skipped: " + arg);
            } else {
                additionalArguments.add(arg);
            }
        }

        userArguments.addAll(additionalArguments);
        return userArguments;
    }


    /**
     * Parse and separate java arguments in a user friendly fashion
     * It supports multi line and absence of spaces between arguments
     * The function also supports auto-removal of improper arguments, although it may miss some.
     *
     * @param args The un-parsed argument list.
     * @return Parsed args as an ArrayList
     */
    public static ArrayList<String> parseJavaArguments(String args){
        ArrayList<String> parsedArguments = new ArrayList<>(0);
        args = args.trim().replace(" ", "");
        //For each prefixes, we separate args.
        String[] separators = new String[]{"-XX:-","-XX:+", "-XX:","--", "-D", "-X", "-javaagent:", "-verbose"};
        for (String prefix : separators){
            while (true) {
                int start = args.indexOf(prefix);
                if (start == -1) break;
                //Get the end of the current argument by checking the nearest separator
                int end = -1;
                for (String separator: separators) {
                    int tempEnd = args.indexOf(separator, start + prefix.length());
                    if (tempEnd == -1) continue;
                    if (end == -1) {
                        end = tempEnd;
                        continue;
                    }
                    end = Math.min(end, tempEnd);
                }
                //Fallback
                if (end == -1) end = args.length();

                //Extract it
                String parsedSubString = args.substring(start, end);
                args = args.replace(parsedSubString, "");

                //Check if two args aren't bundled together by mistake
                if (parsedSubString.indexOf('=') == parsedSubString.lastIndexOf('=')) {
                    int arraySize = parsedArguments.size();
                    if (arraySize > 0) {
                        String lastString = parsedArguments.get(arraySize - 1);
                        // Looking for list elements
                        if (lastString.charAt(lastString.length() - 1) == ',' ||
                                parsedSubString.contains(",")) {
                            parsedArguments.set(arraySize - 1, lastString + parsedSubString);
                            continue;
                        }
                    }
                    parsedArguments.add(parsedSubString);
                }
                else Logging.w("JAVA ARGS PARSER", "Removed improper arguments: " + parsedSubString);
            }
        }
        return parsedArguments;
    }

    /**
     * Open the render library in accordance to the settings.
     * It will fallback if it fails to load the library.
     * @return The name of the loaded library
     */
    public static String loadGraphicsLibraryV2(){
        if (!Renderers.INSTANCE.isCurrentRendererValid()) return null;
        else {
            RendererPlugin rendererPlugin = RendererPluginManager.getSelectedRendererPlugin();
            if (rendererPlugin != null) {
                return rendererPlugin.getPath() + "/" + rendererPlugin.getGlName();
            } else {
                return Renderers.INSTANCE.getCurrentRenderer().getRendererLibrary();
            }
        }
    }

    /**
     * Remove the argument from the list, if it exists
     * If the argument exists multiple times, they will all be removed.
     * @param argList The argument list to purge
     * @param argStart The argument to purge from the list.
     */
    private static void purgeArg(List<String> argList, String argStart) {
        argList.removeIf(arg -> arg.startsWith(argStart));
    }
    private static final int EGL_OPENGL_ES_BIT = 0x0001;
    private static final int EGL_OPENGL_ES2_BIT = 0x0004;
    private static final int EGL_OPENGL_ES3_BIT_KHR = 0x0040;
    @SuppressWarnings("SameParameterValue")
    private static boolean hasExtension(String extensions, String name) {
        int start = extensions.indexOf(name);
        while (start >= 0) {
            // check that we didn't find a prefix of a longer extension name
            int end = start + name.length();
            if (end == extensions.length() || extensions.charAt(end) == ' ') {
                return true;
            }
            start = extensions.indexOf(name, end);
        }
        return false;
    }

    public static int getDetectedVersion() {
        /*
         * Get all the device configurations and check the EGL_RENDERABLE_TYPE attribute
         * to determine the highest ES version supported by any config. The
         * EGL_KHR_create_context extension is required to check for ES3 support; if the
         * extension is not present this test will fail to detect ES3 support. This
         * effectively makes the extension mandatory for ES3-capable devices.
         */
        EGL10 egl = (EGL10) EGLContext.getEGL();
        EGLDisplay display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
        int[] numConfigs = new int[1];
        if (egl.eglInitialize(display, null)) {
            try {
                boolean checkES3 = hasExtension(egl.eglQueryString(display, EGL10.EGL_EXTENSIONS),
                        "EGL_KHR_create_context");
                if (egl.eglGetConfigs(display, null, 0, numConfigs)) {
                    EGLConfig[] configs = new EGLConfig[numConfigs[0]];
                    if (egl.eglGetConfigs(display, configs, numConfigs[0], numConfigs)) {
                        int highestEsVersion = 0;
                        int[] value = new int[1];
                        for (int i = 0; i < numConfigs[0]; i++) {
                            if (egl.eglGetConfigAttrib(display, configs[i],
                                    EGL10.EGL_RENDERABLE_TYPE, value)) {
                                if (checkES3 && ((value[0] & EGL_OPENGL_ES3_BIT_KHR) ==
                                        EGL_OPENGL_ES3_BIT_KHR)) {
                                    if (highestEsVersion < 3) highestEsVersion = 3;
                                } else if ((value[0] & EGL_OPENGL_ES2_BIT) == EGL_OPENGL_ES2_BIT) {
                                    if (highestEsVersion < 2) highestEsVersion = 2;
                                } else if ((value[0] & EGL_OPENGL_ES_BIT) == EGL_OPENGL_ES_BIT) {
                                    if (highestEsVersion < 1) highestEsVersion = 1;
                                }
                            } else {
                                Logging.w("glesDetect", "Getting config attribute with "
                                        + "EGL10#eglGetConfigAttrib failed "
                                        + "(" + i + "/" + numConfigs[0] + "): "
                                        + egl.eglGetError());
                            }
                        }
                        return highestEsVersion;
                    } else {
                        Logging.e("glesDetect", "Getting configs with EGL10#eglGetConfigs failed: "
                                + egl.eglGetError());
                        return -1;
                    }
                } else {
                    Logging.e("glesDetect", "Getting number of configs with EGL10#eglGetConfigs failed: "
                            + egl.eglGetError());
                    return -2;
                }
            } finally {
                egl.eglTerminate(display);
            }
        } else {
            Logging.e("glesDetect", "Couldn't initialize EGL.");
            return -3;
        }
    }
    public static native int chdir(String path);
    public static native boolean dlopen(String libPath);
    public static native void setLdLibraryPath(String ldLibraryPath);
    public static native void setupBridgeWindow(Object surface);
    public static native void releaseBridgeWindow();
    public static native void initializeGameExitHook();
    public static native void setupExitMethod(Context context);
    // Obtain AWT screen pixels to render on Android SurfaceView
    /** Preenche {@code outArray} com o quadro da tela AWT. Retorna os pixels do quadro, -1 se não há, ou o tamanho necessário se {@code outArray} for pequeno. */
    public static native int renderAWTScreenFrame(int[] outArray);
    static {
        System.loadLibrary("exithook");
        System.loadLibrary("pojavexec");
        System.loadLibrary("pojavexec_awt");
    }
}
