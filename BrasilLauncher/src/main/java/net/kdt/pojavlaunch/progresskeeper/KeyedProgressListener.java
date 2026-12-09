package net.kdt.pojavlaunch.progresskeeper;

/**
 * Recebe o progresso de todas as tarefas, dizendo de qual chave veio cada evento. Serve para quem mostra várias
 * tarefas ao mesmo tempo (ex.: dois downloads de versão), cada uma com a sua própria chave.
 */
public interface KeyedProgressListener {
    void onProgressStarted(String progressRecord);
    void onProgressUpdated(String progressRecord, int progress, int resid, Object... va);
    void onProgressEnded(String progressRecord);
}
