
package com.kdt;

import com.matheustgp.brasillauncher.utils.AppStrings;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.matheustgp.brasillauncher.R;

import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.progresskeeper.KeyedProgressListener;
import net.kdt.pojavlaunch.progresskeeper.TaskCountListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ProgressLayout extends ConstraintLayout
        implements View.OnClickListener, TaskCountListener {

    public static final String UNPACK_RUNTIME = "unpack_runtime";
    public static final String DOWNLOAD_MINECRAFT = "download_minecraft";
    public static final String LOGIN_ACCOUNT = "login_account";
    public static final String INSTALL_RESOURCE = "install_resource";
    public static final String CHECKING_MODS = "checking_mods";

    // Os listeners são chamados de threads de download; a tela lê estes mapas na thread de UI
    private final Map<String, String> activeTasks = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Porcentagem real (0 a 100) de cada tarefa, ou -1 quando o tamanho do trabalho ainda não é conhecido. */
    private final Map<String, Integer> taskPercents = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<String> percentTasksSeen = new HashSet<>();
    private int finishedPercentTasks;
    private final KeyedProgressListener progressListener = new KeyedProgressListener() {
        @Override
        public void onProgressStarted(String key) {
            activeTasks.put(key, AppStrings.get(R.string.bl_iniciando));
            taskPercents.put(key, -1);
            renderStatus();
        }

        @Override
        public void onProgressUpdated(String key, int progress, int resid, Object... va) {
            String message;
            try {
                message = getContext().getString(resid, va);
            } catch (Exception e) {
                message = AppStrings.get(R.string.bl_processando);
            }
            boolean known = progress >= 0 && progress <= 100;
            if (known) {
                message += " (" + progress + "%)";
                synchronized (taskPercents) {
                    percentTasksSeen.add(key);
                }
            }
            activeTasks.put(key, message);
            taskPercents.put(key, known ? progress : -1);
            renderStatus();
        }

        @Override
        public void onProgressEnded(String key) {
            activeTasks.remove(key);
            synchronized (taskPercents) {
                taskPercents.remove(key);
                if (percentTasksSeen.remove(key)) finishedPercentTasks++;
                if (taskPercents.isEmpty()) {
                    percentTasksSeen.clear();
                    finishedPercentTasks = 0;
                }
            }
            renderStatus();
        }
    };

    private LinearLayout mLinearLayout;
    private ProgressBar mProgressBar;
    private TextView mTaskNumberDisplayer;
    private ImageView mFlipArrow;
    private int taskCount;

    public ProgressLayout(@NonNull Context context) {
        super(context);
        init();
    }

    public ProgressLayout(@NonNull Context context, @Nullable AttributeSet attrs
    ) {
        super(context, attrs);
        init();
    }

    public ProgressLayout(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        inflate(getContext(), R.layout.view_progress, this);
        mLinearLayout = findViewById(R.id.progress_linear_layout);
        mTaskNumberDisplayer = findViewById(R.id.progress_textview);
        mProgressBar = findViewById(R.id.progress_generic_progressbar);
        mFlipArrow = findViewById(R.id.progress_flip_arrow);

        setOnClickListener(this);
        ProgressKeeper.addTaskCountListener(this);
        ProgressKeeper.addKeyedListener(progressListener);
        renderStatus();
    }

    public static void setProgress(
            String progressKey,
            int progress,
            int resource,
            Object... message
    ) {
        ProgressKeeper.submitProgress(progressKey, progress, resource, message);
    }

    public static void clearProgress(String progressKey) {
        setProgress(progressKey, -1, -1);
    }

    private void renderStatus() {
        post(() -> {
            StringBuilder text = new StringBuilder();
            text.append(getContext().getString(R.string.progresslayout_tasks_in_progress, taskCount));
            List<String> lines;
            List<Integer> percents;
            int finished;
            synchronized (activeTasks) {
                lines = new ArrayList<>(activeTasks.values());
            }
            synchronized (taskPercents) {
                percents = new ArrayList<>(taskPercents.values());
                finished = finishedPercentTasks;
            }
            for (String line : lines) {
                text.append("\n").append(line);
            }
            mTaskNumberDisplayer.setText(text.toString());
            updateBar(percents, finished);
            setVisibility(taskCount > 0 ? VISIBLE : GONE);
        });
    }

    /**
     * A barra mostra a porcentagem real: a média das tarefas que já sabem o quanto falta. Enquanto nenhuma sabe
     * (preparando, lendo metadados, servidor sem tamanho), ela fica animada em vez de fingir um valor.
     */
    private void updateBar(List<Integer> percents, int finished) {
        if (mProgressBar == null) return;
        int sum = 0;
        int known = 0;
        for (int percent : percents) {
            if (percent >= 0) {
                sum += percent;
                known++;
            }
        }
        if (known == 0) {
            if (!mProgressBar.isIndeterminate()) mProgressBar.setIndeterminate(true);
            return;
        }
        if (mProgressBar.isIndeterminate()) mProgressBar.setIndeterminate(false);
        mProgressBar.setMax(100);
        mProgressBar.setProgress((sum + finished * 100) / (known + finished), true);
    }

    public void clearListener() {
        ProgressKeeper.removeTaskCountListener(this);

        ProgressKeeper.removeKeyedListener(progressListener);
        activeTasks.clear();
        synchronized (taskPercents) {
            taskPercents.clear();
            percentTasksSeen.clear();
            finishedPercentTasks = 0;
        }
    }

    @Override
    public void onClick(View v) {
        mLinearLayout.setVisibility(mLinearLayout.getVisibility() == GONE ? VISIBLE : GONE);
        mFlipArrow.setRotation(mLinearLayout.getVisibility() == GONE ? 0 : 180);
    }

    @Override
    public void onUpdateTaskCount(int tc) {
        taskCount = tc;
        renderStatus();
    }
}
