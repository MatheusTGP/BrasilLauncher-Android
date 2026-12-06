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
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Jogador da sala (o próprio, o anfitrião ou os convidados). */
class LanPlayer(val name: String, val kind: Kind) {
    enum class Kind { HOST, LOCAL, GUEST }
}

/**
 * Estado da sala online (Terracotta). [index] só cresce: um estado com índice maior é um estado novo.
 * Os nomes dos estados vêm do Terracotta ("waiting", "host-scanning", "host-ok"...).
 */
sealed class LanState(val index: Int) {
    class Waiting(index: Int) : LanState(index)
    class HostScanning(index: Int) : LanState(index)
    class HostStarting(index: Int) : LanState(index)
    class HostOk(index: Int, val code: String, val players: List<LanPlayer>) : LanState(index)
    class GuestConnecting(index: Int) : LanState(index)
    class GuestStarting(index: Int, val difficulty: String) : LanState(index)
    class GuestOk(index: Int, val address: String, val players: List<LanPlayer>) : LanState(index)
    class Failure(index: Int, val type: Int) : LanState(index)

    /** Texto curto usado na notificação da VPN. */
    fun label(): String = when (this) {
        is Waiting -> AppStrings.get(R.string.bl_aguardando)
        is HostScanning -> AppStrings.get(R.string.bl_procurando_o_seu_mundo_lan_2)
        is HostStarting -> AppStrings.get(R.string.bl_criando_a_sala_2)
        is HostOk -> AppStrings.get(R.string.bl_sala_aberta)
        is GuestConnecting, is GuestStarting -> AppStrings.get(R.string.bl_conectando_a_sala_2)
        is GuestOk -> AppStrings.get(R.string.bl_conectado)
        is Failure -> AppStrings.get(R.string.bl_erro_na_conexao)
    }

    companion object {
        /** Mensagens dos erros do Terracotta, na ordem em que ele os numera. */
        val FAILURE_MESSAGES = listOf(
            AppStrings.get(R.string.bl_nao_foi_possivel_alcancar_o_anfitriao),
            AppStrings.get(R.string.bl_o_anfitriao_recusou_a_conexao_a),
            AppStrings.get(R.string.bl_a_conexao_direta_falhou_no_seu),
            AppStrings.get(R.string.bl_a_conexao_direta_falhou_no_aparelho),
            AppStrings.get(R.string.bl_o_mundo_do_anfitriao_recusou_a),
            AppStrings.get(R.string.bl_o_anfitriao_respondeu_algo_inesperado)
        )

        /** Lê o JSON do Terracotta; devolve `null` se o texto não for um estado conhecido. */
        fun parse(json: String): LanState? = runCatching {
            val obj = JsonParser.parseString(json).asJsonObject
            val index = obj.get("index")?.asInt ?: 0
            when (obj.get("state")?.asString) {
                "waiting" -> Waiting(index)
                "host-scanning" -> HostScanning(index)
                "host-starting" -> HostStarting(index)
                "host-ok" -> HostOk(index, obj.get("room")?.asString.orEmpty(), players(obj))
                "guest-connecting" -> GuestConnecting(index)
                "guest-starting" -> GuestStarting(index, obj.get("difficulty")?.asString.orEmpty())
                "guest-ok" -> GuestOk(index, obj.get("url")?.asString.orEmpty(), players(obj))
                "exception" -> Failure(index, obj.get("type")?.asInt ?: -1)
                else -> null
            }
        }.getOrNull()

        private fun players(obj: JsonObject): List<LanPlayer> =
            obj.get("profiles")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { element ->
                val p = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val kind = when (p.get("kind")?.asString) {
                    "HOST" -> LanPlayer.Kind.HOST
                    "GUEST" -> LanPlayer.Kind.GUEST
                    else -> LanPlayer.Kind.LOCAL
                }
                LanPlayer(p.get("name")?.takeIf { !it.isJsonNull }?.asString ?: AppStrings.get(R.string.bl_jogador), kind)
            }.orEmpty()
    }
}
