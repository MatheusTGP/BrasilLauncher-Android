package net.kdt.pojavlaunch;

import static org.lwjgl.glfw.CallbackBridge.sendMouseButton;
import static org.lwjgl.glfw.CallbackBridge.windowHeight;
import static org.lwjgl.glfw.CallbackBridge.windowWidth;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.util.AttributeSet;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.matheustgp.brasillauncher.event.RefreshHotbarEvent;
import com.matheustgp.brasillauncher.feature.MCOptions;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.game.PowerSaver;
import com.matheustgp.brasillauncher.renderer.Renderers;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;
import com.matheustgp.brasillauncher.ui.activity.BaseActivity;

import net.kdt.pojavlaunch.customcontrols.ControlLayout;
import net.kdt.pojavlaunch.customcontrols.gamepad.DefaultDataProvider;
import net.kdt.pojavlaunch.customcontrols.gamepad.Gamepad;
import net.kdt.pojavlaunch.customcontrols.mouse.AbstractTouchpad;
import net.kdt.pojavlaunch.customcontrols.mouse.AndroidPointerCapture;
import net.kdt.pojavlaunch.customcontrols.mouse.InGUIEventProcessor;
import net.kdt.pojavlaunch.customcontrols.mouse.InGameEventProcessor;
import net.kdt.pojavlaunch.customcontrols.mouse.TouchEventProcessor;
import net.kdt.pojavlaunch.utils.JREUtils;

import org.greenrobot.eventbus.EventBus;
import org.libsdl.app.SDL;
import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLSurface;
import org.lwjgl.glfw.CallbackBridge;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fr.spse.gamepad_remapper.RemapperManager;
import fr.spse.gamepad_remapper.RemapperView;

/**
 * Class dealing with showing minecraft surface and taking inputs to dispatch them to minecraft
 */
public class MinecraftGLSurface extends View implements GrabListener {

    /** O jogo já pediu o modo da tela (realStart rodou); volta a pedir se a view for reanexada. */
    private boolean mRefreshRateRequested = false;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mRefreshRateRequested && getContext() instanceof Activity) {
            com.matheustgp.brasillauncher.game.DisplayRefreshRate.attach((Activity) getContext());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        com.matheustgp.brasillauncher.game.DisplayRefreshRate.detach();
    }
    /**
     * Executor exclusivo, de uma única thread, para repassar eventos de controle ao SDL.
     * O pool compartilhado (PojavApplication.sExecutorService) tem 4 threads e podia
     * entregar "soltar" antes de "apertar", deixando botões presos ou ignorados.
     * Uma thread só garante que o SDL recebe os eventos na mesma ordem do Android.
     */
    private static final ExecutorService sSdlInputExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "SDL-Input");
        thread.setDaemon(true);
        return thread;
    });

    /* Gamepad object for gamepad inputs, instantiated on need */
    private Gamepad mGamepad = null;
    /* The RemapperView.Builder object allows you to set which buttons to remap */
    private final RemapperManager mInputManager = new RemapperManager(getContext(), new RemapperView.Builder(null)
            .remapA(true)
            .remapB(true)
            .remapX(true)
            .remapY(true)
            .remapLeftJoystick(true)
            .remapRightJoystick(true)
            .remapStart(true)
            .remapSelect(true)
            .remapLeftShoulder(true)
            .remapRightShoulder(true)
            .remapLeftTrigger(true)
            .remapRightTrigger(true)
            .remapDpad(true));

    /* Sensitivity, adjusted according to screen size */
    private final double mSensitivityFactor = (1.4 * (1080f/ Tools.getDisplayMetrics((BaseActivity) getContext()).heightPixels));

    /* Surface ready listener, used by the activity to launch minecraft */
    SurfaceReadyListener mSurfaceReadyListener = null;
    final Object mSurfaceReadyListenerLock = new Object();
    /* View holding the surface, either a SurfaceView or a TextureView (Important)*/
    View mSurface;

    private final InGameEventProcessor mIngameProcessor = new InGameEventProcessor(mSensitivityFactor);
    private final InGUIEventProcessor mInGUIProcessor = new InGUIEventProcessor();
    private TouchEventProcessor mCurrentTouchProcessor = mInGUIProcessor;
    private AndroidPointerCapture mPointerCapture;
    private boolean mLastGrabState = false;

    private final OnRenderingStartedListener mOnRenderingStartedListener = null;
    private boolean mIsRenderingStarted = false;
    public static boolean sdlEnabled = false;

    public MinecraftGLSurface(Context context) {
        this(context, null);
    }

    public MinecraftGLSurface(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        setFocusable(true);
    }

    private void setUpPointerCapture(AbstractTouchpad touchpad) {
        if(mPointerCapture != null) mPointerCapture.detach();
        mPointerCapture = new AndroidPointerCapture(touchpad, this);
    }

    /* Surface nativa atual, compartilhada com o SDL */
    private Surface mNativeSurface;
    /* Entrada de analógicos (movimento) repassada ao SDL */
    protected static View.OnGenericMotionListener motionListener = (v, event) -> false;

    /**
     * Prepara o lado Java do SDL (sem carregar nenhuma biblioteca nativa: isso só acontece quando o jogo
     * inicia o SDL e a integração do launcher é ativada em {@link CallbackBridge#notifyLauncher}).
     */
    private static void setupSDL(Context ctx, Surface nativeSurface, ViewGroup layout) {
        SDLSurface surface = new SDLSurface(ctx);
        motionListener = SDLActivity.getMotionListener();
        // Precisa rodar aqui (thread com looper), senão o SDLCommandHandler quebra
        SDL.initialize();
        SDL.setContext((Activity) ctx);
        SDLActivity.externalInitialize(surface, layout, nativeSurface);
    }

    /** O SDL não usa a resolução escalada: ele renderiza fora da tela se receber outro tamanho. */
    private static void sdlSurfaceChanged(SurfaceHolder holder, int format) {
        SDLSurface sdlSurface = SDLActivity.getSDLSurface();
        if (sdlEnabled && sdlSurface != null) {
            // Os dois primeiros argumentos não são usados
            sdlSurface.surfaceChanged(holder, format, Tools.currentDisplayMetrics.widthPixels, Tools.currentDisplayMetrics.heightPixels);
        }
    }

    /** @return true se o SDL tratou a perda da superfície (nesse caso a ponte não deve ser liberada) */
    private static boolean sdlSurfaceDestroyed(SurfaceHolder holder) {
        SDLSurface sdlSurface = SDLActivity.getSDLSurface();
        if (!sdlEnabled || sdlSurface == null) return false;
        sdlSurface.surfaceDestroyed(holder);
        return true;
    }

    private void sdlSetNativeSurface() {
        if (sdlEnabled && mNativeSurface != null) SDLSurface.setNativeSurface(mNativeSurface);
    }

    /** Initialize the view and all its settings
     * @param isAlreadyRunning set to true to tell the view that the game is already running
     *                         (only updates the window without calling the start listener)
     * @param touchpad the optional cursor-emulating touchpad, used for touch event processing
     *                 when the cursor is not grabbed
     */
    public void start(boolean isAlreadyRunning, AbstractTouchpad touchpad){
        setUpPointerCapture(touchpad);
        mInGUIProcessor.setAbstractTouchpad(touchpad);

        // O Kopper Zink tem a orientação errada num SurfaceView (como no Amethyst): usa sempre o TextureView
        boolean isKopper = false;
        try {
            isKopper = Renderers.INSTANCE.isCurrentRendererValid()
                    && Renderers.INSTANCE.getCurrentRenderer().getRendererId().contains("kopper");
        } catch (Throwable ignored) { }
        if (AllSettings.getAlternateSurface().getValue() && !isKopper) {
            SurfaceView surfaceView = new SurfaceView(getContext());
            mSurface = surfaceView;
            mNativeSurface = surfaceView.getHolder().getSurface();
            setupSDL(getContext(), mNativeSurface, (ViewGroup) getParent());

            surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
                private boolean isCalled = isAlreadyRunning;

                @Override
                public void surfaceCreated(@NonNull SurfaceHolder holder) {
                    if (isCalled) {
                        // Ponte configurada
                        JREUtils.setupBridgeWindow(surfaceView.getHolder().getSurface());
                        sdlSetNativeSurface();
                        return;
                    }
                    isCalled = true;
                    realStart(surfaceView.getHolder().getSurface());
                }

                @Override
                public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
                    sdlSurfaceChanged(holder, format);
                    refreshSize();
                }

                @Override
                public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
                    // Com SDL ativo, ele cuida da superfície; sem SDL, libera a ponte como sempre
                    if (!sdlSurfaceDestroyed(holder)) JREUtils.releaseBridgeWindow();
                }
            });

            ((ViewGroup)getParent()).addView(surfaceView);
        } else {
            TextureView textureView = new TextureView(getContext());
            textureView.setOpaque(true);
            textureView.setAlpha(1.0f);
            mSurface = textureView;

            textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                private boolean isCalled = isAlreadyRunning;
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    Surface tSurface = new Surface(surface);
                    mNativeSurface = tSurface;
                    setupSDL(getContext(), tSurface, (ViewGroup) getParent());
                    if (isCalled) {
                        JREUtils.setupBridgeWindow(tSurface);
                        sdlSetNativeSurface();
                        return;
                    }
                    isCalled = true;
                    realStart(tSurface);
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                    sdlSurfaceChanged(null, 0);
                    refreshSize();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                    if (!sdlSurfaceDestroyed(null)) JREUtils.releaseBridgeWindow();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                    if (!mIsRenderingStarted) {
                        mIsRenderingStarted = true;
                        // Quando o jogo começa a desenhar, tira o fundo do launcher (evita translucidez em alguns aparelhos)
                        if (mOnRenderingStartedListener != null) mOnRenderingStartedListener.isStarted();
                    }
                }
            });

            ((ViewGroup)getParent()).addView(textureView);
        }

    }

    /**
     * The touch event for both grabbed an non-grabbed mouse state on the touch screen
     * Does not cover the virtual mouse touchpad
     */
    @Override
    @SuppressWarnings("accessibility")
    public boolean onTouchEvent(MotionEvent e) {
        // Kinda need to send this back to the layout
        if(((ControlLayout)getParent()).getModifiable()) return false;

        // Looking for a mouse to handle, won't have an effect if no mouse exists.
        for (int i = 0; i < e.getPointerCount(); i++) {
            int toolType = e.getToolType(i);
            if(toolType == MotionEvent.TOOL_TYPE_MOUSE) {
                if(mPointerCapture != null) {
                    mPointerCapture.handleAutomaticCapture();
                    return true;
                }
            }else if(toolType != MotionEvent.TOOL_TYPE_STYLUS) continue;

            // Mouse found
            if(CallbackBridge.isGrabbing()) return false;
            CallbackBridge.sendCursorPos(e.getX(i) * AllStaticSettings.scaleFactor, e.getY(i) * AllStaticSettings.scaleFactor);
            return true; //mouse event handled successfully
        }
        return mCurrentTouchProcessor.processTouchEvent(e);
    }

    /** Movimento de um botão com passagem do mouse: só gira a câmera, e só com o mouse preso (jogando). */
    public void applyPassThruMotion(float dx, float dy) {
        if (!CallbackBridge.isGrabbing()) return;
        mIngameProcessor.applyCameraMotion(dx, dy);
    }

    /** Solta botões e analógicos do controle físico (usado quando a Activity é pausada). */
    public void releaseGamepadInputs() {
        if (mGamepad != null) mGamepad.releaseAllInputs();
    }

    // Criar o gamepad padrão
    private void createGamepad(View contextView, InputDevice inputDevice) {
        mGamepad = new Gamepad(contextView, inputDevice, DefaultDataProvider.INSTANCE, true);
    }

    /**
     * The event for mouse/joystick movements
     */
    @SuppressLint("NewApi")
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int mouseCursorIndex = -1;

        if(Gamepad.isGamepadEvent(event)){
            // O SDL recebe os analógicos em paralelo; quando ele assume o controle, o launcher não processa
            if (sdlEnabled) {
                final MotionEvent copy = MotionEvent.obtain(event);
                sSdlInputExecutor.execute(() -> {
                    try {
                        motionListener.onGenericMotion(this, copy);
                    } catch (Throwable ignored) {
                        Log.e("MinecraftGLSurface", "SDL failed to send motionevent!");
                    } finally {
                        copy.recycle();
                    }
                });
                if (CallbackBridge.sdlControllerActive) return true;
            }
            if(mGamepad == null) createGamepad(this, event.getDevice());

            mInputManager.handleMotionEventInput(getContext(), event, mGamepad);
            return true;
        }

        for(int i = 0; i < event.getPointerCount(); i++) {
            if(event.getToolType(i) != MotionEvent.TOOL_TYPE_MOUSE && event.getToolType(i) != MotionEvent.TOOL_TYPE_STYLUS ) continue;
            // Mouse found
            mouseCursorIndex = i;
            break;
        }
        if(mouseCursorIndex == -1) return false; // we cant consoom that, theres no mice!

        // Make sure we grabbed the mouse if necessary
        updateGrabState(CallbackBridge.isGrabbing());

        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_MOVE:
                // Câmera (cursor capturado pelo jogo): a posição absoluta faria a visão dar um salto. O movimento
                // certo chega pela captura do ponteiro (relativo); se ela caiu, tenta recuperar.
                if(CallbackBridge.isGrabbing()) {
                    if(mPointerCapture != null) mPointerCapture.ensureCaptured();
                    return true;
                }
                CallbackBridge.mouseX =(event.getX(mouseCursorIndex) * AllStaticSettings.scaleFactor);
                CallbackBridge.mouseY = (event.getY(mouseCursorIndex) * AllStaticSettings.scaleFactor);
                CallbackBridge.sendCursorPos(CallbackBridge.mouseX, CallbackBridge.mouseY);
                return true;
            case MotionEvent.ACTION_SCROLL:
                CallbackBridge.sendScroll(event.getAxisValue(MotionEvent.AXIS_HSCROLL), event.getAxisValue(MotionEvent.AXIS_VSCROLL));
                return true;
            case MotionEvent.ACTION_BUTTON_PRESS:
                return sendMouseButtonUnconverted(event.getActionButton(),true);
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return sendMouseButtonUnconverted(event.getActionButton(),false);
            default:
                return false;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (mCurrentTouchProcessor != null) {
            mCurrentTouchProcessor.dispatchTouchEvent(event, this);
        }
        return super.dispatchTouchEvent(event);
    }

    /** The event for keyboard/ gamepad button inputs */
    public boolean processKeyEvent(KeyEvent event) {

        //Filtering useless events by order of probability
        int eventKeycode = event.getKeyCode();
        if(eventKeycode == KeyEvent.KEYCODE_UNKNOWN) return true;
        if(eventKeycode == KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        if(eventKeycode == KeyEvent.KEYCODE_VOLUME_UP) return false;
        if(event.getRepeatCount() != 0) return true;
        int action = event.getAction();
        if(action == KeyEvent.ACTION_MULTIPLE) return true;
        // Ignore the cancelled up events. They occur when the user switches layouts.
        // In accordance with https://developer.android.com/reference/android/view/KeyEvent#FLAG_CANCELED
        if(action == KeyEvent.ACTION_UP &&
                (event.getFlags() & KeyEvent.FLAG_CANCELED) != 0) return true;

        //Sometimes, key events comes from SOME keys of the software keyboard
        //Even weirder, is is unknown why a key or another is selected to trigger a keyEvent
        if((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == KeyEvent.FLAG_SOFT_KEYBOARD){
            if(eventKeycode == KeyEvent.KEYCODE_ENTER) return true; //We already listen to it.
            // O campo de texto fica no GameActivity (a tela de jogo do BrasilLauncher); o MainActivity antigo do Pojav
            // nunca preenchia o dele e um teclado físico (ex.: scrcpy em UHID) derrubava o jogo com NullPointerException
            net.kdt.pojavlaunch.customcontrols.keyboard.TouchCharInput charInput = com.matheustgp.brasillauncher.GameActivity.touchCharInput;
            if (charInput == null) charInput = MainActivity.touchCharInput;
            if (charInput != null) charInput.dispatchKeyEvent(event);
            return true;
        }

        //Sometimes, key events may come from the mouse
        if(event.getDevice() != null
                && ( (event.getSource() & InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
                ||   (event.getSource() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE)  ){

            if(eventKeycode == KeyEvent.KEYCODE_BACK){
                sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT, event.getAction() == KeyEvent.ACTION_DOWN);
                return true;
            }
        }

        if (Gamepad.isGamepadEvent(event)){
            // O Android embute eventos "lixo" de teclado para apps antigos; só repassa ao SDL o que é de controle
            if (sdlEnabled) {
                final KeyEvent copy = new KeyEvent(event);
                sSdlInputExecutor.execute(() -> {
                    try {
                        SDLActivity.handleKeyEvent(this, eventKeycode, copy, null);
                    } catch (Throwable ignored) {
                        Log.e("MinecraftGLSurface", "SDL failed to send keyevent!");
                    }
                });
                if (CallbackBridge.sdlControllerActive) return true;
            }
            if(mGamepad == null) createGamepad(this, event.getDevice());

            mInputManager.handleKeyEventInput(getContext(), event, mGamepad);
            return true;
        }

        int index = EfficientAndroidLWJGLKeycode.getIndexByKey(eventKeycode);
        if(EfficientAndroidLWJGLKeycode.containsIndex(index)) {
            EfficientAndroidLWJGLKeycode.execKey(event, index);
            return true;
        }

        // Some events will be generated an infinite number of times when no consumed
        return (event.getFlags() & KeyEvent.FLAG_FALLBACK) == KeyEvent.FLAG_FALLBACK;
    }

    /** Convert the mouse button, then send it
     * @return Whether the event was processed
     */
    public static boolean sendMouseButtonUnconverted(int button, boolean status) {
        int glfwButton = -256;
        glfwButton = switch (button) {
            case MotionEvent.BUTTON_PRIMARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT;
            case MotionEvent.BUTTON_TERTIARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE;
            case MotionEvent.BUTTON_SECONDARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT;
            default -> glfwButton;
        };
        if(glfwButton == -256) return false;
        sendMouseButton(glfwButton, status);
        return true;
    }

    /** Called when the size need to be set at any point during the surface lifecycle **/
    public void refreshSize() {
        // Resolução personalizada (experimental): o jogo renderiza no tamanho escolhido e a janela fica centralizada
        boolean customWindow = AllStaticSettings.customWindow;
        int newWidth = customWindow ? AllStaticSettings.customWidth
                : Tools.getDisplayFriendlyRes(Tools.currentDisplayMetrics.widthPixels, AllStaticSettings.scaleFactor);
        int newHeight = customWindow ? AllStaticSettings.customHeight
                : Tools.getDisplayFriendlyRes(Tools.currentDisplayMetrics.heightPixels, AllStaticSettings.scaleFactor);
        if (newHeight < 1 || newWidth < 1) {
            Logging.e("MGLSurface", String.format(Locale.getDefault(), "Impossible resolution : %dx%d", newWidth, newHeight));
            return;
        }
        windowWidth = newWidth;
        windowHeight = newHeight;
        if(mSurface == null){
            Logging.w("MGLSurface", "Attempt to refresh size on null surface");
            return;
        }
        if(mSurface instanceof SurfaceView){
            SurfaceView view = (SurfaceView) mSurface;
            if(view.getHolder() != null){
                view.getHolder().setFixedSize(windowWidth, windowHeight);
            }
        }else{
            TextureView view = (TextureView)mSurface;
            if(view.getSurfaceTexture() != null){
                view.getSurfaceTexture().setDefaultBufferSize(windowWidth, windowHeight);
            }
        }

        if (customWindow) applyCustomWindowLayout();

        // Avisa o SDL da resolução da superfície nativa (necessário para a entrada funcionar direito)
        if (sdlEnabled && SDLActivity.getSDLSurface() != null) {
            SDLActivity.getSDLSurface().nativeResize(windowWidth, windowHeight);
        }

        CallbackBridge.sendUpdateWindowSize(windowWidth, windowHeight);
        EventBus.getDefault().post(new RefreshHotbarEvent());
    }

    /**
     * Resolução personalizada: a superfície do jogo e esta view (que recebe os toques) passam a ter o tamanho da janela
     * e ficam no centro da tela; assim as coordenadas de toque continuam saindo do canto da própria janela.
     */
    private void applyCustomWindowLayout() {
        if (!(getParent() instanceof ViewGroup parent)) return;
        parent.setBackgroundColor(Color.BLACK);
        int width = AllStaticSettings.windowViewWidth;
        int height = AllStaticSettings.windowViewHeight;
        setCenteredSize(this, width, height);
        if (mSurface != null) setCenteredSize(mSurface, width, height);
    }

    private static void setCenteredSize(View view, int width, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params instanceof FrameLayout.LayoutParams frameParams) {
            if (frameParams.width == width && frameParams.height == height && frameParams.gravity == Gravity.CENTER) return;
            frameParams.width = width;
            frameParams.height = height;
            frameParams.gravity = Gravity.CENTER;
            view.setLayoutParams(frameParams);
        } else {
            FrameLayout.LayoutParams frameParams = new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
            view.setLayoutParams(frameParams);
        }
    }

    private void realStart(Surface surface){
        // Initial size set
        refreshSize();
        // Ensures we run at correct refresh rate (should also NOT change the resolution being used)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            float maxHz = 120f; // Set to 120 by default just to be safe
            for (float altHz : getDisplay().getMode().getAlternativeRefreshRates()) {
                maxHz = Math.max(maxHz, altHz);
            }
            // Modo economia: não pede a taxa máxima da tela (120 Hz acorda GPU e display a cada 8 ms mesmo com o jogo a 45 FPS)
            String chosen = com.matheustgp.brasillauncher.setting.AllSettings.getWindowFrameRate().getValue();
            float chosenHz = 0f;
            try { chosenHz = Float.parseFloat(chosen); } catch (NumberFormatException ignored) { /* "auto" */ }
            if (chosenHz >= 20f) maxHz = Math.min(chosenHz, 240f); // escolha do usuário em Configurações
            else if (PowerSaver.enabled()) maxHz = PowerSaver.fpsLimit();
            surface.setFrameRate(maxHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
        }
        // O voto acima é ignorado em muitos aparelhos (troca que não é "sem emenda"): pede o modo da tela pela janela,
        // que é um pedido firme, e refaz quando a ROM baixa a taxa no meio do jogo (como no ZalithLauncher2)
        if (getContext() instanceof Activity) {
            mRefreshRateRequested = true;
            com.matheustgp.brasillauncher.game.DisplayRefreshRate.attach((Activity) getContext());
        }

        //Load Minecraft options:
        // Modo economia: limita o FPS e a distância de renderização no options.txt (e desfaz quando desligado)
        PowerSaver.applyToOptions(MCOptions.INSTANCE.gameDir());
        com.matheustgp.brasillauncher.game.LegacyFbo.applyToOptions();
        // NeoForge 26.2+: a tela de carregamento dele (fml.toml) trava a interface com Vulkan
        com.matheustgp.brasillauncher.game.NeoForgeEarlyWindow.apply();
        MCOptions.INSTANCE.set("fullscreen", "false");
        MCOptions.INSTANCE.set("overrideWidth", String.valueOf(windowWidth));
        MCOptions.INSTANCE.set("overrideHeight", String.valueOf(windowHeight));
        MCOptions.INSTANCE.save();
        MCOptions.INSTANCE.getMcScale();

        JREUtils.setupBridgeWindow(surface);
        new Thread(() -> {
            try {
                // Wait until the listener is attached
                synchronized(mSurfaceReadyListenerLock) {
                    if (mSurfaceReadyListener == null) mSurfaceReadyListenerLock.wait();
                }

                mSurfaceReadyListener.isReady();
            } catch (Throwable e) {
                Tools.showError(getContext(), e, true);
            }
        }, "JVM Main thread").start();
    }

    @Override
    public void onGrabState(boolean isGrabbing) {
        post(()->updateGrabState(isGrabbing));
    }

    private TouchEventProcessor pickEventProcessor(boolean isGrabbing) {
        return isGrabbing ? mIngameProcessor : mInGUIProcessor;
    }

    private void updateGrabState(boolean isGrabbing) {
        if(mLastGrabState != isGrabbing) {
            mCurrentTouchProcessor.cancelPendingActions();
            mCurrentTouchProcessor = pickEventProcessor(isGrabbing);
            mLastGrabState = isGrabbing;
        }
    }

    /** A small interface called when the listener is ready for the first time */
    public interface SurfaceReadyListener {
        void isReady();
    }

    public void setSurfaceReadyListener(SurfaceReadyListener listener){
        synchronized (mSurfaceReadyListenerLock) {
            mSurfaceReadyListener = listener;
            mSurfaceReadyListenerLock.notifyAll();
        }
    }

    public interface OnRenderingStartedListener {
        void isStarted();
    }
}
