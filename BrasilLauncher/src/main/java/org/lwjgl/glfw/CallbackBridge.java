package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipDescription;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.GrabListener;
import net.kdt.pojavlaunch.Logger;
import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.MinecraftGLSurface;
import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode;
import org.libsdl.app.SDLActivity;
import java.util.ArrayList;

import dalvik.annotation.optimization.CriticalNative;

public class CallbackBridge {
    private static final int GLFW_IBEAM_CURSOR = 0x36002;
    private static final int GLFW_HAND_CURSOR = 0x36004;
    private static final int GLFW_CROSSHAIR_CURSOR = 0x36003;
    private static final int GLFW_RESIZE_NS_CURSOR = 0x36006;
    private static final int GLFW_RESIZE_EW_CURSOR = 0x36005;
    private static final int GLFW_RESIZE_ALL_CURSOR = 0x36009;
    private static final int GLFW_NOT_ALLOWED_CURSOR = 0x3600A;
    private static final int GLFW_ARROW_CURSOR = 0x36001;

    public static final Choreographer sChoreographer = Choreographer.getInstance();
    private static boolean isGrabbing = false;
    private static final ArrayList<GrabListener> grabListeners = new ArrayList<>();

    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    private static int cursorShape = GLFW_ARROW_CURSOR;

    public static volatile int windowWidth, windowHeight;
    public static volatile int physicalWidth, physicalHeight;
    public static float mouseX, mouseY;
    public volatile static boolean holdingAlt, holdingCapslock, holdingCtrl,
            holdingNumlock, holdingShift;

    // Notification types
    public static boolean sdlControllerActive = false;
    public static final int NOTIF_TYPE_SDL = 0;

    // Notification actions
    public static final int ACTION_INIT_LAUNCHER_INTEGRATION = 0;
    public static final int ACTION_SEND_TEXTBOX_RECT = 1;
    public static final int ACTION_INIT_CONTROLLER = 2;
    public static final int ACTION_DEINIT_CONTROLLER = 3;
    public static final int ACTION_START_TEXT_INPUT = 4;
    public static final int ACTION_STOP_TEXT_INPUT = 5;


    /**
     * Used for any sort of notification that needs to be given from the JRE side
     * @return if notification successful
     */
    // Called from JRE side via jni
    @SuppressWarnings("unused")
    @Keep
    public static boolean notifyLauncher(int type, int... action) {
        if (type == NOTIF_TYPE_SDL) {
            if (action[0] == ACTION_INIT_LAUNCHER_INTEGRATION) {
                try {
                    // We need to load this ourselves because some mods skip loading it due to
                    // broken logic somewhere.
                    System.loadLibrary("SDL3");
                    System.loadLibrary("SDL2");
                    org.libsdl.app.SDL.setupJNI();
                    MinecraftGLSurface.sdlEnabled = true;
                    // A varredura inicial de controles do SDL tem trava de 3 s e não zera entre partidas: sem esta
                    // sincronização um controle já conectado podia não aparecer até ser reconectado (como no
                    // ZalithLauncher2, SdlBridge.setupJNI)
                    boolean devicesSynced = org.libsdl.app.SDLControllerManager.pollInputDevicesSafely("jni-setup");
                    Logger.appendToLog("BrasilLauncher: SDL input devices synced: " + devicesSynced);
                    if (SDLActivity.getSDLSurface() != null) {
                        // Notifies SDL of native surface res which is needed for proper input handling
                        SDLActivity.getSDLSurface().nativeResize(windowWidth, windowHeight);
                    }
                    Logger.appendToLog("BrasilLauncher: SDL support enabled!");
                    return true;
                } catch (Throwable e) {
                    // UnsatisfiedLinkError (biblioteca SDL ausente/ABI errada) é Error, não Exception: antes escapava para o
                    // código nativo que chamou e o jogo caía sem dizer o motivo no log.
                    Logger.appendToLog("BrasilLauncher: Failed to initialize SDL launcher-side integration! We will likely crash: " + e);
                }
            }
            if (action[0] == ACTION_SEND_TEXTBOX_RECT) {
                if (action.length >= 5) SDLActivity.onGameTextCaret(action[1], action[2], action[3], action[4]);
            }
            if (action[0] == ACTION_START_TEXT_INPUT) SDLActivity.onGameTextInputStarted();
            if (action[0] == ACTION_STOP_TEXT_INPUT) SDLActivity.onGameTextInputStopped();
            if (action[0] == ACTION_INIT_CONTROLLER) {
                sdlControllerActive = true;
            }
            if (action[0] == ACTION_DEINIT_CONTROLLER) {
                sdlControllerActive = false;
            }
        }
        return false;
    }

    public static void putMouseEventWithCoords(int button, float x, float y) {
        putMouseEventWithCoords(button, true, x, y);
        sChoreographer.postFrameCallbackDelayed(l -> putMouseEventWithCoords(button, false, x, y), 33);
    }

    public static void putMouseEventWithCoords(int button, boolean isDown, float x, float y /* , int dz, long nanos */) {
        sendCursorPos(x, y);
        sendMouseKeycode(button, CallbackBridge.getCurrentMods(), isDown);
    }


    /* ---- Entrada para o SDL (Minecraft 26+) ----
     * O jogo com SDL não usa a ponte do GLFW: cada evento enviado abaixo vai para a ponte antiga (nativeSend*)
     * e, quando o SDL está ativo, também para o SDL (SDLActivity.onNative*), como no Amethyst e no ZalithLauncher2.
     */

    /* ---- Estado pressionado, para soltar tudo quando o app sai do primeiro plano ---- */
    private static final Object sPressedLock = new Object();
    /** Teclas GLFW pressionadas (GLFW_KEY_LAST = 348). */
    private static final boolean[] sPressedKeys = new boolean[512];
    /** Botões GLFW do mouse pressionados (bit = número do botão, 0..7). */
    private static int sPressedMouseButtons = 0;

    private static void trackKey(int keycode, boolean isDown) {
        if (keycode <= 0 || keycode >= sPressedKeys.length) return;
        synchronized (sPressedLock) {
            sPressedKeys[keycode] = isDown;
        }
    }

    /** Se o launcher deixou esta tecla (código GLFW) apertada no jogo. */
    public static boolean isKeyPressed(int keycode) {
        if (keycode <= 0 || keycode >= sPressedKeys.length) return false;
        synchronized (sPressedLock) {
            return sPressedKeys[keycode];
        }
    }

    private static void trackMouseButton(int button, boolean isDown) {
        if (button < 0 || button > 7) return;
        synchronized (sPressedLock) {
            if (isDown) sPressedMouseButtons |= (1 << button);
            else sPressedMouseButtons &= ~(1 << button);
        }
    }

    /**
     * Envia "soltar" para toda tecla e botão do mouse que o jogo ainda considera pressionado e limpa os
     * modificadores. Sem isso, ao trocar de app no meio de um movimento o jogo continuava andando/quebrando.
     */
    public static void releaseAllPressed() {
        int[] keys;
        int mouseButtons;
        synchronized (sPressedLock) {
            int count = 0;
            for (boolean b : sPressedKeys) if (b) count++;
            keys = new int[count];
            int i = 0;
            for (int k = 0; k < sPressedKeys.length; k++) {
                if (sPressedKeys[k]) {
                    keys[i++] = k;
                    sPressedKeys[k] = false;
                }
            }
            mouseButtons = sPressedMouseButtons;
            sPressedMouseButtons = 0;
        }
        holdingAlt = holdingCapslock = holdingCtrl = holdingNumlock = holdingShift = false;
        for (int key : keys) sendKeycode(key, '\u0000', 0, 0, false);
        for (int b = 0; b <= 7; b++) {
            if ((mouseButtons & (1 << b)) != 0) sendMouseKeycode(b, 0, false);
        }
    }

    /** Botões do mouse atualmente pressionados, no formato de MotionEvent.getButtonState() (o SDL pede isso). */
    private static int sMouseButtonState = 0;
    /** Última posição enviada ao SDL (para virar movimento relativo quando o cursor está capturado). */
    private static float sSdlLastX, sSdlLastY;

    public static void sendCursorPos(float x, float y) {
        mouseX = x;
        mouseY = y;
        nativeSendCursorPos(mouseX, mouseY);
        if (!MinecraftGLSurface.sdlEnabled) return;
        try {
            if (isGrabbing) {
                // Câmera: o SDL espera deslocamento relativo, não a posição
                SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, x - sSdlLastX, y - sSdlLastY, true);
            } else {
                // HOVER_MOVE e MOVE são equivalentes no SDL
                SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, x, y, false);
            }
        } catch (Throwable ignored) {
        }
        sSdlLastX = x;
        sSdlLastY = y;
    }

    public static void sendCursorDelta(float x, float y) {
        sendCursorPos(mouseX + x, mouseY + y);
    }

    public static void sendKeycode(int keycode, char keychar, int scancode, int modifiers, boolean isDown) {
        // TODO CHECK: This may cause input issue, not receive input!
        if(keycode != 0)  nativeSendKey(keycode,scancode,isDown ? 1 : 0, modifiers);
        trackKey(keycode, isDown);
        if(isDown && keychar != '\u0000') {
            nativeSendCharMods(keychar,modifiers);
            nativeSendChar(keychar);
        }
        if (!MinecraftGLSurface.sdlEnabled) return;
        int androidKeycode = EfficientAndroidLWJGLKeycode.getSdlAndroidKeycode(keycode);
        try {
            if (androidKeycode != KeyEvent.KEYCODE_UNKNOWN) {
                if (isDown) SDLActivity.onNativeKeyDown(androidKeycode);
                else SDLActivity.onNativeKeyUp(androidKeycode);
                SDLActivity.trackLauncherKey(androidKeycode, isDown);
            }
            // O jogo só insere caracteres em SDL_EVENT_TEXT_INPUT: só o KEYDOWN não digita nada
            if (isDown && isTextEventChar(keychar, modifiers)) sdlCommitText(String.valueOf(keychar));
        } catch (Throwable ignored) {
        }
    }

    private static boolean isTextEventChar(char keychar, int modifiers) {
        if (Character.isISOControl(keychar)) return false;
        return (modifiers & LwjglGlfwKeycode.GLFW_MOD_CONTROL) == 0;
    }

    /** Envia texto como SDL_EVENT_TEXT_INPUT (o SDL descarta se não houver campo de texto ativo). */
    private static void sdlCommitText(String text) {
        try {
            SDLActivity.onNativeTextInput(text);
        } catch (Throwable ignored) {
        }
    }

    public static void sendChar(char keychar, int modifiers){
        nativeSendCharMods(keychar,modifiers);
        nativeSendChar(keychar);
        if (!MinecraftGLSurface.sdlEnabled) return;
        // Caracteres do teclado virtual só entram no jogo como texto do SDL
        if (isTextEventChar(keychar, modifiers)) sdlCommitText(String.valueOf(keychar));
    }

    public static void sendKeyPress(int keyCode, int modifiers, boolean status) {
        sendKeyPress(keyCode, 0, modifiers, status);
    }

    public static void sendKeyPress(int keyCode, int scancode, int modifiers, boolean status) {
        sendKeyPress(keyCode, '\u0000', scancode, modifiers, status);
    }

    public static void sendKeyPress(int keyCode, char keyChar, int scancode, int modifiers, boolean status) {
        CallbackBridge.sendKeycode(keyCode, keyChar, scancode, modifiers, status);
    }

    public static void sendKeyPress(int keyCode) {
        sendKeyPress(keyCode, CallbackBridge.getCurrentMods(), true);
        sendKeyPress(keyCode, CallbackBridge.getCurrentMods(), false);
    }

    public static void sendMouseButton(int button, boolean status) {
        CallbackBridge.sendMouseKeycode(button, CallbackBridge.getCurrentMods(), status);
    }

    public static void sendMouseKeycode(int button, int modifiers, boolean isDown) {
        nativeSendMouseButton(button, isDown ? 1 : 0, modifiers);
        trackMouseButton(button, isDown);
        if (!MinecraftGLSurface.sdlEnabled) return;
        int aKey = getAKey(button);
        if (aKey == -1) return;
        // O SDL espera o MotionEvent.getButtonState(), que não inclui o botão que acabou de ser solto
        if (isDown) sMouseButtonState |= aKey;
        else sMouseButtonState &= ~aKey;
        try {
            SDLActivity.onNativeMouse(sMouseButtonState, isDown ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP, mouseX, mouseY, false);
        } catch (Throwable ignored) {
        }
        // Toque numa caixa de texto do jogo: é ele que abre o teclado virtual
        if (isDown && button == LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT && !isGrabbing) SDLActivity.onGameClick(mouseX, mouseY);
    }

    private static int getAKey(int button) {
        int aKey = -1;
        aKey = switch (button) {
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT -> MotionEvent.BUTTON_PRIMARY;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT -> MotionEvent.BUTTON_SECONDARY;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE -> MotionEvent.BUTTON_TERTIARY;
            // Voltar e avançar são invertidos no SDL (igual ao Amethyst)
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_5 -> MotionEvent.BUTTON_BACK;
            case LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_4 -> MotionEvent.BUTTON_FORWARD;
            default -> aKey;
        };
        return aKey;
    }

    public static void sendScroll(double xoffset, double yoffset) {
        nativeSendScroll(xoffset, yoffset);
        if (!MinecraftGLSurface.sdlEnabled) return;
        try {
            SDLActivity.onNativeMouse(0, MotionEvent.ACTION_SCROLL, (float) xoffset, (float) yoffset, false);
        } catch (Throwable ignored) {
        }
    }

    public static void sendUpdateWindowSize(int w, int h) {
        nativeSendScreenSize(w, h);
    }

    public static boolean isGrabbing() {
        // Avoid going through the JNI each time.
        return isGrabbing;
    }

    // Called from JRE side
    @SuppressWarnings("unused")
    public static @Nullable String accessAndroidClipboard(int type, String copy) {
        switch (type) {
            case CLIPBOARD_COPY:
                MainActivity.GLOBAL_CLIPBOARD.setPrimaryClip(ClipData.newPlainText("Copy", copy));
                return null;

            case CLIPBOARD_PASTE:
                if (MainActivity.GLOBAL_CLIPBOARD.hasPrimaryClip() && MainActivity.GLOBAL_CLIPBOARD.getPrimaryClipDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    return MainActivity.GLOBAL_CLIPBOARD.getPrimaryClip().getItemAt(0).getText().toString();
                } else {
                    return "";
                }

            case CLIPBOARD_OPEN:
                MainActivity.openLink(copy);
                return null;
            default: return null;
        }
    }

    public static int getCurrentMods() {
        int currMods = 0;
        if (holdingAlt) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_ALT;
        } if (holdingCapslock) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_CAPS_LOCK;
        } if (holdingCtrl) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_CONTROL;
        } if (holdingNumlock) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_NUM_LOCK;
        } if (holdingShift) {
            currMods |= LwjglGlfwKeycode.GLFW_MOD_SHIFT;
        }
        return currMods;
    }

    public static void setModifiers(int keyCode, boolean isDown){
        switch (keyCode){
            case LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT:
                CallbackBridge.holdingShift = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL:
                CallbackBridge.holdingCtrl = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_LEFT_ALT:
                CallbackBridge.holdingAlt = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_CAPS_LOCK:
                CallbackBridge.holdingCapslock = isDown;
                return;

            case LwjglGlfwKeycode.GLFW_KEY_NUM_LOCK:
                CallbackBridge.holdingNumlock = isDown;
        }
    }

    /**
     * Minecraft 26.x: o jogo prendeu/soltou o mouse pelo SDL (modo de mouse relativo). Mesmo efeito do aviso do GLFW
     * das versões antigas, e o lado nativo também fica sabendo (pojav_environ->isGrabbing).
     */
    public static void setGrabbingFromSdl(boolean grabbing) {
        if (isGrabbing == grabbing) return;
        onGrabStateChanged(grabbing);
        try {
            nativeSetGrabbingState(grabbing);
        } catch (UnsatisfiedLinkError ignored) {
            // libpojavexec sem a função (não deveria acontecer): o lado Java já foi avisado
        }
    }

    //Called from JRE side
    @SuppressWarnings("unused")
    private static void onGrabStateChanged(final boolean grabbing) {
        isGrabbing = grabbing;
        sChoreographer.postFrameCallbackDelayed((time) -> {
            // If the grab re-changed, skip notify process
            if(isGrabbing != grabbing) return;

            System.out.println("Grab changed : " + grabbing);
            synchronized (grabListeners) {
                for (GrabListener g : grabListeners) g.onGrabState(grabbing);
            }

        }, 16);
    }

    //Called from JRE side (in minecraft 26.1+)
    @SuppressWarnings("unused")
    @Keep
    private static void onCursorShapeChanged(final int shape) {
        CursorShape newShape;
        switch (shape) {
            case 0x36002: newShape = CursorShape.IBeam; break;
            case 0x36003: newShape = CursorShape.CrossHair; break;
            case 0x36004: newShape = CursorShape.Hand; break;
            case 0x36005: newShape = CursorShape.ResizeEW; break;
            case 0x36006: newShape = CursorShape.ResizeNS; break;
            case 0x36009: newShape = CursorShape.ResizeAll; break;
            case 0x3600A: newShape = CursorShape.NotAllowed; break;
            default: newShape = CursorShape.Arrow;
        }
        sCursorShape = newShape;
        CursorShapeListener listener = sCursorShapeListener;
        if (listener != null) listener.onCursorShape(newShape);
    }

    // Chamado pelo hook de exit() da JVM, antes do processo do jogo morrer
    @SuppressWarnings("unused")
    @Keep
    private static void onJvmExit() {
        com.matheustgp.brasillauncher.GameActivity.finishForProcessExit();
    }

    public interface CursorShapeListener {
        void onCursorShape(CursorShape shape);
    }

    private static volatile CursorShape sCursorShape = CursorShape.Arrow;
    private static volatile CursorShapeListener sCursorShapeListener;

    public static CursorShape getCursorShape() {
        return sCursorShape;
    }

    public static void setCursorShapeListener(CursorShapeListener listener) {
        sCursorShapeListener = listener;
    }

    public static void addGrabListener(GrabListener listener) {
        synchronized (grabListeners) {
            listener.onGrabState(isGrabbing);
            grabListeners.add(listener);
        }
    }
    public static void removeGrabListener(GrabListener listener) {
        synchronized (grabListeners) {
            grabListeners.remove(listener);
        }
    }

    @Keep @CriticalNative public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);

    @Keep @CriticalNative private static native boolean nativeSendChar(char codepoint);
    // GLFW: GLFWCharModsCallback deprecated, but is Minecraft still use?
    @Keep @CriticalNative private static native boolean nativeSendCharMods(char codepoint, int mods);
    @Keep @CriticalNative private static native void nativeSendKey(int key, int scancode, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendCursorPos(float x, float y);
    @Keep @CriticalNative private static native void nativeSendMouseButton(int button, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendScroll(double xoffset, double yoffset);
    @Keep @CriticalNative private static native void nativeSendScreenSize(int width, int height);
    @Keep public static native void nativeSetWindowAttrib(int attrib, int value);
    @Keep private static native void nativeSetGrabbingState(boolean grabbing);
    @Keep public static native int getCurrentFps();

    static {
        System.loadLibrary("pojavexec");
    }
}

