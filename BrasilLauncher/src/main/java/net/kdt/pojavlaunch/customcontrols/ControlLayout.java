package net.kdt.pojavlaunch.customcontrols;

import static android.content.Context.INPUT_METHOD_SERVICE;
import static net.kdt.pojavlaunch.Tools.currentDisplayMetrics;
import static org.lwjgl.glfw.CallbackBridge.isGrabbing;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.google.gson.JsonSyntaxException;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.setting.AllSettings;
import com.matheustgp.brasillauncher.task.Task;
import com.matheustgp.brasillauncher.task.TaskExecutors;
import com.matheustgp.brasillauncher.ui.dialog.EditControlInfoDialog;
import com.matheustgp.brasillauncher.ui.dialog.SelectControlsDialog;
import com.matheustgp.brasillauncher.ui.dialog.TipDialog;
import com.matheustgp.brasillauncher.ui.customcontrols.ControlInfoData;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.stringutils.StringUtilsKt;

import net.kdt.pojavlaunch.MinecraftGLSurface;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlButton;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlDrawer;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlJoystick;
import net.kdt.pojavlaunch.customcontrols.buttons.ControlSubButton;
import net.kdt.pojavlaunch.customcontrols.handleview.ActionRow;
import net.kdt.pojavlaunch.customcontrols.handleview.ControlHandleView;
import net.kdt.pojavlaunch.customcontrols.handleview.EditControlPopup;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// Layout dos controles na tela
public class ControlLayout extends FrameLayout {
	protected CustomControls mLayout;
	private ControlInfoData mInfoData;
	/* Accessible when inside the game by ControlInterface implementations, cached for perf. */
	private MinecraftGLSurface mGameSurface = null;

	/* Cache to buttons for performance purposes */
	private List<ControlInterface> mButtons;
	private boolean mModifiable = false;
	private boolean mIsModified;
	private boolean mControlVisible = false;

	private EditControlPopup mControlPopup = null;
	private ControlHandleView mHandleView;
	private ControlButtonMenuListener mMenuListener;
	public ActionRow mActionRow = null;
	/* Edição múltipla: botões selecionados com toque longo e a barra de ações */
	private final LinkedHashSet<ControlInterface> mSelection = new LinkedHashSet<>();
	private com.matheustgp.brasillauncher.controls.ControlSelectionBar mSelectionBar;
	/* Desfazer / refazer do editor */
	private com.matheustgp.brasillauncher.controls.ControlHistory mHistory;
	private com.matheustgp.brasillauncher.controls.ControlHistoryBar mHistoryBar;
	private boolean mRestoringHistory = false;
	private final Runnable mCommitHistory = () -> { if (mHistory != null) mHistory.commit(); };
	public String mLayoutFileName;

	public ControlLayout(Context ctx) {
		super(ctx);
	}

	public ControlLayout(Context ctx, AttributeSet attrs) {
		super(ctx, attrs);
	}


	public void loadLayout(String jsonPath) throws IOException, JsonSyntaxException {
		File jsonFile = jsonPath != null ? new File(jsonPath) : new File(AllSettings.getDefaultCtrl().getValue());

		CustomControls layout;
		if (jsonFile.exists()) {
			layout = LayoutConverter.loadAndConvertIfNecessary(getContext(), jsonFile.getAbsolutePath());
		} else {
			layout = LayoutConverter.loadFromAssets(getContext(), "default.json");
		}
		if (layout != null) {
			loadLayout(layout);
			if (jsonFile.exists()) {
				mLayoutFileName = StringUtilsKt.removeSuffix(jsonFile.getName(), ".json");
			} else {
				mLayoutFileName = "default";
			}
		}
	}

	public void loadLayout(CustomControls controlLayout) {
		boolean sanitizedModified = false;
		if(controlLayout != null) {
			sanitizedModified = LayoutSanitizer.sanitizeLayout(controlLayout);
		}
		mInfoData = controlLayout == null ? null : controlLayout.mControlInfoDataList;
		if (mInfoData == null) {
			mInfoData = new ControlInfoData();
		}

		if(mActionRow == null){
			mActionRow = new ActionRow(getContext());
			addView(mActionRow);
		}

		removeAllButtons();
		if(mLayout != null) {
			mLayout.mControlDataList = null;
			mLayout = null;
		}

		System.gc();
		mapTable.clear();

		// Cleanup buttons only when input layout is null
		if (controlLayout == null) return;

		mLayout = controlLayout;
		

		// Joystick(s) first, to workaround the touch dispatch
		for(ControlJoystickData joystick : mLayout.mJoystickDataList){
			addJoystickView(joystick);
		}

		//CONTROL BUTTON
		for (ControlData button : controlLayout.mControlDataList) {
			addControlView(button);
		}

		//CONTROL DRAWER
		for(ControlDrawerData drawerData : controlLayout.mDrawerDataList){
			ControlDrawer drawer = addDrawerView(drawerData);
			if(mModifiable) drawer.areButtonsVisible = true;
		}

		mLayout.scaledAt = AllSettings.getButtonScale().getValue();

		setModified(sanitizedModified);
		if (mModifiable && !mRestoringHistory && mHistory != null) mHistory.reset();
		mButtons = null;
		getButtonChildren(); // Force refresh
	} // loadLayout

	//CONTROL BUTTON
	public void addControlButton(ControlData controlButton) {
		mLayout.mControlDataList.add(controlButton);
		addControlView(controlButton);
	}

	private void addControlView(ControlData controlButton) {
		final ControlButton view = new ControlButton(this, controlButton);

		if (!mModifiable) {
			view.setAlpha(com.matheustgp.brasillauncher.controls.ControlsOpacity.of(view.getProperties().opacity));
			view.setFocusable(false);
			view.setFocusableInTouchMode(false);
		}
		addView(view);

		setModified(true);
	}

	// CONTROL DRAWER
	public void addDrawer(ControlDrawerData drawerData){
		mLayout.mDrawerDataList.add(drawerData);
		addDrawerView();
	}

	private void addDrawerView(){
		addDrawerView(null);
	}

	private ControlDrawer addDrawerView(ControlDrawerData drawerData){

		final ControlDrawer view = new ControlDrawer(this,drawerData == null ? mLayout.mDrawerDataList.get(mLayout.mDrawerDataList.size()-1) : drawerData);

		if (!mModifiable) {
			view.setAlpha(com.matheustgp.brasillauncher.controls.ControlsOpacity.of(view.getProperties().opacity));
			view.setFocusable(false);
			view.setFocusableInTouchMode(false);
		}
		addView(view);
		//CONTROL SUB BUTTON
		for (ControlData subButton : view.getDrawerData().buttonProperties) {
			addSubView(view, subButton);
		}

		setModified(true);
		return view;
	}

	//CONTROL SUB-BUTTON
	public void addSubButton(ControlDrawer drawer, ControlData controlButton){
		//Yep there isn't much here
		drawer.getDrawerData().buttonProperties.add(controlButton);
		addSubView(drawer, drawer.getDrawerData().buttonProperties.get(drawer.getDrawerData().buttonProperties.size()-1 ));
	}

	private void addSubView(ControlDrawer drawer, ControlData controlButton){
		final ControlSubButton view = new ControlSubButton(this, controlButton, drawer);

		if (!mModifiable) {
			view.setAlpha(com.matheustgp.brasillauncher.controls.ControlsOpacity.of(view.getProperties().opacity));
			view.setFocusable(false);
			view.setFocusableInTouchMode(false);
		}else{
			view.setVisible(true);
		}

		addView(view);
		drawer.addButton(view);


		setModified(true);
	}

	// JOYSTICK BUTTON
	public void addJoystickButton(ControlJoystickData data){
		mLayout.mJoystickDataList.add(data);
		addJoystickView(data);
	}

	private void addJoystickView(ControlJoystickData data){
		ControlJoystick view = new ControlJoystick(this, data);

		if (!mModifiable) {
			view.setAlpha(com.matheustgp.brasillauncher.controls.ControlsOpacity.of(view.getProperties().opacity));
			view.setFocusable(false);
			view.setFocusableInTouchMode(false);
		}
		addView(view);

	}


	private void removeAllButtons() {
		for(ControlInterface button : getButtonChildren()){
			removeView(button.getControlView());
		}

		System.gc();
		//i wanna be sure that all the removed Views will be removed after a reload
		//because if frames will slowly go down after many control changes it will be warm and bad
	}

	public void saveLayout(String path) throws Exception {
		mLayout.save(path);
		setModified(false);
	}

	public void toggleControlVisible(){
		mControlVisible = !mControlVisible;
		setControlVisible(mControlVisible);
	}

	public float getLayoutScale(){
		return mLayout.scaledAt;
	}

	public CustomControls getLayout(){
		return mLayout;
	}

	public void setControlVisible(boolean isVisible) {
		if (mModifiable) return; // Not using on custom controls activity

		mControlVisible = isVisible;
		for(ControlInterface button : getButtonChildren()){
			button.setVisible(((button.getProperties().displayInGame && isGrabbing()) || (button.getProperties().displayInMenu && !isGrabbing())) && isVisible);
		}
	}

	public void setModifiable(boolean isModifiable) {
		if(!isModifiable && mModifiable){
			removeEditWindow();
			clearSelection();
		}
		mModifiable = isModifiable;
		if (isModifiable) {
			if (mHistory == null) {
				mHistory = new com.matheustgp.brasillauncher.controls.ControlHistory(this);
				mHistoryBar = new com.matheustgp.brasillauncher.controls.ControlHistoryBar(getContext(), mHistory);
				addView(mHistoryBar);
			}
			mHistoryBar.setVisibility(VISIBLE);
			if (mLayout != null) mHistory.reset();
		} else if (mHistoryBar != null) {
			mHistoryBar.setVisibility(GONE);
		}
		if(isModifiable){
			// In edit mode, all controls have to be shown
			for(ControlInterface button : getButtonChildren()){
				// Gavetas fechadas no jogo escondiam os sub-botões no editor (não dava para editá-los)
				if (button instanceof ControlDrawer) ((ControlDrawer) button).areButtonsVisible = true;
				button.setVisible(true);
			}
		}
	}

	/* ---- Desfazer / refazer ---- */

	public com.matheustgp.brasillauncher.controls.ControlHistory getHistory() {
		return mHistory;
	}

	/** Guarda o estado atual no histórico daqui a pouco (junta várias mudanças seguidas). */
	public void commitHistoryDelayed() {
		if (mHistory == null || !mModifiable) return;
		removeCallbacks(mCommitHistory);
		postDelayed(mCommitHistory, 350);
	}

	/** Volta o layout a um estado do histórico (desfazer/refazer). */
	public void restoreSnapshot(CustomControls controls) {
		mRestoringHistory = true;
		try {
			removeEditWindow();
			clearSelection();
			loadLayout(controls);
			setModified(true);
		} finally {
			mRestoringHistory = false;
		}
		if (mHistoryBar != null) mHistoryBar.bringToFront();
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		if (!mModifiable || mHistory == null) return super.dispatchTouchEvent(ev);
		int action = ev.getActionMasked();
		// No começo do toque guarda o que foi digitado antes; no fim, o que o toque mudou
		if (action == MotionEvent.ACTION_DOWN) mHistory.commit();
		boolean handled = super.dispatchTouchEvent(ev);
		if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) commitHistoryDelayed();
		return handled;
	}

	/* ---- Edição múltipla ---- */

	public Set<ControlInterface> getSelection() {
		return mSelection;
	}

	public boolean isSelected(ControlInterface button) {
		return mSelection.contains(button);
	}

	public boolean isSelectionMode() {
		return !mSelection.isEmpty();
	}

	/** Seleciona ou tira da seleção; a primeira seleção fecha o painel de um botão só. */
	public void toggleSelection(ControlInterface button) {
		if (mSelection.contains(button)) {
			mSelection.remove(button);
			button.setEditSelected(false);
		} else {
			if (mSelection.isEmpty()) removeEditWindow();
			mSelection.add(button);
			button.setEditSelected(true);
		}
		updateSelectionBar();
	}

	public void selectAll() {
		for (ControlInterface button : getButtonChildren()) {
			mSelection.add(button);
			button.setEditSelected(true);
		}
		updateSelectionBar();
	}

	public void clearSelection() {
		if (mSelection.isEmpty()) return;
		for (ControlInterface button : new ArrayList<>(mSelection)) button.setEditSelected(false);
		mSelection.clear();
		updateSelectionBar();
	}

	/**
	 * Sub-botão de gaveta que não é "livre": a posição dele é sempre a da gaveta, então não pode ser movido sozinho
	 * (se a gaveta também estiver selecionada, ele já vai junto com ela).
	 */
	public static boolean isLockedToDrawer(ControlInterface button) {
		return button instanceof ControlSubButton
				&& ((ControlSubButton) button).parentDrawer != null
				&& ((ControlSubButton) button).parentDrawer.drawerData.orientation != ControlDrawerData.Orientation.FREE;
	}

	/** Move todos os selecionados pelo mesmo deslocamento (arrastar um deles). */
	public void moveSelection(float dx, float dy) {
		for (ControlInterface button : mSelection) {
			if (isLockedToDrawer(button)) continue;
			View view = button.getControlView();
			float nx = androidx.core.math.MathUtils.clamp(view.getX() + dx, 0, Math.max(0, getWidth() - view.getWidth()));
			float ny = androidx.core.math.MathUtils.clamp(view.getY() + dy, 0, Math.max(0, getHeight() - view.getHeight()));
			view.setX(nx);
			view.setY(ny);
			button.regenerateDynamicCoordinates();
		}
	}

	private void updateSelectionBar() {
		if (mSelection.isEmpty()) {
			if (mSelectionBar != null) mSelectionBar.setVisibility(GONE);
			return;
		}
		if (mSelectionBar == null) {
			mSelectionBar = new com.matheustgp.brasillauncher.controls.ControlSelectionBar(getContext(), this);
			addView(mSelectionBar);
		}
		mSelectionBar.setVisibility(VISIBLE);
		mSelectionBar.bringToFront();
		mSelectionBar.refresh();
	}

	public boolean getModifiable(){
		return mModifiable;
	}

	public void setModified(boolean isModified) {
		mIsModified = isModified;
	}

	public List<ControlInterface> getButtonChildren(){
		if(mModifiable || mButtons == null){
			mButtons = new ArrayList<>();
			for(int i=0; i<getChildCount(); ++i){
				View v = getChildAt(i);
				if(v instanceof ControlInterface)
					mButtons.add(((ControlInterface) v));
			}
		}

		return mButtons;
	}

	public void refreshControlButtonPositions(){
		for(ControlInterface button : getButtonChildren()){
			button.setDynamicX(button.getProperties().dynamicX);
			button.setDynamicY(button.getProperties().dynamicY);
		}
	}

    @Override
    public void onViewRemoved(View child) {
        super.onViewRemoved(child);
        if (child instanceof ControlInterface && mSelection.remove(child)) updateSelectionBar();
        if(child instanceof ControlInterface && mControlPopup != null){
            mControlPopup.disappearColor();
            mControlPopup.disappear();
        }
    }

    /**
	 * Load the layout if needed, and pass down the burden of filling values
	 * to the button at hand.
	 */
	public void editControlButton(ControlInterface button){
		if(mControlPopup == null){
			// When the panel is null, it needs to inflate first.
			// So inflate it, then process it on the next frame
			mControlPopup = new EditControlPopup(getContext(), this);
			post(() -> editControlButton(button));
			return;
		}

		mControlPopup.internalChanges = true;
		mControlPopup.setCurrentlyEditedButton(button);

		mControlPopup.appear(button.getControlView().getX() + button.getControlView().getWidth()/2f < currentDisplayMetrics.widthPixels/2f);
		button.loadEditValues(mControlPopup);

		mControlPopup.internalChanges = false;
		mControlPopup.disappearColor();

		if(mHandleView == null){
			mHandleView = new ControlHandleView(getContext());
			addView(mHandleView);
		}
		mHandleView.setControlButton(button);
	}

	/** Tira o foco dos campos do painel de edição (ex.: ao puxar a alça de redimensionar). */
	public void clearEditFieldFocus() {
		if (mControlPopup != null) mControlPopup.clearFieldFocus();
	}

	/** Botão aberto no painel de edição agora (null se o painel está fechado). */
	public ControlInterface getEditedButton() {
		return mControlPopup == null ? null : mControlPopup.getCurrentlyEditedButton();
	}

	/** Swap the panel if the button position requires it */
	public void adaptPanelPosition(){
		if(mControlPopup != null) mControlPopup.adaptPanelPosition();
	}


	final HashMap<View, ControlInterface> mapTable = new HashMap<>();

	/**
	 * Solta todos os botões e desliga os que alternam (a Activity foi pausada e o jogo já recebeu o "soltar" de
	 * tudo em CallbackBridge.releaseAllPressed). Inclui os sub-botões das gavetas.
	 */
	public void releaseAllButtons() {
		if (mModifiable) return;
		for (ControlInterface button : getButtonChildren()) {
			if (button instanceof ControlButton) ((ControlButton) button).releaseInput();
		}
		mapTable.clear();
	}

	//While this is called onTouch, this should only be called from a ControlButton.
	public void onTouch(View v, MotionEvent ev) {
		ControlInterface lastControlButton = mapTable.get(v);

		// Map location to screen coordinates
		ev.offsetLocation(v.getX(), v.getY());


		//Check if the action is cancelling, reset the lastControl button associated to the view
		if (ev.getActionMasked() == MotionEvent.ACTION_UP
				|| ev.getActionMasked() == MotionEvent.ACTION_CANCEL
				|| ev.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
			if (lastControlButton != null) lastControlButton.sendKeyPresses(false);
			mapTable.put(v, null);
			return;
		}

		if (ev.getActionMasked() != MotionEvent.ACTION_MOVE) return;


		//Optimization pass to avoid looking at all children again
		if (lastControlButton != null) {
			if (ev.getX() > lastControlButton.getControlView().getX()
					&& ev.getX() < lastControlButton.getControlView().getX() + lastControlButton.getControlView().getWidth()
					&& ev.getY() > lastControlButton.getControlView().getY()
					&& ev.getY() < lastControlButton.getControlView().getY() + lastControlButton.getControlView().getHeight()) {
				return;
			}
		}

		//Release last keys
		if (lastControlButton != null) lastControlButton.sendKeyPresses(false);
		mapTable.remove(v);

		// Update the state of all swipeable buttons
		for (ControlInterface button : getButtonChildren()) {
			if (!button.getProperties().isSwipeable) continue;

			if (ev.getX() > button.getControlView().getX()
					&& ev.getX() < button.getControlView().getX() + button.getControlView().getWidth()
					&& ev.getY() > button.getControlView().getY()
					&& ev.getY() < button.getControlView().getY() + button.getControlView().getHeight()) {

				//Press the new key
				if (!button.equals(lastControlButton)) {
					button.sendKeyPresses(true);
					mapTable.put(v, button);
					return;
				}

			}
		}
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if (mModifiable && event.getActionMasked() == MotionEvent.ACTION_UP && isSelectionMode()) {
			clearSelection();
			return true;
		}
		if (mModifiable && event.getActionMasked() != MotionEvent.ACTION_UP || mControlPopup == null)
			return true;

		InputMethodManager imm = (InputMethodManager) getContext().getSystemService(INPUT_METHOD_SERVICE);

		// When the input window cannot be hidden, it returns false
		if(!imm.hideSoftInputFromWindow(getWindowToken(), 0)){
			if(mControlPopup.disappearLayer()){
				mActionRow.setFollowedButton(null);
				mHandleView.hide();
			}
		}
		return true;
	}

	public void removeEditWindow() {
		InputMethodManager imm = (InputMethodManager) getContext().getSystemService(INPUT_METHOD_SERVICE);

		// When the input window cannot be hidden, it returns false
		imm.hideSoftInputFromWindow(getWindowToken(), 0);
		if(mControlPopup != null) {
			mControlPopup.disappearColor();
			mControlPopup.disappear();
		}

		if(mActionRow != null) mActionRow.setFollowedButton(null);
		if(mHandleView != null) mHandleView.hide();
	}

	public void save(String path){
		try {
			mLayout.save(path);
		} catch (IOException e) {
			Logging.e("ControlLayout", "Failed to save the layout at:" + path);}
	}


	public boolean hasMenuButton() {
		for(ControlInterface controlInterface : getButtonChildren()){
			for (int keycode : controlInterface.getProperties().keycodes) {
				if (keycode == ControlData.SPECIALBTN_MENU) return true;
			}
		}
		return false;
	}

	public void setMenuListener(ControlButtonMenuListener menuListener) {
		this.mMenuListener = menuListener;
	}

	public void notifyAppMenu() {
		if(mMenuListener != null) mMenuListener.onClickedMenu();
	}

	/** Cached getter for perf purposes */
	public MinecraftGLSurface getGameSurface(){
		if(mGameSurface == null){
			mGameSurface = findViewById(R.id.main_game_render_view);
		}
		return mGameSurface;
	}

	public void askToExit(EditorExitable editorExitable) {
		// Guarda o que foi digitado/escolhido no painel depois do último toque (marca o layout como modificado)
		removeCallbacks(mCommitHistory);
		if (mHistory != null && mModifiable) mHistory.commit();
		if(mIsModified) {
			openSaveAndExitDialog(editorExitable);
		}else{
			openExitDialog(editorExitable);
		}
	}

	public String saveToDirectory(String name) throws Exception{
		String jsonPath = PathManager.DIR_CTRLMAP_PATH + "/" + name + ".json";
		try {
			saveLayout(jsonPath);
			return jsonPath;
		} catch (IOException e) {
			// O arquivo existente não pode ser regravado (sem permissão): salva uma cópia editável ao lado
			Logging.e("ControlLayout", "Could not overwrite " + jsonPath + ": " + e);
			String copyName = freeCopyName(name);
			String copyPath = PathManager.DIR_CTRLMAP_PATH + "/" + copyName + ".json";
			saveLayout(copyPath);
			mLayoutFileName = copyName;
			// Se o layout escolhido era o que não pôde ser gravado, passa a usar a cópia
			String selected = AllSettings.getDefaultCtrl().getValue();
			if (selected != null && new File(selected).getAbsolutePath().equals(new File(jsonPath).getAbsolutePath())) {
				AllSettings.getDefaultCtrl().put(new File(copyPath).getAbsolutePath()).save();
			}
			Toast.makeText(getContext(), getContext().getString(R.string.bl_ctrl_saved_as_copy, name, copyName), Toast.LENGTH_LONG).show();
			return copyPath;
		}
	}

	/** Primeiro nome livre para a cópia: "nome (editado)", "nome (editado 2)"... */
	private static String freeCopyName(String name) {
		String base = name + " (editado)";
		String candidate = base;
		for (int i = 2; new File(PathManager.DIR_CTRLMAP_PATH, candidate + ".json").exists() && i < 100; i++) {
			candidate = name + " (editado " + i + ")";
		}
		return candidate;
	}

	private void saveDialog(String title, Task<?> confirmTask) {
		EditControlInfoDialog infoDialog = new EditControlInfoDialog(getContext(), true, mLayoutFileName, mInfoData);

		if (title != null && !title.isEmpty()) infoDialog.setTitle(title);

		infoDialog.setOnConfirmClickListener((fileName, controlInfoData) -> {
			try {
				String jsonPath = saveToDirectory(fileName);
				Toast.makeText(getContext(), getContext().getString(R.string.generic_save) + ": " + jsonPath, Toast.LENGTH_SHORT).show();
				if (confirmTask != null) confirmTask.execute();
			} catch (IOException e) {
				// Mensagem clara em vez da pilha de erro
				Logging.e("ControlLayout", "Failed to save layout: " + e);
				Toast.makeText(getContext(), getContext().getString(R.string.bl_ctrl_save_failed), Toast.LENGTH_LONG).show();
				return;
			} catch (Throwable th) {
				Tools.showError(getContext(), th, true);
			}

			infoDialog.dismiss();
		});
		infoDialog.show();
	}

	public void openSaveDialog() {
		saveDialog(getContext().getString(R.string.generic_save), null);
	}

	public void openSaveAndExitDialog(EditorExitable editorExitable) {
		saveDialog(getContext().getString(R.string.global_save_and_exit),
				Task.runTask(TaskExecutors.getAndroidUI(), () -> {
					editorExitable.exitEditor();
					return null;
				}));
	}

	public void openLoadDialog() {
		SelectControlsDialog dialog = new SelectControlsDialog(getContext(), file -> {
			try {
				loadLayout(file.getAbsolutePath());
			} catch (IOException e) {
				Tools.showError(getContext(), e);
			}
		});
		dialog.show();
	}

	public void openSetDefaultDialog() {
		SelectControlsDialog dialog = new SelectControlsDialog(getContext(), file -> {
			String absolutePath = file.getAbsolutePath();
			try {
				AllSettings.getDefaultCtrl().put(absolutePath).save();
				loadLayout(absolutePath);
			} catch (IOException|JsonSyntaxException e) {
				Tools.showError(getContext(), e);
			}
		});
		dialog.setTitleText(R.string.customctrl_selectdefault);
		dialog.show();
	}

	public void openExitDialog(EditorExitable exitListener) {
		new TipDialog.Builder(getContext())
				.setTitle(R.string.customctrl_editor_exit_title)
				.setMessage(R.string.customctrl_editor_exit_msg)
				.setConfirmClickListener(checked -> exitListener.exitEditor())
				.showDialog();
	}

	public boolean areControlVisible(){
		return mControlVisible;
	}
}
