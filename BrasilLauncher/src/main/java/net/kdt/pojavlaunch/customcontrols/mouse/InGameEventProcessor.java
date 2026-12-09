package net.kdt.pojavlaunch.customcontrols.mouse;

import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;
import com.matheustgp.brasillauncher.support.touch_controller.ContactHandler;

import org.lwjgl.glfw.CallbackBridge;

// Processador que controla movimento de tela no jogo
public class InGameEventProcessor implements TouchEventProcessor {
    private final Handler mGestureHandler = new Handler(Looper.getMainLooper());
    private final double mSensitivity;
    private boolean mEventTransitioned = true;
    private final PointerTracker mTracker = new PointerTracker();
    private final LeftClickGesture mLeftClickGesture = new LeftClickGesture(mGestureHandler);
    private final RightClickGesture mRightClickGesture = new RightClickGesture(mGestureHandler);

    public InGameEventProcessor(double sensitivity) {
        mSensitivity = sensitivity;
    }

    @Override
    public boolean processTouchEvent(MotionEvent motionEvent) {
        switch (motionEvent.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mTracker.startTracking(motionEvent);
                if(AllSettings.getDisableGestures().getValue()) break;
                mEventTransitioned = false;
                checkGestures();
                break;
            case MotionEvent.ACTION_MOVE:
                mTracker.trackEvent(motionEvent);
                float[] motionVector = mTracker.getMotionVector();
                float deltaX = (float) (motionVector[0] * mSensitivity);
                float deltaY = (float) (motionVector[1] * mSensitivity);
                // Os gestos medem o movimento em pixels de tela (sem a sensibilidade), como a tolerância deles
                mLeftClickGesture.setMotion(motionVector[0], motionVector[1]);
                mRightClickGesture.setMotion(motionVector[0], motionVector[1]);
                CallbackBridge.mouseX += deltaX;
                CallbackBridge.mouseY += deltaY;
                CallbackBridge.sendCursorPos(CallbackBridge.mouseX, CallbackBridge.mouseY);
                if(AllSettings.getDisableGestures().getValue()) break;
                checkGestures();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mTracker.cancelTracking();
                cancelGestures(false);
        }
        return true;
    }

    /**
     * Gira a câmera pelo deslocamento de um dedo que não é desta tela (botão com passagem do mouse), sem mexer no
     * dedo acompanhado aqui nem nos gestos de clicar/quebrar.
     */
    public void applyCameraMotion(float dx, float dy) {
        if (dx == 0 && dy == 0) return;
        CallbackBridge.mouseX += (float) (dx * mSensitivity);
        CallbackBridge.mouseY += (float) (dy * mSensitivity);
        CallbackBridge.sendCursorPos(CallbackBridge.mouseX, CallbackBridge.mouseY);
    }

    @Override
    public void cancelPendingActions() {
        cancelGestures(true);
    }

    @Override
    public void dispatchTouchEvent(MotionEvent event, View view) {
        if (AllStaticSettings.useControllerProxy) {
            // Toques tratados à parte para o mod TouchController
            ContactHandler.INSTANCE.progressEvent(event, view);
        }
    }

    private void checkGestures() {
        mLeftClickGesture.inputEvent();
        // Only register right click events if it's a fresh event stream, not one after a transition.
        // This is done to avoid problems when people hold the button for just a bit too long after
        // exiting a menu for example.
        if(!mEventTransitioned) mRightClickGesture.inputEvent();
    }

    private void cancelGestures(boolean isSwitching) {
        mEventTransitioned = true;
        mLeftClickGesture.cancel(isSwitching);
        mRightClickGesture.cancel(isSwitching);
    }
}
