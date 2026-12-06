package com.matheustgp.brasillauncher.ui.dialog

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.content.Context
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.filelist.FileIcon
import com.matheustgp.brasillauncher.ui.filelist.FileItemBean
import com.matheustgp.brasillauncher.ui.filelist.FileRecyclerViewCreator
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.utils.file.FileTools.Companion.mkdirs
import com.matheustgp.brasillauncher.utils.image.ImageUtils.Companion.isImage
import java.io.File

class SelectMouseDialog(
    context: Context,
    private val listener: MouseSelectedListener
) : AbstractSelectDialog(context) {

    override fun initDialog(recyclerView: RecyclerView) {
        initView(recyclerView)
        setTitleText(R.string.custom_mouse_title)
        setMessageText(AppStrings.get(R.string.bl_para_adicionar_um_cursor_use_o))
    }

    private fun initView(mMouseListView: RecyclerView) {
        FileRecyclerViewCreator(
            context,
            mMouseListView,
            { position: Int, fileItemBean: FileItemBean ->
                val file = fileItemBean.file
                file?.apply {
                    if (exists() && isImage(this)) {
                        AllSettings.customMouse.put(name).save()
                        listener.onSelectedListener()
                        dismiss()
                    }
                }
                if (position == 0) {
                    AllSettings.customMouse.put("").save()
                    listener.onSelectedListener()
                    this.dismiss()
                }
            },
            null,
            getItems()
        )
    }

    @SuppressLint("UseCompatLoadingForDrawables")
    private fun getItems(): MutableList<FileItemBean> {
        val fileItemBeans = FileRecyclerViewCreator.loadItemBeansFromPath(
            context,
            mousePath(),
            FileIcon.FILE,
            showFile = true,
            showFolder = false
        )
        fileItemBeans.add(0, FileItemBean(
            context.getString(R.string.custom_mouse_default),
            context.getDrawable(R.drawable.ic_mouse_pointer)
        ))
        return fileItemBeans
    }

    private fun mousePath(): File {
        com.matheustgp.brasillauncher.controls.MouseCursors.ensureDefaults()
        val path = File(PathManager.DIR_CUSTOM_MOUSE)
        if (!path.exists()) mkdirs(path)
        return path
    }

    interface MouseSelectedListener {
        fun onSelectedListener()
    }
}
