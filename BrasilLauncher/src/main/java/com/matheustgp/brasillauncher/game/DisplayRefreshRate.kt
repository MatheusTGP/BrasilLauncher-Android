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

package com.matheustgp.brasillauncher.game

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.Logging
import java.lang.ref.WeakReference

/**
 * Taxa de atualização da tela durante o jogo.
 *
 * O voto por superfície (Surface.setFrameRate com CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS) é ignorado em muitos aparelhos
 * (troca de 60 para 90/120 Hz que não é "sem emenda"), e o jogo ficava preso em 60 FPS com vsync. Como no
 * ZalithLauncher2 (VMActivity.applyMaxRefreshRatePolicy), o pedido vai pela janela (preferredDisplayModeId), que é
 * um pedido firme, e um DisplayListener refaz o pedido quando o sistema baixa a taxa no meio do jogo (taxa
 * inteligente/economia de bateria da ROM).
 *
 * Alvo: a escolha do usuário em Configurações (windowFrameRate), senão o limite do modo economia, senão a maior taxa
 * da tela. Só considera modos com a mesma resolução do atual (nunca troca a resolução do painel).
 */
object DisplayRefreshRate {
    private const val TAG = "DisplayRefreshRate"
    private const val COOLDOWN_MS = 1000L

    private var activityRef: WeakReference<Activity>? = null
    private var requestedHz = 0f
    private var lastRequestAt = 0L

    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            // Algumas ROMs mandam esse aviso várias vezes seguidas
            if (SystemClock.uptimeMillis() - lastRequestAt < COOLDOWN_MS) return
            val activity = activityRef?.get() ?: return
            val display = displayOf(activity) ?: return
            if (display.displayId != displayId || requestedHz <= 0f) return
            if (display.mode.refreshRate >= requestedHz - 0.1f) return
            apply(activity)
        }
    }

    /** Aplica o pedido e passa a vigiar a tela. Chamar na thread principal. */
    @JvmStatic
    fun attach(activity: Activity) {
        val previous = activityRef?.get()
        if (previous !== activity) {
            detach()
            activityRef = WeakReference(activity)
            try {
                activity.getSystemService(DisplayManager::class.java)
                    ?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            } catch (e: Throwable) {
                Logging.w(TAG, "Could not register the display listener: $e")
            }
        }
        apply(activity)
    }

    /** Para de vigiar a tela e tira o pedido da janela. */
    @JvmStatic
    fun detach() {
        val activity = activityRef?.get()
        activityRef = null
        requestedHz = 0f
        if (activity == null) return
        try {
            activity.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(listener)
        } catch (_: Throwable) { }
        setPreferredMode(activity, 0)
    }

    private fun apply(activity: Activity) {
        lastRequestAt = SystemClock.uptimeMillis()
        val display = displayOf(activity) ?: return
        val mode = try { pickMode(display, targetHz()) } catch (e: Throwable) {
            Logging.w(TAG, "Could not choose a display mode: $e"); null
        } ?: return
        requestedHz = mode.refreshRate
        setPreferredMode(activity, mode.modeId)
        Logging.i(TAG, "Requested display mode ${mode.modeId} (${mode.refreshRate} Hz, now ${display.mode.refreshRate} Hz)")
    }

    /** Hz desejado; 0 = o máximo da tela. */
    private fun targetHz(): Float {
        val chosen = AllSettings.windowFrameRate.getValue().toFloatOrNull() ?: 0f
        if (chosen >= 20f) return chosen
        if (PowerSaver.enabled()) return PowerSaver.fpsLimit().toFloat()
        return 0f
    }

    private fun pickMode(display: Display, target: Float): Display.Mode {
        val current = display.mode
        val sameSize = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }.ifEmpty { listOf(current) }
        if (target <= 0f) return sameSize.maxByOrNull { it.refreshRate } ?: current
        // Menor taxa que ainda alcança o alvo; se nenhuma alcança, a maior que existir
        return sameSize.filter { it.refreshRate >= target - 0.5f }.minByOrNull { it.refreshRate }
            ?: sameSize.maxByOrNull { it.refreshRate } ?: current
    }

    private fun setPreferredMode(activity: Activity, modeId: Int) {
        try {
            val window = activity.window ?: return
            val attributes = window.attributes
            if (attributes.preferredDisplayModeId == modeId) return
            attributes.preferredDisplayModeId = modeId
            window.attributes = attributes
        } catch (e: Throwable) {
            Logging.w(TAG, "Could not set the preferred display mode: $e")
        }
    }

    @Suppress("DEPRECATION")
    private fun displayOf(activity: Activity): Display? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display
        else activity.windowManager.defaultDisplay
    } catch (_: Throwable) {
        null
    }
}
