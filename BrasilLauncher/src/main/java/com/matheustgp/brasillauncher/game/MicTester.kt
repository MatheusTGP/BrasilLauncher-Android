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

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/**
 * Teste do microfone: grava alguns segundos mostrando o nível em tempo real e toca a gravação de volta.
 * Precisa da permissão RECORD_AUDIO já concedida. Os retornos chegam na thread principal.
 */
class MicTester(
    private val onLevel: (Int) -> Unit,
    private val onPhase: (Phase) -> Unit
) {
    sealed class Phase {
        object Recording : Phase()
        object Playing : Phase()
        object Done : Phase()
        class Error(val message: String) : Phase()
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var thread: Thread? = null
    @Volatile private var cancelled = false

    val running get() = thread?.isAlive == true

    fun start() {
        if (running) return
        cancelled = false
        thread = Thread({ run() }, "MicTester").also { it.start() }
    }

    fun cancel() {
        cancelled = true
    }

    private fun post(phase: Phase) = main.post { onPhase(phase) }

    @SuppressLint("MissingPermission")
    private fun run() {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            post(Phase.Error(AppStrings.get(R.string.bl_este_aparelho_nao_tem_um_microfone)))
            return
        }
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, minBuffer * 2)
        } catch (e: SecurityException) {
            post(Phase.Error(AppStrings.get(R.string.bl_sem_permissao_para_usar_o_microfone)))
            return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            post(Phase.Error(AppStrings.get(R.string.bl_nao_foi_possivel_abrir_o_microfone)))
            return
        }

        val samples = ShortArray(SAMPLE_RATE * SECONDS)
        var count = 0
        try {
            post(Phase.Recording)
            record.startRecording()
            val chunk = ShortArray(minBuffer / 2)
            while (!cancelled && count < samples.size) {
                val read = record.read(chunk, 0, minOf(chunk.size, samples.size - count))
                if (read <= 0) break
                System.arraycopy(chunk, 0, samples, count, read)
                count += read
                var sum = 0.0
                for (i in 0 until read) sum += chunk[i].toDouble() * chunk[i]
                val rms = sqrt(sum / read) / Short.MAX_VALUE
                val level = (rms * 400).toInt().coerceIn(0, 100)
                main.post { onLevel(level) }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
        main.post { onLevel(0) }
        if (cancelled || count == 0) {
            post(Phase.Done)
            return
        }

        post(Phase.Playing)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(count * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(samples, 0, count)
            track.play()
            val durationMs = count * 1000L / SAMPLE_RATE
            val end = System.currentTimeMillis() + durationMs + 200
            while (!cancelled && System.currentTimeMillis() < end) Thread.sleep(50)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
        post(Phase.Done)
    }

    private companion object {
        const val SAMPLE_RATE = 44100
        const val SECONDS = 4
    }
}
