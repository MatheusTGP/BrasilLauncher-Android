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

package com.matheustgp.brasillauncher.media.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.utils.Logging
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Lê a biblioteca de músicas locais. Tudo aqui é bloqueante: chame fora da thread principal.
 *
 *  - "Aparelho": a lista do MediaStore (o índice de mídia do Android), que já traz título, artista e duração, então é
 *    instantânea. Precisa da permissão de áudio (READ_MEDIA_AUDIO no Android 13+, armazenamento antes).
 *  - Pastas escolhidas: arquivos de áudio da pasta e subpastas, lidos pelo SAF. Título/artista/duração saem do próprio
 *    arquivo, o que é lento na primeira vez; ficam num cache em disco (por endereço + data de modificação), então da
 *    segunda vez em diante a pasta abre na hora.
 *
 * O último resultado de cada fonte fica em memória enquanto o launcher estiver aberto, para a tela abrir já com a lista.
 */
object MusicLibrary {
    private const val TAG = "MusicLibrary"
    private const val MAX_FOLDER_DEPTH = 8
    private const val MAX_FOLDER_FILES = 5000
    private const val PARTIAL_EVERY = 25

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "mka", "amr", "3gp", "mid", "midi")

    private val lastResults = ConcurrentHashMap<String, List<Song>>()

    fun cached(sourceId: String): List<Song>? = lastResults[sourceId]

    // ----- Aparelho (MediaStore) -----

    fun devicePermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasDevicePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, devicePermission()) == PackageManager.PERMISSION_GRANTED

    fun loadDevice(context: Context): List<Song> {
        val songs = ArrayList<Song>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        // Só músicas: deixa de fora toques, alarmes, áudios do WhatsApp e gravações
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val name = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                while (c.moveToNext()) {
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(id))
                    songs += Song(
                        uri = uri,
                        title = c.getString(title)?.takeIf { it.isNotBlank() } ?: stripExtension(c.getString(name).orEmpty()),
                        artist = cleanArtist(c.getString(artist)),
                        album = c.getString(album),
                        durationMs = c.getLong(duration)
                    )
                }
            }
        }.onFailure { Logging.e(TAG, "MediaStore query failed", it) }
        lastResults[MusicFolders.DEVICE] = songs
        return songs
    }

    // ----- Pastas (SAF) -----

    /**
     * Lista os áudios de [tree] e subpastas. [onPartial] recebe a lista parcial de tempos em tempos, para a tela ir
     * mostrando enquanto lê os arquivos novos. Para no meio se [isCancelled] virar `true`.
     */
    fun scanFolder(
        context: Context,
        tree: Uri,
        onPartial: (List<Song>) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): List<Song> {
        val cache = MetadataCache.get(context)
        val resolver = context.contentResolver
        val songs = ArrayList<Song>()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return songs
        val pending = ArrayDeque<Pair<String, Int>>().apply { add(rootId to 0) }
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        var extracted = 0
        while (pending.isNotEmpty() && songs.size < MAX_FOLDER_FILES && !isCancelled()) {
            val (parentId, depth) = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            runCatching {
                resolver.query(children, projection, null, null, null)?.use { c ->
                    while (c.moveToNext() && songs.size < MAX_FOLDER_FILES && !isCancelled()) {
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1).orEmpty()
                        val mime = c.getString(2).orEmpty()
                        val modified = if (c.isNull(3)) 0L else c.getLong(3)
                        if (name.startsWith('.')) continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < MAX_FOLDER_DEPTH) pending.add(docId to depth + 1)
                            continue
                        }
                        if (!isAudio(name, mime)) continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                        val meta = cache.lookup(uri, modified) ?: extract(context, uri, name).also {
                            cache.put(uri, modified, it)
                            extracted++
                        }
                        songs += Song(uri, meta.title, meta.artist, meta.album, meta.durationMs)
                        if (extracted > 0 && extracted % PARTIAL_EVERY == 0) onPartial(sorted(songs))
                    }
                }
            }.onFailure { Logging.e(TAG, "Folder scan failed: $children", it) }
        }
        if (extracted > 0) cache.save()
        val result = sorted(songs)
        if (!isCancelled()) lastResults[tree.toString()] = result
        return result
    }

    private fun sorted(songs: List<Song>) = songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

    private fun isAudio(name: String, mime: String): Boolean =
        mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS

    /** Lê título/artista/álbum/duração do próprio arquivo (tags ID3, Vorbis, MP4...). */
    private fun extract(context: Context, uri: Uri, fileName: String): Meta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            Meta(
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    ?: stripExtension(fileName),
                artist = cleanArtist(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ),
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            )
        } catch (t: Throwable) {
            Meta(stripExtension(fileName), null, null, 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun stripExtension(name: String) = name.substringBeforeLast('.', name)

    /** O MediaStore usa "<unknown>" para música sem artista. */
    private fun cleanArtist(artist: String?): String? =
        artist?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }

    private data class Meta(val title: String, val artist: String?, val album: String?, val durationMs: Long)

    /** Cache em disco das tags lidas dos arquivos das pastas (arquivo JSON simples na pasta de dados do app). */
    private class MetadataCache(private val file: File) {
        private val entries = ConcurrentHashMap<String, JSONObject>()

        fun lookup(uri: Uri, modified: Long): Meta? {
            val o = entries[uri.toString()] ?: return null
            if (o.optLong("m") != modified) return null
            return Meta(o.optString("t"), o.optString("a").ifEmpty { null }, o.optString("l").ifEmpty { null }, o.optLong("d"))
        }

        fun put(uri: Uri, modified: Long, meta: Meta) {
            entries[uri.toString()] = JSONObject()
                .put("m", modified).put("t", meta.title).put("a", meta.artist.orEmpty())
                .put("l", meta.album.orEmpty()).put("d", meta.durationMs)
        }

        @Synchronized
        fun save() {
            runCatching {
                val root = JSONObject()
                entries.forEach { (k, v) -> root.put(k, v) }
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }.onFailure { Logging.e(TAG, "Metadata cache save failed", it) }
        }

        private fun load() {
            if (!file.isFile) return
            runCatching {
                val root = JSONObject(file.readText())
                root.keys().forEach { k -> root.optJSONObject(k)?.let { entries[k] = it } }
            }.onFailure { Logging.e(TAG, "Metadata cache load failed", it) }
        }

        companion object {
            @Volatile
            private var instance: MetadataCache? = null

            fun get(context: Context): MetadataCache = instance ?: synchronized(this) {
                instance ?: MetadataCache(File(context.filesDir, "music_metadata.json")).also { it.load(); instance = it }
            }
        }
    }
}
