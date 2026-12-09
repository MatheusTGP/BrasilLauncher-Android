package net.kdt.pojavlaunch.tasks;

import com.matheustgp.brasillauncher.event.MinecraftVersionValueEvent;

import net.kdt.pojavlaunch.JMinecraftVersionList;

import org.greenrobot.eventbus.EventBus;

public class AsyncMinecraftDownloader {
    /**
     * A versão na lista oficial já carregada em memória, sem acessar disco nem rede (pode ser chamado na thread de UI).
     * Antes só olhava um evento "sticky" que nunca era publicado, então sempre devolvia null.
     */
    public static JMinecraftVersionList.Version getListedVersion(String versionString) {
        return findVersion(getJMinecraftVersionList(), versionString);
    }

    /**
     * Igual a {@link #getListedVersion}, mas carrega (ou baixa) a lista se preciso. Só em thread de segundo plano.
     */
    public static JMinecraftVersionList.Version getListedVersionBlocking(String versionString) {
        JMinecraftVersionList.Version version = getListedVersion(versionString);
        if (version != null) return version;
        return findVersion(AsyncVersionList.loadBlocking(versionString), versionString);
    }

    private static JMinecraftVersionList.Version findVersion(JMinecraftVersionList versionList, String versionString) {
        if (versionList == null || versionList.versions == null || versionString == null) return null;
        for (JMinecraftVersionList.Version version : versionList.versions) {
            if (version != null && versionString.equals(version.id)) return version;
        }
        return null;
    }

    private static JMinecraftVersionList getJMinecraftVersionList() {
        MinecraftVersionValueEvent event = EventBus.getDefault().getStickyEvent(MinecraftVersionValueEvent.class);
        if (event != null && event.getList() != null) return event.getList();
        return AsyncVersionList.getCached();
    }

    public interface DoneListener{
        void onDownloadDone();
        void onDownloadFailed(Throwable throwable);
    }
}
