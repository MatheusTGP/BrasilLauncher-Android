package net.kdt.pojavlaunch.tasks;

import static net.kdt.pojavlaunch.utils.DownloadUtils.downloadString;

import androidx.annotation.Nullable;

import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.task.Task;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.ZHTools;
import com.matheustgp.brasillauncher.utils.path.UrlManager;

import net.kdt.pojavlaunch.JMinecraftVersionList;
import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class AsyncVersionList {
    /**
     * A última lista lida (e a data do arquivo de onde veio). A tela Versões é recriada a cada visita: sem isso o
     * manifesto inteiro (centenas de versões) era lido e interpretado de novo toda vez, e a lista aparecia atrasada.
     */
    private static volatile JMinecraftVersionList cached;
    private static volatile long cachedStamp;

    /** A lista já carregada nesta sessão do app, ou null (aí use {@link #getVersionList}). */
    @Nullable
    public static JMinecraftVersionList getCached() {
        return cached;
    }

    // Pega a lista de versões online ou localmente
    public void getVersionList(@Nullable VersionDoneListener listener, boolean secondPass){
        Task.runTask(() -> {
            File versionFile = new File(PathManager.FILE_VERSION_LIST);
            JMinecraftVersionList versionList = null;
            try {
                if (!versionFile.exists() || (ZHTools.getCurrentTimeMillis() > versionFile.lastModified() + 86400000)) {
                    versionList = downloadVersionList();
                }
            } catch (Exception e) {
                Logging.e("AsyncVersionList", "Refreshing version list failed :" + e);
                Logging.e("GetVersionList", Tools.printToString(e));
            }

            // Mesmo arquivo da última leitura: reaproveita a lista já interpretada
            if (versionList == null && cached != null && versionFile.lastModified() == cachedStamp) {
                versionList = cached;
            }
            // Fallback when no network or not needed
            if (versionList == null) {
                try {
                    versionList = Tools.GLOBAL_GSON.fromJson(new JsonReader(new FileReader(versionFile)), JMinecraftVersionList.class);
                } catch (FileNotFoundException e) {
                    Logging.e("File Not Found", Tools.printToString(e));
                } catch (JsonIOException | JsonSyntaxException e) {
                    Logging.e("AsyncVersionList", Tools.printToString(e));
                    versionFile.delete();
                    if (!secondPass) getVersionList(listener, true);
                }
            }

            if (versionList != null) {
                cached = versionList;
                cachedStamp = versionFile.lastModified();
            }
            if (listener != null) listener.onVersionDone(versionList);
            return null;
        }).execute();
    }


    private JMinecraftVersionList downloadVersionList() {
        try {
            Logging.i("ExtVL", "Syncing to external: " + UrlManager.URL_MINECRAFT_VERSION_REPOS);
            String jsonString = downloadString(UrlManager.URL_MINECRAFT_VERSION_REPOS);

            if (jsonString.trim().isEmpty()) {
                throw new IOException("Received empty version list");
            }

            JMinecraftVersionList list = Tools.GLOBAL_GSON.fromJson(jsonString, JMinecraftVersionList.class);
            if (list == null || list.versions == null) {
                throw new IOException("Failed to parse version list");
            }

            Logging.i(
                    "ExtVL",
                    "Downloaded version list, len=" + list.versions.length
            );
            try (FileOutputStream fos = new FileOutputStream(PathManager.FILE_VERSION_LIST)) {
                fos.write(
                        jsonString.getBytes(StandardCharsets.UTF_8)
                );
            }

            return list;
        } catch (Exception e) {
            Logging.e("AsyncVersionList", Tools.printToString(e));
            return null;
        }
    }

    public interface VersionDoneListener{
        void onVersionDone(JMinecraftVersionList versions);
    }

}
