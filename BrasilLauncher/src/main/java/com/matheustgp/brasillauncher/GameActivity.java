package com.matheustgp.brasillauncher;

import com.matheustgp.brasillauncher.utils.AppStrings;
import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;
import static org.lwjgl.glfw.CallbackBridge.sendKeyPress;
import static org.lwjgl.glfw.CallbackBridge.windowHeight;
import static org.lwjgl.glfw.CallbackBridge.windowWidth;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.movtery.anim.AnimPlayer;
import com.movtery.anim.animations.Animations;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.context.ContextExecutor;
import com.matheustgp.brasillauncher.databinding.ActivityGameBinding;
import com.matheustgp.brasillauncher.databinding.ViewControlMenuBinding;
import com.matheustgp.brasillauncher.databinding.ViewGameMenuBinding;
import com.matheustgp.brasillauncher.event.RefreshHotbarEvent;
import com.matheustgp.brasillauncher.event.HotbarChangeEvent;
import com.matheustgp.brasillauncher.feature.MCOptions;
import com.matheustgp.brasillauncher.feature.ProfileLanguageSelector;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.feature.version.Version;
import com.matheustgp.brasillauncher.launch.LaunchGame;
import com.matheustgp.brasillauncher.utils.SimpleTextWatcher;
import com.matheustgp.brasillauncher.plugins.driver.DriverPluginManager;
import com.matheustgp.brasillauncher.renderer.Renderers;
import com.matheustgp.brasillauncher.game.CustomResolution;
import com.matheustgp.brasillauncher.game.PowerSaver;
import com.matheustgp.brasillauncher.lan.LanDialog;
import com.matheustgp.brasillauncher.lan.LanManager;
import com.matheustgp.brasillauncher.lan.LanNearby;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;
import com.matheustgp.brasillauncher.task.Task;
import com.matheustgp.brasillauncher.task.TaskExecutors;
import com.matheustgp.brasillauncher.ui.activity.BaseActivity;
import com.matheustgp.brasillauncher.ui.dialog.KeyboardDialog;
import com.matheustgp.brasillauncher.ui.dialog.SelectControlsDialog;
import com.matheustgp.brasillauncher.ui.dialog.SelectMouseDialog;
import com.matheustgp.brasillauncher.ui.adapters.ObjectSpinnerAdapter;
import com.matheustgp.brasillauncher.ui.gamemenu.HotbarType;
import com.matheustgp.brasillauncher.ui.gamemenu.HotbarUtils;
import com.matheustgp.brasillauncher.ui.gamemenu.ControlMenu;
import com.matheustgp.brasillauncher.ui.gamemenu.MenuUtils;
import com.matheustgp.brasillauncher.ui.gamemenu.GameMenuViewWrapper;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.ui.activity.ErrorActivity;
import com.matheustgp.brasillauncher.utils.ZHTools;
import com.matheustgp.brasillauncher.utils.anim.AnimUtils;
import com.matheustgp.brasillauncher.utils.file.FileTools;
import com.matheustgp.brasillauncher.utils.stringutils.StringUtils;
import com.skydoves.powerspinner.OnSpinnerItemSelectedListener;

import net.kdt.pojavlaunch.AWTInputBridge;
import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode;
import net.kdt.pojavlaunch.JMinecraftVersionList;
import net.kdt.pojavlaunch.Logger;
import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.customcontrols.ControlButtonMenuListener;
import net.kdt.pojavlaunch.customcontrols.ControlLayout;
import net.kdt.pojavlaunch.customcontrols.CustomControls;
import net.kdt.pojavlaunch.customcontrols.EditorExitable;
import net.kdt.pojavlaunch.customcontrols.keyboard.LwjglCharSender;
import net.kdt.pojavlaunch.customcontrols.keyboard.TouchCharInput;
import net.kdt.pojavlaunch.customcontrols.mouse.GyroControl;
import net.kdt.pojavlaunch.LauncherPreferences;
import net.kdt.pojavlaunch.services.GameService;

import org.greenrobot.eventbus.EventBus;
import org.lwjgl.glfw.CallbackBridge;

import java.io.File;
import java.io.IOException;

public class GameActivity extends BaseActivity implements ControlButtonMenuListener, EditorExitable, ServiceConnection, ViewTreeObserver.OnGlobalLayoutListener {
    public static volatile ClipboardManager GLOBAL_CLIPBOARD;
    public static final String INTENT_VERSION = "intent_version";

    volatile public static boolean isInputStackCall;

    @SuppressLint("StaticFieldLeak")
    private static ActivityGameBinding binding = null;
    public static TouchCharInput touchCharInput;
    private GameMenuViewWrapper mGameMenuWrapper;
    private GyroControl mGyroControl;
    private KeyboardDialog keyboardDialog;

    private KeyboardDialog getKeyboardDialog() {
        if (keyboardDialog == null) keyboardDialog = new KeyboardDialog(this).setShowSpecialButtons(false);
        return keyboardDialog;
    }

    private Version minecraftVersion;
    /** Gaveta de arquivos + arrastar e soltar para dentro do jogo (monta a tela só quando abre) */
    private com.matheustgp.brasillauncher.gamefiles.GameFilesController mFilesController;
    /** Painel de música do topo; também mantém a música tocando enquanto o jogo está aberto. */
    private com.matheustgp.brasillauncher.media.ui.GameMusicPanel mMusicPanel;
    private androidx.activity.result.ActivityResultLauncher<Intent> mLanVpnLauncher;

    private ViewGameMenuBinding mGameMenuBinding;
    private ViewControlMenuBinding mControlSettingsBinding;
    private MenuSettingsInitListener mMenuSettingsInitListener;

    /** Monta o menu lateral do jogo (uma vez). Fora do editor de controles ele já entra na gaveta. */
    private void ensureGameMenu() {
        if (mGameMenuBinding != null || isFinishing()) return;
        mGameMenuBinding = ViewGameMenuBinding.inflate(getLayoutInflater());
        mMenuSettingsInitListener = new MenuSettingsInitListener(mGameMenuBinding);
        if (!isInEditor) {
            binding.mainNavigationView.removeAllViews();
            binding.mainNavigationView.addView(mGameMenuBinding.getRoot());
        }
        com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(mGameMenuBinding.getRoot());
        binding.mainDrawerOptions.addDrawerListener(mMenuSettingsInitListener);
    }
    boolean isInEditor;

    private SimpleTextWatcher mInputWatcher;
    private final AnimPlayer mInputPreviewAnim = new AnimPlayer();
    boolean isKeyboardVisible = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sInstance = new java.lang.ref.WeakReference<>(this);
        minecraftVersion = getIntent().getParcelableExtra(INTENT_VERSION);
        if (minecraftVersion == null) throw new RuntimeException("The game version is not selected!");

        MCOptions.INSTANCE.setup(this, () -> minecraftVersion);

        // Jogar com amigos (LAN): multicast para mundos da rede local e pedido de VPN da sala online
        mLanVpnLauncher = registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                result -> LanManager.INSTANCE.onVpnPermissionResult(result.getResultCode() == RESULT_OK));
        LanManager.INSTANCE.attach(this, mLanVpnLauncher);
        if (AllSettings.getLanDiscovery().getValue()) LanNearby.INSTANCE.enableMulticast(this);
        if (AllSettings.getAutoSetGameLanguage().getValue()) {
            ProfileLanguageSelector.setGameLanguage(minecraftVersion, AllSettings.getGameLanguageOverridden().getValue());
        }

        // Start the service a bit early
        Intent gameServiceIntent = new Intent(this, GameService.class);
        ContextCompat.startForegroundService(this, gameServiceIntent);

        initLayout();
        // Sessão do jogo: se este processo morrer sem passar pelas saídas tratadas (falta de memória, crash do driver),
        // o launcher mostra o motivo na próxima vez que aparecer
        String rendererName = null;
        try {
            if (Renderers.INSTANCE.isCurrentRendererValid()) rendererName = Renderers.INSTANCE.getCurrentRenderer().getRendererName();
        } catch (Throwable ignored) { }
        com.matheustgp.brasillauncher.game.GameExitWatch.markStarted(minecraftVersion.getVersionName(), rendererName,
                AllSettings.getRamAllocation().getValue().getValue());
        CallbackBridge.addGrabListener(binding.mainTouchpad);
        CallbackBridge.addGrabListener(binding.mainGameRenderView);
        mGyroControl = new GyroControl(this);

        Window window = getWindow();
        // Enabling this on TextureView results in a broken white result
        if(AllSettings.getAlternateSurface().getValue()) window.setBackgroundDrawable(null);
        else window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));

        // Set the sustained performance mode for available APIs
        window.setSustainedPerformanceMode(AllSettings.getSustainedPerformance().getValue() && !PowerSaver.enabled());
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        ControlLayout controlLayout = binding.mainControlLayout;
        mControlSettingsBinding = ViewControlMenuBinding.inflate(getLayoutInflater());
        new ControlMenu(this, this, mControlSettingsBinding, controlLayout, false);
        mControlSettingsBinding.saveAndExport.setVisibility(View.GONE);

        binding.mainControlLayout.setModifiable(false);

        //Now, attach to the service. The game will only start when this happens, to make sure that we know the right state.
        bindService(gameServiceIntent, this, 0);

        // Listener usado quando o teclado cobre a tela do jogo
        mInputWatcher = s -> binding.inputPreview.setText(s.toString().trim());
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(this);
    }

    protected void initLayout() {
        binding = ActivityGameBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        // Tela de carregamento: a picareta minerando avisa o progresso; a barra estilo XP e a porcentagem seguem junto
        binding.launchMining.setOnProgress(progress -> {
            binding.launchXpBar.setProgress(progress);
            binding.launchPercent.setText(Math.round(progress * 100) + "%");
            return kotlin.Unit.INSTANCE;
        });

        mGameMenuWrapper = new GameMenuViewWrapper(this, v -> onClickedMenu(), true);
        touchCharInput = binding.mainTouchCharInput;
        // O diálogo de teclado só é montado quando o jogador abre (montar ele aqui atrasava o início do jogo)

        binding.mainControlLayout.setMenuListener(this);

        binding.mainDrawerOptions.setScrimColor(Color.TRANSPARENT);
        binding.mainDrawerOptions.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);

        try {
            File latestLogFile = PathManager.FILE_LATEST_LOG;
            if(!latestLogFile.exists() && !latestLogFile.createNewFile())
                throw new IOException("Failed to create a new log file");
            Logger.begin(latestLogFile.getAbsolutePath());
            // FIXME: is it safe for multi thread?
            GLOBAL_CLIPBOARD = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            binding.mainTouchCharInput.setCharacterSender(new LwjglCharSender());

            Logging.i("RdrDebug","__P_renderer=" + minecraftVersion.getRenderer());
            Renderers.INSTANCE.setCurrentRendererFor(this, minecraftVersion, false);
            DriverPluginManager.setDriverByName(minecraftVersion.getDriver());

            setTitle("Minecraft " + minecraftVersion.getVersionName());

            // Minecraft 1.13+
            JMinecraftVersionList.Version mVersionInfo = Tools.getVersionInfo(minecraftVersion);
            isInputStackCall = mVersionInfo.arguments != null;
            CallbackBridge.nativeSetUseInputStackQueue(isInputStackCall);

            Tools.getDisplayMetrics(this);
            // Resolução personalizada (experimental): decide o tamanho e a posição da janela do jogo
            CustomResolution.prepare(currentDisplayMetrics.widthPixels, currentDisplayMetrics.heightPixels);
            if (CustomResolution.isActive()) {
                windowWidth = AllStaticSettings.customWidth;
                windowHeight = AllStaticSettings.customHeight;
            } else {
                windowWidth = Tools.getDisplayFriendlyRes(currentDisplayMetrics.widthPixels, 1f);
                windowHeight = Tools.getDisplayFriendlyRes(currentDisplayMetrics.heightPixels, 1f);
            }

            // Menu lateral: montado logo depois da primeira tela (ou ao abrir, se for antes). Montar aqui atrasava a
            // superfície do jogo e, com ela, o início do Java. Veja ensureGameMenu.
            binding.mainNavigationView.removeAllViews();
            binding.getRoot().postDelayed(this::ensureGameMenu, 1500);

            mFilesController = new com.matheustgp.brasillauncher.gamefiles.GameFilesController(
                    this, binding.mainDrawerOptions, binding.mainFilesView, binding.dropHint, binding.dropCancel,
                    () -> minecraftVersion.getGameDir(),
                    () -> minecraftVersion.getVersionInfo() != null
                            ? minecraftVersion.getVersionInfo().getMinecraftVersion() : minecraftVersion.getVersionName());

            mMusicPanel = new com.matheustgp.brasillauncher.media.ui.GameMusicPanel(this, binding.mainMusicView);

            binding.mainDrawerOptions.closeDrawers();

            // Jogo é iniciado aqui
            binding.mainGameRenderView.setSurfaceReadyListener(() -> {
                try {
                    setLaunchStatus(AppStrings.get(R.string.bl_iniciando_o_java));
                    // Setup virtual mouse right before launching
                    if (AllSettings.getVirtualMouseStart().getValue()) {
                        binding.mainTouchpad.post(() -> binding.mainTouchpad.switchState());
                    }
                    LaunchGame.runGame(this, minecraftVersion, mVersionInfo);
                } catch (Throwable e) {
                    Tools.showErrorRemote(e);
                }
            });

            if (AllSettings.getEnableLogOutput().getValue()) binding.mainLoggerView.setVisibilityWithAnim(true);
            binding.gameTipText.setText(StringUtils.insertSpace(getString(R.string.game_tip_version), minecraftVersion.getVersionName()));
            startLaunchSplash();
        } catch (Throwable e) {
            Tools.showError(this, e, true);
        }
    }

    // ---- Tela de inicialização: some quando o jogo realmente começa a desenhar ----
    private static final long LAUNCH_SPLASH_TIMEOUT_MS = 120_000L;
    private final Handler mLaunchHandler = new Handler(Looper.getMainLooper());
    private boolean mLaunchSplashDone;
    private long mLaunchSplashStart;
    private boolean mLaunchLogHooked;
    /** Tamanho do latestlog.txt já conferido por {@link #logShowsGameLoading()}. */
    private long mLaunchLogChecked;

    private final Runnable mLaunchPoll = new Runnable() {
        @Override public void run() {
            if (mLaunchSplashDone) return;
            boolean rendering = false;
            try {
                rendering = CallbackBridge.getCurrentFps() > 0;
            } catch (Throwable ignored) { /* biblioteca nativa ainda não carregada */ }
            // Sem troca de buffer do OpenGL (ex.: Minecraft 26.x em Vulkan) o contador de FPS fica em 0: o progresso
            // do jogo no log também vale (as texturas são montadas logo antes de a tela do jogo aparecer)
            if (!rendering) rendering = logShowsGameLoading();
            boolean timedOut = System.currentTimeMillis() - mLaunchSplashStart > LAUNCH_SPLASH_TIMEOUT_MS;
            if (rendering) mLaunchReachedGame = true;
            if (rendering || timedOut) {
                finishLaunchSplash();
            } else {
                mLaunchHandler.postDelayed(this, 250);
            }
        }
    };

    /** O log desta execução já mostra as texturas sendo montadas (Minecraft de qualquer versão imprime "...atlas")? */
    private boolean logShowsGameLoading() {
        try {
            File log = PathManager.FILE_LATEST_LOG;
            // Ignora o log de uma execução anterior: só vale se foi escrito depois que esta tela abriu
            if (!log.isFile() || log.lastModified() < mLaunchSplashStart - 1000) return false;
            long length = log.length();
            // Roda na thread de UI a cada 250 ms enquanto o Java sobe: só lê o que entrou no log desde a última olhada
            // (com 16 bytes de sobra para não perder "-atlas" cortado no meio), e nada se o arquivo não cresceu.
            // Antes relia os últimos 32 KB e montava duas Strings de 32 KB quatro vezes por segundo.
            if (length == mLaunchLogChecked) return false;
            long from = length < mLaunchLogChecked ? 0 : Math.max(0, mLaunchLogChecked - 16);
            from = Math.max(from, length - 32 * 1024L);
            int size = (int) (length - from);
            byte[] buffer = new byte[size];
            try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(log, "r")) {
                file.seek(from);
                file.readFully(buffer);
            }
            mLaunchLogChecked = length;
            String text = new String(buffer, java.nio.charset.StandardCharsets.ISO_8859_1);
            return text.contains("-atlas") || text.contains("/atlas/");
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---- Jogo travado: a thread principal do Minecraft morreu com uma exceção, mas o processo continua vivo ----
    // (ex.: mod antigo sem uma classe; o jogo fica parado na tela de carregamento da Mojang e nada é mostrado)
    private static final java.util.regex.Pattern FATAL_THREAD =
            java.util.regex.Pattern.compile("Exception in thread \"(Minecraft main thread|Client thread)\"");
    private static final long FATAL_POLL_MS = 2000L;
    private static final int FATAL_MAX_READ = 256 * 1024;
    private volatile long mFatalWatchStart;
    private volatile long mFatalWatchOffset;
    private volatile boolean mFatalHandled;

    /**
     * Thread de fundo da vigia do log. A vigia roda durante a partida inteira e lê o latestlog.txt a cada
     * [FATAL_POLL_MS]; na thread da interface essa leitura (até 256 KB + regex) atrasava os toques e os controles.
     */
    private android.os.HandlerThread mLogWatchThread;
    private Handler mLogWatchHandler;

    private Handler logWatchHandler() {
        if (mLogWatchHandler == null) {
            mLogWatchThread = new android.os.HandlerThread("LogWatch", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            mLogWatchThread.start();
            mLogWatchHandler = new Handler(mLogWatchThread.getLooper());
        }
        return mLogWatchHandler;
    }

    private final Runnable mFatalPoll = new Runnable() {
        @Override public void run() {
            if (mFatalHandled || isFinishing() || isDestroyed()) return;
            boolean found = false;
            try {
                File log = PathManager.FILE_LATEST_LOG;
                // Só vale o log desta execução (o arquivo é recriado quando o jogo inicia)
                if (log.isFile() && log.lastModified() >= mFatalWatchStart - 1000) {
                    long length = log.length();
                    if (length < mFatalWatchOffset) mFatalWatchOffset = 0;
                    long from = Math.max(mFatalWatchOffset, length - FATAL_MAX_READ);
                    int size = (int) (length - from);
                    if (size > 0) {
                        byte[] buffer = new byte[size];
                        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(log, "r")) {
                            file.seek(from);
                            file.readFully(buffer);
                        }
                        found = FATAL_THREAD.matcher(new String(buffer, java.nio.charset.StandardCharsets.ISO_8859_1)).find();
                        // Sobrepõe um pedaço para não perder uma linha cortada entre duas leituras
                        mFatalWatchOffset = Math.max(0, length - 80);
                    }
                }
            } catch (Throwable ignored) { /* arquivo sendo escrito: tenta de novo */ }
            if (!found) found = fmlStalledDuringLoading();
            if (!found) checkNoProgress();
            if (found) {
                mFatalHandled = true;
                // Espera um pouco para o stacktrace inteiro chegar ao arquivo
                mLaunchHandler.postDelayed(GameActivity.this::handleGameHang, 1500);
            } else {
                logWatchHandler().postDelayed(this, FATAL_POLL_MS);
            }
        }
    };

    private volatile boolean mEverRendered;
    /** Quanto tempo (ms) os logs ficam parados, no Forge antigo, antes de contar como travamento. */
    private static final long FML_STALL_MS = 20_000L;
    private static final java.util.regex.Pattern FML_PHASE_LINE =
            java.util.regex.Pattern.compile("\\[FINER] (Pre-initializing|Initializing|Post-initializing) ");

    /** Últimos [max] bytes de [file] como texto (ou vazio). */
    private static String tailOf(File file, int max) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            int size = (int) Math.min(raf.length(), max);
            byte[] buffer = new byte[size];
            raf.seek(raf.length() - size);
            raf.readFully(buffer);
            return new String(buffer, java.nio.charset.StandardCharsets.ISO_8859_1);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Forge antigo (FML): o jogo travou no carregamento dos mods sem imprimir "Exception in thread"? O Minecraft 1.2.x
     * captura a exceção de um mod, só a imprime e deixa a tela parada na imagem da Mojang. O sinal: o jogo nunca
     * desenhou o menu, o log do FML parou numa linha "Initializing <mod>" (o mod que lançou a exceção) e ficou parado
     * por [FML_STALL_MS], e o log do jogo mostra uma exceção que passou pelo `cpw.mods.fml.common.Loader`.
     */
    private boolean fmlStalledDuringLoading() {
        try {
            if (CallbackBridge.getCurrentFps() >= 10) mEverRendered = true;
        } catch (Throwable ignored) { /* biblioteca nativa ainda não carregada */ }
        if (mEverRendered) return false;
        File fml = new File(minecraftVersion.getGameDir(), "ForgeModLoader-0.log");
        File game = PathManager.FILE_LATEST_LOG;
        long now = System.currentTimeMillis();
        if (!fml.isFile() || !game.isFile() || fml.lastModified() < mFatalWatchStart - 1000) return false;
        if (now - fml.lastModified() < FML_STALL_MS || now - game.lastModified() < FML_STALL_MS) return false;
        String fmlTail = tailOf(fml, 1024);
        String[] lines = fmlTail.trim().split("\n");
        if (lines.length == 0 || !FML_PHASE_LINE.matcher(lines[lines.length - 1]).find()) return false;
        String gameTail = tailOf(game, 8 * 1024);
        return gameTail.contains("cpw.mods.fml.common.Loader.") && (gameTail.contains("Exception") || gameTail.contains("Error"));
    }

    // ---- Jogo parado sem avançar: nenhum quadro desenhado e o log sem crescer por muito tempo ----
    // (tela preta/branca "carregando" sem fim: renderizador que não funciona no aparelho, driver travado, falta de memória)
    private static final long NO_PROGRESS_MS = 90_000L;
    /** O jogo já desenhou ou já chegou ao carregamento das texturas (vale para o Minecraft 26.x em Vulkan, sem FPS). */
    private volatile boolean mLaunchReachedGame;
    private volatile boolean mNoProgressAsked;

    /** Roda na thread "LogWatch". Pergunta uma vez se o jogador quer continuar esperando ou fechar e ver o log. */
    private void checkNoProgress() {
        if (mNoProgressAsked || mLaunchReachedGame) return;
        try {
            if (CallbackBridge.getCurrentFps() > 0) { mLaunchReachedGame = true; return; }
        } catch (Throwable ignored) { /* biblioteca nativa ainda não carregada */ }
        long now = System.currentTimeMillis();
        if (now - mFatalWatchStart < NO_PROGRESS_MS) return;
        File log = PathManager.FILE_LATEST_LOG;
        long lastWrite = log.isFile() ? log.lastModified() : mFatalWatchStart;
        if (now - Math.max(lastWrite, mFatalWatchStart) < NO_PROGRESS_MS) return;
        mNoProgressAsked = true;
        Logging.w("GameActivity", "No frame and no log output for " + NO_PROGRESS_MS + " ms; asking the player");
        runOnUiThread(this::askNoProgress);
    }

    private void askNoProgress() {
        if (isFinishing() || isDestroyed() || mLaunchReachedGame) return;
        String renderer = "?";
        try {
            if (Renderers.INSTANCE.isCurrentRendererValid()) renderer = Renderers.INSTANCE.getCurrentRenderer().getRendererName();
        } catch (Throwable ignored) { }
        new com.matheustgp.brasillauncher.ui.dialog.TipDialog.Builder(this)
                .setTitle(R.string.bl_hang_title)
                .setMessage(getString(R.string.bl_hang_message, (int) (NO_PROGRESS_MS / 1000), renderer))
                .setWarning()
                .setCenterMessage(false)
                .setCancelable(false)
                .setCancel(R.string.bl_hang_wait)
                .setConfirm(R.string.bl_hang_close)
                .setConfirmClickListener(checked -> {
                    Logging.w("GameActivity", "Player closed a game stuck without progress");
                    ErrorActivity.showSilentExit(this, getString(R.string.bl_hang_error));
                    finishAndRemoveTask();
                    mLaunchHandler.postDelayed(ZHTools::killProcess, 800);
                })
                .showDialog();
    }

    private void handleGameHang() {
        if (isFinishing() || isDestroyed()) return;
        Logging.w("GameActivity", "Minecraft main thread died; showing the error screen and closing the game");
        ErrorActivity.showGameHang(this);
        finishAndRemoveTask();
        // O processo do jogo ficou sem a thread principal: não serve mais
        mLaunchHandler.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 800);
    }

    private void startFatalWatch() {
        mFatalHandled = false;
        mEverRendered = false;
        mFatalWatchStart = System.currentTimeMillis();
        mFatalWatchOffset = 0;
        logWatchHandler().removeCallbacks(mFatalPoll);
        logWatchHandler().postDelayed(mFatalPoll, FATAL_POLL_MS);
    }

    private void startLaunchSplash() {
        startFatalWatch();
        mLaunchSplashDone = false;
        mLaunchSplashStart = System.currentTimeMillis();
        setLaunchStatus(AppStrings.get(R.string.bl_preparando_o_ambiente));
        AnimUtils.setVisibilityAnim(binding.gameTip, 0, true, 300, null);
        startLaunchTips();

        // Fases reais, lidas do log do jogo. Se a saída de log estiver ligada, o LoggerView já usa o ouvinte.
        // LogHub: um ouvinte nativo só, compartilhado com a tela de log (antes um apagava o outro)
        mLaunchLogHooked = true;
        com.matheustgp.brasillauncher.logview.LogHub.subscribeListener(this, text -> {
            for (String piece : text.split("\n")) {
                String status = launchStatusFromLog(piece);
                if (status != null) setLaunchStatus(status);
                float stage = launchStageFromLog(piece);
                if (stage > 0f) runOnUiThread(() -> binding.launchMining.target(stage));
                rememberLaunchLogLine(piece);
            }
        });
        mLaunchHandler.postDelayed(mLaunchPoll, 500);
    }

    private static String launchStatusFromLog(String line) {
        if (line == null) return null;
        if (line.contains("Setting user:")) {
            String name = line.substring(line.indexOf("Setting user:") + 13).trim();
            return name.isEmpty() ? AppStrings.get(R.string.bl_entrando_na_conta) : AppStrings.get(R.string.bl_entrando_como) + name;
        }
        if (line.contains("LWJGL Version") || line.contains("Backend library")) return AppStrings.get(R.string.bl_iniciando_os_graficos);
        if (line.contains("OpenAL") || line.contains("Sound engine")) return AppStrings.get(R.string.bl_iniciando_o_audio);
        if (line.contains("Reloading ResourceManager") || line.contains("Loading")) return AppStrings.get(R.string.bl_carregando_recursos);
        return null;
    }

    /** Quanto do carregamento cada linha do log representa (0..1), para o bloco rachar e a barra encher; -1 = nada. */
    private static float launchStageFromLog(String line) {
        if (line == null) return -1f;
        if (line.contains("Setting user:")) return 0.12f;
        if (line.contains("Loading") && line.contains(" mods")) return 0.22f; // Fabric/Forge: "Loading 42 mods"
        if (line.contains("LWJGL Version") || line.contains("Backend library")) return 0.35f;
        if (line.contains("OpenAL") || line.contains("Sound engine")) return 0.55f;
        if (line.contains("Reloading ResourceManager")) return 0.68f;
        if (line.contains("Created:") && line.contains("atlas")) return 0.85f; // texturas montadas
        return -1f;
    }

    // As duas últimas linhas do log no canto de baixo da tela de carregamento (atualizadas no máximo ~6x por segundo)
    private final String[] mLaunchLogLines = new String[2];
    private boolean mLaunchLogPosted = false;
    private final Runnable mLaunchLogUpdate = () -> {
        mLaunchLogPosted = false;
        if (mLaunchSplashDone) return;
        StringBuilder text = new StringBuilder();
        for (String l : mLaunchLogLines) if (l != null) { if (text.length() > 0) text.append('\n'); text.append(l); }
        binding.launchLogLines.setText(text);
    };

    private void rememberLaunchLogLine(String line) {
        if (line == null) return;
        String clean = line.trim();
        if (clean.isEmpty()) return;
        if (clean.length() > 90) clean = clean.substring(0, 90) + "…";
        synchronized (mLaunchLogLines) {
            mLaunchLogLines[0] = mLaunchLogLines[1];
            mLaunchLogLines[1] = clean;
            if (mLaunchLogPosted) return;
            mLaunchLogPosted = true;
        }
        mLaunchHandler.postDelayed(mLaunchLogUpdate, 160);
    }

    private void setLaunchStatus(String status) {
        runOnUiThread(() -> {
            if (!mLaunchSplashDone) binding.gameTipStatus.setText(status);
        });
    }

    // ---- Caixinha de dicas da tela de carregamento ----
    private static final int[] TIP_IDS = {
            R.string.bl_tip_01, R.string.bl_tip_02, R.string.bl_tip_03, R.string.bl_tip_04,
            R.string.bl_tip_05, R.string.bl_tip_06, R.string.bl_tip_07, R.string.bl_tip_08,
            R.string.bl_tip_09, R.string.bl_tip_10, R.string.bl_tip_11, R.string.bl_tip_12,
            R.string.bl_tip_13, R.string.bl_tip_14, R.string.bl_tip_15, R.string.bl_tip_16
    };
    private static final long TIP_INTERVAL_MS = 6500L;
    /** Quanto tempo a notificação da dica fica parada na tela antes de sair. */
    private static final long TIP_SHOWN_MS = 4600L;
    private com.matheustgp.brasillauncher.game.TipRotation mTipRotation;
    private final Runnable mTipTick = new Runnable() {
        @Override
        public void run() {
            if (mLaunchSplashDone || mTipRotation == null) return;
            showTipToast(getString(TIP_IDS[mTipRotation.next()]));
            mLaunchHandler.postDelayed(this, TIP_INTERVAL_MS);
        }
    };

    private void startLaunchTips() {
        if (!AllSettings.getLoadingTips().getValue()) {
            binding.gameTipCard.setVisibility(View.GONE);
            return;
        }
        mTipRotation = new com.matheustgp.brasillauncher.game.TipRotation(TIP_IDS.length, new java.util.Random());
        // A primeira dica entra logo depois que a tela aparece
        mLaunchHandler.postDelayed(mTipTick, 700L);
    }

    /** A dica entra deslizando pela direita, como a notificação de conquista do jogo, fica um pouco e sai. */
    private void showTipToast(CharSequence text) {
        View card = binding.gameTipCard;
        binding.gameTipBody.setText(text);
        card.animate().cancel();
        card.post(() -> {
            if (mLaunchSplashDone) return;
            float offscreen = card.getWidth() + getResources().getDimension(R.dimen._12sdp) * 2;
            card.setTranslationX(offscreen);
            card.setVisibility(View.VISIBLE);
            card.animate().translationX(0f).setStartDelay(0).setDuration(380)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                    .withEndAction(() -> card.animate().translationX(offscreen).setStartDelay(TIP_SHOWN_MS).setDuration(320)
                            .setInterpolator(new android.view.animation.AccelerateInterpolator(2f)).start())
                    .start();
        });
    }

    private void stopLaunchTips() {
        mLaunchHandler.removeCallbacks(mTipTick);
        binding.gameTipCard.animate().cancel();
    }

    private void finishLaunchSplash() {
        if (mLaunchSplashDone) return;
        mLaunchSplashDone = true;
        stopLaunchTips();
        mLaunchHandler.removeCallbacks(mLaunchLogUpdate);
        // O bloco termina de quebrar enquanto a tela some; depois a animação para de vez
        binding.launchMining.finish();
        mLaunchHandler.postDelayed(() -> binding.launchMining.stop(), 600L);
        mLaunchHandler.removeCallbacks(mLaunchPoll);
        if (mLaunchLogHooked) {
            com.matheustgp.brasillauncher.logview.LogHub.unsubscribe(this);
            mLaunchLogHooked = false;
        }
        AnimUtils.setVisibilityAnim(binding.gameTip, 0, false, 400, null);
    }

    /** Liga (ou tira) a camada do controle "Toque Horizon" quando ele é o layout escolhido. */
    private void syncHorizonTouch(String layoutPath) {
        com.matheustgp.brasillauncher.horizontouch.HorizonTouch.sync(this, binding.contentFrame, binding.mainControlLayout, layoutPath);
    }

    private void loadControls() {
        try {
            // Load keys
            binding.mainControlLayout.loadLayout(minecraftVersion.getControl());
            syncHorizonTouch(minecraftVersion.getControl());
        } catch(IOException e) {
            try {
                Logging.w("MainActivity", "Unable to load the control file, loading the default now", e);
                binding.mainControlLayout.loadLayout((String) null);
            } catch (IOException ioException) {
                Tools.showError(this, ioException);
            }
        } catch (Throwable th) {
            Tools.showError(this, th);
        }
        mGameMenuWrapper.setVisibility(!binding.mainControlLayout.hasMenuButton());
        binding.mainControlLayout.toggleControlVisible();
    }

    @Override
    public void onAttachedToWindow() {
        LauncherPreferences.computeNotchSize(this);
        loadControls();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (AllStaticSettings.enableGyro) mGyroControl.enable();
        // retorne ao jogo quando retornado ao launcher
        if (CallbackBridge.isGrabbing()){
            sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE);
        }
        // está com o foco = true
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 1);
    }

    @Override
    protected void onPause() {
        mGyroControl.disable();
        // Solta tudo o que estava pressionado: o Android não entrega os eventos de soltar depois da pausa,
        // então o jogo continuava andando, quebrando bloco ou com o botão do controle preso ao voltar.
        binding.mainGameRenderView.releaseGamepadInputs();
        CallbackBridge.releaseAllPressed();
        // Os botões também esquecem o que estava apertado/ligado; senão o próximo toque num botão que alterna
        // (correr, agachar) só "desligava" uma tecla que já tinha sido solta e parecia não funcionar
        binding.mainControlLayout.releaseAllButtons();
        com.matheustgp.brasillauncher.horizontouch.HorizonTouch.releaseAll(binding.mainControlLayout);
        // quando pausado, vá temporariamente para o Menu do jogo
        if (CallbackBridge.isGrabbing()){
            sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE);
        }
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 0);
        super.onPause();
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 1);
    }

    @Override
    protected void onStop() {
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 0);
        super.onStop();
    }

    /**
     * Chamado pelo SDL via JNI (SDL_ShowMessageBox): o SDL procura este método na Activity que foi
     * registrada como contexto. Sem ele, qualquer caixa de mensagem do SDL (ex.: erro fatal do Minecraft
     * ao iniciar) derrubava o jogo com SIGABRT. Mostra o diálogo na thread de UI e espera a escolha.
     *
     * @return id do botão escolhido, ou -1
     */
    @SuppressWarnings("unused")
    public int messageboxShowMessageBox(int flags, String title, String message,
                                        int[] buttonFlags, int[] buttonIds, String[] buttonTexts, int[] colors) {
        if (buttonTexts == null || buttonIds == null || buttonIds.length != buttonTexts.length) return -1;
        if (Looper.myLooper() == Looper.getMainLooper()) return -1; // bloquearia a própria UI

        final int[] selection = {-1};
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        runOnUiThread(() -> {
            try {
                androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(title)
                        .setMessage(message)
                        .setCancelable(false);
                if (buttonTexts.length > 0) builder.setPositiveButton(buttonTexts[0], (d, w) -> selection[0] = buttonIds[0]);
                if (buttonTexts.length > 1) builder.setNegativeButton(buttonTexts[1], (d, w) -> selection[0] = buttonIds[1]);
                if (buttonTexts.length > 2) builder.setNeutralButton(buttonTexts[2], (d, w) -> selection[0] = buttonIds[2]);
                builder.setOnDismissListener(d -> done.countDown());
                builder.show();
            } catch (Throwable t) {
                done.countDown(); // sem Activity válida: não trava a thread do jogo
            }
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            return -1;
        }
        return selection[0];
    }

    private static volatile java.lang.ref.WeakReference<GameActivity> sInstance;

    /**
     * Chamado quando o processo do jogo está prestes a morrer (exit da JVM). Se a Activity continuar registrada
     * no sistema quando o processo morre, o Android a recria sozinho e o jogo "reabre". Por isso ela é encerrada
     * e removida da lista de tarefas antes, esperando a conclusão (a thread do jogo morre logo depois).
     */
    public static void finishForProcessExit() {
        com.matheustgp.brasillauncher.game.GameExitWatch.markEnded();
        GameActivity activity = sInstance == null ? null : sInstance.get();
        if (activity == null) return;
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Runnable finish = () -> {
            try {
                activity.finishAndRemoveTask();
            } finally {
                done.countDown();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            finish.run();
            return;
        }
        activity.runOnUiThread(finish);
        try {
            done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Tela fechada de propósito (erro mostrado, saída do jogo...): se o processo morrer depois, não é um fechamento sem aviso
        if (isFinishing()) com.matheustgp.brasillauncher.game.GameExitWatch.markEnded();
        mLaunchHandler.removeCallbacks(mLaunchPoll);
        if (mLogWatchHandler != null) {
            mLogWatchHandler.removeCallbacks(mFatalPoll);
            mLogWatchThread.quitSafely();
            mLogWatchHandler = null;
            mLogWatchThread = null;
        }
        LanManager.INSTANCE.shutdown();
        LanManager.INSTANCE.detach(this);
        LanNearby.INSTANCE.disableMulticast();
        if (mMenuSettingsInitListener != null) mMenuSettingsInitListener.closeSpinner();
        if (mMusicPanel != null) mMusicPanel.release();
        CallbackBridge.removeGrabListener(binding.mainTouchpad);
        CallbackBridge.removeGrabListener(binding.mainGameRenderView);
        getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(this);
        ContextExecutor.clearActivity();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        mGyroControl.updateOrientation();
        Tools.updateWindowSize(this);
        binding.mainGameRenderView.refreshSize();
        runOnUiThread(() -> binding.mainControlLayout.refreshControlButtonPositions());
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        TaskExecutors.getUIHandler().postDelayed(() -> binding.mainGameRenderView.refreshSize(), 500);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (mFilesController != null && mFilesController.handleActivityResult(requestCode, resultCode, data)) return;
        if (requestCode == 1 && resultCode == Activity.RESULT_OK) {
            try {
                binding.mainControlLayout.loadLayout((String) null);
            } catch (IOException e) {
                Logging.e("LoadLayout", Tools.printToString(e));
            }
        }
    }

    @Override
    public boolean shouldIgnoreNotch() {
        return AllSettings.getIgnoreNotch().getValue();
    }

    @Override
    public void onGlobalLayout() {
        Rect rect = new Rect();
        View decorView = getWindow().getDecorView();
        decorView.getWindowVisibleDisplayFrame(rect);

        int screenHeight = decorView.getHeight();
        if (screenHeight * 2 / 3 > rect.bottom) {
            if (!isKeyboardVisible) {
                binding.mainTouchCharInput.addTextChangedListener(mInputWatcher);
                setInputPreview(true);
            }
            isKeyboardVisible = true;
        } else if (isKeyboardVisible) {
            binding.mainTouchCharInput.removeTextChangedListener(mInputWatcher);
            setInputPreview(false);
            isKeyboardVisible = false;
        }
    }

    private void setInputPreview(boolean show) {
        mInputPreviewAnim.clearEntries();
        mInputPreviewAnim.apply(new AnimPlayer.Entry(binding.inputPreviewLayout, show ? Animations.FadeIn : Animations.FadeOut))
                .setOnStart(() -> binding.inputPreviewLayout.setVisibility(View.VISIBLE))
                .setOnEnd(() -> binding.inputPreviewLayout.setVisibility(show ? View.VISIBLE : View.GONE))
                .start();
    }

    // Ativa / Desativa o Mouse
    public static void toggleMouse(Context ctx) {
        if (CallbackBridge.isGrabbing()) return;

        if (binding != null) {
            Toast.makeText(ctx, binding.mainTouchpad.switchState()
                            ? R.string.control_mouseon : R.string.control_mouseoff,
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if(isInEditor) {
            if(event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if(event.getAction() == KeyEvent.ACTION_DOWN) binding.mainControlLayout.askToExit(this);
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        boolean handleEvent;
        if(!(handleEvent = binding.mainGameRenderView.processKeyEvent(event))) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && !binding.mainTouchCharInput.isEnabled()) {
                if(event.getAction() != KeyEvent.ACTION_UP) return true; // We eat it anyway
                sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ESCAPE);
                return true;
            }
        }
        return handleEvent;
    }

    public static void switchKeyboardState() {
        if (binding != null) binding.mainTouchCharInput.switchKeyboardState();
    }

    /**
     * Teclado físico com um campo de texto focado (o campo do SDL no Minecraft 26+, que fica ativo durante o jogo,
     * ou o campo do teclado virtual): o Android entrega a tecla primeiro ao teclado do sistema (IME), antes da
     * Activity. Vários teclados (Samsung, Xiaomi, SwiftKey...) consomem a tecla física e devolvem só texto: W, A, S e D
     * viravam letras digitadas (o personagem não andava ou dava um passo só), TAB e ESC sumiam. Chamado no
     * onKeyPreIme desses campos, entrega a tecla direto ao jogo pelo mesmo caminho de {@link #dispatchKeyEvent}.
     * @return true se o jogo usou a tecla (o IME não a recebe)
     */
    public static boolean dispatchHardwareKeyBeforeIme(KeyEvent event) {
        if (!isHardwareKeyboardEvent(event)) return false;
        GameActivity activity = sInstance == null ? null : sInstance.get();
        if (activity == null || binding == null || activity.isInEditor || activity.isFinishing()) return false;
        return activity.dispatchKeyEvent(event);
    }

    /** Tecla vinda de fora do teclado virtual (teclado USB/Bluetooth, scrcpy, Phone Link, Multi Control/DeX, apps de teclado remoto). As teclas geradas pelo teclado virtual não passam pelo onKeyPreIme. */
    public static boolean isHardwareKeyboardEvent(KeyEvent event) {
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0) return false;
        return event.isFromSource(InputDevice.SOURCE_KEYBOARD);
    }

    private static void setUri(Context context, String input) {
        if(input.startsWith("file:")) {
            int truncLength = 5;
            if(input.startsWith("file://")) truncLength = 7;
            input = input.substring(truncLength);
            Logging.i("MainActivity", input);

            File inputFile = new File(input);
            FileTools.shareFile(context, inputFile);
            Logging.i("In-game Share File/Folder", "Start!");
        } else {
            ZHTools.openLink(context, input, "*/*");
        }
    }

    public static void openLink(String link) {
        // Better way! (perhaps)
        ContextExecutor.executeTaskWithAllContext(context -> {
            try {
                setUri(context, link);
            } catch (Throwable th) {
                Tools.showError(context, th);
            }
        });
    }

    public static void querySystemClipboard() {
        TaskExecutors.runInUIThread(()->{
            ClipData clipData = GLOBAL_CLIPBOARD.getPrimaryClip();
            if(clipData == null) {
                AWTInputBridge.nativeClipboardReceived(null, null);
                return;
            }
            ClipData.Item firstClipItem = clipData.getItemAt(0);
            //TODO: coerce to HTML if the clip item is styled
            CharSequence clipItemText = firstClipItem.getText();
            if(clipItemText == null) {
                AWTInputBridge.nativeClipboardReceived(null, null);
                return;
            }
            AWTInputBridge.nativeClipboardReceived(clipItemText.toString(), "plain");
        });
    }

    public static void putClipboardData(String data, String mimeType) {
        TaskExecutors.runInUIThread(()-> {
            ClipData clipData = switch (mimeType) {
                case "text/plain" -> ClipData.newPlainText("AWT Paste", data);
                case "text/html" -> ClipData.newHtmlText("AWT Paste", data, data);
                default -> null;
            };
            if(clipData != null) GLOBAL_CLIPBOARD.setPrimaryClip(clipData);
        });
    }

    @Override
    public void onClickedMenu() {
        ensureGameMenu();
        DrawerLayout drawerLayout = binding.mainDrawerOptions;
        View navigationView = binding.mainNavigationView;

        boolean open = drawerLayout.isDrawerOpen(navigationView);
        if (open) drawerLayout.closeDrawer(navigationView);
        else drawerLayout.openDrawer(navigationView);

        navigationView.requestLayout();
    }

    @Override
    public void exitEditor() {
        try {
            GameActivity.binding.mainControlLayout.loadLayout((CustomControls)null);
            GameActivity.binding.mainControlLayout.setModifiable(false);
            System.gc();
            GameActivity.binding.mainControlLayout.loadLayout(minecraftVersion.getControl());
            syncHorizonTouch(minecraftVersion.getControl());
            mGameMenuWrapper.setVisibility(!binding.mainControlLayout.hasMenuButton());
        } catch (IOException e) {
            Tools.showError(this,e);
        }
        ensureGameMenu();
        binding.mainNavigationView.removeAllViews();
        binding.mainNavigationView.addView(mGameMenuBinding.getRoot());
        isInEditor = false;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        // provavelmente nesse momento isActive é false
        binding.mainGameRenderView.start(GameService.isActive(), binding.mainTouchpad);
        GameService.setActive(true);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        // quando desconectado, desative o serviço do jogo novamente
        GameService.setActive(false);
    }

    /*
     * Android 14 (or some devices, at least) seems to dispatch the the captured mouse events as trackball events
     * due to a bug(?) somewhere(????)
     */
    private boolean checkCaptureDispatchConditions(MotionEvent event) {
        int eventSource = event.getSource();
        // On my device, the mouse sends events as a relative mouse device.
        // Not comparing with == here because apparently `eventSource` is a mask that can
        // sometimes indicate multiple sources, like in the case of InputDevice.SOURCE_TOUCHPAD
        // (which is *also* an InputDevice.SOURCE_MOUSE when controlling a cursor)
        return (eventSource & InputDevice.SOURCE_MOUSE_RELATIVE) != 0 ||
                (eventSource & InputDevice.SOURCE_MOUSE) != 0;
    }

    @Override
    public boolean dispatchTrackballEvent(MotionEvent ev) {
        if(checkCaptureDispatchConditions(ev))
            return binding.mainGameRenderView.dispatchCapturedPointerEvent(ev);
        else return super.dispatchTrackballEvent(ev);
    }

    private class MenuSettingsInitListener implements View.OnClickListener, SeekBar.OnSeekBarChangeListener, CompoundButton.OnCheckedChangeListener, OnSpinnerItemSelectedListener<HotbarType>, DrawerLayout.DrawerListener {
        private final ViewGameMenuBinding binding;

        public MenuSettingsInitListener(ViewGameMenuBinding binding) {
            this.binding = binding;
            this.binding.hotbarWidth.setMax(currentDisplayMetrics.widthPixels / 2);
            this.binding.hotbarHeight.setMax(currentDisplayMetrics.heightPixels / 2);

            MenuUtils.initSeekBarValue(this.binding.resolutionScaler, PowerSaver.ratio(), this.binding.resolutionScalerValue, "%");
            MenuUtils.initSeekBarValue(this.binding.timeLongPressTrigger, AllSettings.getTimeLongPressTrigger().getValue(), this.binding.timeLongPressTriggerValue, "ms");
            MenuUtils.initSeekBarValue(this.binding.mouseSpeed, AllSettings.getMouseSpeed().getValue(), this.binding.mouseSpeedValue, "%");
            MenuUtils.initSeekBarValue(this.binding.controlsOpacity, com.matheustgp.brasillauncher.controls.ControlsOpacity.load(), this.binding.controlsOpacityValue, "%");
            MenuUtils.initSeekBarValue(this.binding.popupOpacity, com.matheustgp.brasillauncher.ui.view.PopupOpacity.current(), this.binding.popupOpacityValue, "%");
            MenuUtils.initSeekBarValue(this.binding.gyroSensitivity, AllSettings.getGyroSensitivity().getValue(), this.binding.gyroSensitivityValue, "%");
            MenuUtils.initSeekBarValue(this.binding.hotbarHeight, AllSettings.getHotbarHeight().getValue().getValue(), this.binding.hotbarHeightValue, "px");
            MenuUtils.initSeekBarValue(this.binding.hotbarWidth, AllSettings.getHotbarWidth().getValue().getValue(), this.binding.hotbarWidthValue, "px");

            this.binding.openMemoryInfo.setChecked(AllSettings.getGameMenuShowMemory().getValue());
            this.binding.openFpsInfo.setChecked(AllSettings.getGameMenuShowFPS().getValue());
            this.binding.disableGestures.setChecked(AllSettings.getDisableGestures().getValue());
            this.binding.disableDoubleTap.setChecked(AllSettings.getDisableDoubleTap().getValue());
            this.binding.enableGyro.setChecked(AllSettings.getEnableGyro().getValue());
            this.binding.gyroInvertX.setChecked(AllSettings.getGyroInvertX().getValue());
            this.binding.gyroInvertY.setChecked(AllSettings.getGyroInvertY().getValue());

            refreshLayoutVisible(this.binding.timeLongPressTriggerLayout, !AllSettings.getDisableGestures().getValue());
            refreshLayoutVisible(this.binding.gyroLayout, AllSettings.getEnableGyro().getValue());

            this.binding.forceClose.setOnClickListener(this);
            this.binding.logOutput.setOnClickListener(this);
            this.binding.sendCustomKey.setOnClickListener(this);
            this.binding.lanMenu.setOnClickListener(this);
            this.binding.quickCommands.setOnClickListener(this);
            this.binding.gameMusic.setOnClickListener(this);
            this.binding.gameMenuClose.setOnClickListener(this);
            this.binding.popupOpacity.setOnSeekBarChangeListener(this);
            this.binding.popupOpacityRemove.setOnClickListener(this);
            this.binding.popupOpacityAdd.setOnClickListener(this);
            this.binding.gameFiles.setOnClickListener(this);
            this.binding.reloadResources.setOnClickListener(this);
            this.binding.openMemoryInfo.setOnCheckedChangeListener(this);
            this.binding.openMemoryInfoLayout.setOnClickListener(this);
            this.binding.openFpsInfo.setOnCheckedChangeListener(this);
            this.binding.openFpsInfoLayout.setOnClickListener(this);

            this.binding.resolutionScaler.setOnSeekBarChangeListener(this);
            this.binding.resolutionScalerRemove.setOnClickListener(this);
            this.binding.resolutionScalerAdd.setOnClickListener(this);

            this.binding.disableGestures.setOnCheckedChangeListener(this);
            this.binding.disableGesturesLayout.setOnClickListener(this);

            this.binding.disableDoubleTap.setOnCheckedChangeListener(this);
            this.binding.disableDoubleTapLayout.setOnClickListener(this);

            this.binding.timeLongPressTrigger.setOnSeekBarChangeListener(this);
            this.binding.timeLongPressTriggerRemove.setOnClickListener(this);
            this.binding.timeLongPressTriggerAdd.setOnClickListener(this);

            this.binding.mouseSpeed.setOnSeekBarChangeListener(this);
            this.binding.mouseSpeedRemove.setOnClickListener(this);
            this.binding.mouseSpeedAdd.setOnClickListener(this);

            this.binding.controlsOpacity.setOnSeekBarChangeListener(this);
            this.binding.controlsOpacityRemove.setOnClickListener(this);
            this.binding.controlsOpacityAdd.setOnClickListener(this);

            this.binding.customMouse.setOnClickListener(this);
            this.binding.replacementCustomcontrol.setOnClickListener(this);
            this.binding.editControl.setOnClickListener(this);

            this.binding.enableGyro.setOnCheckedChangeListener(this);
            this.binding.enableGyroLayout.setOnClickListener(this);

            this.binding.gyroSensitivity.setOnSeekBarChangeListener(this);
            this.binding.gyroSensitivityRemove.setOnClickListener(this);
            this.binding.gyroSensitivityAdd.setOnClickListener(this);

            this.binding.gyroInvertX.setOnCheckedChangeListener(this);
            this.binding.gyroInvertXLayout.setOnClickListener(this);

            this.binding.gyroInvertY.setOnCheckedChangeListener(this);
            this.binding.gyroInvertYLayout.setOnClickListener(this);

            ObjectSpinnerAdapter<HotbarType> hotbarTypeAdapter = new ObjectSpinnerAdapter<>(
                    this.binding.hotbarType,
                    hotbarType -> getString(hotbarType.getNameId())
            );
            hotbarTypeAdapter.setItems(HotbarType.getEntries());
            this.binding.hotbarType.setSpinnerAdapter(hotbarTypeAdapter);
            this.binding.hotbarType.setIsFocusable(true);
            this.binding.hotbarType.setOnSpinnerItemSelectedListener(this);
            this.binding.hotbarType.selectItemByIndex(HotbarUtils.getCurrentTypeIndex());

            this.binding.hotbarHeight.setOnSeekBarChangeListener(this);
            this.binding.hotbarHeightRemove.setOnClickListener(this);
            this.binding.hotbarHeightAdd.setOnClickListener(this);

            this.binding.hotbarWidth.setOnSeekBarChangeListener(this);
            this.binding.hotbarWidthRemove.setOnClickListener(this);
            this.binding.hotbarWidthAdd.setOnClickListener(this);
        }

        private void dialogSendCustomKey() {
            getKeyboardDialog().setOnMultiKeycodeSelectListener(selectedKeycodes -> {
                Task.runTask(() -> {
                    selectedKeycodes.forEach(keycode -> sendKeyPress(keycode, true));
                    return null;
                }).ended(a -> {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException ignore) {
                    }
                    selectedKeycodes.forEach(keycode -> sendKeyPress(keycode, false));
                }).execute();
            }).show();
        }

        private void sendKeyPress(int keycode, boolean isDown) {
            System.out.println("Test keycode: " + keycode);
            int lwjglKeycode = EfficientAndroidLWJGLKeycode.getValueByIndex(keycode);
            System.out.println("Test lwjglKeycode: " + lwjglKeycode);
            if (keycode >= LwjglGlfwKeycode.GLFW_KEY_UNKNOWN) {
                CallbackBridge.sendKeyPress(lwjglKeycode, CallbackBridge.getCurrentMods(), isDown);
                CallbackBridge.setModifiers(lwjglKeycode, isDown);
            }
        }

        private void replacementCustomControls() {
            SelectControlsDialog dialog = new SelectControlsDialog(GameActivity.this, file -> {
                try {
                    GameActivity.binding.mainControlLayout.loadLayout(file.getAbsolutePath());
                    syncHorizonTouch(file.getAbsolutePath());
                    mGameMenuWrapper.setVisibility(!GameActivity.binding.mainControlLayout.hasMenuButton());
                } catch (IOException ignored) {}
            });
            dialog.setTitleText(R.string.replacement_customcontrol);
            dialog.show();
        }

        private void openCustomControls() {
            GameActivity.binding.mainControlLayout.setModifiable(true);
            GameActivity.binding.mainNavigationView.removeAllViews();
            GameActivity.binding.mainNavigationView.addView(mControlSettingsBinding.getRoot());
            com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(mControlSettingsBinding.getRoot());
            mGameMenuWrapper.setVisibility(true);
            isInEditor = true;
        }

        @Override public void onClick(View v) {
            if (v == binding.forceClose) ZHTools.dialogForceClose(GameActivity.this);
            else if (v == binding.logOutput) GameActivity.binding.mainLoggerView.toggleViewWithAnim();
            else if (v == binding.sendCustomKey) dialogSendCustomKey();
            else if (v == binding.gameMenuClose) GameActivity.binding.mainDrawerOptions.closeDrawers();
            else if (v == binding.popupOpacityRemove) MenuUtils.adjustSeekbar(binding.popupOpacity, -1);
            else if (v == binding.popupOpacityAdd) MenuUtils.adjustSeekbar(binding.popupOpacity, 1);
            else if (v == binding.gameFiles) mFilesController.openPanel();
            else if (v == binding.reloadResources) mFilesController.reloadResources();
            else if (v == binding.gameMusic) {
                GameActivity.binding.mainDrawerOptions.closeDrawers();
                if (mMusicPanel != null) mMusicPanel.toggle();
            }
            else if (v == binding.lanMenu) new LanDialog(GameActivity.this, () -> minecraftVersion.getGameDir()).show();
            else if (v == binding.quickCommands) {
                // Versão do Minecraft (não a da instância: "1.20.1-Forge-47" vira "1.20.1")
                String mcVersion = minecraftVersion.getVersionInfo() != null
                        ? minecraftVersion.getVersionInfo().getMinecraftVersion() : minecraftVersion.getVersionName();
                new com.matheustgp.brasillauncher.commands.QuickCommandsDialog(GameActivity.this, mcVersion,
                        () -> { GameActivity.binding.mainDrawerOptions.closeDrawers(); return kotlin.Unit.INSTANCE; }).show();
            }
            else if (v == binding.openMemoryInfoLayout) MenuUtils.toggleSwitchState(binding.openMemoryInfo);
            else if (v == binding.openFpsInfoLayout) MenuUtils.toggleSwitchState(binding.openFpsInfo);
            else if (v == binding.resolutionScalerRemove) MenuUtils.adjustSeekbar(binding.resolutionScaler, -1);
            else if (v == binding.resolutionScalerAdd) MenuUtils.adjustSeekbar(binding.resolutionScaler, 1);
            else if (v == binding.disableGesturesLayout) MenuUtils.toggleSwitchState(binding.disableGestures);
            else if (v == binding.disableDoubleTapLayout) MenuUtils.toggleSwitchState(binding.disableDoubleTap);
            else if (v == binding.timeLongPressTriggerRemove) MenuUtils.adjustSeekbar(binding.timeLongPressTrigger, -1);
            else if (v == binding.timeLongPressTriggerAdd) MenuUtils.adjustSeekbar(binding.timeLongPressTrigger, 1);
            else if (v == binding.mouseSpeedRemove) MenuUtils.adjustSeekbar(binding.mouseSpeed, -1);
            else if (v == binding.mouseSpeedAdd) MenuUtils.adjustSeekbar(binding.mouseSpeed, 1);
            else if (v == binding.controlsOpacityRemove) MenuUtils.adjustSeekbar(binding.controlsOpacity, -1);
            else if (v == binding.controlsOpacityAdd) MenuUtils.adjustSeekbar(binding.controlsOpacity, 1);
            else if (v == binding.customMouse) new SelectMouseDialog(GameActivity.this, () -> GameActivity.binding.mainTouchpad.updateMouseDrawable()).show();
            else if (v == binding.replacementCustomcontrol) replacementCustomControls();
            else if (v == binding.editControl) openCustomControls();
            else if (v == binding.enableGyroLayout) MenuUtils.toggleSwitchState(binding.enableGyro);
            else if (v == binding.gyroSensitivityRemove) MenuUtils.adjustSeekbar(binding.gyroSensitivity, -1);
            else if (v == binding.gyroSensitivityAdd) MenuUtils.adjustSeekbar(binding.gyroSensitivity, 1);
            else if (v == binding.gyroInvertXLayout) MenuUtils.toggleSwitchState(binding.gyroInvertX);
            else if (v == binding.gyroInvertYLayout) MenuUtils.toggleSwitchState(binding.gyroInvertY);
            else if (v == binding.hotbarWidthRemove) MenuUtils.adjustSeekbar(binding.hotbarWidth, -1);
            else if (v == binding.hotbarWidthAdd) MenuUtils.adjustSeekbar(binding.hotbarWidth, 1);
            else if (v == binding.hotbarHeightRemove) MenuUtils.adjustSeekbar(binding.hotbarHeight, -1);
            else if (v == binding.hotbarHeightAdd) MenuUtils.adjustSeekbar(binding.hotbarHeight, 1);
        }

        @Override
        @SuppressLint("SetTextI18n")
        public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
            updateSeekbarValue(s, !fromUser);
        }
        @Override public void onStartTrackingTouch(SeekBar s) {}
        @Override public void onStopTrackingTouch(SeekBar s) {
            updateSeekbarValue(s, true);
        }

        private void updateSeekbarValue(SeekBar seekbar, boolean saveValue) {
            int progress = seekbar == null ? 0 : seekbar.getProgress();

            if (seekbar == binding.resolutionScaler) {
                if (saveValue) AllSettings.getResolutionRatio().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.resolutionScalerValue, "%");

                // Com a resolução personalizada ligada, a escala vem da janela escolhida
                if (!CustomResolution.isActive()) AllStaticSettings.scaleFactor = progress / 100f;
                GameActivity.binding.mainGameRenderView.refreshSize();
            } else if (seekbar == binding.timeLongPressTrigger) {
                if (saveValue) AllSettings.getTimeLongPressTrigger().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.timeLongPressTriggerValue, "ms");
                AllStaticSettings.timeLongPressTrigger = progress;
            } else if (seekbar == binding.popupOpacity) {
                if (saveValue) AllSettings.getGamePopupOpacity().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.popupOpacityValue, "%");
                // Ao vivo: o painel muda enquanto você arrasta, e dá para ver o jogo por trás
                com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(binding.getRoot(), progress);
            } else if (seekbar == binding.controlsOpacity) {
                if (saveValue) AllSettings.getControlsOpacity().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.controlsOpacityValue, "%");
                // Ao vivo: os botões do Pojav e o Toque Horizon mudam enquanto você arrasta
                com.matheustgp.brasillauncher.controls.ControlsOpacity.set(GameActivity.binding.mainControlLayout, progress);
            } else if (seekbar == binding.mouseSpeed) {
                if (saveValue) AllSettings.getMouseSpeed().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.mouseSpeedValue, "%");
            } else if (seekbar == binding.gyroSensitivity) {
                if (saveValue) AllSettings.getGyroSensitivity().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.gyroSensitivityValue, "%");
                AllStaticSettings.gyroSensitivity = progress;
            } else if (seekbar == binding.hotbarWidth) {
                if (saveValue) AllSettings.getHotbarWidth().getValue().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.hotbarWidthValue, "px");
                EventBus.getDefault().post(new HotbarChangeEvent(progress, binding.hotbarHeight.getProgress()));
            } else if (seekbar == binding.hotbarHeight) {
                if (saveValue) AllSettings.getHotbarHeight().getValue().put(progress).save();

                MenuUtils.updateSeekbarValue(progress, binding.hotbarHeightValue, "px");
                EventBus.getDefault().post(new HotbarChangeEvent(binding.hotbarWidth.getProgress(), progress));
            }
        }

        @Override public void onCheckedChanged(CompoundButton v, boolean isChecked) {
            if (v == binding.openMemoryInfo) {
                AllSettings.getGameMenuShowMemory().put(isChecked).save();
                mGameMenuWrapper.refreshSettingsState();
            } else if (v == binding.openFpsInfo) {
                AllSettings.getGameMenuShowFPS().put(isChecked).save();
                mGameMenuWrapper.refreshSettingsState();
            } else if (v == binding.disableGestures) {
                refreshLayoutVisible(binding.timeLongPressTriggerLayout, !isChecked);
                AllSettings.getDisableGestures().put(isChecked).save();
            } else if (v == binding.disableDoubleTap) {
                AllSettings.getDisableDoubleTap().put(isChecked).save();
                AllStaticSettings.disableDoubleTap = isChecked;
            } else if (v == binding.enableGyro) {
                refreshLayoutVisible(binding.gyroLayout, isChecked);
                AllSettings.getEnableGyro().put(isChecked).save();
                AllStaticSettings.enableGyro = isChecked;
                mGyroControl.updateOrientation();
                if (isChecked) mGyroControl.enable();
                else mGyroControl.disable();
            } else if (v == binding.gyroInvertX) {
                AllSettings.getGyroInvertX().put(isChecked).save();
                AllStaticSettings.gyroInvertX = isChecked;
            } else if (v == binding.gyroInvertY) {
                AllSettings.getGyroInvertY().put(isChecked).save();
                AllStaticSettings.gyroInvertY = isChecked;
            }
        }

        private void refreshLayoutVisible(View view, boolean visible) {
            view.setVisibility(visible ? View.VISIBLE : View.GONE);
        }

        @Override public void onItemSelected(int i, @Nullable HotbarType t, int i1, HotbarType t1) {
            if (t1 == HotbarType.AUTO) {
                binding.hotbarWidthLayout.setVisibility(View.GONE);
                binding.hotbarHeightLayout.setVisibility(View.GONE);
            } else if (t1 == HotbarType.MANUALLY) {
                binding.hotbarWidthLayout.setVisibility(View.VISIBLE);
                binding.hotbarHeightLayout.setVisibility(View.VISIBLE);
                binding.hotbarWidth.setProgress(AllSettings.getHotbarWidth().getValue().getValue());
                binding.hotbarHeight.setProgress(AllSettings.getHotbarHeight().getValue().getValue());
            }

            AllSettings.getHotbarType().put(t1.getValueName()).save();
            EventBus.getDefault().post(new RefreshHotbarEvent());
        }
        @Override public void onDrawerSlide(@NonNull View drawerView, float slideOffset) {}
        @Override public void onDrawerOpened(@NonNull View drawerView) {}
        @Override public void onDrawerClosed(@NonNull View drawerView) {}
        @Override public void onDrawerStateChanged(int newState) {
            // O PowerSpinner não fecha sozinho: fecha o seletor de tipo da hotbar quando o menu muda
            closeSpinner();
        }

        public void closeSpinner() {
            binding.hotbarType.dismiss();
        }
    }
}
