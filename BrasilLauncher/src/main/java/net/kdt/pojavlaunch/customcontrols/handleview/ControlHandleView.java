package net.kdt.pojavlaunch.customcontrols.handleview;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import com.matheustgp.brasillauncher.R;

import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;

public class ControlHandleView extends View {
    public ControlHandleView(Context context) {
        super(context);
        init();
    }

    public ControlHandleView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private final Drawable mDrawable = ResourcesCompat.getDrawable(getResources(), R.drawable.ic_view_handle, getContext().getTheme());
    private ControlInterface mView;
    private float mDownRawX, mDownRawY, mStartWidth, mStartHeight;
    /** altura / largura quando o cadeado de proporção está fechado; 0 = livre */
    private float mLockRatio = 0f;
    private final ViewTreeObserver.OnPreDrawListener mPositionListener = new ViewTreeObserver.OnPreDrawListener() {
        @Override
        public boolean onPreDraw() {
            if(mView == null || !mView.getControlView().isShown()){
                hide();
                return true;
            }

            placeAtCorner();
            return true;
        }
    };

    /**
     * Põe a alça no canto inferior direito do botão, mas sempre dentro da tela: antes, num botão encostado
     * na borda direita ou de baixo a alça ficava fora da tela e não dava para redimensionar.
     */
    private void placeAtCorner() {
        View button = mView.getControlView();
        float x = button.getX() + button.getWidth();
        float y = button.getY() + button.getHeight();
        View parent = (View) getParent();
        if (parent != null && parent.getWidth() > 0) {
            int size = getLayoutParams() != null ? getLayoutParams().width : getWidth();
            x = Math.max(0, Math.min(x, parent.getWidth() - size));
            y = Math.max(0, Math.min(y, parent.getHeight() - size));
        }
        setX(x);
        setY(y);
    }

    private void init(){
        int size = getResources().getDimensionPixelOffset(R.dimen._22sdp);
        mDrawable.setBounds(0,0,size,size);
        ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(size, size);
        setLayoutParams(params);
        setBackground(mDrawable);
        setTranslationZ(10.5F);
    }

    public void setControlButton(ControlInterface controlInterface){
        if(mView != null) mView.getControlView().getViewTreeObserver().removeOnPreDrawListener(mPositionListener);

        setVisibility(VISIBLE);
        mView = controlInterface;
        mView.getControlView().getViewTreeObserver().addOnPreDrawListener(mPositionListener);

        placeAtCorner();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if (mView == null) return false;
                if (getParent() instanceof net.kdt.pojavlaunch.customcontrols.ControlLayout) {
                    ((net.kdt.pojavlaunch.customcontrols.ControlLayout) getParent()).clearEditFieldFocus();
                }
                // O tamanho segue o quanto o dedo andou (não a posição da alça, que fica presa dentro da tela)
                mDownRawX = event.getRawX();
                mDownRawY = event.getRawY();
                mStartWidth = mView.getProperties().getWidth();
                mStartHeight = mView.getProperties().getHeight();
                mLockRatio = 0f;
                if (EditControlPopup.isSizeLocked() && mView.getProperties().getWidth() > 0) {
                    mLockRatio = mView.getProperties().getHeight() / mView.getProperties().getWidth();
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (mView == null) return false;
                float minSize = net.kdt.pojavlaunch.Tools.dpToPx(12);
                float width = Math.max(mStartWidth + event.getRawX() - mDownRawX, minSize);
                float height = Math.max(mStartHeight + event.getRawY() - mDownRawY, minSize);
                if (mLockRatio > 0f) {
                    // Cadeado fechado: a proporção é mantida; cresce o lado que o dedo puxou mais
                    if (width * mLockRatio >= height) height = width * mLockRatio;
                    else width = height / mLockRatio;
                }
                // Não deixa o botão crescer para fora da tela
                View parent = (View) getParent();
                if (parent != null && parent.getWidth() > 0) {
                    float maxW = Math.max(minSize, parent.getWidth() - mView.getControlView().getX());
                    float maxH = Math.max(minSize, parent.getHeight() - mView.getControlView().getY());
                    if (width > maxW || height > maxH) {
                        if (mLockRatio > 0f) {
                            float k = Math.min(maxW / width, maxH / height);
                            width *= k;
                            height *= k;
                        } else {
                            width = Math.min(width, maxW);
                            height = Math.min(height, maxH);
                        }
                    }
                }
                mView.getProperties().setWidth(width);
                mView.getProperties().setHeight(height);
                mView.regenerateDynamicCoordinates();
                break;
        }

        return true;
    }

    public void hide(){
        if(mView != null)
            mView.getControlView().getViewTreeObserver().removeOnPreDrawListener(mPositionListener);
        setVisibility(GONE);
    }
}
