package net.kdt.pojavlaunch.customcontrols;

import androidx.annotation.Keep;

import com.matheustgp.brasillauncher.ui.customcontrols.ControlInfoData;

import net.kdt.pojavlaunch.Tools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Keep
public class CustomControls {
	public int version = 7;
    public float scaledAt;
	public List<ControlData> mControlDataList;
	public List<ControlDrawerData> mDrawerDataList;
	public List<ControlJoystickData> mJoystickDataList;
	public ControlInfoData mControlInfoDataList;

	public CustomControls() {
		this(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ControlInfoData());
	}

	public CustomControls(List<ControlData> mControlDataList, List<ControlDrawerData> mDrawerDataList, List<ControlJoystickData> mJoystickDataList, ControlInfoData mControlInfoDataList) {
		this.mControlDataList = mControlDataList;
		this.mDrawerDataList = mDrawerDataList;
		this.mJoystickDataList = mJoystickDataList;
		this.mControlInfoDataList = mControlInfoDataList;
		this.scaledAt = 100f;
	}

	public void save(String path) throws IOException {
		//Current version is the V3.2 so the version as to be marked as 8 !
		version = 8;
		writeReplacing(new java.io.File(path), Tools.GLOBAL_GSON.toJson(this));
	}

	/**
	 * Grava num arquivo temporário e troca pelo destino. Assim um arquivo que o app não pode abrir para escrita
	 * (ex.: criado por outra instalação do app ou pelo adb, EACCES) é substituído em vez de dar erro, e um salvamento
	 * interrompido não deixa o layout pela metade.
	 */
	private static void writeReplacing(java.io.File target, String content) throws IOException {
		java.io.File parent = target.getAbsoluteFile().getParentFile();
		if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
			throw new IOException("Cannot create directory " + parent);
		}
		java.io.File temp = new java.io.File(parent, target.getName() + ".tmp");
		try {
			Tools.write(temp.getAbsolutePath(), content);
		} catch (IOException e) {
			// Pasta sem permissão de escrita: tenta gravar direto no arquivo (comportamento antigo)
			temp.delete();
			Tools.write(target.getAbsolutePath(), content);
			return;
		}
		if (temp.renameTo(target)) return;
		// Alguns sistemas não trocam por cima de um arquivo existente: apaga o antigo e tenta de novo
		target.delete();
		if (temp.renameTo(target)) return;
		temp.delete();
		throw new IOException(target.getAbsolutePath() + ": open failed: EACCES (Permission denied)");
	}
}
