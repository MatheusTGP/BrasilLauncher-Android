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

    /**
     * Carrega a lista de versões na thread atual (nunca chamar na thread de UI): usa a que já está em memória, senão o
     * arquivo salvo, e só baixa do servidor se não houver nenhuma das duas ou se ela não tiver a versão pedida.
     * @param requiredVersion versão que precisa constar na lista (ou null); se faltar, tenta baixar uma lista mais nova
     */
    @Nullable
    public static JMinecraftVersionList loadBlocking(@Nullable String requiredVersion) {
        JMinecraftVersionList list = cached;
        File versionFile = new File(PathManager.FILE_VERSION_LIST);
        if (list == null && versionFile.isFile()) {
            try (FileReader reader = new FileReader(versionFile)) {
                list = Tools.GLOBAL_GSON.fromJson(new JsonReader(reader), JMinecraftVersionList.class);
            } catch (Exception e) {
                Logging.e("AsyncVersionList", Tools.printToString(e));
                list = null;
            }
        }
        if (list == null || list.versions == null || (requiredVersion != null && !contains(list, requiredVersion))) {
            // Lista ausente ou antiga (ex.: versão lançada depois do último download da lista): busca a atual
            JMinecraftVersionList downloaded = new AsyncVersionList().downloadVersionList();
            if (downloaded != null) list = downloaded;
        }
        if (list != null && list.versions != null) {
            cached = list;
            cachedStamp = versionFile.lastModified();
            return list;
        }
        return null;
    }

    private static boolean contains(JMinecraftVersionList list, String id) {
        for (JMinecraftVersionList.Version version : list.versions) {
            if (version != null && id.equals(version.id)) return true;
        }
        return false;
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
