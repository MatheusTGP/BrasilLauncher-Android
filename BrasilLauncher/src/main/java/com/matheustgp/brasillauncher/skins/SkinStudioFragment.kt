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

package com.matheustgp.brasillauncher.skins

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentSkinStudioBinding
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.meshviewer.MeshView
import com.matheustgp.skinstudio.skin.Colors
import com.matheustgp.skinstudio.skin.SkinTemplates
import com.matheustgp.skinstudio.skin.SkinEditor
import com.matheustgp.skinstudio.mesh.Poses
import com.matheustgp.skinstudio.mesh.SkinPicker
import com.matheustgp.skinstudio.skin.EditTarget
import com.matheustgp.skinstudio.skin.Skin
import com.matheustgp.skinstudio.skin.SkinCodec
import com.matheustgp.skinstudio.skin.SkinLayer
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinModel
import com.matheustgp.skinstudio.skin.SkinRegion
import com.matheustgp.skinstudio.skin.Symmetry

/**
 * Tela "Skin Studio". O boneco 3D é a área principal e já abre no modo PINTAR: um dedo pinta direto no boneco (o pincel fica
 * dentro da face que você está pintando), dois dedos giram e dão zoom, e os atalhos de vista (Rosto, Frente, Costas, lados,
 * Cima) levam a câmera ao lugar certo para pintar cada parte. A textura 2D fica numa aba. Toda a lógica (mapa da textura,
 * ferramentas, histórico, seleção no 3D) está no módulo SkinStudio; aqui só há a tela.
 */
class SkinStudioFragment : Fragment(R.layout.fragment_skin_studio) {
    private enum class Tool { PENCIL, ERASER, FILL, PICKER, LINE, RECT }

    private var _binding: FragmentSkinStudioBinding? = null
    private val binding get() = _binding!!

    private var skin = Skin.blank(SkinModel.CLASSIC)
    private var editor = SkinEditor(skin)
    private val bitmap: Bitmap = Bitmap.createBitmap(SkinLayout.SIZE, SkinLayout.SIZE, Bitmap.Config.ARGB_8888)
    private var scene: PlayerScene? = null
    private lateinit var meshView: MeshView
    private lateinit var canvasView: SkinCanvasView

    private var tool = Tool.PENCIL
    private var color = 0xFFB02E26.toInt()
    private var brush = 1
    private var showOverlay = true
    private var is3d = true
    private var paintMode = true      // 3D: um dedo pinta (true) ou gira (false)
    private var walking = false
    private var lastX = -1
    private var lastY = -1
    private var lastRegion: SkinRegion? = null
    private var startX = -1
    private var startY = -1
    private val recent = ArrayDeque<Int>()

    private lateinit var swatch: View
    private lateinit var recentRow: LinearLayout
    private val toolViews = HashMap<Tool, ImageView>()
    private lateinit var undoBtn: ImageView
    private lateinit var redoBtn: ImageView
    private val segGroups = HashMap<String, MutableList<Pair<Any, TextView>>>()
    private lateinit var modeRow: LinearLayout
    private lateinit var viewsRow: LinearLayout

    private val pickSkin = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importSkin(it) } }
    private val saveSkin = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> uri?.let { exportSkin(it) } }

    // Tamanhos em sdp (a mesma escala do resto do app): os painéis são medidos em sdp, então os itens também
    private fun dp(v: Float) = (v * resources.getDimension(R.dimen._1sdp)).toInt()

    private fun themeColor(attr: Int, fallback: Int): Int {
        val tv = android.util.TypedValue()
        return if (requireContext().theme.resolveAttribute(attr, tv, true) && tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) tv.data else fallback
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSkinStudioBinding.bind(view)
        binding.studioBack.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }

        canvasView = SkinCanvasView(requireContext()).also {
            it.bitmap = bitmap
            it.listener = SkinCanvasView.PixelListener { action, x, y -> onPixel(action, x, y, from3d = false) }
            binding.studio2dContainer.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        meshView = MeshView(requireContext()).also {
            binding.studio3dContainer.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            it.paintListener = MeshView.PaintListener { action, ray -> onRay(action, ray) }
            it.touchMode = MeshView.TouchMode.PAINT
            it.clearColor = themeColor(R.attr.themeSurface, 0xFF14131A.toInt())
        }

        buildActions()
        buildTools()
        buildOverlays()
        buildPanel()
        rebuildScene()
        showMode()
        refresh()
    }

    // ---------------------------------------------------------------- peças visuais (o estilo do app: tema, ripple, cantos)
    /** Botão de texto em segmento/chip: preenchido com a cor de destaque quando selecionado. */
    private fun seg(text: String, selected: Boolean = false, onClick: (TextView) -> Unit): TextView = TextView(requireContext()).apply {
        this.text = text
        textSize = 11f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        isSelected = selected
        setBackgroundResource(R.drawable.bg_chip_seg)
        setTextColor(ContextCompat.getColorStateList(requireContext(), R.color.seg_text))
        maxLines = 1
        setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(2f), dp(2f), dp(2f), dp(2f)) }
        setOnClickListener { onClick(this) }
    }

    /** Botão só com ícone (barra de ferramentas). */
    private fun iconButton(icon: Int, desc: Int, selected: Boolean = false, onClick: (ImageView) -> Unit): ImageView = ImageView(requireContext()).apply {
        setImageResource(icon)
        contentDescription = AppStrings.get(desc)
        imageTintList = ContextCompat.getColorStateList(requireContext(), R.color.seg_text)
        isSelected = selected
        setBackgroundResource(R.drawable.bg_tool)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        layoutParams = LinearLayout.LayoutParams(dp(36f), dp(36f)).apply { setMargins(0, dp(3f), 0, dp(3f)) }
        setOnClickListener { onClick(this) }
    }

    private fun actionButton(text: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(requireContext()).apply {
        this.text = text
        textSize = 10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setBackgroundResource(if (accent) R.drawable.bg_button_accent else R.drawable.bg_button_neutral)
        setTextColor(if (accent) Color.WHITE else resolveTextColor())
        setPadding(dp(12f), 0, dp(12f), 0)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(30f)).apply { marginStart = dp(6f) }
        setOnClickListener { onClick() }
    }

    private fun resolveTextColor(): Int {
        val tv = android.util.TypedValue()
        requireContext().theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)
        return ContextCompat.getColor(requireContext(), tv.resourceId)
    }

    private fun header(res: Int) = TextView(requireContext()).apply {
        text = AppStrings.get(res); textSize = 10f; alpha = 0.6f; typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(2f), dp(10f), 0, dp(3f))
    }

    /** Um grupo de segmentos em que só um fica marcado. */
    private fun <T : Any> segmented(group: String, items: List<Pair<T, Int>>, selected: T, fill: Boolean = false, onPick: (T) -> Unit): LinearLayout {
        val row = LinearLayout(requireContext())
        if (fill) row.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val list = segGroups.getOrPut(group) { ArrayList() }
        list.clear()
        for ((value, label) in items) {
            val c = seg(AppStrings.get(label), selected = value == selected) { onPick(value) }
            if (fill) {
                (c.layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                c.textSize = 10f
                c.setPadding(dp(2f), dp(6f), dp(2f), dp(6f)) // três segmentos numa linha estreita: sem folga nas bordas, para o texto caber
            }
            list += value to c
            row.addView(c)
        }
        return row
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> mark(group: String, value: T) {
        segGroups[group]?.forEach { (k, v) -> v.isSelected = k == value }
    }

    // ---------------------------------------------------------------- montar a tela
    private fun buildActions() {
        val a = binding.studioActions
        a.addView(actionButton(AppStrings.get(R.string.bl_skin_new), false) { applyPixels(IntArray(SkinLayout.SIZE * SkinLayout.SIZE)) })
        a.addView(actionButton(AppStrings.get(R.string.bl_skin_guide_tpl), false) { applyPixels(SkinTemplates.guide(skin.model).pixels) })
        a.addView(actionButton(AppStrings.get(R.string.bl_skin_import), false) { pickSkin.launch(arrayOf("image/png", "image/*")) })
        a.addView(actionButton(AppStrings.get(R.string.bl_skin_export), false) { saveSkin.launch("skin.png") })
        a.addView(actionButton(AppStrings.get(R.string.bl_skin_to_library), true) { saveToLibrary() })
    }

    private fun buildTools() {
        val t = binding.studioTools
        val tools = listOf(
            Triple(Tool.PENCIL, R.drawable.ic_tool_pencil, R.string.bl_skin_tool_pencil),
            Triple(Tool.ERASER, R.drawable.ic_tool_eraser, R.string.bl_skin_tool_eraser),
            Triple(Tool.FILL, R.drawable.ic_tool_fill, R.string.bl_skin_tool_fill),
            Triple(Tool.PICKER, R.drawable.ic_tool_picker, R.string.bl_skin_tool_picker),
            Triple(Tool.LINE, R.drawable.ic_tool_line, R.string.bl_skin_tool_line),
            Triple(Tool.RECT, R.drawable.ic_tool_rect, R.string.bl_skin_tool_rect)
        )
        for ((tl, icon, label) in tools) {
            val v = iconButton(icon, label, selected = tl == tool) { selectTool(tl) }
            toolViews[tl] = v
            t.addView(v)
        }
        t.addView(View(requireContext()), LinearLayout.LayoutParams(dp(24f), dp(8f)))
        t.addView(iconButton(R.drawable.ic_tool_mirror, R.string.bl_skin_mirror) { v ->
            v.isSelected = !v.isSelected
            editor.symmetry = if (v.isSelected) Symmetry.MIRROR else Symmetry.NONE
        })
        undoBtn = iconButton(R.drawable.ic_tool_undo, R.string.bl_skin_undo) { if (editor.undo()) refresh() }
        redoBtn = iconButton(R.drawable.ic_tool_redo, R.string.bl_skin_redo) { if (editor.redo()) refresh() }
        t.addView(undoBtn)
        t.addView(redoBtn)
    }

    /** Sobre a área principal: 3D/2D, Pintar/Girar e, embaixo, os atalhos de vista. */
    private fun buildOverlays() {
        val top = binding.studioOverlayTop
        val viewSwitch = segmented("view", listOf(true to R.string.bl_tex_view_3d, false to R.string.bl_tex_view_2d), is3d) { v -> is3d = v; showMode() }
        top.addView(viewSwitch)
        top.addView(View(requireContext()), LinearLayout.LayoutParams(0, 1, 1f))
        modeRow = segmented("mode", listOf(true to R.string.bl_skin_mode_paint, false to R.string.bl_skin_mode_rotate), paintMode) { v -> setPaintMode(v) }
        top.addView(modeRow)

        viewsRow = binding.studioOverlayBottom
        data class V(val label: Int, val yaw: Float, val pitch: Float, val zoom: Float, val focusY: Float?)
        val views = listOf(
            V(R.string.bl_skin_view_face, 0f, 0f, 3.2f, 28f), V(R.string.bl_skin_view_front, 0f, 0f, 1f, null),
            V(R.string.bl_skin_view_back, 180f, 0f, 1f, null), V(R.string.bl_skin_view_left, -90f, 0f, 1f, null),
            V(R.string.bl_skin_view_right, 90f, 0f, 1f, null), V(R.string.bl_skin_view_top, 0f, 89f, 1f, null)
        )
        for (v in views) viewsRow.addView(seg(AppStrings.get(v.label)) {
            if (v.focusY != null) meshView.setFocus(0f, v.focusY, 0f) else meshView.resetFocus()
            meshView.resetView(v.yaw, v.pitch, v.zoom)
        })
    }

    private fun buildPanel() {
        val p = binding.studioPanel
        val ctx = requireContext()

        // cor
        p.addView(header(R.string.bl_skin_color))
        swatch = View(ctx).apply { setOnClickListener { ColorPickerDialog.show(requireActivity(), color) { c -> useColor(c) } } }
        p.addView(swatch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36f)))
        recentRow = LinearLayout(ctx)
        p.addView(recentRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        val palette = GridLayout(ctx).apply { columnCount = 5 }
        for (c in Colors.PALETTE) palette.addView(colorSquare(c, 21f) { useColor(c) })
        p.addView(palette, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })

        // pincel
        p.addView(header(R.string.bl_skin_brush_title))
        p.addView(segmented("brush", listOf(1 to R.string.bl_skin_brush_1, 2 to R.string.bl_skin_brush_2, 3 to R.string.bl_skin_brush_3, 4 to R.string.bl_skin_brush_4), brush, fill = true) { v ->
            brush = v; mark("brush", v)
        })

        // camada e braço
        p.addView(header(R.string.bl_skin_layer))
        p.addView(segmented("target", listOf(EditTarget.ALL to R.string.bl_skin_layer_all, EditTarget.BASE to R.string.bl_skin_layer_base, EditTarget.OVERLAY to R.string.bl_skin_layer_outer), editor.target, fill = true) { v ->
            editor.target = v; mark("target", v)
        })
        p.addView(header(R.string.bl_skin_arms))
        p.addView(segmented("model", listOf(SkinModel.CLASSIC to R.string.bl_skin_classic, SkinModel.SLIM to R.string.bl_skin_slim), skin.model, fill = true) { v -> changeModel(v) })

        // exibição
        p.addView(header(R.string.bl_skin_show))
        val toggles = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        toggles.addView(seg(AppStrings.get(R.string.bl_skin_overlay), selected = true) { c ->
            showOverlay = !showOverlay
            c.isSelected = showOverlay
            scene?.items?.filter { it.part.layer == SkinLayer.OVERLAY }?.forEach { it.mesh.visible = showOverlay }
            meshView.invalidateScene()
        })
        toggles.addView(seg(AppStrings.get(R.string.bl_skin_walk)) { c -> c.isSelected = !c.isSelected; setWalking(c.isSelected) })
        toggles.addView(seg(AppStrings.get(R.string.bl_skin_guide_show)) { c -> c.isSelected = !c.isSelected; canvasView.showGuide = c.isSelected })
        p.addView(toggles)
    }

    private fun colorSquare(c: Int, size: Float, onClick: () -> Unit): View = View(requireContext()).apply {
        background = GradientDrawable().apply { setColor(c); cornerRadius = dp(6f).toFloat(); setStroke(dp(1f), 0x55888888) }
        layoutParams = GridLayout.LayoutParams().apply { width = dp(size); height = dp(size); setMargins(dp(1f), dp(1f), dp(1f), dp(1f)) }
        setOnClickListener { onClick() }
    }

    // ---------------------------------------------------------------- estado
    private fun useColor(c: Int) {
        color = c
        recent.remove(c)
        recent.addFirst(c)
        while (recent.size > 8) recent.removeLast()
        recentRow.removeAllViews()
        for (r in recent.take(5)) {
            recentRow.addView(View(requireContext()).apply {
                background = GradientDrawable().apply { setColor(r); cornerRadius = dp(6f).toFloat(); setStroke(dp(1f), 0x55888888) }
                layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { setMargins(dp(2f), 0, dp(2f), 0) }
                setOnClickListener { color = r; refresh() }
            })
        }
        refresh()
    }

    private fun selectTool(t: Tool) {
        tool = t
        toolViews.forEach { (k, v) -> v.isSelected = k == t }
    }

    private fun setPaintMode(paint: Boolean) {
        paintMode = paint
        mark("mode", paint)
        applyTouchMode()
        refreshHint()
    }

    private fun applyTouchMode() {
        // Andando, o boneco se mexe: pintar nele erraria o pixel, então só gira
        meshView.touchMode = if (paintMode && !walking) MeshView.TouchMode.PAINT else MeshView.TouchMode.ORBIT
    }

    private fun showMode() {
        binding.studio3dContainer.visibility = if (is3d) View.VISIBLE else View.GONE
        binding.studio2dContainer.visibility = if (is3d) View.GONE else View.VISIBLE
        (binding.studioOverlayBottom.parent as View).visibility = if (is3d) View.VISIBLE else View.GONE
        modeRow.visibility = if (is3d) View.VISIBLE else View.GONE
        mark("view", is3d)
        refreshHint()
    }

    private fun refreshHint() {
        binding.studioSubtitle.text = AppStrings.get(
            when {
                !is3d -> R.string.bl_skin_hint_2d
                paintMode && !walking -> R.string.bl_skin_hint_paint
                else -> R.string.bl_skin_hint_rotate
            }
        )
    }

    private fun changeModel(m: SkinModel) {
        if (m == skin.model) return
        val symmetry = editor.symmetry
        val target = editor.target
        skin = skin.copy(m)               // mesmos pixels, outro tipo de braço (o mapa dos braços muda de tamanho)
        editor = SkinEditor(skin).also { it.symmetry = symmetry; it.target = target }
        mark("model", m)
        canvasView.model = m
        rebuildScene()
        refresh()
    }

    private fun applyPixels(pixels: IntArray) {
        editor.replaceAll(pixels) // uma ação só, desfazível
        refresh()
    }

    private fun rebuildScene() {
        refreshBitmap()
        val s = PlayerScene(skin.model, bitmap)
        s.items.filter { it.part.layer == SkinLayer.OVERLAY }.forEach { it.mesh.visible = showOverlay }
        scene = s
        meshView.setScene(s.scene)
        meshView.resetFocus()
        meshView.resetView(25f, 10f)
        canvasView.model = skin.model
    }

    private fun refreshBitmap() {
        bitmap.setPixels(skin.pixels, 0, SkinLayout.SIZE, 0, 0, SkinLayout.SIZE, SkinLayout.SIZE)
    }

    /** Depois de qualquer mudança: Bitmap, boneco 3D, textura 2D e botões. */
    private fun refresh() {
        if (_binding == null) return
        refreshBitmap()
        scene?.items?.forEach { it.mesh.updateTexture(bitmap) }
        meshView.invalidateScene()
        canvasView.invalidate()
        val current = color // dentro do apply, "color" seria o do próprio GradientDrawable (e a cor sairia vazia)
        swatch.background = GradientDrawable().apply { setColor(current); cornerRadius = dp(10f).toFloat(); setStroke(dp(1f), 0x66888888) }
        undoBtn.alpha = if (editor.canUndo) 1f else 0.4f
        redoBtn.alpha = if (editor.canRedo) 1f else 0.4f
    }

    private fun setWalking(on: Boolean) {
        walking = on
        meshView.frameListener = if (on) MeshView.FrameListener { t ->
            val pose = Poses.walk(t)
            scene?.items?.forEach { it.mesh.angleX = pose[it.part.part] ?: 0f }
        } else null
        meshView.animating = on
        if (!on) { scene?.items?.forEach { it.mesh.angleX = 0f }; meshView.invalidateScene() }
        applyTouchMode()
        refreshHint()
    }

    // ---------------------------------------------------------------- pintar
    /** Do toque no boneco 3D: o raio vira o pixel da textura que ele acerta, e segue o mesmo caminho do toque 2D. */
    private fun onRay(action: Int, ray: FloatArray?) {
        if (ray == null) { if (action == MotionEvent.ACTION_UP) onPixel(action, -1, -1, from3d = true); return }
        val hit = SkinPicker.pick(
            skin, floatArrayOf(ray[0], ray[1], ray[2]), floatArrayOf(ray[3], ray[4], ray[5]),
            showBase = true, showOverlay = showOverlay, target = editor.target
        )
        if (hit == null) { if (action == MotionEvent.ACTION_UP) onPixel(action, -1, -1, from3d = true); return }
        onPixel(action, hit.x, hit.y, from3d = true)
    }

    private fun onPixel(action: Int, x: Int, y: Int, from3d: Boolean) {
        val inside = x in 0 until SkinLayout.SIZE && y in 0 until SkinLayout.SIZE
        when (tool) {
            Tool.PENCIL, Tool.ERASER -> {
                val c = if (tool == Tool.ERASER) 0 else color
                when (action) {
                    MotionEvent.ACTION_DOWN -> { editor.beginStroke(); resetStroke(); if (inside) stamp(x, y, c, from3d) }
                    MotionEvent.ACTION_MOVE -> if (inside) stamp(x, y, c, from3d)
                    MotionEvent.ACTION_UP -> { editor.endStroke(); resetStroke(); if (tool == Tool.PENCIL) rememberColor() }
                }
            }
            Tool.FILL -> if (action == MotionEvent.ACTION_DOWN && inside) { editor.fill(x, y, color); rememberColor() }
            Tool.PICKER -> if (action != MotionEvent.ACTION_UP && inside) {
                val picked = editor.pick(x, y)
                if (Colors.alpha(picked) != 0) { color = picked }
            } else if (action == MotionEvent.ACTION_UP) rememberColor()
            Tool.LINE, Tool.RECT -> {
                if (from3d) { // sem pré-visualização no 3D: vira lápis
                    if (action == MotionEvent.ACTION_DOWN) editor.beginStroke()
                    if (action != MotionEvent.ACTION_UP && inside) editor.pencil(x, y, color, brush, withinFace = true)
                    if (action == MotionEvent.ACTION_UP) editor.endStroke()
                } else when (action) {
                    MotionEvent.ACTION_DOWN -> { startX = x; startY = y; if (inside) canvasView.setPreview(if (tool == Tool.RECT) 1 else 0, x, y, x, y, color) }
                    MotionEvent.ACTION_MOVE -> if (startX >= 0) canvasView.setPreview(if (tool == Tool.RECT) 1 else 0, startX, startY, x, y, color)
                    MotionEvent.ACTION_UP -> {
                        canvasView.clearPreview()
                        if (startX >= 0 && inside) {
                            if (tool == Tool.LINE) editor.line(startX, startY, x, y, color, brush) else editor.rect(startX, startY, x, y, color, filled = true)
                        }
                        startX = -1
                    }
                }
            }
        }
        refresh()
    }

    private fun resetStroke() { lastX = -1; lastY = -1; lastRegion = null }

    /** A cor usada entra na lista de recentes (sem repetir). */
    private fun rememberColor() {
        if (recent.firstOrNull() != color) useColor(color)
    }

    /**
     * Um ponto do arrasto. No 2D liga ao ponto anterior com uma linha. No 3D também, mas só quando o ponto anterior e o novo
     * estão na MESMA face (senão a linha cruzaria partes não relacionadas da textura), e o pincel nunca sai da face.
     */
    private fun stamp(x: Int, y: Int, c: Int, from3d: Boolean) {
        if (from3d) {
            val region = SkinLayout.regionAt(x, y, skin.model)
            val prev = lastRegion
            val sameFace = region != null && prev != null && region.rect == prev.rect && region.box.part == prev.box.part && region.box.layer == prev.box.layer
            if (sameFace && lastX >= 0) editor.line(lastX, lastY, x, y, c, brush, withinFace = true)
            else editor.pencil(x, y, c, brush, withinFace = true)
            lastRegion = region
        } else {
            if (lastX >= 0) editor.line(lastX, lastY, x, y, c, brush) else editor.pencil(x, y, c, brush)
        }
        lastX = x; lastY = y
    }

    // ---------------------------------------------------------------- importar e exportar
    private fun importSkin(uri: android.net.Uri) {
        runCatching {
            val bytes = requireContext().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            // Skin HD (128x128...) vira 64x64 em vez de ser recusada
            SkinCodec.import(OfflineSkin.gamePng(bytes), AndroidSkinCodec)
        }.onSuccess { imported ->
            skin = imported
            editor = SkinEditor(skin)
            mark("model", skin.model)
            mark("target", EditTarget.ALL)
            rebuildScene()
            refresh()
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_skin_imported), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_skin_import_error), Toast.LENGTH_LONG).show()
        }
    }

    /** Guarda na biblioteca de skins do launcher: de lá a tela de Contas aplica a skin na conta (sem repetir o envio ao Mojang aqui). */
    private fun saveToLibrary() {
        val bytes = SkinCodec.export(skin, AndroidSkinCodec)
        val file = runCatching { com.matheustgp.brasillauncher.skins.SkinLibrary.import(bytes, "skin-studio") }.getOrNull()
        val msg = if (file != null) AppStrings.get(R.string.bl_skin_saved_library) else AppStrings.get(R.string.bl_skin_import_error)
        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
    }

    private fun exportSkin(uri: android.net.Uri) {
        runCatching {
            requireContext().contentResolver.openOutputStream(uri)!!.use { it.write(SkinCodec.export(skin, AndroidSkinCodec)) }
        }.onSuccess {
            Toast.makeText(requireContext(), AppStrings.get(R.string.bl_skin_exported), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- ciclo de vida
    override fun onResume() { super.onResume(); if (_binding != null) meshView.onResume() }
    override fun onPause() { if (_binding != null) meshView.onPause(); super.onPause() }
    override fun onDestroyView() { super.onDestroyView(); _binding = null }
}
