package com.matheustgp.brasillauncher.utils;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import com.matheustgp.brasillauncher.BuildConfig;
import com.matheustgp.brasillauncher.InfoDistributor;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.context.ContextExecutor;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.ui.dialog.TipDialog;
import com.matheustgp.brasillauncher.utils.file.FileTools;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import java.io.File;
import java.util.Locale;

public final class ZHTools {
    public static void killProcess() {
        // Saída pedida pelo app: no processo do jogo não é um fechamento "sem aviso" (veja GameExitWatch)
        com.matheustgp.brasillauncher.game.GameExitWatch.markEnded();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    public static int getVersionCode() {
        return BuildConfig.VERSION_CODE;
    }

    public static String getVersionName() {
        return BuildConfig.VERSION_NAME;
    }

    public static String getPackageName() {
        return BuildConfig.APPLICATION_ID;
    }

    public static long getCurrentTimeMillis() {
        return System.currentTimeMillis();
    }

    public static String getSystemLanguage() {
        Locale locale = Locale.getDefault();
        return locale.getLanguage() + "_" + locale.getCountry().toLowerCase();
    }

    public static boolean checkForNotificationPermission() {
        return Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                ContextExecutor.getApplication(),
                Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_DENIED;
    }

    public static AlertDialog createTaskRunningDialog(Context context) {
        return createTaskRunningDialog(context, null);
    }

    public static AlertDialog createTaskRunningDialog(Context context, String message) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View dialogView = inflater.inflate(R.layout.view_task_running, null);

        TextView textView = dialogView.findViewById(R.id.text_view);
        if (textView != null && message != null) {
            textView.setText(message);
        }

        return new AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
                .setView(dialogView)
                .setCancelable(false)
                .create();
    }

    public static AlertDialog showTaskRunningDialog(Context context, String message) {
        AlertDialog dialog = createTaskRunningDialog(context, message);
        dialog.show();
        return dialog;
    }

    /** Mostra um aviso com o link antes de abrir no navegador (o usuário pode cancelar). */
    public static void openLink(Context context, String link) {
        openLink(context, link, null);
    }

    public static void openLink(Context context, String link, String dataType) {
        new TipDialog.Builder(context)
                .setTitle(R.string.open_link)
                .setMessage(link)
                .setConfirmClickListener(checked -> {
                    Uri uri = Uri.parse(link);
                    Intent browserIntent;
                    if (dataType != null) {
                        browserIntent = new Intent(Intent.ACTION_VIEW);
                        browserIntent.setDataAndType(uri, dataType);
                    } else {
                        browserIntent = new Intent(Intent.ACTION_VIEW, uri);
                    }
                    context.startActivity(browserIntent);
                }).showDialog();
    }

    public synchronized static Drawable getCustomMouseDrawable(Context context) {
        File mouseFile = getCustomMouseFile();
        if (mouseFile == null) {
            return ResourcesCompat.getDrawable(context.getResources(), R.drawable.ic_mouse_pointer, context.getTheme());
        }

        if (mouseFile.exists()) {
            return Drawable.createFromPath(mouseFile.getAbsolutePath());
        } else {
            return ResourcesCompat.getDrawable(context.getResources(), R.drawable.ic_mouse_pointer, context.getTheme());
        }
    }

    public static File getCustomMouseFile() {
        String customMouse = AllSettings.getCustomMouse().getValue();
        if (customMouse.isEmpty()) return null;
        return new File(PathManager.DIR_CUSTOM_MOUSE, customMouse);
    }

    public static void dialogForceClose(Context ctx) {
        new TipDialog.Builder(ctx)
                .setTitle(R.string.option_force_close)
                .setMessage(R.string.force_exit_confirm)
                .setConfirmClickListener(checked -> {
                    try {
                        ZHTools.killProcess();
                    } catch (Throwable th) {
                        Logging.w(InfoDistributor.LAUNCHER_NAME, "Could not enable System.exit() method!", th);
                    }
                }).showDialog();
    }

    public static void shareTextLogs(Context context) {
        File latestLogFile = PathManager.FILE_LATEST_LOG;

        if (!latestLogFile.exists() || !latestLogFile.isFile()) {
            Toast.makeText(
                    context,
                    AppStrings.get(R.string.bl_o_arquivo_de_log_nao_existe),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        FileTools.shareFile(context, latestLogFile);
    }
}
