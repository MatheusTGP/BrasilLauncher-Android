package net.kdt.pojavlaunch.customcontrols.mouse;

import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.matheustgp.brasillauncher.controls.ShapeCursors;
import com.matheustgp.brasillauncher.controls.TouchMathKt;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.setting.AllStaticSettings;
import com.matheustgp.brasillauncher.utils.ZHTools;
import com.matheustgp.brasillauncher.utils.image.Dimension;
import com.matheustgp.brasillauncher.utils.image.ImageUtils;

import net.kdt.pojavlaunch.GrabListener;

import org.lwjgl.glfw.CallbackBridge;
import org.lwjgl.glfw.CursorShape;

/**
 * Class dealing with the virtual mouse
 */
public class Touchpad extends View implements GrabListener, AbstractTouchpad {
    /* Whether the Touchpad should be displayed */
    private boolean mDisplayState;
    /* Mouse pointer icon used by the touchpad */
    private Drawable mMousePointerDrawable;
    private float mMouseX, mMouseY;

    public Touchpad(@NonNull Context context) {
        this(context, null);
    }

    public Touchpad(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    /** Enable the touchpad */
    private void _enable(){
        setVisibility(VISIBLE);
        placeMouseAt(currentDisplayMetrics.widthPixels / 2f, currentDisplayMetrics.heightPixels / 2f);
    }

    /** Disable the touchpad and hides the mouse */
    private void _disable(){
        setVisibility(GONE);
    }

    /** @return The new state, enabled or disabled */
    public boolean switchState(){
        mDisplayState = !mDisplayState;
        if(!CallbackBridge.isGrabbing()) {
            if(mDisplayState) _enable();
            else _disable();
        }
        return mDisplayState;
    }

    public void placeMouseAt(float x, float y) {
        mMouseX = x;
        mMouseY = y;
        updateMousePosition();
    }

    private void sendMousePosition() {
        // windowLeft/windowTop são 0 no modo normal; na resolução personalizada, o cursor é medido a partir da janela do jogo
        CallbackBridge.sendCursorPos(((mMouseX - AllStaticSettings.windowLeft) * AllStaticSettings.scaleFactor),
                ((mMouseY - AllStaticSettings.windowTop) * AllStaticSettings.scaleFactor));
    }

    private void updateMousePosition() {
        sendMousePosition();
        // I wanted to implement a dirty rect for this, but it is ignored since API level 21
        // (which is our min API)
        // Let's hope the "internally calculated area" is good enough.
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.translate(mMouseX, mMouseY);
        CursorShape shape = CallbackBridge.getCursorShape();
        Drawable shapeDrawable = shape == CursorShape.Arrow ? null : getShapeDrawable(shape);
        if (shapeDrawable == null) {
            mMousePointerDrawable.draw(canvas);
            return;
        }
        if (mCustomShapes.contains(shape)) {
            // Imagem escolhida pelo usuário: mesma altura do cursor principal, proporção original. A mão tem a ponta
            // no canto superior esquerdo (como o cursor principal); os outros formatos ficam centralizados.
            int height = Math.max(1, mMousePointerDrawable.getBounds().height());
            int intrinsicW = Math.max(1, shapeDrawable.getIntrinsicWidth());
            int intrinsicH = Math.max(1, shapeDrawable.getIntrinsicHeight());
            int width = Math.max(1, Math.round(height * (intrinsicW / (float) intrinsicH)));
            if (shape == CursorShape.Hand) shapeDrawable.setBounds(0, 0, width, height);
            else shapeDrawable.setBounds(-width / 2, -height / 2, width - width / 2, height - height / 2);
            shapeDrawable.draw(canvas);
            return;
        }
        // As imagens são quadradas com o desenho ocupando só parte delas: a escala é calculada a partir da altura
        // do cursor padrão para os dois ficarem do mesmo tamanho visual.
        int size = Math.round(mMousePointerDrawable.getBounds().height() * 1.35f);
        if (shape == CursorShape.Hand) {
            // A ponta do dedo fica no topo da imagem, a ~24% da esquerda
            int left = -Math.round(size * 0.236f);
            shapeDrawable.setBounds(left, 0, left + size, size);
        } else {
            // Os outros formatos têm o ponto ativo no centro da imagem
            shapeDrawable.setBounds(-size / 2, -size / 2, size / 2, size / 2);
        }
        shapeDrawable.draw(canvas);
    }

    private final java.util.EnumMap<CursorShape, Drawable> mShapeDrawables = new java.util.EnumMap<>(CursorShape.class);

    /** Formatos cuja imagem veio da escolha do usuário (e não das imagens padrão do launcher). */
    private final java.util.Set<CursorShape> mCustomShapes = java.util.EnumSet.noneOf(CursorShape.class);

    /** Imagem do formato: a escolhida em Configurações (cursores por formato) ou, sem escolha, a padrão. */
    @Nullable
    private Drawable getShapeDrawable(CursorShape shape) {
        Drawable drawable = mShapeDrawables.get(shape);
        if (drawable != null) return drawable;
        java.io.File custom = ShapeCursors.customFile(shape);
        if (custom != null) {
            drawable = Drawable.createFromPath(custom.getAbsolutePath());
            if (drawable != null) mCustomShapes.add(shape);
        }
        if (drawable == null) {
            int res = ShapeCursors.defaultRes(shape);
            if (shape == CursorShape.Arrow) return null;
            drawable = androidx.core.content.res.ResourcesCompat.getDrawable(getContext().getResources(), res, getContext().getTheme());
        }
        if (drawable != null) mShapeDrawables.put(shape, drawable);
        return drawable;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CallbackBridge.setCursorShapeListener(shape -> postInvalidate());
    }

    @Override
    protected void onDetachedFromWindow() {
        CallbackBridge.setCursorShapeListener(null);
        super.onDetachedFromWindow();
    }

    private void init(){
        // Setup mouse pointer
        updateMouseDrawable();
        // For some reason it's annotated as Nullable even though it doesn't seem to actually
        // ever return null
        assert mMousePointerDrawable != null;

        updateMouseScale();

        setFocusable(false);
        setDefaultFocusHighlightEnabled(false);

        // When the game is grabbing, we should not display the mouse
        disable();
        mDisplayState = false;
    }

    public void updateMouseScale() {
        Dimension mousescale = ImageUtils.resizeWithRatio(mMousePointerDrawable.getIntrinsicWidth(), mMousePointerDrawable.getIntrinsicHeight(),
                AllSettings.getMouseScale().getValue());
        mMousePointerDrawable.setBounds(0, 0, (int) (mousescale.width * 0.5), (int) (mousescale.height * 0.5));
    }

    public void updateMouseDrawable() {
        mShapeDrawables.clear();
        mCustomShapes.clear();
        mMousePointerDrawable = ZHTools.getCustomMouseDrawable(getContext());
        updateMouseScale();
    }

    @Override
    public void onGrabState(boolean isGrabbing) {
        post(()->updateGrabState(isGrabbing));
    }

    private void updateGrabState(boolean isGrabbing) {
        if(!isGrabbing) {
            if(mDisplayState && getVisibility() != VISIBLE) _enable();
            if(!mDisplayState && getVisibility() == VISIBLE) _disable();
        }else{
            if(getVisibility() != View.GONE) _disable();
        }
    }

    @Override
    public boolean getDisplayState() {
        return mDisplayState;
    }

    @Override
    public void applyMotionVector(float x, float y) {
        if (Float.isNaN(x) || Float.isNaN(y) || Float.isInfinite(x) || Float.isInfinite(y)) return;
        // A conta é feita em double e só o resultado volta para float: a velocidade (porcentagem) não arredonda o passo
        double speed = AllSettings.getMouseSpeed().getValue() / 100.0;
        // O cursor fica dentro da janela do jogo: com a resolução personalizada ela é menor que a tela e fica centralizada
        float minX, maxX, minY, maxY;
        if (AllStaticSettings.customWindow) {
            minX = AllStaticSettings.windowLeft;
            maxX = minX + AllStaticSettings.windowViewWidth;
            minY = AllStaticSettings.windowTop;
            maxY = minY + AllStaticSettings.windowViewHeight;
        } else {
            minX = 0;
            maxX = currentDisplayMetrics.widthPixels;
            minY = 0;
            maxY = currentDisplayMetrics.heightPixels;
        }
        mMouseX = TouchMathKt.clampToRange((float) (mMouseX + x * speed), minX, maxX);
        mMouseY = TouchMathKt.clampToRange((float) (mMouseY + y * speed), minY, maxY);
        updateMousePosition();
    }

    @Override
    public void enable(boolean supposed) {
        if(mDisplayState) return;
        mDisplayState = true;
        if(supposed && CallbackBridge.isGrabbing()) return;
        _enable();
    }

    @Override
    public void disable() {
        if(!mDisplayState) return;
        mDisplayState = false;
        _disable();
    }
}
