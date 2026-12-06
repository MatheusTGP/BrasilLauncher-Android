/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.matheustgp.brasillauncher.controls

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogCursorShapesBinding
import com.matheustgp.brasillauncher.databinding.ItemCursorShapeBinding
import com.matheustgp.brasillauncher.utils.image.ImageUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.lwjgl.glfw.CursorShape
import java.io.File

/** Escolhe a imagem de cada formato de cursor (mão, texto, mira, redimensionar, proibido). */
object CursorShapesDialog {
    fun show(context: Context, onChanged: () -> Unit = {}): Dialog {
        val binding = DialogCursorShapesBinding.inflate(LayoutInflater.from(context))
        val rows = HashMap<CursorShape, ItemCursorShapeBinding>()

        fun refresh(shape: CursorShape) {
            val row = rows[shape] ?: return
            val file = ShapeCursors.customFile(shape)
            val drawable: Drawable? = file?.let { Drawable.createFromPath(it.absolutePath) }
                ?: ResourcesCompat.getDrawable(context.resources, ShapeCursors.defaultRes(shape), context.theme)
            row.shapePreview.setImageDrawable(drawable)
            row.shapeCurrent.text = file?.name ?: AppStrings.get(R.string.bl_padrao_do_launcher)
            row.shapeReset.alpha = if (file == null) 0.4f else 1f
        }

        fun pickImage(shape: CursorShape) {
            val folder = File(PathManager.DIR_CUSTOM_MOUSE).also { if (!it.exists()) it.mkdirs() }
            MouseCursors.ensureDefaults()
            val files = folder.listFiles { f -> f.isFile && ImageUtils.isImage(f) }?.sortedBy { it.name.lowercase() }.orEmpty()
            if (files.isEmpty()) {
                Toast.makeText(context, AppStrings.get(R.string.bl_a_pasta_de_cursores_esta_vazia), Toast.LENGTH_LONG).show()
                return
            }
            AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
                .setTitle(ShapeCursors.label(shape))
                .setItems(files.map { it.name }.toTypedArray()) { _, which ->
                    ShapeCursors.choose(shape, files[which].name)
                    refresh(shape)
                    onChanged()
                }
                .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
                .show()
        }

        ShapeCursors.SHAPES.forEach { shape ->
            val row = ItemCursorShapeBinding.inflate(LayoutInflater.from(context), binding.shapesContainer, false)
            row.shapeName.text = ShapeCursors.label(shape)
            row.shapeChange.setOnClickListener { pickImage(shape) }
            row.root.setOnClickListener { pickImage(shape) }
            row.shapeReset.setOnClickListener {
                ShapeCursors.choose(shape, null)
                refresh(shape)
                onChanged()
            }
            rows[shape] = row
            binding.shapesContainer.addView(
                row.root,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            refresh(shape)
        }

        return AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setView(binding.root)
            .setPositiveButton(AppStrings.get(R.string.bl_fechar), null)
            .show()
    }
}
