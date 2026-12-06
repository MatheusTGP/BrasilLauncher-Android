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

package com.matheustgp.brasillauncher.servers

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Resultado de uma medição: [latencyMs] é o tempo de ida e volta; os outros campos vêm da resposta do servidor. */
class PingResult(
    val latencyMs: Int,
    val version: String? = null,
    val playersOnline: Int? = null,
    val playersMax: Int? = null
)

/**
 * Mede o ping de um servidor, falando o protocolo de status do próprio Minecraft (sem entrar no servidor).
 * Java: lista de servidores (handshake, status e ping/pong por TCP). Bedrock: ping RakNet por UDP.
 * As funções são bloqueantes (no máximo ~4 s): rode fora da thread principal.
 */
object ServerPinger {
    private const val TIMEOUT_MS = 4000

    @Throws(IOException::class)
    fun ping(host: String, port: Int, bedrock: Boolean): PingResult =
        if (bedrock) pingBedrock(host, port) else pingJava(host, port)

    // ---- Java Edition ----

    private fun pingJava(host: String, port: Int): PingResult {
        Socket().use { socket ->
            socket.tcpNoDelay = true
            socket.soTimeout = TIMEOUT_MS
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            val out = DataOutputStream(socket.getOutputStream())
            val input = DataInputStream(socket.getInputStream())

            // Handshake (estado 1 = status) e pedido de status
            val handshake = ByteArrayOutputStream().also { b ->
                val d = DataOutputStream(b)
                writeVarInt(d, 0x00)
                writeVarInt(d, 767)
                writeString(d, host)
                d.writeShort(port)
                writeVarInt(d, 1)
            }.toByteArray()
            writeVarInt(out, handshake.size)
            out.write(handshake)
            writeVarInt(out, 1)
            writeVarInt(out, 0x00)
            out.flush()

            readVarInt(input) // tamanho do pacote
            if (readVarInt(input) != 0x00) throw IOException(AppStrings.get(R.string.bl_resposta_de_status_invalida))
            val jsonLength = readVarInt(input)
            if (jsonLength <= 0 || jsonLength > 1_000_000) throw IOException(AppStrings.get(R.string.bl_resposta_de_status_invalida))
            val jsonBytes = ByteArray(jsonLength)
            input.readFully(jsonBytes)

            // Ping/pong: o tempo entre enviar e receber é o ping
            val sentAt = System.nanoTime()
            writeVarInt(out, 9)
            writeVarInt(out, 0x01)
            out.writeLong(sentAt)
            out.flush()
            readVarInt(input)
            if (readVarInt(input) != 0x01) throw IOException(AppStrings.get(R.string.bl_resposta_de_ping_invalida))
            input.readLong()
            val latency = ((System.nanoTime() - sentAt) / 1_000_000L).toInt()

            val json = runCatching { JsonParser.parseString(String(jsonBytes, Charsets.UTF_8)).asJsonObject }.getOrNull()
            val players = json?.get("players")?.takeIf { it.isJsonObject }?.asJsonObject
            return PingResult(
                latencyMs = latency.coerceAtLeast(1),
                version = json?.get("version")?.takeIf { it.isJsonObject }?.asJsonObject?.get("name")?.asString,
                playersOnline = players?.get("online")?.asInt,
                playersMax = players?.get("max")?.asInt
            )
        }
    }

    private fun writeVarInt(out: java.io.OutputStream, value: Int) {
        var v = value
        while (v and 0x7F.inv() != 0) {
            out.write(v and 0x7F or 0x80)
            v = v ushr 7
        }
        out.write(v)
    }

    private fun writeString(out: DataOutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeVarInt(out, bytes.size)
        out.write(bytes)
    }

    private fun readVarInt(input: DataInputStream): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = input.readByte().toInt()
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            if (shift > 35) throw IOException("VarInt grande demais")
        }
    }

    // ---- Bedrock Edition ----

    private val RAKNET_MAGIC = byteArrayOf(
        0x00, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0xFE.toByte(), 0xFE.toByte(), 0xFE.toByte(), 0xFE.toByte(),
        0xFD.toByte(), 0xFD.toByte(), 0xFD.toByte(), 0xFD.toByte(), 0x12, 0x34, 0x56, 0x78
    )

    private fun pingBedrock(host: String, port: Int): PingResult {
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            val address = InetAddress.getByName(host)
            val sentAt = System.nanoTime()
            val request = ByteArrayOutputStream().also { b ->
                val d = DataOutputStream(b)
                d.writeByte(0x01) // Unconnected Ping
                d.writeLong(sentAt)
                d.write(RAKNET_MAGIC)
                d.writeLong(0x0BADC0DE)
            }.toByteArray()
            socket.send(DatagramPacket(request, request.size, address, port))

            val buffer = ByteArray(2048)
            val reply = DatagramPacket(buffer, buffer.size)
            socket.receive(reply)
            val latency = ((System.nanoTime() - sentAt) / 1_000_000L).toInt()
            if (reply.length < 35 || buffer[0] != 0x1C.toByte()) throw IOException(AppStrings.get(R.string.bl_resposta_invalida))

            // 0x1C, tempo(8), id do servidor(8), magic(16), tamanho(2), texto
            val text = String(buffer, 35, reply.length - 35, Charsets.UTF_8)
            // MCPE;motd;protocolo;versão;jogadores;máximo;...
            val parts = text.split(';')
            return PingResult(
                latencyMs = latency.coerceAtLeast(1),
                version = parts.getOrNull(3),
                playersOnline = parts.getOrNull(4)?.toIntOrNull(),
                playersMax = parts.getOrNull(5)?.toIntOrNull()
            )
        }
    }
}
