package com.matheustgp.brasillauncher.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Window;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.matheustgp.brasillauncher.ui.ThemeManager;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.context.ContextExecutor;
import com.matheustgp.brasillauncher.context.LocaleHelper;
import com.matheustgp.brasillauncher.event.LauncherIgnoreNotchEvent;
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager;
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathManager;
import com.matheustgp.brasillauncher.plugins.PluginLoader;
import com.matheustgp.brasillauncher.renderer.Renderers;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.utils.StoragePermissionsUtils;

import net.kdt.pojavlaunch.MissingStorageActivity;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.services.ProgressServiceKeeper;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;

public abstract class BaseActivity extends AppCompatActivity {
    private static ProgressServiceKeeper sServiceKeeper;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.Companion.setLocale(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Cor de destaque escolhida pelo usuário (precisa vir antes de inflar qualquer view)
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        LocaleHelper.Companion.setLocale(this);
        Tools.setFullscreen(this);
        Tools.updateWindowSize(this);

        setDeviceBarsColor(R.color.background_navigation_bar);
        checkStoragePermissions();
        Renderers.INSTANCE.init(false);
        PluginLoader.loadAllPlugins(this, false);
        ProfilePathManager.INSTANCE.refreshPath();

        // Um só para o processo: antes cada tela aberta registrava mais um (a lista nunca era limpa) e cada mudança no
        // número de tarefas chamava ProgressService.startService uma vez por tela já aberta desde o início do app.
        synchronized (BaseActivity.class) {
            if (sServiceKeeper == null) sServiceKeeper = new ProgressServiceKeeper(getApplicationContext());
        }
        ProgressKeeper.addTaskCountListener(sServiceKeeper);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ContextExecutor.setActivity(this);
        if (!Tools.checkStorageRoot()) {
            startActivity(new Intent(this, MissingStorageActivity.class));
            finish();
        }

        checkStoragePermissions();
        AccountsManager.INSTANCE.reloadIfChanged();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        Tools.setFullscreen(this);
        Tools.ignoreNotch(shouldIgnoreNotch(),this);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Tools.getDisplayMetrics(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
    }

    @Subscribe
    public void event(LauncherIgnoreNotchEvent event) {
        Tools.ignoreNotch(shouldIgnoreNotch(),this);
    }

    public boolean shouldIgnoreNotch() {
        return AllSettings.getIgnoreNotchLauncher().getValue();
    }

    public void setDeviceBarsColor(@ColorRes int colorId) {
        Window window = getWindow();
        window.setStatusBarColor(
                ContextCompat.getColor(this, colorId)
        );
        window.setNavigationBarColor(
                ContextCompat.getColor(this, colorId)
        );
        // O fundo da janela também usa a cor: a faixa do recorte da câmera e as áreas atrás das barras não ficam pretas
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ContextCompat.getColor(this, colorId)));
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            // Sem isso o Android põe uma película escura sobre as barras transparentes/da mesma cor
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
    }

    private void checkStoragePermissions() {
        StoragePermissionsUtils.checkPermissions(this);
    }
}
