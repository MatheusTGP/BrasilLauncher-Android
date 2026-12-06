package net.kdt.pojavlaunch;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.system.Os;

import com.matheustgp.brasillauncher.utils.Logging;

import java.io.File;

public class FFmpegPlugin {
    private static final String PLUGIN_PACKAGE_NAME = "net.kdt.pojavlaunch.ffmpeg";
    private static final String BIN_DIR_NAME = "ffmpeg_bin";
    // Nome do comando padrão -> arquivo real dentro do plugin
    private static final String[][] EXPOSED_EXECUTABLES = {
            {"ffmpeg", "libffmpeg.so"},
            {"ffprobe", "libffprobe.so"}
    };

    public static boolean isAvailable = false;
    public static String libraryPath;
    public static String executablePath;
    public static String binPath;

    public static void discover(Context context) {
        // Zera o estado: se o plugin foi desinstalado, não manter o resultado da descoberta anterior.
        isAvailable = false;
        libraryPath = null;
        executablePath = null;
        binPath = null;
        PackageManager manager = context.getPackageManager();
        try {
            PackageInfo ffmpegPluginInfo;
            try {
                ffmpegPluginInfo = manager.getPackageInfo(PLUGIN_PACKAGE_NAME, PackageManager.GET_SHARED_LIBRARY_FILES);
            } catch (PackageManager.NameNotFoundException e) {
                // Plugin não instalado: caso normal, sem stacktrace no log.
                return;
            }
            libraryPath = ffmpegPluginInfo.applicationInfo.nativeLibraryDir;
            File ffmpegExecutable = new File(libraryPath, "libffmpeg.so");
            executablePath = ffmpegExecutable.getAbsolutePath();
            // Older plugin versions still have the old executable location
            isAvailable = ffmpegExecutable.exists();
            if (isAvailable) createPathLinks(new File(context.getFilesDir(), BIN_DIR_NAME), libraryPath);
        } catch (Exception e) {
            Logging.i("FFmpegPlugin", "Failed to discover plugin", e);
        }
    }

    /**
     * Cria symlinks com os nomes padrão (ffmpeg, ffprobe) apontando para os executáveis do plugin,
     * para que mods que procuram o comando no PATH (ex.: Frameback) o encontrem.
     * Porta do ZalithLauncher2 508d1ba5.
     */
    private static void createPathLinks(File binDir, String libDir) {
        try {
            if (!binDir.isDirectory() && !binDir.mkdirs()) {
                throw new IllegalStateException("Failed to create " + binDir);
            }
            for (String[] entry : EXPOSED_EXECUTABLES) {
                File link = new File(binDir, entry[0]);
                File target = new File(libDir, entry[1]);
                if (!target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    link.delete();
                    continue;
                }
                String linked = null;
                try {
                    linked = Os.readlink(link.getAbsolutePath());
                } catch (Exception ignored) {
                }
                // Recria o link se faltar ou apontar para outro lugar (ex.: plugin reinstalado em outro diretório)
                if (!target.getAbsolutePath().equals(linked)) {
                    //noinspection ResultOfMethodCallIgnored
                    link.delete();
                    Os.symlink(target.getAbsolutePath(), link.getAbsolutePath());
                }
            }
            binPath = binDir.getAbsolutePath();
        } catch (Exception e) {
            binPath = null;
            Logging.w("FFmpegPlugin", "Failed to expose plugin executables in PATH", e);
        }
    }
}
