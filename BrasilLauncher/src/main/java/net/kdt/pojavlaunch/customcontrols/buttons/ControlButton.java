package net.kdt.pojavlaunch.customcontrols.buttons;

import static net.kdt.pojavlaunch.LwjglGlfwKeycode.GLFW_KEY_UNKNOWN;
import static org.lwjgl.glfw.CallbackBridge.sendKeyPress;
import static org.lwjgl.glfw.CallbackBridge.sendMouseButton;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Color;
import com.matheustgp.brasillauncher.controls.KeySkins;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import com.matheustgp.brasillauncher.GameActivity;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.controls.AutoClick;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.MinecraftGLSurface;
import net.kdt.pojavlaunch.customcontrols.ControlData;
import net.kdt.pojavlaunch.customcontrols.ControlLayout;
import net.kdt.pojavlaunch.customcontrols.handleview.EditControlPopup;
import net.kdt.pojavlaunch.customcontrols.mouse.PointerTracker;

import org.lwjgl.glfw.CallbackBridge;

@SuppressLint({"ViewConstructor", "AppCompatCustomView"})
public class ControlButton extends TextView implements ControlInterface {
    private final Paint mRectPaint = new Paint();
    protected ControlData mProperties;
    private final ControlLayout mControlLayout;

    /* Cache value from the ControlData radius for drawing purposes */
    private float mComputedRadius;

    protected boolean mIsToggled = false;
    protected boolean mIsPointerOutOfBounds = false;

    public ControlButton(ControlLayout layout, ControlData properties) {
        super(layout.getContext());
        mControlLayout = layout;
        setGravity(Gravity.CENTER);
        setAllCaps(AllSettings.getButtonAllCaps().getValue());
        setTextColor(Color.WHITE);
        setPadding(4, 4, 4, 4);
        setTextSize(14); // Nullify the default size setting
        setOutlineProvider(null); // Disable shadow casting, removing one drawing pass

        //When a button is created, the width/height has yet to be processed to fit the scaling.
        setProperties(preProcessProperties(properties, layout));

        injectBehaviors();
    }

    @Override
    public View getControlView() {return this;}

    public ControlData getProperties() {
        return mProperties;
    }

    public void setProperties(ControlData properties, boolean changePos) {
        mProperties = properties;
        ControlInterface.super.setProperties(properties, changePos);
        mComputedRadius = ControlInterface.super.computeCornerRadius(mProperties.cornerRadius);

        if (mProperties.isToggle) {
            //For the toggle layer
            final TypedValue value = new TypedValue();
            getContext().getTheme().resolveAttribute(R.attr.colorAccent, value, true);
            mRectPaint.setColor(value.data);
            mRectPaint.setAlpha(128);
        } else {
            mRectPaint.setColor(Color.WHITE);
            mRectPaint.setAlpha(60);
        }

        KeySkins.Skin skin = KeySkins.find(properties.keySkin);
        if (skin == null) {
            setTextColor(Color.WHITE);
            setText(properties.name);
        } else {
            // Tecla com símbolo já desenhado: sem texto. Tecla em branco: o nome vai por cima.
            setTextColor(0xFF1E1E1E);
            setText(skin.getBlank() ? properties.name : "");
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mIsToggled || (!mProperties.isToggle && isActivated()))
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), mComputedRadius, mComputedRadius, mRectPaint);
    }


    public void loadEditValues(EditControlPopup editControlPopup){
        editControlPopup.loadValues(getProperties());
    }

    /** Add another instance of the ControlButton to the parent layout */
    public void cloneButton(){
        ControlData cloneData = new ControlData(getProperties());
        cloneData.dynamicX = "0.5 * ${screen_width}";
        cloneData.dynamicY = "0.5 * ${screen_height}";
        ((ControlLayout) getParent()).addControlButton(cloneData);
    }

    /** Remove any trace of this button from the layout */
    public void removeButton() {
        ControlLayout layout = getControlLayoutParent();
        if (layout == null) return; // já removido (ex.: sub-botão de uma gaveta excluída junto)
        layout.getLayout().mControlDataList.remove(getProperties());
        layout.removeView(this);
    }


    /** Dedos em cima deste botão agora (dois polegares no mesmo botão, ou toques rápidos que se sobrepõem). */
    private int mActivePointers = 0;
    /** Dedo do botão com passagem do mouse: só gira a câmera (ver {@link #passThruMove}). */
    private final PointerTracker mPassThruTracker = new PointerTracker();

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()){
            case MotionEvent.ACTION_MOVE:
                //Send the event to be taken as a mouse action
                if(getProperties().passThruEnabled) passThruMove(event);

                //If out of bounds
                if(event.getX() < getControlView().getLeft() || event.getX() > getControlView().getRight() ||
                        event.getY() < getControlView().getTop()  || event.getY() > getControlView().getBottom()){
                    if(getProperties().isSwipeable && !mIsPointerOutOfBounds){
                        //Remove keys
                        if(!triggerToggle()) {
                            sendKeyPresses(false);
                        }
                    }
                    mIsPointerOutOfBounds = true;
                    getControlLayoutParent().onTouch(this, event);
                    break;
                }

                //Else if we now are in bounds
                if(mIsPointerOutOfBounds) {
                    getControlLayoutParent().onTouch(this, event);
                    //RE-press the button
                    if(getProperties().isSwipeable && !getProperties().isToggle){
                        sendKeyPresses(true);
                    }
                }
                mIsPointerOutOfBounds = false;
                break;

            case MotionEvent.ACTION_DOWN: // 0
            case MotionEvent.ACTION_POINTER_DOWN: // 5
                // Um segundo dedo no mesmo botão não aperta de novo: antes, ao tirar qualquer um dos dois a tecla
                // soltava com o outro ainda em cima, e um botão que alterna ligava e desligava no mesmo gesto
                if(event.getActionMasked() == MotionEvent.ACTION_DOWN) mActivePointers = 0;
                if(++mActivePointers > 1) break;
                if(!getProperties().isToggle){
                    sendKeyPresses(true);
                }
                break;

            case MotionEvent.ACTION_UP: // 1
            case MotionEvent.ACTION_CANCEL: // 3
            case MotionEvent.ACTION_POINTER_UP: // 6
                boolean cancelled = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                if(getProperties().passThruEnabled) passThruEnd(event);
                // Ainda tem outro dedo no botão: continua apertado
                if(!cancelled && event.getActionMasked() == MotionEvent.ACTION_POINTER_UP && --mActivePointers > 0) {
                    mPassThruTracker.cancelTracking();
                    break;
                }
                mActivePointers = 0;
                mPassThruTracker.cancelTracking();
                if(mIsPointerOutOfBounds) getControlLayoutParent().onTouch(this, event);
                mIsPointerOutOfBounds = false;

                if(cancelled) {
                    // Cancelado pelo sistema não é um toque: o que alterna fica como está, o resto solta
                    if(!getProperties().isToggle) sendKeyPresses(false);
                } else if(!triggerToggle()) {
                    sendKeyPresses(false);
                }
                break;

            default:
                return false;
        }

        return super.onTouchEvent(event);
    }

    /**
     * Passagem do mouse: arrastar o dedo no botão gira a câmera. Antes o evento ia inteiro para a tela do jogo, que
     * o tratava como um dedo dela: segurar o botão (pular, usar, soltar item) disparava o "segurar para quebrar"
     * (clique esquerdo junto com o botão), a câmera do outro dedo pulava a cada evento, e soltar o botão
     * cancelava o "quebrar" do dedo da câmera (e nos menus virava um clique no cursor).
     */
    private void passThruMove(MotionEvent event) {
        View gameSurface = getControlLayoutParent().getGameSurface();
        if (AllStaticSettings.useControllerProxy) {
            // O mod TouchController quer os toques crus, como antes
            if (CallbackBridge.isGrabbing() && gameSurface != null) gameSurface.dispatchTouchEvent(event);
            return;
        }
        if (!CallbackBridge.isGrabbing() || !(gameSurface instanceof MinecraftGLSurface)) {
            mPassThruTracker.cancelTracking();
            return;
        }
        mPassThruTracker.trackEvent(event);
        float[] vector = mPassThruTracker.getMotionVector();
        ((MinecraftGLSurface) gameSurface).applyPassThruMotion(vector[0], vector[1]);
    }

    private void passThruEnd(MotionEvent event) {
        if (!AllStaticSettings.useControllerProxy) return;
        View gameSurface = getControlLayoutParent().getGameSurface();
        if (gameSurface != null) gameSurface.dispatchTouchEvent(event);
    }

    /**
     * Esquece o toque atual e desliga o que alterna, sem mandar nada ao jogo (quem chama já soltou as teclas lá:
     * Activity pausada).
     */
    public void releaseInput() {
        mActivePointers = 0;
        mIsPointerOutOfBounds = false;
        mPassThruTracker.cancelTracking();
        stopAutoClick();
        if (mIsToggled) {
            mIsToggled = false;
            invalidate();
        }
        setActivated(false);
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean triggerToggle(){
        //returns true a the toggle system is triggered
        if(mProperties.isToggle){
            mIsToggled = !mIsToggled;
            invalidate();
            sendKeyPresses(mIsToggled);
            return true;
        }
        return false;
    }

    public void sendKeyPresses(boolean isDown){
        setActivated(isDown);
        if (AutoClick.isEnabled(mProperties.autoClickCps)) {
            // Clique contínuo: segurar o botão repete aperta/solta várias vezes por segundo
            if (isDown) startAutoClick(); else stopAutoClick();
            return;
        }
        dispatchKeys(isDown);
    }

    private final Handler mAutoClickHandler = new Handler(Looper.getMainLooper());
    private boolean mAutoClicking = false;
    private boolean mAutoClickDown = false;
    private final Runnable mAutoClickTick = new Runnable() {
        @Override
        public void run() {
            if (!mAutoClicking) return;
            mAutoClickDown = !mAutoClickDown;
            dispatchKeys(mAutoClickDown);
            mAutoClickHandler.postDelayed(this, AutoClick.halfPeriodMs(mProperties.autoClickCps));
        }
    };

    private void startAutoClick() {
        if (mAutoClicking) return;
        mAutoClicking = true;
        mAutoClickDown = false;
        mAutoClickHandler.post(mAutoClickTick); // o primeiro clique sai na hora
    }

    private void stopAutoClick() {
        if (!mAutoClicking) return;
        mAutoClicking = false;
        mAutoClickHandler.removeCallbacks(mAutoClickTick);
        if (mAutoClickDown) { // nunca deixar a tecla presa
            mAutoClickDown = false;
            dispatchKeys(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAutoClick();
        super.onDetachedFromWindow();
    }

    private void dispatchKeys(boolean isDown){
        for(int keycode : mProperties.keycodes){
            if(keycode >= GLFW_KEY_UNKNOWN){
                sendKeyPress(keycode, CallbackBridge.getCurrentMods(), isDown);
                CallbackBridge.setModifiers(keycode, isDown);
            }else{
                sendSpecialKey(keycode, isDown);
            }
        }
    }

    private void sendSpecialKey(int keycode, boolean isDown){
        switch (keycode) {
            case ControlData.SPECIALBTN_KEYBOARD:
                if(isDown) GameActivity.switchKeyboardState();
                break;

            case ControlData.SPECIALBTN_TOGGLECTRL:
                if(isDown) getControlLayoutParent().toggleControlVisible();
                break;

            case ControlData.SPECIALBTN_VIRTUALMOUSE:
                if(isDown) GameActivity.toggleMouse(getContext());
                break;

            case ControlData.SPECIALBTN_MOUSEPRI:
                sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, isDown);
                break;

            case ControlData.SPECIALBTN_MOUSEMID:
                sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE, isDown);
                break;

            case ControlData.SPECIALBTN_MOUSESEC:
                sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT, isDown);
                break;

            case ControlData.SPECIALBTN_SCROLLDOWN:
                if (!isDown) CallbackBridge.sendScroll(0, 1d);
                break;

            case ControlData.SPECIALBTN_SCROLLUP:
                if (!isDown) CallbackBridge.sendScroll(0, -1d);
                break;
            case ControlData.SPECIALBTN_MENU:
                mControlLayout.notifyAppMenu();
                break;
        }
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }
}
