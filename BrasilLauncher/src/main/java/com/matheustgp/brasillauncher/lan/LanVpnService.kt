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

package com.matheustgp.brasillauncher.lan

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.matheustgp.brasillauncher.R
import java.io.IOException

/**
 * VPN local da sala online: o Terracotta (EasyTier) pede uma interface de rede e este serviço a cria.
 * Roda no mesmo processo do jogo (`:game`), onde o Terracotta é iniciado.
 * Baseado no TerracottaVPNService do ZalithLauncher 2 / FCL.
 */
@SuppressLint("VpnServicePolicy")
class LanVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        when (intent?.action) {
            ACTION_STOP -> {
                cleanup()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val notification = buildNotification(intent.getStringExtra(EXTRA_TEXT).orEmpty())
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
                return START_STICKY
            }
        }

        startForeground0(buildNotification(LanManager.state.value?.label() ?: AppStrings.get(R.string.bl_conectando)))

        val builder = Builder().setSession(AppStrings.get(R.string.bl_brasillauncher_sala_online))
        // O próprio app fica fora da VPN: o jogo fala com a sala pelo endereço local que o Terracotta abre
        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
        }

        try {
            vpnInterface = TerracottaAndroidAPI.getPendingVpnServiceRequest().startVpnService(builder)
        } catch (e: RuntimeException) {
            // Pedido expirado ou rejeitado: encerra sem derrubar o jogo
            cleanup()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onRevoke() {
        // Outra VPN assumiu ou o usuário revogou: derruba a sala
        LanManager.stop(stopVpn = false)
        cleanup()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        LanManager.stop(stopVpn = false)
        cleanup()
        super.onDestroy()
    }

    private fun startForeground0(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, AppStrings.get(R.string.bl_sala_online_lan), NotificationManager.IMPORTANCE_LOW)
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(AppStrings.get(R.string.bl_sala_online_do_brasillauncher))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun cleanup() {
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        try {
            vpnInterface?.close()
        } catch (_: IOException) {
        }
        vpnInterface = null
        running = false
    }

    companion object {
        const val ACTION_START = "com.matheustgp.brasillauncher.lan.START"
        const val ACTION_STOP = "com.matheustgp.brasillauncher.lan.STOP"
        const val ACTION_UPDATE = "com.matheustgp.brasillauncher.lan.UPDATE"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL_ID = "lan_vpn"
        private const val NOTIFICATION_ID = 7421

        @Volatile
        var running = false
            private set
    }
}
