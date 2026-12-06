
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
import net.kdt.pojavlaunch.progresskeeper.ProgressListener;
import net.kdt.pojavlaunch.progresskeeper.TaskCountListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ProgressLayout extends ConstraintLayout
        implements View.OnClickListener, TaskCountListener {

    public static final String UNPACK_RUNTIME = "unpack_runtime";
    public static final String DOWNLOAD_MINECRAFT = "download_minecraft";
    public static final String LOGIN_ACCOUNT = "login_account";
    public static final String INSTALL_RESOURCE = "install_resource";
    public static final String CHECKING_MODS = "checking_mods";

    private final String[] progressKeys = {
            UNPACK_RUNTIME,
            DOWNLOAD_MINECRAFT,
            LOGIN_ACCOUNT,
            INSTALL_RESOURCE,
            CHECKING_MODS
    };

    // Os listeners são chamados de threads de download; a tela lê estes mapas na thread de UI
    private final Map<String, String> activeTasks = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Porcentagem real (0 a 100) de cada tarefa, ou -1 quando o tamanho do trabalho ainda não é conhecido. */
    private final Map<String, Integer> taskPercents = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, ProgressListener> progressListeners = new LinkedHashMap<>();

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
        for (String key : progressKeys) {
            ProgressListener listener = new ProgressListener() {
                @Override
                public void onProgressStarted() {
                    activeTasks.put(key, AppStrings.get(R.string.bl_iniciando));
                    taskPercents.put(key, -1);
                    renderStatus();
                }

                @Override
                public void onProgressUpdated(int progress, int resid, Object... va) {
                    String message;
                    try {
                        message = getContext().getString(resid, va);
                    } catch (Exception e) {
                        message = AppStrings.get(R.string.bl_processando);
                    }

                    boolean known = progress >= 0 && progress <= 100;
                    if (known) {
                        message += " (" + progress + "%)";
                    }
                    activeTasks.put(key, message);
                    taskPercents.put(key, known ? progress : -1);
                    renderStatus();
                }

                @Override
                public void onProgressEnded() {
                    activeTasks.remove(key);
                    taskPercents.remove(key);
                    renderStatus();
                }
            };
            progressListeners.put(key, listener);
            ProgressKeeper.addListener(key, listener);
        }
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
            synchronized (activeTasks) {
                lines = new ArrayList<>(activeTasks.values());
            }
            synchronized (taskPercents) {
                percents = new ArrayList<>(taskPercents.values());
            }
            for (String line : lines) {
                text.append("\n").append(line);
            }
            mTaskNumberDisplayer.setText(text.toString());
            updateBar(percents);
            setVisibility(taskCount > 0 ? VISIBLE : GONE);
        });
    }

    /**
     * A barra mostra a porcentagem real: a média das tarefas que já sabem o quanto falta. Enquanto nenhuma sabe
     * (preparando, lendo metadados, servidor sem tamanho), ela fica animada em vez de fingir um valor.
     */
    private void updateBar(List<Integer> percents) {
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
        mProgressBar.setProgress(sum / known, true);
    }

    public void clearListener() {
        ProgressKeeper.removeTaskCountListener(this);

        for (Map.Entry<String, ProgressListener> entry
                : progressListeners.entrySet()) {
            ProgressKeeper.removeListener(
                    entry.getKey(), entry.getValue()
            );
        }

        progressListeners.clear();
        activeTasks.clear();
        taskPercents.clear();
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
