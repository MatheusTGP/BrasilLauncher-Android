package com.matheustgp.brasillauncher.ui.customcontrols;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.task.Task;
import com.matheustgp.brasillauncher.task.TaskExecutors;
import com.matheustgp.brasillauncher.ui.filelist.RefreshListener;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.file.FileTools;
import com.matheustgp.brasillauncher.utils.stringutils.StringUtilsKt;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class ControlsListViewCreator {
    private final Context context;
    private final RecyclerView mainListView;
    private final AtomicInteger searchCount = new AtomicInteger(0);

    private ControlListAdapter controlListAdapter;
    private ControlSelectedListener selectedListener;
    private RefreshListener refreshListener;
    private File fullPath = new File(PathManager.DIR_CTRLMAP_PATH);
    private String filterString = "";
    private boolean showSearchResultsOnly = false;
    private boolean caseSensitive = false;
    private TextView searchCountText;

    public ControlsListViewCreator(Context context, RecyclerView recyclerView) {
        this.context = context;
        this.mainListView = recyclerView;
        init();
    }

    public void init() {
        controlListAdapter = new ControlListAdapter();
        controlListAdapter.setOnItemClickListener(new ControlListAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(String name) {
                File file = new File(fullPath, name);
                if (selectedListener != null) selectedListener.onItemSelected(file);
            }

            @Override
            public void onLongClick(String name) {
                File file = new File(fullPath, name);
                if (selectedListener != null) selectedListener.onItemLongClick(file);
            }

            @Override
            public void onInvalidItemClick(String name) {
            }
        });

        RecyclerView.LayoutManager layoutManager = new LinearLayoutManager(context);
        mainListView.setLayoutManager(layoutManager);
        mainListView.setLayoutAnimation(new LayoutAnimationController(AnimationUtils.loadAnimation(context, R.anim.fade_downwards)));
        mainListView.setAdapter(controlListAdapter);
    }

    public void setSelectedListener(ControlSelectedListener listener) {
        this.selectedListener = listener;
    }

    public int getItemCount() {
        return controlListAdapter.getItemCount();
    }

    private List<ControlItemBean> loadInfoData(File path) {
        List<ControlItemBean> data = new ArrayList<>();

        File[] files = path.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) {
                    ControlInfoData controlInfoData = null;
                    if (file.getName().endsWith(".json")) {
                        controlInfoData = EditControlData.loadFormFile(context, file);
                    }

                    ControlItemBean controlItemBean;
                    if (controlInfoData == null) {
                        ControlInfoData invalidInfoData = new ControlInfoData();
                        invalidInfoData.fileName = file.getName();
                        controlItemBean = new ControlItemBean(invalidInfoData);
                        controlItemBean.isInvalid = true;
                    } else {
                        controlItemBean = new ControlItemBean(controlInfoData);
                        if (shouldHighlight(controlInfoData, file)) {
                            controlItemBean.isHighlighted = true;
                            searchCount.addAndGet(1);
                        } else if (showSearchResultsOnly) {
                            continue;
                        }
                    }

                    data.add(controlItemBean);
                }
            }
        }

        return data;
    }

    private boolean shouldHighlight(ControlInfoData controlInfoData, File file) {
        if (filterString == null || filterString.isEmpty()) return false;

        String name = controlInfoData.name;
        String searchString = !name.isEmpty() && !name.equals("null") ? name : file.getName();

        return StringUtilsKt.containsSubstring(searchString, filterString, caseSensitive) ||
                StringUtilsKt.containsSubstring(file.getName(), filterString, caseSensitive);
    }

    public void listAtPath() {
        this.fullPath = controlPath();
        refresh();
    }

    private File controlPath() {
        File ctrlPath = new File(PathManager.DIR_CTRLMAP_PATH);
        if (!ctrlPath.exists()) FileTools.mkdirs(ctrlPath);
        return ctrlPath;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void refresh() {
        Task.runTask(() -> {
            List<ControlItemBean> itemBeans = loadInfoData(fullPath);
            filterString = "";
            return itemBeans;
        }).ended(TaskExecutors.getAndroidUI(), data -> {
            controlListAdapter.updateItems(data);
            mainListView.scheduleLayoutAnimation();

            if (searchCountText != null) {
                int count = searchCount.get();
                searchCountText.setText(searchCountText.getContext().getString(R.string.search_count, count));
                if (count != 0) searchCountText.setVisibility(View.VISIBLE);
            }

            if (refreshListener != null) refreshListener.onRefresh();
        }).execute();
    }
}
