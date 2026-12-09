package net.kdt.pojavlaunch.progresskeeper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class ProgressKeeper {
    private static final HashMap<String, List<ProgressListener>> sProgressListeners = new HashMap<>();
    private static final HashMap<String, ProgressState> sProgressStates = new HashMap<>();
    private static final List<TaskCountListener> sTaskCountListeners = new ArrayList<>();
    private static final List<KeyedProgressListener> sKeyedListeners = new ArrayList<>();
    private static final AtomicInteger sUniqueKeyCounter = new AtomicInteger();

    /** Cria uma chave só para uma tarefa, a partir de uma chave base (ex.: download_minecraft#3). */
    public static String uniqueKey(String baseKey) {
        return baseKey + "#" + sUniqueKeyCounter.incrementAndGet();
    }

    public static synchronized void submitProgress(String progressRecord, int progress, int resid, Object... va) {
        ProgressState progressState = sProgressStates.get(progressRecord);
        boolean shouldCallStarted = progressState == null;
        boolean shouldCallEnded = resid == -1 && progress == -1;
        if (shouldCallEnded) {
            shouldCallStarted = false;
            sProgressStates.remove(progressRecord);
            updateTaskCount();
        } else if(shouldCallStarted){
            sProgressStates.put(progressRecord, (progressState = new ProgressState()));
            updateTaskCount();
        }
        if(progressState != null) {
            progressState.progress = progress;
            progressState.resid = resid;
            progressState.varArg = va;
        }

        List<ProgressListener> progressListeners = sProgressListeners.get(progressRecord);
        if(progressListeners != null)
            for(ProgressListener listener : progressListeners) {
                if (shouldCallEnded) {
                    listener.onProgressEnded();
                } else {
                    if (shouldCallStarted) {
                        listener.onProgressStarted();
                    }

                    listener.onProgressUpdated(progress, resid, va);
                }
            }
        for (KeyedProgressListener listener : new ArrayList<>(sKeyedListeners)) {
            if (shouldCallEnded) {
                listener.onProgressEnded(progressRecord);
            } else {
                if (shouldCallStarted) listener.onProgressStarted(progressRecord);
                listener.onProgressUpdated(progressRecord, progress, resid, va);
            }
        }
    }

    public static synchronized void addKeyedListener(KeyedProgressListener listener) {
        if (sKeyedListeners.contains(listener)) return;
        for (Map.Entry<String, ProgressState> entry : sProgressStates.entrySet()) {
            ProgressState state = entry.getValue();
            if (state.resid == -1 && state.progress == -1) continue;
            listener.onProgressStarted(entry.getKey());
            listener.onProgressUpdated(entry.getKey(), state.progress, state.resid, state.varArg);
        }
        sKeyedListeners.add(listener);
    }

    public static synchronized void removeKeyedListener(KeyedProgressListener listener) {
        sKeyedListeners.remove(listener);
    }

    private static synchronized void updateTaskCount() {
        int count = sProgressStates.size();
        // Cópia: o ouvinte de waitUntilDone() se remove de dentro do próprio aviso. Removendo da lista enquanto ela era
        // percorrida, o ArrayList lançava ConcurrentModificationException (ou pulava o ouvinte seguinte) bem na hora
        // em que os downloads terminavam e o jogo ia abrir.
        for(TaskCountListener listener : sTaskCountListeners.toArray(new TaskCountListener[0])) {
            listener.onUpdateTaskCount(count);
        }
    }

    public static synchronized void addListener(String progressRecord, ProgressListener listener) {
        ProgressState state = sProgressStates.get(progressRecord);
        if(state != null && (state.resid != -1 || state.progress != -1)) {
            listener.onProgressStarted();
            listener.onProgressUpdated(state.progress, state.resid, state.varArg);
        }else{
            listener.onProgressEnded();
        }
        List<ProgressListener> listenerWeakReferenceList = sProgressListeners.computeIfAbsent(progressRecord, k -> new ArrayList<>());
        listenerWeakReferenceList.add(listener);
    }

    public static synchronized void removeListener(String progressRecord, ProgressListener listener) {
        List<ProgressListener> listenerWeakReferenceList = sProgressListeners.get(progressRecord);
        if(listenerWeakReferenceList != null) listenerWeakReferenceList.remove(listener);
    }

    public static synchronized void addTaskCountListener(TaskCountListener listener) {
        listener.onUpdateTaskCount(sProgressStates.size());
        if(!sTaskCountListeners.contains(listener)) sTaskCountListeners.add(listener);
    }
    public static synchronized void addTaskCountListener(TaskCountListener listener, boolean runUpdate) {
        if(runUpdate) listener.onUpdateTaskCount(sProgressStates.size());
        if(!sTaskCountListeners.contains(listener)) sTaskCountListeners.add(listener);
    }
    public static synchronized void removeTaskCountListener(TaskCountListener listener) {
        sTaskCountListeners.remove(listener);
    }

    /**
     * Waits until all tasks are done and runs the runnable, or if there were no pending process remaining
     * The runnable runs from the thread that updated the task count last, and it might be the UI thread,
     * so don't put long-running processes in it
     * @param runnable the runnable to run when no tasks are remaining
     */
    public static void waitUntilDone(final Runnable runnable) {
        // If we do it the other way the listener would be removed before it was added, which will cause a listener object leak
        if(getTaskCount() == 0) {
            runnable.run();
            return;
        }
        // Roda uma vez só. Se as tarefas acabassem entre o getTaskCount() acima e o addTaskCountListener(), o aviso
        // imediato do add rodava o runnable, tentava remover um ouvinte que ainda não estava na lista e depois o
        // adicionava: ele ficava registrado e rodava de novo (abrindo o jogo outra vez) no fim do próximo download.
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        TaskCountListener listener = new TaskCountListener() {
            @Override
            public void onUpdateTaskCount(int taskCount) {
                if(taskCount == 0 && done.compareAndSet(false, true)) {
                    removeTaskCountListener(this);
                    runnable.run();
                }
            }
        };
        addTaskCountListener(listener, false);
        // Confere depois de registrar: se já zerou nesse meio tempo, roda agora (o done impede rodar duas vezes)
        listener.onUpdateTaskCount(getTaskCount());
    }

    public static synchronized int getTaskCount() {
        return sProgressStates.size();
    }
}
