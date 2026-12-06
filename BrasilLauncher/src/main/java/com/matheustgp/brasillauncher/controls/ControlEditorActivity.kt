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

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.drawerlayout.widget.DrawerLayout
import com.matheustgp.brasillauncher.databinding.ActivityCustomControlsBinding
import com.matheustgp.brasillauncher.databinding.ViewControlMenuBinding
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.activity.BaseActivity
import com.matheustgp.brasillauncher.ui.gamemenu.ControlMenu
import com.matheustgp.brasillauncher.ui.gamemenu.GameMenuViewWrapper
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.EditorExitable

/**
 * Editor dos controles na tela: mover, redimensionar, criar e remover botões de um layout.
 * O menu lateral (salvar, carregar, adicionar botão...) é o [ControlMenu] do launcher.
 */
class ControlEditorActivity : BaseActivity(), EditorExitable {
    private lateinit var binding: ActivityCustomControlsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCustomControlsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val drawer: DrawerLayout = binding.customctrlDrawerlayout
        val menuContainer = binding.customctrlNavigationView
        val controlLayout = binding.customctrlControllayout

        // Botão flutuante que abre/fecha o menu do editor
        GameMenuViewWrapper(this, {
            if (drawer.isDrawerOpen(menuContainer)) drawer.closeDrawer(menuContainer) else drawer.openDrawer(menuContainer)
        }, false).setVisibility(true)

        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        drawer.setScrimColor(Color.TRANSPARENT)

        val menuBinding = ViewControlMenuBinding.inflate(layoutInflater)
        ControlMenu(this, this, menuBinding, controlLayout, true)
        menuContainer.addView(menuBinding.root)
        com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(menuBinding.root)

        controlLayout.setModifiable(true)
        runCatching { controlLayout.loadLayout(intent.getStringExtra(EXTRA_CONTROL_PATH)) }
            .onFailure { Tools.showError(this, it) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = controlLayout.askToExit(this@ControlEditorActivity)
        })
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.isCtrlPressed) {
            val history = binding.customctrlControllayout.history
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_Z -> { if (event.isShiftPressed) history?.redo() else history?.undo(); return true }
                android.view.KeyEvent.KEYCODE_Y -> { history?.redo(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun shouldIgnoreNotch() = AllSettings.ignoreNotch.getValue()

    override fun exitEditor() = finish()

    companion object {
        const val EXTRA_CONTROL_PATH = "control_path"

        /** Abre o editor com o layout do arquivo [controlPath] (ou o selecionado, se `null`). */
        fun open(context: Context, controlPath: String?) {
            context.startActivity(Intent(context, ControlEditorActivity::class.java).putExtra(EXTRA_CONTROL_PATH, controlPath))
        }
    }
}
