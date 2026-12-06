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

package com.matheustgp.brasillauncher.cleaner

import android.app.Activity
import android.content.Context
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File
import androidx.core.graphics.toColorInt

/** Onde estão os logs, dumps e caches que o jogo recria sozinho. Nunca inclui mundos, mods, configurações nem capturas de tela. */
object CleanTargets {
    const val LOGS = "logs"
    const val CRASHES = "crashes"
    const val MIXIN = "mixin"
    const val MOD_CACHE = "modcache"
    const val SHADERS = "shaders"
    const val APP_CACHE = "appcache"

    /** As pastas de jogo de todas as instâncias (sem repetir) e a pasta de jogo padrão. */
    private fun gameDirs(): List<File> {
        val dirs = LinkedHashMap<String, File>()
        fun add(f: File) { runCatching { dirs.putIfAbsent(f.canonicalPath, f) } }
        add(File(ProfilePathHome.getGameHome()))
        runCatching { VersionsManager.getVersions().forEach { add(it.getGameDir()) } }
        return dirs.values.toList()
    }

    fun build(): List<CleanCategory> {
        val games = gameDirs()
        fun perGame(vararg rules: String) = games.map { CleanEntry(it, rules.toList()) }
        return listOf(
            CleanCategory(
                LOGS, false,
                perGame("logs/*", "*-installer.jar.log") + CleanEntry(PathManager.DIR_FILE, listOf("gc.log*"))
            ),
            CleanCategory(
                CRASHES, false,
                perGame("crash-reports/*", "hs_err_pid*.log", "replay_pid*.log", "*.hprof", "debug/*")
            ),
            CleanCategory(MIXIN, false, perGame(".mixin.out/*")),
            CleanCategory(
                MOD_CACHE, true,
                perGame("dynamic-resource-pack-cache/*", "dynamic-data-pack-cache/*", ".fabric/processedMods/*", ".fabric/remappedJars/*")
            ),
            CleanCategory(
                SHADERS, true,
                listOf("MobileGlues").map { CleanEntry(File(PathManager.DIR_DATA, it), listOf("progcache/*", "glsl_cache*")) }
            ),
            CleanCategory(APP_CACHE, false, listOf(CleanEntry(PathManager.DIR_CACHE, listOf("*"))))
        )
    }

    fun label(id: String): String = when (id) {
        LOGS -> AppStrings.get(R.string.bl_cleaner_cat_logs)
        CRASHES -> AppStrings.get(R.string.bl_cleaner_cat_crashes)
        MIXIN -> AppStrings.get(R.string.bl_cleaner_cat_mixin)
        MOD_CACHE -> AppStrings.get(R.string.bl_cleaner_cat_modcache)
        SHADERS -> AppStrings.get(R.string.bl_cleaner_cat_shaders)
        else -> AppStrings.get(R.string.bl_cleaner_cat_appcache)
    }
}

/** Janela do otimizador: mostra quanto cada grupo ocupa, já marca os seguros e limpa tudo de uma vez. */
object CacheCleanerDialog {
    fun show(activity: Activity) {
        val categories = CleanTargets.build()
        val density = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * density).toInt()

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(8f))
        }
        val status = TextView(activity).apply {
            text = AppStrings.get(R.string.bl_cleaner_scanning)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        list.addView(status)

        val scroll = ScrollView(activity).apply { addView(list) }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.bl_cleaner_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.bl_cleaner_clean, null)
            .create()
        dialog.show()
        val clean = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        clean.isEnabled = false

        Thread {
            val sizes = CacheCleaner.scan(categories).associateBy { it.id }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@runOnUiThread
                list.removeAllViews()
                val boxes = ArrayList<Pair<CheckBox, CleanCategory>>()

                fun selectedBytes() = boxes.filter { it.first.isChecked }.sumOf { sizes[it.second.id]?.bytes ?: 0L }
                fun refreshButton() {
                    val bytes = selectedBytes()
                    clean.isEnabled = bytes > 0
                    clean.text = if (bytes > 0) AppStrings.get(R.string.bl_cleaner_free, size(activity, bytes)) else AppStrings.get(R.string.bl_cleaner_clean)
                }

                val total = sizes.values.sumOf { it.bytes }
                if (total == 0L) {
                    list.addView(TextView(activity).apply {
                        text = AppStrings.get(R.string.bl_cleaner_nothing)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    })
                    return@runOnUiThread
                }

                for (cat in categories) {
                    val info = sizes[cat.id]
                    val bytes = info?.bytes ?: 0L
                    val box = CheckBox(activity).apply {
                        text = CleanTargets.label(cat.id) + "  ·  " + size(activity, bytes)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        isEnabled = bytes > 0
                        isChecked = bytes > 0 && !cat.rebuilds // o que o jogo leva tempo para refazer fica desmarcado
                        setOnCheckedChangeListener { _, _ -> refreshButton() }
                    }
                    list.addView(box)
                    if (cat.rebuilds && bytes > 0) {
                        list.addView(TextView(activity).apply {
                            text = AppStrings.get(R.string.bl_cleaner_rebuilds)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setTextColor("#8E8AA0".toColorInt())
                            setPadding(dp(32f), 0, 0, dp(6f))
                        })
                    }
                    boxes += box to cat
                }
                list.addView(TextView(activity).apply {
                    text = AppStrings.get(R.string.bl_cleaner_safe)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    gravity = Gravity.START
                    setTextColor("#8E8AA0".toColorInt())
                    setPadding(0, dp(12f), 0, 0)
                })
                refreshButton()

                clean.setOnClickListener {
                    val chosen = boxes.filter { it.first.isChecked }.map { it.second }
                    clean.isEnabled = false
                    clean.text = AppStrings.get(R.string.bl_cleaner_scanning)
                    Thread {
                        val result = CacheCleaner.clean(chosen)
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                Toast.makeText(
                                    activity,
                                    AppStrings.get(R.string.bl_cleaner_done, size(activity, result.freedBytes), result.deletedFiles.toString()),
                                    Toast.LENGTH_LONG
                                ).show()
                                if (dialog.isShowing) dialog.dismiss()
                            }
                        }
                    }.start()
                }
            }
        }.start()
    }

    private fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)
}
