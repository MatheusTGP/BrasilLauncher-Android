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
import com.matheustgp.brasillauncher.R
import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.DatagramPacket
import java.net.SocketTimeoutException

/** Um mundo aberto para LAN encontrado na rede local. */
class LanWorld(val motd: String, val host: String, val port: Int) {
    val address get() = "$host:$port"
}

/** Um endereço IPv4 deste aparelho na rede local. */
class LanAddress(val label: String, val ip: String)

/**
 * LAN de perto (mesma rede Wi-Fi ou ponto de acesso). O Minecraft já anuncia e encontra mundos sozinho por
 * multicast (UDP, grupo 224.0.2.60, porta 4445); o Android só entrega esses pacotes ao app se ele segurar um
 * "multicast lock". Aqui ficam o lock, a lista de endereços do aparelho e um buscador de mundos.
 */
object LanNearby {
    private const val GROUP = "224.0.2.60"
    private const val PORT = 4445

    private var lock: WifiManager.MulticastLock? = null

    /** Liga a recepção de multicast enquanto o jogo roda. */
    @Synchronized
    fun enableMulticast(context: Context) {
        if (lock?.isHeld == true) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        lock = runCatching {
            wifi.createMulticastLock("BrasilLauncher-LAN").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    @Synchronized
    fun disableMulticast() {
        runCatching { lock?.takeIf { it.isHeld }?.release() }
        lock = null
    }

    @Synchronized
    fun isMulticastOn() = lock?.isHeld == true

    /** Endereços IPv4 do aparelho nas redes locais (Wi-Fi, ponto de acesso, VPN da sala online). */
    fun addresses(): List<LanAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { net ->
                net.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .filter { !it.isLinkLocalAddress }
                    .map { LanAddress(labelFor(net.name), it.hostAddress.orEmpty()) }
            }
            .filter { it.ip.isNotEmpty() && !it.label.isEmpty() }
    }.getOrDefault(emptyList())

    /** Nome amigável da interface; vazio = não é rede local (dados móveis). */
    private fun labelFor(name: String): String = when {
        name.startsWith("wlan") -> "Wi-Fi"
        name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> AppStrings.get(R.string.bl_ponto_de_acesso)
        name.startsWith("tun") -> "VPN"
        name.startsWith("eth") || name.startsWith("usb") || name.startsWith("rndis") -> AppStrings.get(R.string.bl_cabo_usb)
        name.startsWith("p2p") -> "Wi-Fi Direct"
        else -> ""
    }

    /**
     * Escuta anúncios de mundos LAN por [timeoutMs] milissegundos. Bloqueante: rode fora da thread principal.
     * [onFound] é chamado uma vez para cada mundo novo.
     */
    fun scan(timeoutMs: Long, onFound: (LanWorld) -> Unit) {
        val seen = HashSet<String>()
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            MulticastSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(PORT))
                socket.soTimeout = 500
                val group = InetAddress.getByName(GROUP)
                // Entra no grupo em cada interface de rede (o padrão só usa uma)
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && it.supportsMulticast() && !it.isLoopback }
                    .forEach { runCatching { socket.joinGroup(InetSocketAddress(group, PORT), it) } }

                val buffer = ByteArray(1024)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val world = parse(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address.hostAddress.orEmpty())
                        ?: continue
                    if (seen.add(world.address)) onFound(world)
                }
            }
        } catch (_: Exception) {
            // Sem rede ou porta ocupada: a busca simplesmente não acha nada
        }
    }

    /** Anúncio do Minecraft: `[MOTD]nome[/MOTD][AD]porta[/AD]`. */
    internal fun parse(text: String, host: String): LanWorld? {
        val motd = Regex("\\[MOTD](.*?)\\[/MOTD]", RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(1) ?: return null
        val port = Regex("\\[AD](\\d{1,5})\\[/AD]").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return LanWorld(motd.trim().ifEmpty { AppStrings.get(R.string.bl_mundo_lan) }, host, port)
    }
}
