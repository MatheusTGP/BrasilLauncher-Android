/*
 * MeshViewer - 3D mesh viewer for Android (OpenGL ES 3)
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

package com.matheustgp.meshviewer

import android.content.Context
import android.graphics.Color
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mostra um [MeshScene] em 3D: gira com um dedo, dá zoom com dois (pinça) e, no modo [TouchMode.PAINT], entrega cada toque
 * como um raio no espaço do modelo (para pintar direto no objeto). Texturas sem suavização (pixel continua quadradinho).
 *
 * Chame [onResume] e [onPause] com o ciclo de vida da tela (como em qualquer GLSurfaceView) e NÃO recicle os Bitmaps das
 * malhas enquanto elas estiverem na cena.
 */
class MeshView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : GLSurfaceView(context, attrs) {

    enum class TouchMode {
        /** Um dedo gira o objeto. */
        ORBIT,
        /** Um dedo vira um raio para o [PaintListener]; dois dedos giram e dão zoom. */
        PAINT
    }

    /** [action] é MotionEvent.ACTION_DOWN, ACTION_MOVE ou ACTION_UP; [ray] = ox,oy,oz,dx,dy,dz no espaço do modelo, ou null se o dedo saiu da tela de renderização. */
    fun interface PaintListener { fun onPaint(action: Int, ray: FloatArray?) }

    /** Chamado a cada quadro (na thread do OpenGL) enquanto [animating] for true; [seconds] = tempo desde que começou. */
    fun interface FrameListener { fun onFrame(seconds: Float) }

    var touchMode: TouchMode = TouchMode.ORBIT

    /** Um dedo só gira para os lados (esquerda e direita); a inclinação para cima e para baixo fica onde está. */
    var lockPitch: Boolean = false
    var paintListener: PaintListener? = null
    var frameListener: FrameListener? = null

    /** Gira o objeto sozinho (e desenha continuamente). */
    var autoRotate: Boolean = false
        set(value) { field = value; updateRenderMode() }

    /** Liga o [frameListener] a cada quadro (animação de membros) e desenha continuamente. */
    var animating: Boolean = false
        set(value) { field = value; updateRenderMode() }

    var yaw: Float
        get() = renderer.yaw
        set(value) { renderer.yaw = value; requestRender() }

    var pitch: Float
        get() = renderer.pitch
        set(value) { renderer.pitch = value.coerceIn(-89f, 89f); requestRender() }

    var zoom: Float
        get() = renderer.zoom
        set(value) { renderer.zoom = value.coerceIn(0.3f, 8f); requestRender() }

    /** Ponto para onde a câmera olha (e em torno do qual o objeto gira), no espaço do modelo; null = o centro do objeto. */
    fun setFocus(x: Float, y: Float, z: Float) { renderer.focus = floatArrayOf(x, y, z); requestRender() }

    fun resetFocus() { renderer.focus = null; requestRender() }

    /** Cor de fundo (ARGB). */
    var clearColor: Int
        get() = renderer.clearColor
        set(value) { renderer.clearColor = value; requestRender() }

    private val renderer = Renderer()
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoom *= d.scaleFactor; return true }
    })
    private var lastX = 0f
    private var lastY = 0f
    private var painting = false

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setScene(scene: MeshScene?) {
        renderer.scene = scene
        requestRender()
    }

    /** Muda a vista inicial (graus) e o zoom. */
    fun resetView(yaw: Float, pitch: Float, zoom: Float = 1f) {
        renderer.yaw = yaw; renderer.pitch = pitch.coerceIn(-89f, 89f); renderer.zoom = zoom
        requestRender()
    }

    /** Pede um novo quadro (use depois de mudar [GlMesh.angleX], [GlMesh.visible] ou a textura). */
    fun invalidateScene() = requestRender()

    /**
     * O raio que passa pelo ponto ([x],[y]) da tela, no espaço do modelo: ox,oy,oz,dx,dy,dz (direção unitária); null se
     * não há cena ou a vista ainda não foi medida. Sem a animação dos membros (o raio é para pintar o modelo parado).
     */
    fun pickRay(x: Float, y: Float): FloatArray? = renderer.pickRay(x, y)

    private fun updateRenderMode() {
        renderMode = if (autoRotate || animating) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
    }

    // ---------------------------------------------------------------- toque
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y
                if (touchMode == TouchMode.PAINT) { painting = true; dispatchPaint(MotionEvent.ACTION_DOWN, e.x, e.y) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (painting) { dispatchPaint(MotionEvent.ACTION_UP, lastX, lastY); painting = false } // o segundo dedo encerra a pincelada
                lastX = centroidX(e); lastY = centroidY(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1 && painting) {
                    dispatchPaint(MotionEvent.ACTION_MOVE, e.x, e.y)
                    lastX = e.x; lastY = e.y
                } else {
                    // girar: um dedo no modo ORBIT, ou o centro dos dedos quando há dois (a pinça dá o zoom)
                    val cx = centroidX(e); val cy = centroidY(e)
                    orbit(cx - lastX, cy - lastY)
                    lastX = cx; lastY = cy
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // recalcula a referência com os dedos que sobraram (senão o objeto "pula")
                val skip = e.actionIndex
                var sx = 0f; var sy = 0f; var n = 0
                for (i in 0 until e.pointerCount) if (i != skip) { sx += e.getX(i); sy += e.getY(i); n++ }
                if (n > 0) { lastX = sx / n; lastY = sy / n }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (painting) dispatchPaint(MotionEvent.ACTION_UP, e.x, e.y)
                painting = false
            }
        }
        return true
    }

    private fun centroidX(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount }
    private fun centroidY(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount }

    private fun orbit(dx: Float, dy: Float) {
        renderer.yaw += dx * 0.5f
        if (!lockPitch) renderer.pitch = (renderer.pitch + dy * 0.5f).coerceIn(-89f, 89f)
        requestRender()
    }

    private fun dispatchPaint(action: Int, x: Float, y: Float) {
        paintListener?.onPaint(action, pickRay(x, y))
    }

    // ---------------------------------------------------------------- desenho
    private class Gpu(val vbo: Int, val ebo: Int, val indexCount: Int) {
        var texture = 0
        var textureVersion = -1
    }

    private inner class Renderer : GLSurfaceView.Renderer {
        @Volatile var scene: MeshScene? = null
        @Volatile var yaw = 30f
        @Volatile var pitch = 20f
        @Volatile var zoom = 1f
        @Volatile var focus: FloatArray? = null
        @Volatile var clearColor: Int = Color.TRANSPARENT
        @Volatile private var width = 1
        @Volatile private var height = 1

        private var program = 0
        private var whiteTexture = 0
        private val gpu = HashMap<GlMesh, Gpu>()
        private var startNanos = 0L
        private var lastNanos = 0L

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val global = FloatArray(16)

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            gpu.clear() // o contexto anterior (se havia) morreu com tudo o que tinha dentro
            program = buildProgram()
            whiteTexture = newTexture().also {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, it)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE,
                    ByteBuffer.wrap(byteArrayOf(-1, -1, -1, -1)))
            }
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            startNanos = System.nanoTime(); lastNanos = startNanos
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            width = max(1, w); height = max(1, h)
            GLES30.glViewport(0, 0, w, h)
        }

        /** Monta projeção, câmera e a matriz global (girar + centrar). @return false se não há cena */
        private fun buildMatrices(): Boolean {
            val s = scene ?: return false
            val b = s.bounds
            val f = focus
            val cx = f?.get(0) ?: ((b[0] + b[3]) / 2f); val cy = f?.get(1) ?: ((b[1] + b[4]) / 2f); val cz = f?.get(2) ?: ((b[2] + b[5]) / 2f)
            val dx = b[3] - b[0]; val dy = b[4] - b[1]; val dz = b[5] - b[2]
            val radius = max(0.001f, sqrt(dx * dx + dy * dy + dz * dz) / 2f)
            val fov = 40f
            val dist = radius / sin(Math.toRadians(fov / 2.0)).toFloat() * 1.05f / zoom
            Matrix.perspectiveM(proj, 0, fov, width.toFloat() / height, max(0.01f, dist - radius * 2f), dist + radius * 2f)
            Matrix.setLookAtM(view, 0, 0f, 0f, dist, 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.setIdentityM(global, 0)
            Matrix.rotateM(global, 0, pitch, 1f, 0f, 0f)
            Matrix.rotateM(global, 0, yaw, 0f, 1f, 0f)
            Matrix.translateM(global, 0, -cx, -cy, -cz)
            return true
        }

        fun pickRay(sx: Float, sy: Float): FloatArray? {
            if (!buildMatrices()) return null
            val vp = FloatArray(16); val mvp = FloatArray(16); val inv = FloatArray(16)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            Matrix.multiplyMM(mvp, 0, vp, 0, global, 0)
            if (!Matrix.invertM(inv, 0, mvp, 0)) return null
            val nx = 2f * sx / width - 1f
            val ny = 1f - 2f * sy / height
            val near = FloatArray(4); val far = FloatArray(4)
            Matrix.multiplyMV(near, 0, inv, 0, floatArrayOf(nx, ny, -1f, 1f), 0)
            Matrix.multiplyMV(far, 0, inv, 0, floatArrayOf(nx, ny, 1f, 1f), 0)
            for (i in 0..2) { near[i] /= near[3]; far[i] /= far[3] }
            val d = floatArrayOf(far[0] - near[0], far[1] - near[1], far[2] - near[2])
            val len = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
            if (len < 1e-9f) return null
            return floatArrayOf(near[0], near[1], near[2], d[0] / len, d[1] / len, d[2] / len)
        }

        override fun onDrawFrame(gl: GL10?) {
            val now = System.nanoTime()
            val dt = (now - lastNanos) / 1e9f
            lastNanos = now
            if (autoRotate) yaw += dt * 30f
            if (animating) frameListener?.onFrame((now - startNanos) / 1e9f)

            val c = clearColor
            GLES30.glClearColor(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, Color.alpha(c) / 255f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            val s = scene ?: return
            if (!buildMatrices()) return

            GLES30.glUseProgram(program)
            val uMvp = GLES30.glGetUniformLocation(program, "uMvp")
            val uNormal = GLES30.glGetUniformLocation(program, "uNormal")
            val uShade = GLES30.glGetUniformLocation(program, "uShade")
            val uTint = GLES30.glGetUniformLocation(program, "uTint")
            val uTex = GLES30.glGetUniformLocation(program, "uTex")
            val uBackdrop = GLES30.glGetUniformLocation(program, "uBackdrop")
            GLES30.glUniform1i(uTex, 0)

            val model = FloatArray(16); val mv = FloatArray(16); val mvp = FloatArray(16); val part = FloatArray(16)
            val vp = FloatArray(16)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            for (mesh in s.meshes) {
                if (!mesh.visible || mesh.indices.isEmpty()) continue
                val g = gpu.getOrPut(mesh) { upload(mesh) }
                bindTexture(mesh, g)

                Matrix.setIdentityM(part, 0)
                val pivot = mesh.pivot
                if (pivot != null && mesh.angleX != 0f) {
                    Matrix.translateM(part, 0, pivot[0], pivot[1], pivot[2])
                    Matrix.rotateM(part, 0, mesh.angleX, 1f, 0f, 0f)
                    Matrix.translateM(part, 0, -pivot[0], -pivot[1], -pivot[2])
                }
                Matrix.multiplyMM(model, 0, global, 0, part, 0)
                Matrix.multiplyMM(mv, 0, view, 0, model, 0)
                Matrix.multiplyMM(mvp, 0, proj, 0, mv, 0)
                GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
                // matriz de normais: o 3x3 de cima de (view * model), em ordem de coluna (sem escala não uniforme)
                GLES30.glUniformMatrix3fv(uNormal, 1, false, floatArrayOf(mv[0], mv[1], mv[2], mv[4], mv[5], mv[6], mv[8], mv[9], mv[10]), 0)
                GLES30.glUniform1f(uShade, if (mesh.shade) 1f else 0f)
                val bd = mesh.backdrop
                GLES30.glUniform4f(uBackdrop, Color.red(bd) / 255f, Color.green(bd) / 255f, Color.blue(bd) / 255f, Color.alpha(bd) / 255f)
                val t = mesh.tint
                GLES30.glUniform4f(uTint, Color.red(t) / 255f, Color.green(t) / 255f, Color.blue(t) / 255f, Color.alpha(t) / 255f)

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, g.ebo)
                GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE, 0)
                GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, STRIDE, 12)
                GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, STRIDE, 24)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, g.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        }

        private fun upload(mesh: GlMesh): Gpu {
            val n = mesh.positions.size / 3
            val data = ByteBuffer.allocateDirect(n * STRIDE).order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (i in 0 until n) {
                data.put(mesh.positions, i * 3, 3); data.put(mesh.normals, i * 3, 3); data.put(mesh.uvs, i * 2, 2)
            }
            data.position(0)
            val idx = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
            idx.put(mesh.indices).position(0)
            val ids = IntArray(2)
            GLES30.glGenBuffers(2, ids, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * STRIDE, data, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, idx, GLES30.GL_STATIC_DRAW)
            return Gpu(ids[0], ids[1], mesh.indices.size)
        }

        private fun bindTexture(mesh: GlMesh, g: Gpu) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            val bmp = mesh.texture
            if (bmp == null || bmp.isRecycled) { GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, whiteTexture); return }
            if (g.texture == 0) g.texture = newTexture()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.texture)
            if (g.textureVersion != mesh.textureVersion) {
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                g.textureVersion = mesh.textureVersion
            }
        }

        private fun newTexture(): Int {
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
            // Sem suavização: um pixel de textura de Minecraft tem de continuar um quadradinho nítido
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id[0]
        }

        private fun buildProgram(): Int {
            fun compile(type: Int, src: String): Int {
                val s = GLES30.glCreateShader(type)
                GLES30.glShaderSource(s, src)
                GLES30.glCompileShader(s)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { "shader não compilou: " + GLES30.glGetShaderInfoLog(s) }
                return s
            }
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, VERTEX))
            GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, FRAGMENT))
            GLES30.glLinkProgram(p)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "programa não ligou: " + GLES30.glGetProgramInfoLog(p) }
            return p
        }
    }

    private companion object {
        const val STRIDE = 8 * 4 // posição(3) + normal(3) + uv(2), em bytes

        const val VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNrm;
layout(location = 2) in vec2 aUv;
uniform mat4 uMvp;
uniform mat3 uNormal;
uniform float uShade;
out vec2 vUv;
out float vLight;
void main() {
    vUv = aUv;
    // luz fixa em relação à câmera: o objeto gira e a luz fica no lugar (de cima, um pouco da frente e da direita)
    vec3 n = normalize(uNormal * aNrm);
    float l = max(dot(n, normalize(vec3(0.3, 0.9, 0.6))), 0.0);
    vLight = mix(1.0, 0.45 + 0.55 * l, uShade);
    gl_Position = uMvp * vec4(aPos, 1.0);
}"""

        const val FRAGMENT = """#version 300 es
precision mediump float;
in vec2 vUv;
in float vLight;
uniform sampler2D uTex;
uniform vec4 uTint;
uniform vec4 uBackdrop;
out vec4 outColor;
void main() {
    vec4 c = texture(uTex, vUv);
    if (uBackdrop.a > 0.0) {
        c = vec4(mix(uBackdrop.rgb, c.rgb, c.a), 1.0); // pixel transparente mostra o pano de fundo
    } else if (c.a < 0.05) {
        discard; // recorte: folhas, vidro, bordas de itens
    }
    outColor = vec4(c.rgb * uTint.rgb * vLight, c.a * uTint.a);
}"""
    }
}
