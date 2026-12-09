package net.kdt.pojavlaunch;

import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static com.matheustgp.brasillauncher.utils.ZHTools.getVersionCode;
import static com.matheustgp.brasillauncher.utils.ZHTools.getVersionName;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;

import com.matheustgp.brasillauncher.InfoDistributor;
import com.matheustgp.brasillauncher.context.ContextExecutor;
import com.matheustgp.brasillauncher.context.LocaleHelper;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.ui.activity.ErrorActivity;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.ZHTools;

import net.kdt.pojavlaunch.utils.FileUtils;

import java.io.File;
import java.io.PrintStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class PojavApplication extends Application {
	public static final String CRASH_REPORT_TAG = "BrasilCrashReport";
	public static final ExecutorService sExecutorService = new ThreadPoolExecutor(4, 4, 500, TimeUnit.MILLISECONDS,  new LinkedBlockingQueue<>());

	@Override
	public void onCreate() {
		ContextExecutor.setApplication(this);

		Thread.setDefaultUncaughtExceptionHandler((thread, th) -> {
			boolean storagePermAllowed = (Build.VERSION.SDK_INT >= 29 || ActivityCompat.checkSelfPermission(PojavApplication.this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) && Tools.checkStorageRoot();
			File crashFile = new File(storagePermAllowed ? PathManager.DIR_LAUNCHER_LOG : PathManager.DIR_DATA, "latestcrash.txt");
			try {
				// Write to file, since some devices may not able to show error
				FileUtils.ensureParentDirectory(crashFile);
				PrintStream crashStream = new PrintStream(crashFile);
				crashStream.append(InfoDistributor.APP_NAME + " crash report\n");
				crashStream.append(" - Time: ").append(DateFormat.getDateTimeInstance().format(new Date())).append("\n");
				crashStream.append(" - Device: ").append(Build.PRODUCT).append(" ").append(Build.MODEL).append("\n");
				crashStream.append(" - Android version: ").append(Build.VERSION.RELEASE).append("\n");
				crashStream.append(" - Launcher version: ").append(getVersionName()).append(" (").append(String.valueOf(getVersionCode())).append(")").append("\n");
				crashStream.append(" - Crash stack trace:\n");
				crashStream.append(Log.getStackTraceString(th));
				crashStream.close();
			} catch (Throwable throwable) {
				Logging.e(CRASH_REPORT_TAG, " - Exception attempt saving crash stack trace:", throwable);
				Logging.e(CRASH_REPORT_TAG, " - The crash stack trace was:", th);
			}

			ErrorActivity.showLauncherCrash(PojavApplication.this, crashFile.getAbsolutePath(), th);
			ZHTools.killProcess();
		});
		
		// Índice do EventBus gerado na compilação (kapt): sem procurar os @Subscribe por reflexão em cada tela
		try {
			org.greenrobot.eventbus.EventBus.builder()
					.addIndex(new com.matheustgp.brasillauncher.BrasilEventBusIndex())
					.installDefaultEventBus();
		} catch (Throwable t) {
			Logging.w("EventBus", "Index not installed: " + t);
		}

		try {
			super.onCreate();
			// Verificação de TLS sem as CAs da eMudhra que vazaram (HttpsURLConnection e Glide usam o padrão do processo)
			// Numa thread própria: até carregar a classe custava dezenas de ms na thread principal ao abrir o app
			Thread tlsThread = new Thread(() -> {
				try { com.matheustgp.brasillauncher.utils.TLSSecurity.INSTANCE.install(); }
				catch (Throwable t) { Logging.e("TLSSecurity", "TLS install failed", t); }
			}, "TLSSecurity");
			tlsThread.setDaemon(true);
			// Só no processo do launcher (é ele que baixa tudo). No processo do jogo isto disputava a CPU com o Java subindo;
			// lá o OkHttp monta a verificação sob demanda (TLSSecurity.sslSocketFactory) quando precisar.
			if (Build.VERSION.SDK_INT < 28 || getProcessName() == null || getProcessName().endsWith(":launcher")) tlsThread.start();
			// As pastas (DIR_DATA, DIR_CACHE, DIR_ACCOUNT_NEW...) já vêm de PathManager.initContextConstants, chamado em
			// attachBaseContext. Antes elas eram sobrescritas aqui com um caminho antigo de contas (<dados>/accounts), que só
			// era desfeito porque cada Activity recalculava tudo de novo.
			Tools.DEVICE_ARCHITECTURE = Architecture.getDeviceArchitecture();
			//Force x86 lib directory for Asus x86 based zenfones
			if(Architecture.isx86Device() && Architecture.is32BitsDevice()){
				String originalJNIDirectory = getApplicationInfo().nativeLibraryDir;
				getApplicationInfo().nativeLibraryDir = originalJNIDirectory.substring(0,
												originalJNIDirectory.lastIndexOf("/"))
												.concat("/x86");
			}
		} catch (Throwable throwable) {
			Intent ferrorIntent = new Intent(this, ErrorActivity.class);
			ferrorIntent.putExtra("throwable", throwable);
			ferrorIntent.setFlags(FLAG_ACTIVITY_NEW_TASK);
			startActivity(ferrorIntent);
		}

		// Modo claro/escuro salvo em "Tema". Precisa rodar em toda abertura do app: o AppCompat não guarda essa escolha.
		// O ThemeManager também força o modo escuro no AMOLED e no Clássico (o padrão), que só têm cores escuras; antes
		// isso só acontecia ao trocar a cor, então em aparelhos com o sistema no modo claro o Clássico abria com texto
		// e ícones escuros sobre o fundo escuro.
		com.matheustgp.brasillauncher.ui.ThemeManager.applyDayNight();
	}

	@Override
	public void onTerminate() {
		super.onTerminate();
		ContextExecutor.clearApplication();
	}

	@Override
    protected void attachBaseContext(Context base) {
		ContextExecutor.setApplication(this);
        super.attachBaseContext(LocaleHelper.Companion.setLocale(base));
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
		ContextExecutor.setApplication(this);
		LocaleHelper.Companion.setLocale(this);
    }
}
