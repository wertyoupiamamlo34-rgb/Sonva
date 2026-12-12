package com.example.data.lyrics

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

enum class LyricsSourceType {
  CUSTOM,
  LOCAL_FILE,
  EMBEDDED_ID3,
  ONLINE_LRCLIB,
  NONE,
}

data class LyricsLookupResult(
  val lines: List<LyricLine>,
  val source: LyricsSourceType,
)

object LyricsRepository {

  private val sidecarExtensions = listOf("lrc", "txt", "srt")

  suspend fun loadLyrics(
    context: Context,
    track: AudioTrack,
    prefs: UserPreferencesRepository,
    allowOnlineFallback: Boolean = false,
  ): LyricsLookupResult = withContext(Dispatchers.IO) {
    // 1. User-saved custom lyrics
    val custom = prefs.getCustomLyrics(track.id)
    if (custom.isNotEmpty()) {
      prefs.markLyricsAvailable(track.id)
      return@withContext LyricsLookupResult(custom, LyricsSourceType.CUSTOM)
    }

    // 2. Sibling local .lrc / .txt / .srt file next to audio file
    val sibling = findSiblingLyricsFile(track)
    if (sibling.isNotEmpty()) {
      prefs.markLyricsAvailable(track.id)
      return@withContext LyricsLookupResult(sibling, LyricsSourceType.LOCAL_FILE)
    }

    // 3. MediaStore Files search for matching .lrc/.txt/.srt
    val mediaStoreFile = searchMediaStoreLyricFiles(context, track)
    if (mediaStoreFile.isNotEmpty()) {
      prefs.markLyricsAvailable(track.id)
      return@withContext LyricsLookupResult(mediaStoreFile, LyricsSourceType.LOCAL_FILE)
    }

    // 4. Embedded ID3v2 USLT/SYLT/ULT/SLT
    val embeddedRaw = extractEmbeddedRawLyrics(context, track)
    if (!embeddedRaw.isNullOrBlank()) {
      val parsed = LyricsParser.parseSmart(embeddedRaw)
      if (parsed.isNotEmpty()) {
        prefs.markLyricsAvailable(track.id)
        return@withContext LyricsLookupResult(parsed, LyricsSourceType.EMBEDDED_ID3)
      }
    }

    // 5. Optional online fallback via lrclib.net
    if (allowOnlineFallback) {
      val online = LrclibApiClient.searchLyrics(
        title = track.displayTitle,
        artist = track.displayArtist,
        durationMs = track.durationMs,
      )
      if (online.isNotEmpty()) {
        prefs.markLyricsAvailable(track.id)
        return@withContext LyricsLookupResult(online, LyricsSourceType.ONLINE_LRCLIB)
      }
    }

    LyricsLookupResult(emptyList(), LyricsSourceType.NONE)
  }

  /**
   * Scans the provided tracks for sibling `.lrc`/`.txt`/`.srt` files, matching MediaStore
   * lyric files, and embedded ID3v2 lyrics, persisting newly discovered IDs in batches.
   */
  suspend fun scanAvailableLocalLyrics(
    context: Context,
    tracks: List<AudioTrack>,
    prefs: UserPreferencesRepository,
  ): Set<String> = withContext(Dispatchers.IO) {
    if (tracks.isEmpty()) return@withContext emptySet()
    val alreadyKnown = prefs.getLyricsAvailableTrackIdsSnapshot()
    val pendingTracks = tracks.filter { track ->
      val key = track.id.trim().lowercase()
      key.isNotEmpty() && key !in alreadyKnown
    }
    if (pendingTracks.isEmpty()) return@withContext emptySet()

    val mediaStoreIndex = queryMediaStoreLyricFilesMap(context)
    val discovered = HashSet<String>()
    val batch = ArrayList<String>(24)

    for (track in pendingTracks) {
      coroutineContext.ensureActive()
      val hasLocal = findSiblingLyricsFile(track).isNotEmpty() ||
        hasMatchingMediaStoreLyrics(context, track, mediaStoreIndex) ||
        hasEmbeddedLyrics(context, track)
      if (hasLocal) {
        val normalizedId = track.id.trim().lowercase()
        if (discovered.add(normalizedId)) {
          batch.add(normalizedId)
          if (batch.size >= 24) {
            prefs.markLyricsAvailableBatch(batch)
            batch.clear()
          }
        }
      }
    }

    if (batch.isNotEmpty()) {
      prefs.markLyricsAvailableBatch(batch)
    }
    discovered
  }

  private fun extractEmbeddedRawLyrics(context: Context, track: AudioTrack): String? {
    val fromFile = track.path?.takeIf { it.isNotBlank() }?.let { Id3LyricsExtractor.extract(File(it)) }
    if (!fromFile.isNullOrBlank()) return fromFile
    val uriStr = track.uri.trim()
    if (uriStr.isEmpty()) return null
    return Id3LyricsExtractor.extract(context, Uri.parse(uriStr))
  }

  private fun hasEmbeddedLyrics(context: Context, track: AudioTrack): Boolean {
    val raw = extractEmbeddedRawLyrics(context, track) ?: return false
    return raw.isNotBlank() && LyricsParser.parseSmart(raw).isNotEmpty()
  }

  private fun queryMediaStoreLyricFilesMap(context: Context): Map<String, List<Uri>> {
    val result = HashMap<String, MutableList<Uri>>()
    val collection = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(
      MediaStore.Files.FileColumns._ID,
      MediaStore.Files.FileColumns.DISPLAY_NAME,
    )
    val selection =
      "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? OR " +
        "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
    val args = arrayOf("%.lrc", "%.txt", "%.srt")
    runCatching {
      context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
        while (cursor.moveToNext()) {
          val name = cursor.getString(nameCol).orEmpty()
          val ext = name.substringAfterLast('.', "").lowercase()
          if (ext !in sidecarExtensions) continue
          val base = name.substringBeforeLast('.').trim().lowercase()
          if (base.isEmpty()) continue
          val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
          result.getOrPut(base) { ArrayList(2) }.add(uri)
        }
      }
    }
    return result
  }

  private fun hasMatchingMediaStoreLyrics(
    context: Context,
    track: AudioTrack,
    mediaStoreIndex: Map<String, List<Uri>>,
  ): Boolean {
    if (mediaStoreIndex.isEmpty()) return false
    val fileBase = track.path?.takeIf { it.isNotBlank() }?.let { File(it).nameWithoutExtension }
    val candidateBases = buildCandidateBases(track, fileBase)
    for (base in candidateBases) {
      val uris = mediaStoreIndex[base.trim().lowercase()] ?: continue
      for (uri in uris) {
        val text = runCatching {
          context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (!text.isNullOrBlank() && LyricsParser.parseSmart(text).isNotEmpty()) {
          return true
        }
      }
    }
    return false
  }

  private fun findSiblingLyricsFile(track: AudioTrack): List<LyricLine> {
    val path = track.path?.takeIf { it.isNotBlank() } ?: return emptyList()
    val audioFile = File(path)
    val parent = audioFile.parentFile ?: return emptyList()
    if (!parent.exists() || !parent.isDirectory) return emptyList()

    val candidateBases = buildCandidateBases(track, audioFile.nameWithoutExtension)
    for (base in candidateBases) {
      for (ext in sidecarExtensions) {
        val candidate = File(parent, "$base.$ext")
        if (candidate.exists() && candidate.isFile && candidate.canRead()) {
          val parsed = runCatching { LyricsParser.parseSmart(candidate.readText()) }.getOrDefault(emptyList())
          if (parsed.isNotEmpty()) return parsed
        }
      }
    }
    return emptyList()
  }

  private fun searchMediaStoreLyricFiles(context: Context, track: AudioTrack): List<LyricLine> {
    val candidateBases = buildCandidateBases(track, null)
    if (candidateBases.isEmpty()) return emptyList()
    val collection = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(
      MediaStore.Files.FileColumns._ID,
      MediaStore.Files.FileColumns.DISPLAY_NAME,
    )

    return runCatching {
      for (base in candidateBases.take(3)) {
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("$base.%")
        context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
          val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
          val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
          while (cursor.moveToNext()) {
            val name = cursor.getString(nameCol).orEmpty().lowercase()
            val ext = name.substringAfterLast('.', "")
            if (ext !in sidecarExtensions) continue
            val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!text.isNullOrBlank()) {
              val parsed = LyricsParser.parseSmart(text)
              if (parsed.isNotEmpty()) return@runCatching parsed
            }
          }
        }
      }
      emptyList()
    }.getOrDefault(emptyList())
  }

  private fun buildCandidateBases(track: AudioTrack, fileBase: String?): List<String> {
    return listOfNotNull(
      fileBase?.takeIf { it.isNotBlank() },
      track.displayName.substringBeforeLast('.').takeIf { it.isNotBlank() },
      track.displayTitle.takeIf { it.isNotBlank() },
      if (track.displayArtist != "Unknown Artist" && track.displayTitle.isNotBlank()) {
        "${track.displayArtist} - ${track.displayTitle}"
      } else null,
    ).distinct()
  }
}
