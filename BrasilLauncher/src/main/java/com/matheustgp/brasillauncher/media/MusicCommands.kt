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

package com.matheustgp.brasillauncher.media

import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.session.SessionCommand

/** Comandos próprios do player (botões aleatório/repetir da notificação e das telas). */
object MusicCommands {
    const val ACTION_SHUFFLE = "com.matheustgp.brasillauncher.media.SHUFFLE"
    const val ACTION_REPEAT = "com.matheustgp.brasillauncher.media.REPEAT"

    val SHUFFLE = SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY)
    val REPEAT = SessionCommand(ACTION_REPEAT, Bundle.EMPTY)

    /** Repetir: tudo -> só esta -> desligado -> tudo. */
    fun nextRepeatMode(mode: Int): Int = when (mode) {
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
        else -> Player.REPEAT_MODE_ALL
    }
}
