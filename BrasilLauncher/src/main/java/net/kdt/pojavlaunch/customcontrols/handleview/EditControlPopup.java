package net.kdt.pojavlaunch.customcontrols.handleview;


import com.matheustgp.brasillauncher.utils.AppStrings;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;

import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.Interpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;


import com.kdt.DefocusableScrollView;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.controls.AutoClick;
import com.matheustgp.brasillauncher.controls.KeySkinPicker;
import com.matheustgp.brasillauncher.controls.KeySkins;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.utils.SimpleTextWatcher;
import com.matheustgp.brasillauncher.ui.dialog.KeyboardDialog;

import net.kdt.pojavlaunch.EfficientAndroidLWJGLKeycode;
import net.kdt.pojavlaunch.colorselector.ColorSelector;
import net.kdt.pojavlaunch.customcontrols.ControlData;
import net.kdt.pojavlaunch.customcontrols.ControlDrawerData;
import net.kdt.pojavlaunch.customcontrols.ControlJoystickData;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlDrawer;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;

import java.util.List;

/**
 * Class providing a sort of popup on top of a Layout, allowing to edit a given ControlButton
 */
public class EditControlPopup {
    private final Context context;
    protected final Spinner[] mKeycodeSpinners = new Spinner[4];
    /** Posição posta por loadValues em cada spinner: o evento atrasado dessa seleção não deve reescrever a tecla. */
    private final int[] mLoadedSpinnerPositions = {-1, -1, -1, -1};
    private KeyboardDialog keyboardDialog;
    private final DefocusableScrollView mScrollView;
    private final ColorSelector mColorSelector;

    private final ObjectAnimator mEditPopupAnimator;
    private final ObjectAnimator mColorEditorAnimator;
    private final int mMargin;
    public boolean internalChanges = false; // True when we programmatically change stuff.
    private final View.OnLayoutChangeListener mLayoutChangedListener = new View.OnLayoutChangeListener() {
        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (internalChanges) return;

            internalChanges = true;
            // Compara com o tamanho (direita - esquerda), não com a coordenada "right": antes o texto era
            // reescrito a cada mudança de layout e o cursor pulava para o começo enquanto se digitava.
            // Também não mexe no campo que está sendo digitado.
            int width = (int) (safeParseFloat(mWidthEditText.getText().toString()));
            if (!mWidthEditText.hasFocus() && Math.abs((right - left) - width) > 1) {
                mWidthEditText.setText(String.valueOf(right - left));
            }
            int height = (int) (safeParseFloat(mHeightEditText.getText().toString()));
            if (!mHeightEditText.hasFocus() && Math.abs((bottom - top) - height) > 1) {
                mHeightEditText.setText(String.valueOf(bottom - top));
            }

            internalChanges = false;
        }
    };
    protected EditText mNameEditText, mWidthEditText, mHeightEditText;
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    protected Switch mToggleSwitch, mPassthroughSwitch, mSwipeableSwitch, mForwardLockSwitch, mAbsoluteTrackingSwitch;
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    protected Switch mAutoClickSwitch;
    protected View mAutoClickRow;
    protected SeekBar mAutoClickSeekbar;
    protected TextView mAutoClickText;
    protected Spinner mOrientationSpinner;
    protected TextView[] mKeycodeTextviews = new TextView[4];
    protected SeekBar mStrokeWidthSeekbar, mCornerRadiusSeekbar, mAlphaSeekbar;
    protected TextView mStrokePercentTextView, mCornerRadiusPercentTextView, mAlphaPercentTextView;
    protected TextView mSelectBackgroundColor, mSelectStrokeColor;
    protected TextView mSelectKeySkin;
    protected CheckBox mSizeLock;
    private static boolean sSizeLocked = false; // lembra a escolha do cadeado entre botões
    public static boolean isSizeLocked() { return sSizeLocked; }
    private float mLockRatio = 1f; // altura / largura enquanto o cadeado está fechado
    protected ArrayAdapter<String> mAdapter;
    protected List<String> mSpecialArray;
    protected CheckBox mDisplayInGameCheckbox, mDisplayInMenuCheckbox;
    private ViewGroup mRootView;
    private TextView mCopyStyle, mPasteStyle;
    private TextView mPosTextView, mPosX, mPosY, mPosStep;
    private View[] mPosViews;
    /** Estilo copiado de um botão (cores, borda, cantos, opacidade e tecla desenhada) para colar em outro. */
    private static ControlData sStyleClipboard;
    private boolean mDisplaying = false;
    private boolean mDisplayingColor = false;
    private ControlInterface mCurrentlyEditedButton;
    // Decorative textviews
    private TextView mOrientationTextView, mMappingTextView, mNameTextView,
            mCornerRadiusTextView, mVisibilityTextView, mSizeTextview, mSizeXTextView;


    public EditControlPopup(Context context, ViewGroup parent) {
        this.context = context;

        mScrollView = (DefocusableScrollView) LayoutInflater.from(context).inflate(R.layout.dialog_control_button_setting, parent, false);
        parent.addView(mScrollView);

        mMargin = context.getResources().getDimensionPixelOffset(R.dimen._20sdp);

        mColorSelector = new ColorSelector(context, parent, null);
        mColorSelector.getRootView().setElevation(11);
        mColorSelector.getRootView().setTranslationZ(11);
        mColorSelector.getRootView().setX(-context.getResources().getDimensionPixelOffset(R.dimen._280sdp));

        mEditPopupAnimator = ObjectAnimator.ofFloat(mScrollView, "x", 0).setDuration(600);
        mColorEditorAnimator = ObjectAnimator.ofFloat(mColorSelector.getRootView(), "x", 0).setDuration(600);
        Interpolator decelerate = new AccelerateDecelerateInterpolator();
        mEditPopupAnimator.setInterpolator(decelerate);
        mColorEditorAnimator.setInterpolator(decelerate);

        mScrollView.setElevation(10);
        mScrollView.setTranslationZ(10);
        mScrollView.setX(-context.getResources().getDimensionPixelOffset(R.dimen._280sdp));

        bindLayout();
        loadAdapter();

        setupRealTimeListeners();
    }

    public static void setPercentageText(TextView textView, int progress) {
        textView.setText(textView.getContext().getString(R.string.percent_format, progress));
    }

    /**
     * Slide the layout into the visible screen area
     */
    public void appear(boolean fromRight) {
        disappearColor(); // When someone jumps from a button to another

        if (fromRight) {
            if (!mDisplaying || !isAtRight()) {
                mEditPopupAnimator.setFloatValues(currentDisplayMetrics.widthPixels, currentDisplayMetrics.widthPixels - mScrollView.getWidth() - mMargin);
                mEditPopupAnimator.start();
            }
        } else {
            if (!mDisplaying || isAtRight()) {
                mEditPopupAnimator.setFloatValues(-mScrollView.getWidth(), mMargin);
                mEditPopupAnimator.start();
            }
        }

        mDisplaying = true;
    }

    /**
     * Slide out the layout
     */
    public void disappear() {
        if (!mDisplaying) return;

        mDisplaying = false;
        if (isAtRight())
            mEditPopupAnimator.setFloatValues(currentDisplayMetrics.widthPixels - mScrollView.getWidth() - mMargin, currentDisplayMetrics.widthPixels);
        else
            mEditPopupAnimator.setFloatValues(mMargin, -mScrollView.getWidth());

        mEditPopupAnimator.start();
    }

    /**
     * Slide the layout into the visible screen area
     */
    public void appearColor(boolean fromRight, int color) {
        if (fromRight) {
            if (!mDisplayingColor || !isAtRight()) {
                mColorEditorAnimator.setFloatValues(currentDisplayMetrics.widthPixels, currentDisplayMetrics.widthPixels - mScrollView.getWidth() - mMargin);
                mColorEditorAnimator.start();
            }
        } else {
            if (!mDisplayingColor || isAtRight()) {
                mColorEditorAnimator.setFloatValues(-mScrollView.getWidth(), mMargin);
                mColorEditorAnimator.start();
            }
        }

        // Adjust the color selector to have the same size as the control settings
        ViewGroup.LayoutParams params = mColorSelector.getRootView().getLayoutParams();
        params.height = mScrollView.getHeight();
        mColorSelector.getRootView().setLayoutParams(params);

        mDisplayingColor = true;
        mColorSelector.show(color == -1 ? Color.WHITE : color);
    }

    /**
     * Slide out the layout
     */
    public void disappearColor() {
        if (!mDisplayingColor) return;

        mDisplayingColor = false;
        if (isAtRight())
            mColorEditorAnimator.setFloatValues(currentDisplayMetrics.widthPixels - mScrollView.getWidth() - mMargin, currentDisplayMetrics.widthPixels);
        else
            mColorEditorAnimator.setFloatValues(mMargin, -mScrollView.getWidth());

        mColorEditorAnimator.start();
    }

    /**
     * Slide out the first visible layer.
     *
     * @return True if the last layer is disappearing
     */
    public boolean disappearLayer() {
        if (mDisplayingColor) {
            disappearColor();
            return false;
        } else {
            disappear();
            return true;
        }
    }

    /**
     * Switch the panels position if needed
     */
    public void adaptPanelPosition() {
        updatePositionTexts();
        if (mDisplaying) {
            boolean isAtRight = mCurrentlyEditedButton.getControlView().getX() + mCurrentlyEditedButton.getControlView().getWidth() / 2f < currentDisplayMetrics.widthPixels / 2f;
            appear(isAtRight);
        }
    }

    public void destroy() {
        ((ViewGroup) mScrollView.getParent()).removeView(mColorSelector.getRootView());
        ((ViewGroup) mScrollView.getParent()).removeView(mScrollView);
    }

    private void loadAdapter() {
        //Initialize adapter for keycodes
        mAdapter = new ArrayAdapter<>(context, R.layout.item_centered_textview);
        mSpecialArray = ControlData.buildSpecialButtonArray(context);

        mAdapter.addAll(mSpecialArray);
        mAdapter.addAll(EfficientAndroidLWJGLKeycode.generateKeyName());
        mAdapter.setDropDownViewResource(android.R.layout.simple_list_item_single_choice);

        for (Spinner spinner : mKeycodeSpinners) {
            spinner.setAdapter(mAdapter);
        }

        // Orientation spinner
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item);
        adapter.addAll(ControlDrawerData.getOrientations(context));
        adapter.setDropDownViewResource(android.R.layout.simple_list_item_single_choice);

        mOrientationSpinner.setAdapter(adapter);
    }

    private void setDefaultVisibilitySetting() {
        setAllVisible(mRootView);
        for(Spinner s : mKeycodeSpinners) {
            s.setVisibility(View.INVISIBLE);
        }
    }

    private static void setAllVisible(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); ++i) {
            View child = group.getChildAt(i);
            child.setVisibility(VISIBLE);
            if (child instanceof ViewGroup && !(child instanceof Spinner)) setAllVisible((ViewGroup) child);
        }
    }

    /** Há alguma view visível (fora os títulos) dentro de [group]? Os spinners escondidos não contam. */
    private static boolean hasVisibleContent(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); ++i) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != VISIBLE || "header".equals(child.getTag())) continue;
            if (child instanceof ViewGroup && !(child instanceof Spinner)) {
                if (hasVisibleContent((ViewGroup) child)) return true;
            } else if (!(child instanceof Spinner)) {
                return true;
            }
        }
        return false;
    }

    /** Esconde os cartões que ficaram sem nada visível (ex.: mapeamento num joystick ou numa gaveta). */
    private void updateCards() {
        for (int i = 0; i < mRootView.getChildCount(); ++i) {
            View child = mRootView.getChildAt(i);
            if (child instanceof ViewGroup && child.getId() != View.NO_ID) {
                ViewGroup card = (ViewGroup) child;
                card.setVisibility(hasVisibleContent(card) ? VISIBLE : GONE);
            }
        }
    }

    private boolean isAtRight() {
        return mScrollView.getX() > currentDisplayMetrics.widthPixels / 2f;
    }

    /* LOADING VALUES */

    /**
     * Load values for basic control data
     */
    public void loadValues(ControlData data) {
        setDefaultVisibilitySetting();
        mOrientationTextView.setVisibility(GONE);
        mOrientationSpinner.setVisibility(GONE);
        mForwardLockSwitch.setVisibility(GONE);
        mAbsoluteTrackingSwitch.setVisibility(GONE);

        mSelectKeySkin.setVisibility(VISIBLE);
        mSizeLock.setVisibility(VISIBLE);
        updateKeySkinText(data);
        updatePositionTexts();
        if (data.getWidth() > 0) mLockRatio = data.getHeight() / data.getWidth();
        mSizeLock.setChecked(sSizeLocked);

        mNameEditText.setText(data.name);
        mWidthEditText.setText(formatSize(data.getWidth()));
        mHeightEditText.setText(formatSize(data.getHeight()));

        mAlphaSeekbar.setProgress((int) (data.opacity * 100));
        mStrokeWidthSeekbar.setProgress((int) (data.strokeWidth * 10));
        mCornerRadiusSeekbar.setProgress((int) data.cornerRadius);

        setPercentageText(mAlphaPercentTextView, (int) (data.opacity * 100));
        setPercentageText(mStrokePercentTextView, (int) (data.strokeWidth * 10));
        setPercentageText(mCornerRadiusPercentTextView, (int) data.cornerRadius);

        mToggleSwitch.setChecked(data.isToggle);
        mPassthroughSwitch.setChecked(data.passThruEnabled);
        mSwipeableSwitch.setChecked(data.isSwipeable);
        mAutoClickSwitch.setChecked(AutoClick.isEnabled(data.autoClickCps));
        if (AutoClick.isEnabled(data.autoClickCps)) {
            mAutoClickSeekbar.setProgress(AutoClick.clamp(data.autoClickCps) - AutoClick.MIN_CPS);
        }
        updateAutoClickText(AutoClick.isEnabled(data.autoClickCps) ? AutoClick.clamp(data.autoClickCps) : AutoClick.DEFAULT_CPS);
        mAutoClickRow.setVisibility(mAutoClickSwitch.isChecked() ? VISIBLE : GONE);

        mDisplayInGameCheckbox.setChecked(data.displayInGame);
        mDisplayInMenuCheckbox.setChecked(data.displayInMenu);

        for (int i = 0; i < data.keycodes.length && i < mKeycodeSpinners.length; i++) {
            int position = data.keycodes[i] < 0
                    ? data.keycodes[i] + mSpecialArray.size()
                    : EfficientAndroidLWJGLKeycode.getIndexByValue(data.keycodes[i]) + mSpecialArray.size();
            mLoadedSpinnerPositions[i] = position;
            mKeycodeSpinners[i].setSelection(position);
            if (position >= 0 && position < mAdapter.getCount()) mKeycodeTextviews[i].setText(mAdapter.getItem(position));
        }
        updateCards();
    }

    /**
     * Load values for extended control data
     */
    public void loadValues(ControlDrawerData data) {
        loadValues(data.properties);

        mOrientationSpinner.setSelection(
                ControlDrawerData.orientationToInt(data.orientation));

        mMappingTextView.setVisibility(GONE);
        for (int i = 0; i < mKeycodeSpinners.length; i++) {
            mKeycodeSpinners[i].setVisibility(GONE);
            mKeycodeTextviews[i].setVisibility(GONE);
        }

        mOrientationTextView.setVisibility(VISIBLE);
        mOrientationSpinner.setVisibility(VISIBLE);
        mSelectKeySkin.setVisibility(GONE);

        mSwipeableSwitch.setVisibility(View.GONE);
        mPassthroughSwitch.setVisibility(View.GONE);
        mToggleSwitch.setVisibility(View.GONE);
        mAutoClickSwitch.setVisibility(View.GONE);
        mAutoClickRow.setVisibility(View.GONE);
        updateCards();
    }

    /**
     * Load values for the joystick
     */
    public void loadJoystickValues(ControlJoystickData data) {
        loadValues(data);

        mMappingTextView.setVisibility(GONE);
        for (int i = 0; i < mKeycodeSpinners.length; i++) {
            mKeycodeSpinners[i].setVisibility(GONE);
            mKeycodeTextviews[i].setVisibility(GONE);
        }

        mSelectKeySkin.setVisibility(GONE);
        mSizeLock.setVisibility(GONE);
        mNameTextView.setVisibility(GONE);
        mNameEditText.setVisibility(GONE);

        mCornerRadiusTextView.setVisibility(GONE);
        mCornerRadiusSeekbar.setVisibility(GONE);
        mCornerRadiusPercentTextView.setVisibility(GONE);

        mSwipeableSwitch.setVisibility(View.GONE);
        mPassthroughSwitch.setVisibility(View.GONE);
        mToggleSwitch.setVisibility(View.GONE);
        mAutoClickSwitch.setVisibility(View.GONE);
        mAutoClickRow.setVisibility(View.GONE);

        mForwardLockSwitch.setVisibility(VISIBLE);
        mForwardLockSwitch.setChecked(data.forwardLock);

        mAbsoluteTrackingSwitch.setVisibility(VISIBLE);
        mAbsoluteTrackingSwitch.setChecked(data.absolute);
        updateCards();
    }

    /**
     * Load values for sub buttons
     */
    public void loadSubButtonValues(ControlData data, ControlDrawerData.Orientation drawerOrientation) {
        loadValues(data);

        // Size linked to the parent drawer depending on the drawer settings
        if(drawerOrientation != ControlDrawerData.Orientation.FREE){
            mSizeTextview.setVisibility(GONE);
            mSizeXTextView.setVisibility(GONE);
            mWidthEditText.setVisibility(GONE);
            mHeightEditText.setVisibility(GONE);
        }

        for (View v : mPosViews) v.setVisibility(GONE);

        // No conditional, already depends on the parent drawer visibility
        mVisibilityTextView.setVisibility(GONE);
        mDisplayInMenuCheckbox.setVisibility(GONE);
        mDisplayInGameCheckbox.setVisibility(GONE);
        updateCards();
    }


    private void bindLayout() {
        mRootView = mScrollView.findViewById(R.id.edit_layout);
        mNameEditText = mScrollView.findViewById(R.id.editName_editText);
        mWidthEditText = mScrollView.findViewById(R.id.editSize_editTextX);
        mHeightEditText = mScrollView.findViewById(R.id.editSize_editTextY);
        mToggleSwitch = mScrollView.findViewById(R.id.checkboxToggle);
        mPassthroughSwitch = mScrollView.findViewById(R.id.checkboxPassThrough);
        mSwipeableSwitch = mScrollView.findViewById(R.id.checkboxSwipeable);
        mAutoClickSwitch = mScrollView.findViewById(R.id.checkboxAutoClick);
        mAutoClickRow = mScrollView.findViewById(R.id.editAutoClick_row);
        mAutoClickSeekbar = mScrollView.findViewById(R.id.editAutoClick_seekbar);
        mAutoClickText = mScrollView.findViewById(R.id.editAutoClick_textView);
        mForwardLockSwitch = mScrollView.findViewById(R.id.checkboxForwardLock);
        mAbsoluteTrackingSwitch = mScrollView.findViewById(R.id.checkboxAbsoluteFingerTracking);
        mKeycodeSpinners[0] = mScrollView.findViewById(R.id.editMapping_spinner_1);
        mKeycodeSpinners[1] = mScrollView.findViewById(R.id.editMapping_spinner_2);
        mKeycodeSpinners[2] = mScrollView.findViewById(R.id.editMapping_spinner_3);
        mKeycodeSpinners[3] = mScrollView.findViewById(R.id.editMapping_spinner_4);
        mKeycodeTextviews[0] = mScrollView.findViewById(R.id.mapping_1_textview);
        mKeycodeTextviews[1] = mScrollView.findViewById(R.id.mapping_2_textview);
        mKeycodeTextviews[2] = mScrollView.findViewById(R.id.mapping_3_textview);
        mKeycodeTextviews[3] = mScrollView.findViewById(R.id.mapping_4_textview);
        mOrientationSpinner = mScrollView.findViewById(R.id.editOrientation_spinner);
        mStrokeWidthSeekbar = mScrollView.findViewById(R.id.editStrokeWidth_seekbar);
        mCornerRadiusSeekbar = mScrollView.findViewById(R.id.editCornerRadius_seekbar);
        mAlphaSeekbar = mScrollView.findViewById(R.id.editButtonOpacity_seekbar);
        mSelectBackgroundColor = mScrollView.findViewById(R.id.editBackgroundColor_textView);
        mSelectKeySkin = mScrollView.findViewById(R.id.editKeySkin_textView);
        mSizeLock = mScrollView.findViewById(R.id.editSize_lock);
        mPosTextView = mScrollView.findViewById(R.id.editPos_textView);
        mPosX = mScrollView.findViewById(R.id.editPos_x);
        mPosY = mScrollView.findViewById(R.id.editPos_y);
        mPosStep = mScrollView.findViewById(R.id.editPos_step);
        mPosViews = new View[]{mPosTextView, mScrollView.findViewById(R.id.editPos_row), mPosStep};
        mCopyStyle = mScrollView.findViewById(R.id.editCopyStyle_textView);
        mPasteStyle = mScrollView.findViewById(R.id.editPasteStyle_textView);
        mSelectStrokeColor = mScrollView.findViewById(R.id.editStrokeColor_textView);
        mStrokePercentTextView = mScrollView.findViewById(R.id.editStrokeWidth_textView_percent);
        mAlphaPercentTextView = mScrollView.findViewById(R.id.editButtonOpacity_textView_percent);
        mCornerRadiusPercentTextView = mScrollView.findViewById(R.id.editCornerRadius_textView_percent);
        mDisplayInGameCheckbox = mScrollView.findViewById(R.id.visibility_game_checkbox);
        mDisplayInMenuCheckbox = mScrollView.findViewById(R.id.visibility_menu_checkbox);

        //Decorative stuff
        mMappingTextView = mScrollView.findViewById(R.id.editMapping_textView);
        mOrientationTextView = mScrollView.findViewById(R.id.editOrientation_textView);
        mNameTextView = mScrollView.findViewById(R.id.editName_textView);
        mCornerRadiusTextView = mScrollView.findViewById(R.id.editCornerRadius_textView);
        mVisibilityTextView = mScrollView.findViewById(R.id.visibility_textview);
        mSizeTextview = mScrollView.findViewById(R.id.editSize_textView);
        mSizeXTextView = mScrollView.findViewById(R.id.editSize_x_textView);

        keyboardDialog = new KeyboardDialog(this.context);
    }

    /**
     * A long function linking all the displayed data on the popup and,
     * the currently edited mCurrentlyEditedButton
     * @noinspection SuspiciousNameCombination
     */
    public void setupRealTimeListeners() {
        mNameEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;

            mCurrentlyEditedButton.getProperties().name = s.toString();

            // Cheap and unoptimized, doesn't break the abstraction layer
            mCurrentlyEditedButton.setProperties(mCurrentlyEditedButton.getProperties(), false);
            notifyEdited();
        });

        mWidthEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;

            float width = safeParseFloat(s.toString());
            if (width > 0) { // 0 fazia o botão sumir da tela
                mCurrentlyEditedButton.getProperties().setWidth(width);
                if (mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData) {
                    // Joysticks are square
                    mCurrentlyEditedButton.getProperties().setHeight(width);
                } else if (mSizeLock.isChecked() && mLockRatio > 0) {
                    // Cadeado fechado: a altura acompanha a largura
                    float linked = Math.round(width * mLockRatio * 10f) / 10f;
                    mCurrentlyEditedButton.getProperties().setHeight(linked);
                    internalChanges = true;
                    mHeightEditText.setText(String.valueOf(linked));
                    internalChanges = false;
                } else if (width > 0) {
                    mLockRatio = mCurrentlyEditedButton.getProperties().getHeight() / width;
                }
                mCurrentlyEditedButton.updateProperties();
                updatePositionTexts(); // botões ancorados à direita/embaixo mudam de X/Y ao mudar o tamanho
                notifyEdited();
            }
        });

        mHeightEditText.addTextChangedListener((SimpleTextWatcher) s -> {
            if (internalChanges) return;

            float height = safeParseFloat(s.toString());
            if (height > 0) {
                mCurrentlyEditedButton.getProperties().setHeight(height);
                if (mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData) {
                    // Joysticks are square
                    mCurrentlyEditedButton.getProperties().setWidth(height);
                } else if (mSizeLock.isChecked() && mLockRatio > 0) {
                    float linked = Math.round(height / mLockRatio * 10f) / 10f;
                    mCurrentlyEditedButton.getProperties().setWidth(linked);
                    internalChanges = true;
                    mWidthEditText.setText(String.valueOf(linked));
                    internalChanges = false;
                } else if (mCurrentlyEditedButton.getProperties().getWidth() > 0) {
                    mLockRatio = height / mCurrentlyEditedButton.getProperties().getWidth();
                }
                mCurrentlyEditedButton.updateProperties();
                updatePositionTexts(); // botões ancorados à direita/embaixo mudam de X/Y ao mudar o tamanho
                notifyEdited();
            }
        });

        mSwipeableSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            mCurrentlyEditedButton.getProperties().isSwipeable = isChecked;
        });
        mToggleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            mCurrentlyEditedButton.getProperties().isToggle = isChecked;
        });
        mAutoClickSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            mAutoClickRow.setVisibility(isChecked ? VISIBLE : GONE);
            if (internalChanges) return;
            int cps = AutoClick.clamp(mAutoClickSeekbar.getProgress() + AutoClick.MIN_CPS);
            mCurrentlyEditedButton.getProperties().autoClickCps = isChecked ? cps : AutoClick.OFF;
            updateAutoClickText(cps);
        });
        mAutoClickSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int cps = AutoClick.clamp(progress + AutoClick.MIN_CPS);
                updateAutoClickText(cps);
                if (internalChanges || !mAutoClickSwitch.isChecked()) return;
                mCurrentlyEditedButton.getProperties().autoClickCps = cps;
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        mPassthroughSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            mCurrentlyEditedButton.getProperties().passThruEnabled = isChecked;
        });
        mForwardLockSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if(mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData){
                ((ControlJoystickData) mCurrentlyEditedButton.getProperties()).forwardLock = isChecked;
            }
        });
        mAbsoluteTrackingSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            if(mCurrentlyEditedButton.getProperties() instanceof ControlJoystickData){
                ((ControlJoystickData) mCurrentlyEditedButton.getProperties()).absolute = isChecked;
            }
        });

        mAlphaSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (internalChanges) return;
                mCurrentlyEditedButton.getProperties().opacity = mAlphaSeekbar.getProgress() / 100f;
                mCurrentlyEditedButton.getControlView().setAlpha(mAlphaSeekbar.getProgress() / 100f);
                setPercentageText(mAlphaPercentTextView, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        mStrokeWidthSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (internalChanges) return;
                mCurrentlyEditedButton.getProperties().strokeWidth = mStrokeWidthSeekbar.getProgress() / 10F;
                mCurrentlyEditedButton.setBackground();
                setPercentageText(mStrokePercentTextView, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        mCornerRadiusSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (internalChanges) return;
                mCurrentlyEditedButton.getProperties().cornerRadius = mCornerRadiusSeekbar.getProgress();
                mCurrentlyEditedButton.setBackground();
                setPercentageText(mCornerRadiusPercentTextView, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });


        for (int i = 0; i < mKeycodeSpinners.length; ++i) {
            int finalI = i;
            mKeycodeTextviews[i].setOnClickListener(v -> keyboardDialog.setOnKeycodeSelectListener(index -> {
                mLoadedSpinnerPositions[finalI] = -1;
                mKeycodeSpinners[finalI].setSelection(index);
                updateKeycodeText(index, finalI);
            }).show());

            mKeycodeSpinners[i].setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    // Evento da seleção feita pelo loadValues: só mostra, não muda o botão
                    // (antes, só abrir o painel já "alterava" o layout e ativava o desfazer)
                    if (position == mLoadedSpinnerPositions[finalI]) {
                        mKeycodeTextviews[finalI].setText((String) mKeycodeSpinners[finalI].getSelectedItem());
                        return;
                    }
                    mLoadedSpinnerPositions[finalI] = -1;
                    updateKeycodeText(position, finalI);
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {
                }
            });
        }


        mOrientationSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // Side note, spinner listeners are fired later than all the other ones.
                // Meaning the internalChanges bool is useless here.

                if (mCurrentlyEditedButton instanceof ControlDrawer) {
                    ((ControlDrawer) mCurrentlyEditedButton).drawerData.orientation = ControlDrawerData.intToOrientation(mOrientationSpinner.getSelectedItemPosition());
                    ((ControlDrawer) mCurrentlyEditedButton).syncButtons();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        mDisplayInGameCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            mCurrentlyEditedButton.getProperties().displayInGame = isChecked;
        });

        mDisplayInMenuCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (internalChanges) return;
            mCurrentlyEditedButton.getProperties().displayInMenu = isChecked;
        });

        mSelectStrokeColor.setOnClickListener(v -> {
            mColorSelector.setAlphaEnabled(false);
            mColorSelector.setColorSelectionListener(color -> {
                mCurrentlyEditedButton.getProperties().strokeColor = color;
                mCurrentlyEditedButton.setBackground();
            });
            appearColor(isAtRight(), mCurrentlyEditedButton.getProperties().strokeColor);
        });

        mSizeLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sSizeLocked = isChecked;
            if (isChecked && mCurrentlyEditedButton != null) {
                ControlData p = mCurrentlyEditedButton.getProperties();
                if (p.getWidth() > 0) mLockRatio = p.getHeight() / p.getWidth();
            }
        });

        mSelectKeySkin.setOnClickListener(v -> {
            ControlData p = mCurrentlyEditedButton.getProperties();
            KeySkinPicker.INSTANCE.show(mScrollView.getContext(), p.keySkin, skin -> {
                applyKeySkin(skin);
                return kotlin.Unit.INSTANCE;
            });
        });

        // Mover aos poucos: − / + (o toque longo repete) e o passo em px
        mPosStep.setText(com.matheustgp.brasillauncher.controls.NudgeStep.label());
        mPosStep.setOnClickListener(v -> {
            com.matheustgp.brasillauncher.controls.NudgeStep.cycle();
            mPosStep.setText(com.matheustgp.brasillauncher.controls.NudgeStep.label());
        });
        attachNudge(R.id.editPos_xMinus, -1, 0);
        attachNudge(R.id.editPos_xPlus, 1, 0);
        attachNudge(R.id.editPos_yMinus, 0, -1);
        attachNudge(R.id.editPos_yPlus, 0, 1);

        mCopyStyle.setOnClickListener(v -> {
            ControlData p = mCurrentlyEditedButton.getProperties();
            ControlData style = new ControlData();
            style.bgColor = p.bgColor;
            style.strokeColor = p.strokeColor;
            style.strokeWidth = p.strokeWidth;
            style.cornerRadius = p.cornerRadius;
            style.opacity = p.opacity;
            style.keySkin = p.keySkin;
            sStyleClipboard = style;
            android.widget.Toast.makeText(context, AppStrings.get(R.string.bl_style_copied), android.widget.Toast.LENGTH_SHORT).show();
        });

        mPasteStyle.setOnClickListener(v -> {
            if (sStyleClipboard == null) {
                android.widget.Toast.makeText(context, AppStrings.get(R.string.bl_style_nothing), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            ControlData p = mCurrentlyEditedButton.getProperties();
            p.bgColor = sStyleClipboard.bgColor;
            p.strokeColor = sStyleClipboard.strokeColor;
            p.strokeWidth = sStyleClipboard.strokeWidth;
            p.cornerRadius = sStyleClipboard.cornerRadius;
            p.opacity = sStyleClipboard.opacity;
            p.keySkin = sStyleClipboard.keySkin;
            mCurrentlyEditedButton.updateProperties();
            mCurrentlyEditedButton.setBackground();
            mCurrentlyEditedButton.getControlView().setAlpha(p.opacity);
            internalChanges = true;
            mCurrentlyEditedButton.loadEditValues(this);
            internalChanges = false;
            android.widget.Toast.makeText(context, AppStrings.get(R.string.bl_style_pasted), android.widget.Toast.LENGTH_SHORT).show();
        });

        mSelectBackgroundColor.setOnClickListener(v -> {
            mColorSelector.setAlphaEnabled(true);
            mColorSelector.setColorSelectionListener(color -> {
                mCurrentlyEditedButton.getProperties().bgColor = color;
                mCurrentlyEditedButton.setBackground();
            });
            appearColor(isAtRight(), mCurrentlyEditedButton.getProperties().bgColor);
        });
    }

    private void updateAutoClickText(int cps) {
        mAutoClickText.setText(AppStrings.get(R.string.bl_autoclick_value, cps));
    }

    private void attachNudge(int viewId, int dirX, int dirY) {
        com.matheustgp.brasillauncher.controls.HoldRepeat.attach(mScrollView.findViewById(viewId), () -> {
            if (mCurrentlyEditedButton == null) return;
            float step = com.matheustgp.brasillauncher.controls.NudgeStep.getCurrent();
            View view = mCurrentlyEditedButton.getControlView();
            float nx = Math.max(0, Math.min(view.getX() + dirX * step, currentDisplayMetrics.widthPixels - view.getWidth()));
            float ny = Math.max(0, Math.min(view.getY() + dirY * step, currentDisplayMetrics.heightPixels - view.getHeight()));
            view.setX(nx);
            view.setY(ny);
            mCurrentlyEditedButton.regenerateDynamicCoordinates();
            updatePositionTexts();
        });
    }

    /** Mostra a posição atual (px) do botão editado. */
    private void updatePositionTexts() {
        if (mCurrentlyEditedButton == null) return;
        View view = mCurrentlyEditedButton.getControlView();
        mPosX.setText("X " + Math.round(view.getX()));
        mPosY.setText("Y " + Math.round(view.getY()));
    }

    /** Aplica a tecla escolhida: troca o fundo, ajusta a proporção e (se a tecla tem símbolo) o mapeamento. */
    private void applyKeySkin(KeySkins.Skin skin) {
        ControlData p = mCurrentlyEditedButton.getProperties();
        p.keySkin = skin == null ? null : skin.getId();
        if (skin != null) {
            float aspect = KeySkins.aspect(p.keySkin);
            if (aspect > 0) p.setHeight(Math.round(p.getWidth() * aspect * 10f) / 10f);
            if (skin.getRemapsKey()) p.keycodes[0] = skin.getKeycode();
        }
        mCurrentlyEditedButton.updateProperties();
        mCurrentlyEditedButton.setBackground();
        internalChanges = true;
        loadValues(p);
        internalChanges = false;
        mCurrentlyEditedButton.getControlLayoutParent().commitHistoryDelayed();
    }

    private void updateKeySkinText(ControlData data) {
        KeySkins.Skin skin = KeySkins.find(data.keySkin);
        mSelectKeySkin.setText(skin == null ? AppStrings.get(R.string.bl_estilo_da_tecla_padrao) : AppStrings.get(R.string.bl_estilo_da_tecla_2) + skin.getLabel());
    }

    private void updateKeycodeText(int index, int finalI) {
        // Side note, spinner listeners are fired later than all the other ones.
        // Meaning the internalChanges bool is useless here.
        if (index < mSpecialArray.size()) {
            mCurrentlyEditedButton.getProperties().keycodes[finalI] = mKeycodeSpinners[finalI].getSelectedItemPosition() - mSpecialArray.size();
        } else {
            mCurrentlyEditedButton.getProperties().keycodes[finalI] = EfficientAndroidLWJGLKeycode.getValueByIndex(mKeycodeSpinners[finalI].getSelectedItemPosition() - mSpecialArray.size());
        }
        mKeycodeTextviews[finalI].setText((String) mKeycodeSpinners[finalI].getSelectedItem());
    }

    private float safeParseFloat(String string) {
        if (string == null || string.trim().isEmpty()) return -1; // campo vazio enquanto se digita: não é erro
        try {
            return Float.parseFloat(string.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Tamanho para mostrar no campo: inteiro quando der, senão com uma casa (antes aparecia 155.75002). */
    private static String formatSize(float value) {
        float rounded = Math.round(value * 10f) / 10f;
        if (rounded == Math.round(rounded)) return String.valueOf(Math.round(rounded));
        return String.format(java.util.Locale.US, "%.1f", rounded);
    }

    public ControlInterface getCurrentlyEditedButton() {
        return mDisplaying ? mCurrentlyEditedButton : null;
    }

    /** Atualiza o desfazer/refazer logo depois de uma edição pelo teclado (antes só no próximo toque). */
    private void notifyEdited() {
        if (mCurrentlyEditedButton == null || mCurrentlyEditedButton.getControlLayoutParent() == null) return;
        mCurrentlyEditedButton.getControlLayoutParent().commitHistoryDelayed();
    }

    /** Tira o foco dos campos de texto (senão o campo focado deixava de acompanhar a alça e os outros botões). */
    public void clearFieldFocus() {
        mNameEditText.clearFocus();
        mWidthEditText.clearFocus();
        mHeightEditText.clearFocus();
    }

    public void setCurrentlyEditedButton(ControlInterface button) {
        clearFieldFocus();
        if (mCurrentlyEditedButton != null)
            mCurrentlyEditedButton.getControlView().removeOnLayoutChangeListener(mLayoutChangedListener);
        mCurrentlyEditedButton = button;
        mCurrentlyEditedButton.getControlView().addOnLayoutChangeListener(mLayoutChangedListener);
    }
}
