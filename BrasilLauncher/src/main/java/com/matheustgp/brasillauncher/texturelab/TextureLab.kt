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

package com.matheustgp.brasillauncher.texturelab

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.meshviewer.GlMesh
import com.matheustgp.meshviewer.MeshScene
import com.matheustgp.textureviewer.ImageCodec
import com.matheustgp.textureviewer.PixelImage
import com.matheustgp.textureviewer.pack.ResourcePack
import com.matheustgp.textureviewer.pack.TextureEntry
import com.matheustgp.textureviewer.pack.PackPreview
import com.matheustgp.textureviewer.pack.PreviewResult
import com.matheustgp.textureviewer.pack.DirectoryPackSource
import com.matheustgp.textureviewer.pack.LayeredSource
import com.matheustgp.textureviewer.pack.PackSource
import com.matheustgp.textureviewer.pack.ZipPackSource
import java.io.ByteArrayOutputStream
import java.io.File

/** PNG no Android: o TextureViewer só pede "decodifique estes bytes" e quem decodifica é o BitmapFactory. */
object AndroidTextureCodec : ImageCodec {
    override fun decode(bytes: ByteArray): PixelImage? {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = false }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val image = PixelImage(bmp.width, bmp.height, px)
        bmp.recycle()
        return image
    }

    override fun encode(image: PixelImage): ByteArray {
        val bmp = Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { bmp.recycle() }
    }
}

fun PixelImage.toBitmap(): Bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)

/** Um resource pack do celular (arquivo .zip ou pasta em `resourcepacks/` de alguma instância). */
class InstalledPack(val name: String, val file: File)

/** Uma versão instalada do jogo, cujo `.jar` traz os modelos e texturas originais. */
class VersionJar(val name: String, val file: File)

object TextureLabSources {
    /** Os packs de `resourcepacks/` de todas as instâncias (sem repetir). */
    fun installedPacks(): List<InstalledPack> {
        val dirs = LinkedHashMap<String, File>()
        fun add(f: File) { runCatching { dirs.putIfAbsent(f.canonicalPath, File(f, "resourcepacks")) } }
        runCatching { add(File(ProfilePathHome.getGameHome())) }
        runCatching { VersionsManager.getVersions().forEach { add(it.getGameDir()) } }
        return dirs.values.flatMap { dir ->
            dir.listFiles { f -> f.isDirectory || f.name.endsWith(".zip", ignoreCase = true) }.orEmpty().toList()
        }.distinctBy { it.canonicalPath }.sortedBy { it.name.lowercase() }.map { InstalledPack(it.name.removeSuffix(".zip"), it) }
    }

    /** As versões instaladas que têm o `.jar` do jogo, da mais nova para a mais velha. */
    fun versionJars(): List<VersionJar> = runCatching {
        VersionsManager.getVersions().mapNotNull { v ->
            val name = v.getVersionName()
            File(ProfilePathHome.getVersionsHome(), "$name/$name.jar").takeIf { it.isFile }?.let { VersionJar(name, it) }
        }
    }.getOrDefault(emptyList())
}

/**
 * Um pack aberto com tudo o que a tela precisa: a lista de texturas e as prévias (o pack na frente e, atrás dele, o jar de uma
 * versão do jogo para o que o pack não traz, como os modelos). Fechar solta os arquivos.
 */
class LoadedPack private constructor(
    val name: String,
    val pack: ResourcePack,
    val preview: PackPreview,
    private val all: List<PackSource>
) : AutoCloseable {
    val source: PackSource get() = pack.source

    override fun close() = all.forEach { runCatching { it.close() } }

    companion object {
        /** @param packFile um .zip ou uma pasta; @param baseJar o .jar do jogo para o que o pack não traz (ou null) */
        fun open(name: String, packFile: File, baseJar: File?): LoadedPack {
            val user: PackSource = if (packFile.isDirectory) DirectoryPackSource(packFile) else ZipPackSource(packFile)
            val base: PackSource? = baseJar?.let { runCatching { ZipPackSource(it) }.getOrNull() }
            val layers = listOfNotNull(user, base)
            return LoadedPack(name, ResourcePack(user), PackPreview(LayeredSource(layers), AndroidTextureCodec), layers)
        }
    }
}

/** Do resultado da prévia (neutro, sem Android) para o que o MeshViewer desenha. */
object PreviewScenes {
    fun toScene(result: PreviewResult): MeshScene {
        val bitmaps = HashMap<com.matheustgp.textureviewer.model.ResourceId, Bitmap>()
        val meshes = result.model.parts.filter { it.vertexCount > 0 }.map { part ->
            val bmp = bitmaps.getOrPut(part.texture) { (result.textures[part.texture] ?: PixelImage.missing()).toBitmap() }
            val tint = if (part.tintIndex >= 0) result.tints[part.tintIndex] ?: Color.WHITE else Color.WHITE
            GlMesh(part.positions, part.normals, part.uvs, part.indices, bmp, tint, part.shade)
        }
        return MeshScene.of(meshes)
    }

    /** A miniatura da textura: primeiro quadro, ampliada sem suavizar (ou reduzida com suavização se for grande) até caber em [box] px. */
    fun thumbnail(source: PackSource, entry: TextureEntry, box: Int): Bitmap? {
        val bytes = source.read(entry.path) ?: return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val frame = if (raw.height > raw.width && raw.height % raw.width == 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.width) else raw
        val side = maxOf(frame.width, frame.height)
        val out = if (side < box) {
            val f = box / side
            Bitmap.createScaledBitmap(frame, frame.width * f, frame.height * f, false) // pixel continua quadradinho
        } else if (side > box * 2) {
            Bitmap.createScaledBitmap(frame, maxOf(1, frame.width * box / side), maxOf(1, frame.height * box / side), true)
        } else frame
        if (frame !== raw) raw.recycle()
        if (out !== frame && frame !== raw) frame.recycle()
        return out
    }
}
