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

package com.matheustgp.brasillauncher.texturelab

import android.app.Activity
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.meshviewer.MeshView
import com.matheustgp.textureviewer.model.ResourceId
import com.matheustgp.textureviewer.pack.TextureCategory
import com.matheustgp.textureviewer.pack.TextureEntry
import java.util.concurrent.Executor

/** A janela de uma textura: a imagem em 2D (pixel nítido) e, para blocos e itens, o modelo em 3D que gira com o dedo. */
object TextureDetailDialog {
    fun show(activity: Activity, loaded: LoadedPack, entry: TextureEntry, io: Executor) {
        val dp = activity.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val title = TextView(activity).apply { text = entry.id.toString(); textSize = 13f; setPadding(px(4), 0, 0, px(4)) }
        val chip2d = chip(activity, AppStrings.get(R.string.bl_tex_view_2d), selected = true)
        val chip3d = chip(activity, AppStrings.get(R.string.bl_tex_view_3d), selected = false)
        val chips = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(chip2d); addView(chip3d)
        }
        val content = FrameLayout(activity).apply { setBackgroundResource(R.drawable.background_card); minimumHeight = px(280) }
        val info = TextView(activity).apply { textSize = 11f; alpha = 0.75f; setPadding(px(4), px(8), 0, 0) }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(14), px(18), 0)
            addView(title); addView(chips)
            addView(content, LinearLayout.LayoutParams(px(320), px(280)).apply { topMargin = px(8) })
            addView(info)
        }

        var meshView: MeshView? = null
        var image2d: Bitmap? = null

        fun show2d() {
            chip2d.isSelected = true; chip3d.isSelected = false
            meshView?.visibility = View.GONE
            content.removeAllViews()
            val iv = ImageView(activity).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            content.addView(iv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            image2d?.let { iv.setImageBitmap(it) }
        }

        fun message(text: String) {
            content.removeAllViews()
            content.addView(TextView(activity).apply { this.text = text; gravity = Gravity.CENTER; alpha = 0.7f; setPadding(px(16), 0, px(16), 0) },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        // 2D: decodificado na thread dos packs (o cache da prévia não é thread-safe)
        io.execute {
            val img = runCatching { loaded.preview.texture(entry.id) }.getOrNull()
            val bmp = img?.toBitmap()?.let { scaleForView(it, 360) }
            root.post {
                image2d = bmp
                info.text = if (img == null) "" else buildString {
                    append(AppStrings.get(R.string.bl_tex_size, img.width.toString(), img.height.toString()))
                    if (entry.animated) append("  ·  ").append(AppStrings.get(R.string.bl_tex_animated))
                }
                if (chip2d.isSelected) show2d()
            }
        }

        val has3d = entry.category == TextureCategory.BLOCK || entry.category == TextureCategory.ITEM
        chip3d.visibility = if (has3d) View.VISIBLE else View.GONE
        chip2d.setOnClickListener { show2d() }
        chip3d.setOnClickListener {
            chip2d.isSelected = false; chip3d.isSelected = true
            content.removeAllViews()
            meshView?.let { content.addView(it); it.visibility = View.VISIBLE; it.onResume(); return@setOnClickListener }
            message(AppStrings.get(R.string.bl_tex_loading))
            val name = entry.id.path.substringAfter('/')
            io.execute {
                val result = runCatching {
                    val id = ResourceId(entry.id.namespace, name)
                    if (entry.category == TextureCategory.BLOCK) loaded.preview.block(id) else loaded.preview.item(id)
                }.getOrNull()
                val scene = if (result != null && result.unsupported == null) runCatching { PreviewScenes.toScene(result) }.getOrNull() else null
                root.post {
                    if (!chip3d.isSelected) return@post
                    if (scene == null || result == null) { message(AppStrings.get(R.string.bl_tex_no_3d)); return@post }
                    val mv = MeshView(activity).apply {
                        clearColor = surfaceColor(activity)
                        setScene(scene)
                        resetView(result.yaw, result.pitch)
                        autoRotate = false
                    }
                    meshView = mv
                    content.removeAllViews()
                    content.addView(mv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }
            }
        }

        show2d()
        val dialog = AlertDialog.Builder(activity).setView(root).setPositiveButton(R.string.generic_close, null).create()
        dialog.setOnDismissListener { meshView?.onPause(); content.removeAllViews() }
        dialog.show()
    }

    /** A cor de superfície do tema: o fundo do 3D combina com o cartão em volta dele. */
    private fun surfaceColor(activity: Activity): Int {
        val tv = android.util.TypedValue()
        val ok = activity.theme.resolveAttribute(R.attr.themeSurface, tv, true) && tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT
        return if (ok) tv.data else 0xFF14131A.toInt()
    }

    private fun chip(activity: Activity, text: String, selected: Boolean): TextView {
        val dp = activity.resources.displayMetrics.density
        return TextView(activity).apply {
            this.text = text
            textSize = 12f
            gravity = Gravity.CENTER
            isSelected = selected
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_chip_seg)
            setTextColor(androidx.core.content.ContextCompat.getColorStateList(activity, R.color.seg_text))
            setPadding((14 * dp).toInt(), (5 * dp).toInt(), (14 * dp).toInt(), (5 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() }
        }
    }

    /** Amplia textura pequena sem suavizar (cabe em [box] px); textura grande é reduzida com suavização. */
    private fun scaleForView(src: Bitmap, box: Int): Bitmap {
        val side = maxOf(src.width, src.height)
        return if (side < box) {
            val f = maxOf(1, box / side)
            Bitmap.createScaledBitmap(src, src.width * f, src.height * f, false)
        } else if (side > box * 2) {
            Bitmap.createScaledBitmap(src, maxOf(1, src.width * box / side), maxOf(1, src.height * box / side), true)
        } else src
    }
}
