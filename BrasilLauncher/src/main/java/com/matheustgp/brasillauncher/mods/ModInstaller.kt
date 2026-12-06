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

package com.matheustgp.brasillauncher.mods

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Baixa um arquivo de mod/textura/shader para a pasta certa da instância. Bloqueante: rode fora da thread principal. */
object ModInstaller {
    /** Pasta de destino do tipo `kind` na instância `version` (respeita o isolamento de versão). */
    fun targetDir(version: Version, kind: ModKind): File = File(version.getGameDir(), kind.folder)

    /**
     * @param onProgress recebe de 0 a 100, ou -1 quando o tamanho é desconhecido
     * @return o arquivo salvo
     */
    /** Baixa [file] para o caminho exato [target] (usado por modpacks, que não vão para uma pasta de mods). */
    @Throws(ModApiException::class)
    fun download(file: ModFile, target: File, onProgress: (Int) -> Unit) {
        val request = Request.Builder().url(file.downloadUrl)
            .header("User-Agent", "MatheusTGP/BrasilLauncher (Android)").build()
        try {
            modDownloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw ModApiException(AppStrings.get(R.string.bl_download_falhou_http, response.code))
                val body = response.body ?: throw ModApiException(AppStrings.get(R.string.bl_download_vazio))
                val total = body.contentLength().takeIf { it > 0 } ?: file.size
                var done = 0L
                var last = -2
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            val percent = if (total > 0) (done * 100 / total).toInt() else -1
                            if (percent != last) { last = percent; onProgress(percent) }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            target.delete()
            throw ModApiException(AppStrings.get(R.string.bl_falha_de_rede, e.message), e)
        }
    }

    @Throws(ModApiException::class)
    fun install(version: Version, kind: ModKind, file: ModFile, onProgress: (Int) -> Unit): File {
        // O nome vem de um servidor externo: nunca deixa sair da pasta de destino
        val safeName = File(file.fileName).name.ifBlank { "${file.id}.jar" }
        val dir = targetDir(version, kind).also { it.mkdirs() }
        val target = File(dir, safeName)
        val partial = File(dir, "$safeName.part")

        val request = Request.Builder().url(file.downloadUrl)
            .header("User-Agent", "MatheusTGP/BrasilLauncher (Android)").build()
        try {
            modDownloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw ModApiException(AppStrings.get(R.string.bl_download_falhou_http, response.code))
                val body = response.body ?: throw ModApiException(AppStrings.get(R.string.bl_download_vazio))
                val total = body.contentLength().takeIf { it > 0 } ?: file.size
                var done = 0L
                var lastPercent = -2
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            val percent = if (total > 0) (done * 100 / total).toInt() else -1
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) throw ModApiException(AppStrings.get(R.string.bl_nao_foi_possivel_salvar_2, target.name))
            return target
        } catch (e: IOException) {
            throw ModApiException(AppStrings.get(R.string.bl_falha_de_rede, e.message), e)
        } finally {
            if (partial.exists()) partial.delete()
        }
    }
}
