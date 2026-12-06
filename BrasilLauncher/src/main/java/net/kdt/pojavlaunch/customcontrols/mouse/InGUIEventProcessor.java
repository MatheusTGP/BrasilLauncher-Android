package net.kdt.pojavlaunch.customcontrols.mouse;

import android.view.MotionEvent;

import com.matheustgp.brasillauncher.controls.TapTracker;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.Tools;

import org.lwjgl.glfw.CallbackBridge;

public class InGUIEventProcessor implements TouchEventProcessor {
    public static final float FINGER_SCROLL_THRESHOLD = Tools.dpToPx(6);
    public static final float FINGER_STILL_THRESHOLD = Tools.dpToPx(5);
    /** Quanto o dedo pode se afastar de onde desceu e ainda contar como um toque (≈ a tolerância de toque do Android). */
    public static final float TAP_SLOP = Tools.dpToPx(10);

    private final PointerTracker mTracker = new PointerTracker();
    private final TapTracker mTapTracker = new TapTracker(TapTracker.DEFAULT_MAX_DURATION_MS, TAP_SLOP);
    private AbstractTouchpad mTouchpad;
    private boolean mIsMouseDown = false;
    private float mStartX, mStartY;
    private final Scroller mScroller = new Scroller(FINGER_SCROLL_THRESHOLD);

    public InGUIEventProcessor() {
    }

    @Override
    public boolean processTouchEvent(MotionEvent motionEvent) {
        boolean singleTap = false;

        switch (motionEvent.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mTapTracker.onDown(motionEvent.getX(), motionEvent.getY(), motionEvent.getEventTime());
                mTracker.startTracking(motionEvent);
                if(!touchpadDisplayed()) {
                    sendTouchCoordinates(motionEvent.getX(), motionEvent.getY());

                    // disabled gestures means no scrolling possible, send gesture early
                    if (AllSettings.getDisableGestures().getValue()) enableMouse();
                    else setGestureStart(motionEvent);
                }
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                // Um segundo dedo encostou: não é mais um toque simples (e sim, por exemplo, o início de uma rolagem)
                mTapTracker.onExtraPointer();
                break;

            case MotionEvent.ACTION_MOVE:
                int pointerCount = motionEvent.getPointerCount();
                int pointerIndex = mTracker.trackEvent(motionEvent);
                if(pointerCount > 1) mTapTracker.onExtraPointer();
                else mTapTracker.onMove(motionEvent.getX(pointerIndex), motionEvent.getY(pointerIndex));
                if(pointerCount == 1 || AllSettings.getDisableGestures().getValue()) {
                    if(touchpadDisplayed()) {
                        mTouchpad.applyMotionVector(mTracker.getMotionVector());
                    } else {
                        float mainPointerX = motionEvent.getX(pointerIndex);
                        float mainPointerY = motionEvent.getY(pointerIndex);
                        sendTouchCoordinates(mainPointerX, mainPointerY);

                        if(!mIsMouseDown) {
                            if(!hasGestureStarted()) setGestureStart(motionEvent);
                            // mStartX/Y e o cursor estão em pixels do jogo; a tolerância (em pixels da tela) é convertida
                            if(!LeftClickGesture.isFingerStill(mStartX, mStartY, FINGER_STILL_THRESHOLD * AllStaticSettings.scaleFactor))
                                enableMouse();
                        }

                    }
                } else mScroller.performScroll(mTracker.getMotionVector());
                break;

            case MotionEvent.ACTION_CANCEL:
                mTapTracker.onCancel();
                mScroller.resetScrollOvershoot();
                mTracker.cancelTracking();
                if(mIsMouseDown) disableMouse();
                resetGesture();
                break;

            case MotionEvent.ACTION_UP:
                singleTap = mTapTracker.onUp(motionEvent.getX(), motionEvent.getY(), motionEvent.getEventTime());
                mScroller.resetScrollOvershoot();
                mTracker.cancelTracking();

                // Handle single tap on gestures
                if((!AllSettings.getDisableGestures().getValue() || touchpadDisplayed()) && !mIsMouseDown && singleTap) {
                    CallbackBridge.putMouseEventWithCoords(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, CallbackBridge.mouseX, CallbackBridge.mouseY);
                }

                if(mIsMouseDown) disableMouse();
                resetGesture();
        }


        return true;
    }

    private boolean touchpadDisplayed() {
        return mTouchpad != null && mTouchpad.getDisplayState();
    }

    public void setAbstractTouchpad(AbstractTouchpad touchpad) {
        mTouchpad = touchpad;
    }

    private void sendTouchCoordinates(float x, float y) {
        CallbackBridge.sendCursorPos( x * AllStaticSettings.scaleFactor, y * AllStaticSettings.scaleFactor);
    }

    private void enableMouse() {
        CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, true);
        mIsMouseDown = true;
    }

    private void disableMouse() {
        CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, false);
        mIsMouseDown = false;
    }

    private void setGestureStart(MotionEvent event) {
        mStartX = event.getX() * AllStaticSettings.scaleFactor;
        mStartY = event.getY() * AllStaticSettings.scaleFactor;
    }

    private void resetGesture() {
        mStartX = mStartY = -1;
    }

    private boolean hasGestureStarted() {
        return mStartX != -1 || mStartY != -1;
    }

    @Override
    public void cancelPendingActions() {
        mTapTracker.onCancel();
        mScroller.resetScrollOvershoot();
        disableMouse();
    }
}
