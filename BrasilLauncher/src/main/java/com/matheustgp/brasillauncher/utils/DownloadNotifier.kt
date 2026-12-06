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

package com.matheustgp.brasillauncher.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.R

/** Notificação do sistema avisando que um download terminou (só quando o usuário permitiu as notificações). */
object DownloadNotifier {
    private const val CHANNEL_ID = "brasil_downloads"

    /** As notificações estão liberadas para o app? (Antes do Android 13 é só a chave geral do app.) */
    fun areEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Avisa que a versão [versionId] foi baixada. Não faz nada sem permissão. */
    fun versionDownloaded(context: Context, versionId: String) {
        val app = context.applicationContext
        if (!areEnabled(app)) return
        runCatching {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, AppStrings.get(R.string.bl_downloads_2), NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = AppStrings.get(R.string.bl_avisa_quando_uma_versao_do_minecraft)
                    }
                )
            }
            val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                android.app.PendingIntent.getActivity(app, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE)
            }
            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(AppStrings.get(R.string.bl_download_concluido))
                .setContentText(AppStrings.get(R.string.bl_minecraft_esta_pronto_para_jogar, versionId))
                .setContentIntent(launch)
                .setAutoCancel(true)
                .build()
            @Suppress("MissingPermission") // a permissão foi conferida em areEnabled
            NotificationManagerCompat.from(app).notify(versionId.hashCode(), notification)
        }
    }
}
