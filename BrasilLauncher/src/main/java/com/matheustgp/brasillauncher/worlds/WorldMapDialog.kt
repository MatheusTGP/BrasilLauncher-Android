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

package com.matheustgp.brasillauncher.worlds

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogWorldMapBinding
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.worldmanager.WorldSummary
import com.matheustgp.worldmanager.world.Dimension
import com.matheustgp.worldmanager.world.Location
import com.matheustgp.worldmanager.map.DimensionFolders
import com.matheustgp.worldmanager.map.MapRenderer
import com.matheustgp.worldmanager.map.MapSurface
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mapa do mundo visto de cima, com o jogador e o spawn marcados. A leitura (módulo WorldManager) roda em segundo plano,
 * do centro para fora, e o mapa vai aparecendo; trocar de dimensão ou pedir "carregar mais" cancela a leitura anterior.
 */
class WorldMapDialog(context: Context, private val world: WorldSummary) : Dialog(context, R.style.CustomDialogStyle) {
    private lateinit var binding: DialogWorldMapBinding
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "world-map").apply { isDaemon = true } }

    /** Cada pedido de mapa tem um número; ao chegar um novo, os antigos param sozinhos. */
    private val generation = AtomicInteger()

    private var dimension: Dimension = Dimension.Overworld
    private var radius = START_RADIUS
    private var pixels: IntArray? = null

    private val info get() = world.info
    private val player: Location? get() = info?.player
    private val spawn: Location? get() = info?.spawn

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogWorldMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = context.resources.displayMetrics
            setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.92f).toInt())
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.55f }
        }
        com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(binding.root)

        binding.mapTitle.text = world.displayName
        binding.mapClose.setOnClickListener { dismiss() }
        binding.mapDimOverworld.setOnClickListener { selectDimension(Dimension.Overworld) }
        binding.mapDimNether.setOnClickListener { selectDimension(Dimension.Nether) }
        binding.mapDimEnd.setOnClickListener { selectDimension(Dimension.End) }
        binding.mapPlayer.setOnClickListener { player?.takeIf { it.dimension == dimension }?.let { binding.mapView.centerOnBlock(it.blockX, it.blockZ) } }
        binding.mapSpawn.setOnClickListener { spawn?.takeIf { it.dimension == dimension }?.let { binding.mapView.centerOnBlock(it.blockX, it.blockZ) } }
        binding.mapGrid.setOnClickListener {
            binding.mapView.showGrid = !binding.mapView.showGrid
            binding.mapGrid.alpha = if (binding.mapView.showGrid) 1f else 0.6f
        }
        binding.mapGrid.alpha = 0.6f
        binding.mapMore.setOnClickListener {
            if (radius >= MAX_RADIUS) return@setOnClickListener
            radius = minOf(MAX_RADIUS, radius + RADIUS_STEP)
            load(keepView = true)
        }
        binding.mapView.onViewChanged = { x, z -> if (!loading) showCoords(x, z) }

        // Começa na dimensão onde o jogador estava, se o mundo tiver
        val start = player?.dimension?.takeIf { it == Dimension.Nether || it == Dimension.End } ?: Dimension.Overworld
        dimension = if (hasDimension(start)) start else Dimension.Overworld
        refreshChips()
        load(keepView = false)
    }

    override fun onStop() {
        super.onStop()
        generation.incrementAndGet() // para a leitura em andamento
    }

    override fun dismiss() {
        generation.incrementAndGet()
        worker.shutdownNow()
        super.dismiss()
    }

    private fun hasDimension(d: Dimension) = DimensionFolders.regionDir(world.folder, d) != null

    private fun selectDimension(d: Dimension) {
        if (d == dimension) return
        if (!hasDimension(d)) {
            binding.mapStatus.text = AppStrings.get(R.string.bl_sem_dimensao)
            return
        }
        dimension = d
        refreshChips()
        load(keepView = false)
    }

    private fun refreshChips() {
        fun chip(view: View, d: Dimension) {
            view.alpha = if (d == dimension) 1f else if (hasDimension(d)) 0.6f else 0.3f
            view.isSelected = d == dimension
        }
        chip(binding.mapDimOverworld, Dimension.Overworld)
        chip(binding.mapDimNether, Dimension.Nether)
        chip(binding.mapDimEnd, Dimension.End)
    }

    private var loading = false

    private fun load(keepView: Boolean) {
        val mine = generation.incrementAndGet()
        val dim = dimension
        // Centro: o jogador, se está nesta dimensão; senão o spawn (superfície) ou a origem
        val center = player?.takeIf { it.dimension == dim } ?: spawn?.takeIf { it.dimension == dim } ?: Location(0.0, 64.0, 0.0, dim)
        val r = radius
        binding.mapEmpty.visibility = View.GONE
        binding.mapProgress.visibility = View.VISIBLE
        binding.mapProgress.progress = 0
        binding.mapMore.alpha = if (r >= MAX_RADIUS) 0.3f else 1f
        loading = true
        if (!keepView) {
            binding.mapView.clear()
            binding.mapView.fitAround(center.blockX, center.blockZ, r * 2 * 16)
        }
        binding.mapView.player = player?.takeIf { it.dimension == dim }?.let { it.blockX to it.blockZ }
        binding.mapView.spawn = spawn?.takeIf { it.dimension == dim }?.let { it.blockX to it.blockZ }
        binding.mapStatus.text = AppStrings.get(R.string.bl_carregando_mapa, "0%")

        worker.execute {
            try {
                MapRenderer(world.folder, dim).use { renderer ->
                    val surface = renderer.render(
                        centerBlockX = center.blockX, centerBlockZ = center.blockZ, radiusChunks = r,
                        progress = { done, total, s -> if (generation.get() == mine) publish(s, done * 100 / total, finished = false, mine = mine) },
                        isCancelled = { generation.get() != mine || isFinishing() }
                    )
                    if (generation.get() == mine) publish(surface, 100, finished = true, mine = mine)
                }
            } catch (e: Throwable) {
                Logging.e("WorldMap", "Falha ao montar o mapa", e)
                ui.post { if (generation.get() == mine) { loading = false; showEmpty() } }
            }
        }
    }

    private fun isFinishing() = !isShowing

    /** Chamado pela thread de leitura: gera os pixels e leva para a tela. */
    private fun publish(surface: MapSurface, percent: Int, finished: Boolean, mine: Int) {
        val buf = pixels?.takeIf { it.size == surface.width * surface.depth } ?: IntArray(surface.width * surface.depth).also { pixels = it }
        val rendered = surface.render(buf)
        val copy = rendered.copyOf() // a próxima atualização reaproveita o buffer: a tela recebe uma cópia
        ui.post {
            if (generation.get() != mine) return@post
            binding.mapView.setPixels(surface.minBlockX, surface.minBlockZ, surface.width, surface.depth, copy)
            binding.mapProgress.progress = percent
            if (finished) {
                loading = false
                binding.mapProgress.visibility = View.GONE
                binding.mapStatus.text = AppStrings.get(R.string.bl_mapa_pronto, surface.chunksLoaded)
                if (surface.chunksLoaded == 0) showEmpty()
            } else {
                binding.mapStatus.text = AppStrings.get(R.string.bl_carregando_mapa, "$percent%")
            }
        }
    }

    private fun showEmpty() {
        binding.mapProgress.visibility = View.GONE
        binding.mapEmpty.visibility = View.VISIBLE
        binding.mapEmpty.text = AppStrings.get(R.string.bl_sem_mapa)
    }

    private fun showCoords(x: Int, z: Int) {
        binding.mapStatus.text = AppStrings.get(R.string.bl_coordenadas_mapa, x, z)
    }

    companion object {
        private const val START_RADIUS = 10
        private const val RADIUS_STEP = 8
        private const val MAX_RADIUS = 26
    }
}
