package com.example.data.media

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.util.Size
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.example.data.model.AudioTrack
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VolumeSyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

data class VideoSyncScanResult(
  val videos: List<VideoItem>,
  val connectedVolumes: Set<String>,
  val fullReconciledVolumes: Set<String>,
  val updatedVolumeStates: Map<String, VolumeSyncState>,
  val versionChanged: Boolean,
  val accessState: VideoAccessState,
)

internal data class AudioScanResult(
  val tracks: List<AudioTrack>,
  val skippedByGeneration: Boolean,
  val tracksChanged: Boolean,
)

object MediaStoreRepository {

  private const val CACHE_DIR = "sonva_media_cache"
  private const val AUDIO_CACHE_FILE = "audio_tracks_v1.json"
  private const val VIDEO_CACHE_FILE = "video_items_v1.json"
  private const val THUMB_SIG_PREFS = "sonva_thumb_sigs_v1"

  private val mediaWorkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private class InFlightMediaWork(
    val deferred: Deferred<File?>,
    val waiters: AtomicInteger,
  )

  private val inFlightTrackArt = ConcurrentHashMap<String, InFlightMediaWork>()
  private val inFlightVideoThumbs = ConcurrentHashMap<String, InFlightMediaWork>()
  private val audioCacheWriteSeq = AtomicLong(0L)
  private val videoCacheWriteSeq = AtomicLong(0L)

  private data class AudioScanStamp(
    val version: String,
    val generation: Long,
    val artDirSignature: Long,
    val tracks: List<AudioTrack>,
  )

  @Volatile
  private var lastAudioScanStamp: AudioScanStamp? = null

  @Volatile
  private var lastSavedAudioSnapshot: List<AudioTrack>? = null

  @Volatile
  private var lastSavedVideoSnapshot: List<VideoItem>? = null

  @VisibleForTesting
  internal var trackArtExtractorForTesting: (suspend (Context, AudioTrack, File) -> Boolean)? = null

  @VisibleForTesting
  internal var videoThumbExtractorForTesting: (suspend (Context, VideoItem, File) -> Boolean)? = null

  @VisibleForTesting
  internal fun resetRuntimeCachesForTesting(context: Context? = null) {
    lastAudioScanStamp = null
    lastSavedAudioSnapshot = null
    lastSavedVideoSnapshot = null
    inFlightTrackArt.values.forEach { it.deferred.cancel() }
    inFlightTrackArt.clear()
    inFlightVideoThumbs.values.forEach { it.deferred.cancel() }
    inFlightVideoThumbs.clear()
    trackArtExtractorForTesting = null
    videoThumbExtractorForTesting = null
    context?.applicationContext
      ?.getSharedPreferences(THUMB_SIG_PREFS, Context.MODE_PRIVATE)
      ?.edit()
      ?.clear()
      ?.commit()
  }

  @VisibleForTesting
  internal fun inFlightTrackArtWaiterCountForTesting(trackId: String): Int =
    inFlightTrackArt[trackId]?.waiters?.get() ?: 0

  internal fun invalidateAudioScanStampForArtChange() {
    lastAudioScanStamp = null
  }

  fun hasAudioPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
    }
  }

  fun getVideoAccessState(context: Context): VideoAccessState {
    return when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
        val full = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.READ_MEDIA_VIDEO,
        ) == PackageManager.PERMISSION_GRANTED
        if (full) {
          VideoAccessState.FULL
        } else {
          val partial = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
          ) == PackageManager.PERMISSION_GRANTED
          if (partial) VideoAccessState.PARTIAL else VideoAccessState.DENIED
        }
      }
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
          PackageManager.PERMISSION_GRANTED
        ) {
          VideoAccessState.FULL
        } else {
          VideoAccessState.DENIED
        }
      }
      else -> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
          PackageManager.PERMISSION_GRANTED
        ) {
          VideoAccessState.FULL
        } else {
          VideoAccessState.DENIED
        }
      }
    }
  }

  fun hasVideoPermission(context: Context): Boolean =
    getVideoAccessState(context) != VideoAccessState.DENIED

  fun canReadVideoUri(context: Context, uriString: String): Boolean {
    val access = getVideoAccessState(context)
    if (access == VideoAccessState.DENIED) return false
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
    if (access == VideoAccessState.FULL) {
      return runCatching {
        context.contentResolver.query(
          uri,
          arrayOf(MediaStore.Video.Media._ID),
          null,
          null,
          null,
        )?.use { it.moveToFirst() } ?: false
      }.getOrDefault(false)
    }
    return runCatching {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)
  }

  fun observeMediaChanges(context: Context): Flow<Unit> = callbackFlow {
    val resolver = context.applicationContext.contentResolver
    val handler = Handler(Looper.getMainLooper())
    val observer = object : ContentObserver(handler) {
      override fun onChange(selfChange: Boolean) {
        trySend(Unit)
      }
    }
    runCatching {
      resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
      resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
    }
    awaitClose {
      runCatching { resolver.unregisterContentObserver(observer) }
    }
  }

  fun observeAudioMediaChanges(context: Context): Flow<Unit> = callbackFlow {
    val resolver = context.applicationContext.contentResolver
    val handler = Handler(Looper.getMainLooper())
    val observer = object : ContentObserver(handler) {
      override fun onChange(selfChange: Boolean) {
        trySend(Unit)
      }
    }
    runCatching {
      resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
    }
    awaitClose {
      runCatching { resolver.unregisterContentObserver(observer) }
    }
  }

  fun observeVideoMediaChanges(context: Context): Flow<Unit> = callbackFlow {
    val resolver = context.applicationContext.contentResolver
    val handler = Handler(Looper.getMainLooper())
    val observer = object : ContentObserver(handler) {
      override fun onChange(selfChange: Boolean) {
        trySend(Unit)
      }
    }
    runCatching {
      resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
    }
    awaitClose {
      runCatching { resolver.unregisterContentObserver(observer) }
    }
  }

  suspend fun loadCachedAudio(context: Context): List<AudioTrack> = withContext(Dispatchers.IO) {
    val file = File(File(context.filesDir, CACHE_DIR), AUDIO_CACHE_FILE)
    if (!file.exists() || file.length() == 0L) return@withContext emptyList()
    runCatching {
      val loaded = ArrayList<AudioTrack>(128)
      JsonReader(BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8), 32768)).use { reader ->
        if (reader.peek() != JsonToken.BEGIN_ARRAY) return@runCatching emptyList()
        reader.beginArray()
        while (reader.hasNext()) {
          if ((loaded.size and 127) == 0) coroutineContext.ensureActive()
          var id = ""
          var uri = ""
          var title = ""
          var artist = ""
          var album = ""
          var albumId = ""
          var albumArtUri = ""
          var durationMs = 0L
          var displayName = ""
          var path: String? = null
          var dateAddedSec = 0L
          var sizeBytes = 0L

          reader.beginObject()
          while (reader.hasNext()) {
            when (reader.nextName()) {
              "id" -> id = reader.nextStringOrEmpty()
              "uri" -> uri = reader.nextStringOrEmpty()
              "title" -> title = reader.nextStringOrEmpty()
              "artist" -> artist = reader.nextStringOrEmpty()
              "album" -> album = reader.nextStringOrEmpty()
              "albumId" -> albumId = reader.nextStringOrEmpty()
              "albumArtUri" -> albumArtUri = reader.nextStringOrEmpty()
              "durationMs" -> durationMs = reader.nextLongOrDefault(0L)
              "displayName" -> displayName = reader.nextStringOrEmpty()
              "path" -> path = reader.nextStringOrEmpty().ifBlank { null }
              "dateAddedSec" -> dateAddedSec = reader.nextLongOrDefault(0L)
              "sizeBytes" -> sizeBytes = reader.nextLongOrDefault(0L)
              else -> reader.skipValue()
            }
          }
          reader.endObject()
          if (id.isNotBlank() && uri.isNotBlank()) {
            loaded.add(
              AudioTrack(
                id = id,
                uri = uri,
                title = title,
                artist = artist,
                album = album,
                albumId = albumId,
                albumArtUri = albumArtUri,
                durationMs = durationMs,
                displayName = displayName,
                path = path,
                dateAddedSec = dateAddedSec,
                sizeBytes = sizeBytes,
              )
            )
          }
        }
        reader.endArray()
      }
      if (lastSavedAudioSnapshot == null) {
        lastSavedAudioSnapshot = loaded
      }
      loaded
    }.getOrDefault(emptyList())
  }

  suspend fun scanAudio(context: Context): List<AudioTrack> =
    scanAudioWithResult(context = context).tracks

  internal suspend fun scanAudioWithResult(
    context: Context,
    forceFullScan: Boolean = false,
  ): AudioScanResult = withContext(Dispatchers.IO) {
    if (!hasAudioPermission(context)) {
      return@withContext AudioScanResult(emptyList(), skippedByGeneration = false, tracksChanged = false)
    }
    coroutineContext.ensureActive()

    val artDir = File(context.cacheDir, "album_art").apply { mkdirs() }
    val (existingArtNames, artDirSignature) = indexNonEmptyFiles(artDir, prefix = "audio_art_", suffix = ".jpg")

    val currentVersion: String
    val currentGeneration: Long
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      currentVersion = runCatching { MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL) }.getOrNull().orEmpty()
      currentGeneration = runCatching { MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL) }.getOrNull() ?: 0L
      val prev = lastAudioScanStamp
      if (!forceFullScan &&
        prev != null &&
        currentVersion.isNotBlank() &&
        currentGeneration > 0L &&
        prev.version == currentVersion &&
        prev.generation == currentGeneration &&
        prev.artDirSignature == artDirSignature
      ) {
        return@withContext AudioScanResult(
          tracks = prev.tracks,
          skippedByGeneration = true,
          tracksChanged = false,
        )
      }
    } else {
      currentVersion = ""
      currentGeneration = 0L
    }

    val result = ArrayList<AudioTrack>(256)
    val seenIds = HashSet<Long>(256)
    val resolver = context.contentResolver

    val projection = arrayOf(
      MediaStore.Audio.Media._ID,
      MediaStore.Audio.Media.TITLE,
      MediaStore.Audio.Media.ARTIST,
      MediaStore.Audio.Media.ALBUM,
      MediaStore.Audio.Media.ALBUM_ID,
      MediaStore.Audio.Media.DURATION,
      MediaStore.Audio.Media.DISPLAY_NAME,
      MediaStore.Audio.Media.DATA,
      MediaStore.Audio.Media.DATE_ADDED,
      MediaStore.Audio.Media.SIZE,
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 5000"
    val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

    val baseAudioUriPrefix = "${MediaStore.Audio.Media.EXTERNAL_CONTENT_URI}/"
    val baseAlbumArtPrefix = "content://media/external/audio/albumart/"
    val artDirUriPrefix = "${Uri.fromFile(artDir)}/"

    runCatching {
      resolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        null,
        sortOrder
      )?.use { cursor ->
        val rowCount = cursor.count
        if (rowCount > 0) {
          result.ensureCapacity(rowCount)
        }
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val dispCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)

        var rowIdx = 0
        while (cursor.moveToNext()) {
          if ((rowIdx and 63) == 0) coroutineContext.ensureActive()
          rowIdx++

          val id = cursor.getLong(idCol)
          if (id <= 0L || !seenIds.add(id)) continue
          val duration = cursor.getLong(durCol).coerceAtLeast(0L)
          if (duration < 1000L) continue

          val albumId = cursor.getLong(albumIdCol)
          val path = if (dataCol >= 0) cursor.getString(dataCol) else null
          val artFileName = "audio_art_$id.jpg"
          val artUriString = when {
            artFileName in existingArtNames -> "$artDirUriPrefix$artFileName"
            albumId > 0L -> "$baseAlbumArtPrefix$albumId"
            else -> ""
          }

          val idStr = id.toString()
          result.add(
            AudioTrack(
              id = idStr,
              uri = "$baseAudioUriPrefix$idStr",
              title = cursor.getString(titleCol).orEmpty(),
              artist = cursor.getString(artistCol).orEmpty(),
              album = cursor.getString(albumCol).orEmpty(),
              albumId = if (albumId > 0L) albumId.toString() else "",
              albumArtUri = artUriString,
              durationMs = duration,
              displayName = cursor.getString(dispCol).orEmpty(),
              path = path?.takeIf { it.isNotBlank() },
              dateAddedSec = cursor.getLong(dateCol).coerceAtLeast(0L),
              sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
            )
          )
        }
      }
    }

    coroutineContext.ensureActive()
    val prevSnapshot = lastSavedAudioSnapshot
    val cacheFileMissing = !File(File(context.filesDir, CACHE_DIR), AUDIO_CACHE_FILE).exists()
    val changed = prevSnapshot == null || prevSnapshot != result
    if (changed || cacheFileMissing) {
      saveAudioCache(context, result)
    }
    if (currentVersion.isNotBlank() && currentGeneration > 0L) {
      lastAudioScanStamp = AudioScanStamp(
        version = currentVersion,
        generation = currentGeneration,
        artDirSignature = artDirSignature,
        tracks = result,
      )
    } else {
      lastAudioScanStamp = null
    }
    AudioScanResult(tracks = result, skippedByGeneration = false, tracksChanged = changed)
  }

  /**
   * Lazily extracts embedded album artwork for a track to `cacheDir/album_art/` so notifications
   * and player views always display crisp cover art even when MediaStore albumart URI is empty.
   * Deduplicates concurrent requests for the same track and supports structured cancellation.
   */
  suspend fun resolveTrackArtworkFile(context: Context, track: AudioTrack): File? =
    withContext(Dispatchers.IO) {
      if (track.id.isBlank()) return@withContext null
      coroutineContext.ensureActive()

      val appCtx = context.applicationContext
      val artDir = File(appCtx.cacheDir, "album_art").apply { mkdirs() }
      val cached = File(artDir, "audio_art_${track.id}.jpg")
      val sigPrefs = appCtx.getSharedPreferences(THUMB_SIG_PREFS, Context.MODE_PRIVATE)
      val sigKey = "audio_${track.id}"
      val currentSig = computeAudioArtSignature(track)
      val storedSig = sigPrefs.getString(sigKey, null)

      if (cached.exists() && cached.length() > 0L && (storedSig == null || storedSig == currentSig)) {
        return@withContext cached
      }

      runDeduplicatedMediaWork(inFlightTrackArt, track.id) {
        coroutineContext.ensureActive()
        val recheckSig = sigPrefs.getString(sigKey, null)
        if (cached.exists() && cached.length() > 0L && (recheckSig == null || recheckSig == currentSig)) {
          return@runDeduplicatedMediaWork cached
        }
        val tmp = File(artDir, "audio_art_${track.id}.jpg.tmp")
        var success = false
        try {
          val testingExtractor = trackArtExtractorForTesting
          if (testingExtractor != null) {
            success = testingExtractor(appCtx, track, tmp)
          } else {
            val uri = Uri.parse(track.uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
              var thumbBmp: Bitmap? = null
              try {
                success = runCatching {
                  val loaded = appCtx.contentResolver.loadThumbnail(uri, Size(512, 512), null)
                  thumbBmp = loaded
                  coroutineContext.ensureActive()
                  saveBitmapToFile(loaded, tmp)
                }.getOrDefault(false)
              } finally {
                val bmp = thumbBmp
                if (bmp != null && !bmp.isRecycled) {
                  bmp.recycle()
                }
              }
            }
            if (!success) {
              coroutineContext.ensureActive()
              val mmr = MediaMetadataRetriever()
              success = try {
                runCatching {
                  if (!track.path.isNullOrBlank() && File(track.path).exists()) {
                    mmr.setDataSource(track.path)
                  } else {
                    mmr.setDataSource(appCtx, uri)
                  }
                  coroutineContext.ensureActive()
                  val pic = mmr.embeddedPicture
                  if (pic != null && pic.isNotEmpty()) {
                    FileOutputStream(tmp).use { it.write(pic) }
                    tmp.exists() && tmp.length() > 0L
                  } else {
                    false
                  }
                }.getOrDefault(false)
              } finally {
                runCatching { mmr.release() }
              }
            }
          }
          coroutineContext.ensureActive()
          if (success && commitTempFile(tmp, cached)) {
            sigPrefs.edit().putString(sigKey, currentSig).apply()
            invalidateAudioScanStampForArtChange()
            cached
          } else {
            null
          }
        } finally {
          if (tmp.exists()) tmp.delete()
        }
      }
    }

  suspend fun resolveVideoThumbnailFile(context: Context, video: VideoItem): File? =
    withContext(Dispatchers.IO) {
      if (!video.isAccessible) return@withContext null
      coroutineContext.ensureActive()

      val appCtx = context.applicationContext
      val thumbDir = File(appCtx.cacheDir, "video_thumbnails").apply { mkdirs() }
      val cached = videoThumbnailCacheFile(thumbDir, video.id, video.uri)
      val sigPrefs = appCtx.getSharedPreferences(THUMB_SIG_PREFS, Context.MODE_PRIVATE)
      val sigKey = "video_${cached.name}"
      val currentSig = computeVideoThumbSignature(video)
      val storedSig = sigPrefs.getString(sigKey, null)

      val existingUri = video.thumbnailUri.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching { Uri.parse(raw) }.getOrNull()
      }
      if (existingUri?.scheme == "file") {
        val file = File(existingUri.path.orEmpty())
        if (file.exists() && file.length() > 0L && (storedSig == null || storedSig == currentSig)) {
          return@withContext file
        }
      }
      if (cached.exists() && cached.length() > 0L && (storedSig == null || storedSig == currentSig)) {
        return@withContext cached
      }

      runDeduplicatedMediaWork(inFlightVideoThumbs, cached.name) {
        coroutineContext.ensureActive()
        val recheckSig = sigPrefs.getString(sigKey, null)
        if (cached.exists() && cached.length() > 0L && (recheckSig == null || recheckSig == currentSig)) {
          return@runDeduplicatedMediaWork cached
        }
        val tmp = File(thumbDir, "${cached.name}.tmp")
        var success = false
        try {
          val testingExtractor = videoThumbExtractorForTesting
          if (testingExtractor != null) {
            success = testingExtractor(appCtx, video, tmp)
          } else {
            val contentUri = video.uri.takeIf { it.isNotBlank() }?.let {
              runCatching { Uri.parse(it) }.getOrNull()
            }
            if (contentUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
              var thumbBmp: Bitmap? = null
              try {
                success = runCatching {
                  val loaded = appCtx.contentResolver.loadThumbnail(contentUri, Size(480, 270), null)
                  thumbBmp = loaded
                  coroutineContext.ensureActive()
                  saveBitmapToFile(loaded, tmp)
                }.getOrDefault(false)
              } finally {
                val bmp = thumbBmp
                if (bmp != null && !bmp.isRecycled) {
                  bmp.recycle()
                }
              }
            }
            if (!success) {
              coroutineContext.ensureActive()
              val localPath = video.path?.takeIf { it.isNotBlank() && File(it).exists() }
              if (localPath != null || contentUri != null) {
                val mmr = MediaMetadataRetriever()
                var frame: Bitmap? = null
                success = try {
                  runCatching {
                    when {
                      localPath != null -> mmr.setDataSource(localPath)
                      contentUri != null -> mmr.setDataSource(appCtx, contentUri)
                    }
                    coroutineContext.ensureActive()
                    val captured = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                      ?: mmr.frameAtTime
                    frame = captured
                    captured?.let { saveBitmapToFile(it, tmp) } ?: false
                  }.getOrDefault(false)
                } finally {
                  val bmp = frame
                  if (bmp != null && !bmp.isRecycled) bmp.recycle()
                  runCatching { mmr.release() }
                }
              }
            }
          }
          coroutineContext.ensureActive()
          if (success && commitTempFile(tmp, cached)) {
            sigPrefs.edit().putString(sigKey, currentSig).apply()
            cached
          } else {
            null
          }
        } finally {
          if (tmp.exists()) tmp.delete()
        }
      }
    }

  suspend fun loadCachedVideos(context: Context): List<VideoItem> = withContext(Dispatchers.IO) {
    val file = File(File(context.filesDir, CACHE_DIR), VIDEO_CACHE_FILE)
    if (!file.exists() || file.length() == 0L) return@withContext emptyList()
    runCatching {
      val loaded = ArrayList<VideoItem>(64)
      JsonReader(BufferedReader(InputStreamReader(FileInputStream(file), StandardCharsets.UTF_8), 32768)).use { reader ->
        if (reader.peek() != JsonToken.BEGIN_ARRAY) return@runCatching emptyList()
        reader.beginArray()
        while (reader.hasNext()) {
          if ((loaded.size and 127) == 0) coroutineContext.ensureActive()
          var id = ""
          var uri = ""
          var title = ""
          var displayName = ""
          var path: String? = null
          var durationMs = 0L
          var sizeBytes = 0L
          var dateAddedSec = 0L
          var width = 0
          var height = 0
          var mimeType = ""
          var bucketName = ""
          var thumbnailUri = ""
          var relativePath = ""
          var volumeName = ""
          var dateModifiedSec = 0L
          var generationAdded = 0L
          var generationModified = 0L
          var contentSha256: String? = null
          var isAccessible = true

          reader.beginObject()
          while (reader.hasNext()) {
            when (reader.nextName()) {
              "id" -> id = reader.nextStringOrEmpty()
              "uri" -> uri = reader.nextStringOrEmpty()
              "title" -> title = reader.nextStringOrEmpty()
              "displayName" -> displayName = reader.nextStringOrEmpty()
              "path" -> path = reader.nextStringOrEmpty().ifBlank { null }
              "durationMs" -> durationMs = reader.nextLongOrDefault(0L)
              "sizeBytes" -> sizeBytes = reader.nextLongOrDefault(0L)
              "dateAddedSec" -> dateAddedSec = reader.nextLongOrDefault(0L)
              "width" -> width = reader.nextIntOrDefault(0)
              "height" -> height = reader.nextIntOrDefault(0)
              "mimeType" -> mimeType = reader.nextStringOrEmpty()
              "bucketName" -> bucketName = reader.nextStringOrEmpty()
              "thumbnailUri" -> thumbnailUri = reader.nextStringOrEmpty()
              "relativePath" -> relativePath = reader.nextStringOrEmpty()
              "volumeName" -> volumeName = reader.nextStringOrEmpty()
              "dateModifiedSec" -> dateModifiedSec = reader.nextLongOrDefault(0L)
              "generationAdded" -> generationAdded = reader.nextLongOrDefault(0L)
              "generationModified" -> generationModified = reader.nextLongOrDefault(0L)
              "contentSha256" -> contentSha256 = reader.nextStringOrEmpty().ifBlank { null }
              "isAccessible" -> isAccessible = reader.nextBooleanOrDefault(true)
              else -> reader.skipValue()
            }
          }
          reader.endObject()
          if (id.isNotBlank() && uri.isNotBlank()) {
            loaded.add(
              VideoItem(
                id = id,
                uri = uri,
                title = title,
                displayName = displayName,
                path = path,
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                dateAddedSec = dateAddedSec,
                width = width,
                height = height,
                mimeType = mimeType,
                bucketName = bucketName,
                thumbnailUri = thumbnailUri,
                relativePath = relativePath,
                volumeName = volumeName,
                dateModifiedSec = dateModifiedSec,
                generationAdded = generationAdded,
                generationModified = generationModified,
                contentSha256 = contentSha256,
                isAccessible = isAccessible,
              )
            )
          }
        }
        reader.endArray()
      }
      if (lastSavedVideoSnapshot == null) {
        lastSavedVideoSnapshot = loaded
      }
      loaded
    }.getOrDefault(emptyList())
  }

  suspend fun scanVideos(context: Context): List<VideoItem> {
    return scanVideosWithSync(
      context = context,
      savedVolumeStates = emptyMap(),
      existingVideos = emptyList(),
      forceFullReconcile = true,
    ).videos
  }

  suspend fun scanVideosWithSync(
    context: Context,
    savedVolumeStates: Map<String, VolumeSyncState>,
    existingVideos: List<VideoItem>,
    forceFullReconcile: Boolean = false,
  ): VideoSyncScanResult = withContext(Dispatchers.IO) {
    coroutineContext.ensureActive()
    val accessState = getVideoAccessState(context)
    if (accessState == VideoAccessState.DENIED) {
      return@withContext VideoSyncScanResult(
        videos = emptyList(),
        connectedVolumes = emptySet(),
        fullReconciledVolumes = emptySet(),
        updatedVolumeStates = savedVolumeStates,
        versionChanged = false,
        accessState = accessState,
      )
    }

    val resolver = context.contentResolver
    val thumbDir = File(context.cacheDir, "video_thumbnails").apply { mkdirs() }
    val (existingThumbNames, _) = indexNonEmptyFiles(thumbDir, prefix = "video_thumb_", suffix = ".jpg")
    val thumbDirUriPrefix = "${Uri.fromFile(thumbDir)}/"

    val updatedVolumeStates = savedVolumeStates.toMutableMap()
    val existingByUri = HashMap<String, VideoItem>(existingVideos.size * 2)
    for (v in existingVideos) {
      existingByUri[v.uri] = v
    }
    val allResults = LinkedHashMap<String, VideoItem>(existingVideos.size.coerceAtLeast(32))
    val connectedVolumes = LinkedHashSet<String>()
    val fullReconciledVolumes = LinkedHashSet<String>()
    var anyVersionChanged = false

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }
        .getOrDefault(setOf(MediaStore.VOLUME_EXTERNAL))
      connectedVolumes.addAll(volumes)

      for (vol in volumes) {
        coroutineContext.ensureActive()
        val collectionUri = MediaStore.Video.Media.getContentUri(vol)
        val currentVersion = runCatching { MediaStore.getVersion(context, vol) }.getOrNull().orEmpty()
        val currentGen = runCatching { MediaStore.getGeneration(context, vol) }.getOrNull() ?: 0L
        val prevState = savedVolumeStates[vol]
        val versionStable = prevState != null &&
          prevState.version.isNotBlank() &&
          prevState.version == currentVersion

        if (prevState != null && prevState.version.isNotBlank() && prevState.version != currentVersion) {
          anyVersionChanged = true
        }

        val canUseIncremental = prevState != null && versionStable && prevState.lastGeneration > 0L && !forceFullReconcile
        if (canUseIncremental && prevState != null) {
          val prevGen = prevState.lastGeneration
          val deltaSelection =
            "${MediaStore.MediaColumns.GENERATION_ADDED} > ? OR ${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?"
          val deltaArgs = arrayOf(prevGen.toString(), prevGen.toString())
          val deltaVideos = queryVideoCollection(
            resolver = resolver,
            collectionUri = collectionUri,
            volumeName = vol,
            existingThumbNames = existingThumbNames,
            thumbDirUriPrefix = thumbDirUriPrefix,
            selection = deltaSelection,
            selectionArgs = deltaArgs,
          ).orEmpty()
          val deltaByUri = HashMap<String, VideoItem>(deltaVideos.size * 2)
          for (v in deltaVideos) {
            deltaByUri[v.uri] = v
          }

          if (accessState == VideoAccessState.FULL) {
            val presentUris = queryPresentUris(resolver, collectionUri)
            if (presentUris != null) {
              fullReconciledVolumes.add(vol)
              for (uriStr in presentUris) {
                coroutineContext.ensureActive()
                val item = deltaByUri[uriStr]
                  ?: existingByUri[uriStr]?.let { existing ->
                    if (existing.thumbnailUri.isBlank()) {
                      val expectedName = "video_thumb_${vol}_${existing.uri.substringAfterLast('/')}.jpg"
                      if (expectedName in existingThumbNames) {
                        existing.copy(thumbnailUri = "$thumbDirUriPrefix$expectedName")
                      } else {
                        existing
                      }
                    } else {
                      existing
                    }
                  }
                  ?: querySingleVideoByUri(
                    resolver = resolver,
                    itemUri = Uri.parse(uriStr),
                    volumeName = vol,
                    existingThumbNames = existingThumbNames,
                    thumbDirUriPrefix = thumbDirUriPrefix,
                  )
                if (item != null) {
                  allResults[item.uri] = item
                }
              }
            }
          } else {
            for (v in existingVideos) {
              if (v.volumeName.ifBlank { vol } == vol) {
                allResults[v.uri] = v
              }
            }
            for (v in deltaVideos) {
              allResults[v.uri] = v
            }
          }
        } else {
          val queried = queryVideoCollection(
            resolver = resolver,
            collectionUri = collectionUri,
            volumeName = vol,
            existingThumbNames = existingThumbNames,
            thumbDirUriPrefix = thumbDirUriPrefix,
            selection = null,
            selectionArgs = null,
          )
          if (queried != null) {
            for (v in queried) {
              allResults[v.uri] = v
            }
            if (accessState == VideoAccessState.FULL) {
              fullReconciledVolumes.add(vol)
            }
          }
        }

        updatedVolumeStates[vol] = VolumeSyncState(
          version = currentVersion,
          lastGeneration = maxOf(currentGen, prevState?.lastGeneration ?: 0L),
        )
      }
    } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
      val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }
        .getOrDefault(setOf(MediaStore.VOLUME_EXTERNAL))
      connectedVolumes.addAll(volumes)

      for (vol in volumes) {
        coroutineContext.ensureActive()
        val collectionUri = MediaStore.Video.Media.getContentUri(vol)
        val currentVersion = runCatching { MediaStore.getVersion(context, vol) }.getOrNull().orEmpty()
        val prevState = savedVolumeStates[vol]
        if (prevState != null && prevState.version.isNotBlank() && prevState.version != currentVersion) {
          anyVersionChanged = true
        }
        val queried = queryVideoCollection(
          resolver = resolver,
          collectionUri = collectionUri,
          volumeName = vol,
          existingThumbNames = existingThumbNames,
          thumbDirUriPrefix = thumbDirUriPrefix,
          selection = null,
          selectionArgs = null,
        )
        if (queried != null) {
          for (v in queried) {
            allResults[v.uri] = v
          }
          if (accessState == VideoAccessState.FULL) {
            fullReconciledVolumes.add(vol)
          }
        }
        updatedVolumeStates[vol] = VolumeSyncState(version = currentVersion, lastGeneration = 0L)
      }
    } else {
      val vol = VideoIdentityEngine.DEFAULT_VOLUME
      connectedVolumes.add(vol)
      val currentVersion = runCatching { MediaStore.getVersion(context) }.getOrNull().orEmpty()
      val prevState = savedVolumeStates[vol]
      if (prevState != null && prevState.version.isNotBlank() && prevState.version != currentVersion) {
        anyVersionChanged = true
      }
      val queried = queryVideoCollection(
        resolver = resolver,
        collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        volumeName = vol,
        existingThumbNames = existingThumbNames,
        thumbDirUriPrefix = thumbDirUriPrefix,
        selection = null,
        selectionArgs = null,
      )
      if (queried != null) {
        for (v in queried) {
          allResults[v.uri] = v
        }
        if (accessState == VideoAccessState.FULL) {
          fullReconciledVolumes.add(vol)
        }
      }
      updatedVolumeStates[vol] = VolumeSyncState(version = currentVersion, lastGeneration = 0L)
    }

    coroutineContext.ensureActive()
    val list = allResults.values.toList()
    val videoCacheMissing = !File(File(context.filesDir, CACHE_DIR), VIDEO_CACHE_FILE).exists()
    if (lastSavedVideoSnapshot != list || videoCacheMissing) {
      saveVideoCache(context, list)
    }
    VideoSyncScanResult(
      videos = list,
      connectedVolumes = connectedVolumes,
      fullReconciledVolumes = fullReconciledVolumes,
      updatedVolumeStates = updatedVolumeStates,
      versionChanged = anyVersionChanged,
      accessState = accessState,
    )
  }

  private suspend fun queryPresentUris(
    resolver: ContentResolver,
    collectionUri: Uri,
  ): List<String>? {
    val baseUriPrefix = "$collectionUri/"
    return runCatching {
      val uris = ArrayList<String>(128)
      val seen = HashSet<Long>(128)
      resolver.query(
        collectionUri,
        arrayOf(MediaStore.Video.Media._ID),
        null,
        null,
        null,
      )?.use { cursor ->
        if (cursor.count > 0) uris.ensureCapacity(cursor.count)
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        var rowIdx = 0
        while (cursor.moveToNext()) {
          if ((rowIdx and 63) == 0) coroutineContext.ensureActive()
          rowIdx++
          val id = cursor.getLong(idCol)
          if (id > 0L && seen.add(id)) {
            uris.add("$baseUriPrefix$id")
          }
        }
      } ?: return null
      uris
    }.getOrNull()
  }

  private suspend fun querySingleVideoByUri(
    resolver: ContentResolver,
    itemUri: Uri,
    volumeName: String,
    existingThumbNames: Set<String>,
    thumbDirUriPrefix: String,
  ): VideoItem? {
    return queryVideoCollection(
      resolver = resolver,
      collectionUri = itemUri,
      volumeName = volumeName,
      existingThumbNames = existingThumbNames,
      thumbDirUriPrefix = thumbDirUriPrefix,
      selection = null,
      selectionArgs = null,
    )?.firstOrNull()
  }

  private suspend fun queryVideoCollection(
    resolver: ContentResolver,
    collectionUri: Uri,
    volumeName: String,
    existingThumbNames: Set<String>,
    thumbDirUriPrefix: String,
    selection: String?,
    selectionArgs: Array<String>?,
  ): List<VideoItem>? {
    val projection = mutableListOf(
      MediaStore.Video.Media._ID,
      MediaStore.Video.Media.TITLE,
      MediaStore.Video.Media.DISPLAY_NAME,
      MediaStore.Video.Media.DATA,
      MediaStore.Video.Media.DURATION,
      MediaStore.Video.Media.SIZE,
      MediaStore.Video.Media.DATE_ADDED,
      MediaStore.Video.Media.DATE_MODIFIED,
      MediaStore.Video.Media.WIDTH,
      MediaStore.Video.Media.HEIGHT,
      MediaStore.Video.Media.MIME_TYPE,
    ).apply {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        add(MediaStore.Video.Media.RELATIVE_PATH)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        add(MediaStore.MediaColumns.GENERATION_ADDED)
        add(MediaStore.MediaColumns.GENERATION_MODIFIED)
      }
    }.toTypedArray()

    return runCatching {
      val result = ArrayList<VideoItem>(64)
      val seenIds = HashSet<Long>(64)
      resolver.query(
        collectionUri,
        projection,
        selection,
        selectionArgs,
        "${MediaStore.Video.Media.DATE_ADDED} DESC"
      )?.use { cursor ->
        if (cursor.count > 0) result.ensureCapacity(cursor.count)
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
        val dispCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
        val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
        val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
        val dateModCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
        val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
        val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
        val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        } else -1
        val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
        } else -1
        val genAddedCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          cursor.getColumnIndex(MediaStore.MediaColumns.GENERATION_ADDED)
        } else -1
        val genModCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          cursor.getColumnIndex(MediaStore.MediaColumns.GENERATION_MODIFIED)
        } else -1

        val baseCollectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          MediaStore.Video.Media.getContentUri(volumeName)
        } else {
          MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val baseCollectionPrefix = "$baseCollectionUri/"

        var rowIdx = 0
        while (cursor.moveToNext()) {
          if ((rowIdx and 63) == 0) coroutineContext.ensureActive()
          rowIdx++

          val id = cursor.getLong(idCol)
          if (id <= 0L || !seenIds.add(id)) continue
          val duration = cursor.getLong(durCol).coerceAtLeast(0L)
          val idStr = id.toString()
          val contentUriString = "$baseCollectionPrefix$idStr"

          val itemId = "$volumeName:$idStr"
          val newThumbName = "video_thumb_${sanitizeThumbKey(itemId)}.jpg"
          val legacyThumbName = "video_thumb_${volumeName}_$idStr.jpg"
          val thumbUri = when {
            newThumbName in existingThumbNames -> "$thumbDirUriPrefix$newThumbName"
            legacyThumbName in existingThumbNames -> "$thumbDirUriPrefix$legacyThumbName"
            else -> ""
          }

          result.add(
            VideoItem(
              id = itemId,
              uri = contentUriString,
              title = cursor.getString(titleCol).orEmpty(),
              displayName = cursor.getString(dispCol).orEmpty(),
              path = if (dataCol >= 0) cursor.getString(dataCol)?.takeIf { it.isNotBlank() } else null,
              durationMs = duration,
              sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
              dateAddedSec = cursor.getLong(dateCol).coerceAtLeast(0L),
              width = cursor.getInt(widthCol).coerceAtLeast(0),
              height = cursor.getInt(heightCol).coerceAtLeast(0),
              mimeType = cursor.getString(mimeCol).orEmpty(),
              bucketName = if (bucketCol >= 0) cursor.getString(bucketCol).orEmpty() else "",
              thumbnailUri = thumbUri,
              relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else "",
              volumeName = volumeName,
              dateModifiedSec = if (dateModCol >= 0) cursor.getLong(dateModCol).coerceAtLeast(0L) else 0L,
              generationAdded = if (genAddedCol >= 0) cursor.getLong(genAddedCol).coerceAtLeast(0L) else 0L,
              generationModified = if (genModCol >= 0) cursor.getLong(genModCol).coerceAtLeast(0L) else 0L,
            )
          )
        }
      } ?: return null
      result
    }.getOrNull()
  }

  private fun saveBitmapToFile(bmp: Bitmap, dest: File): Boolean {
    return runCatching {
      FileOutputStream(dest).use { out ->
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
      }
      dest.exists() && dest.length() > 0L
    }.getOrDefault(false)
  }

  private fun saveAudioCache(context: Context, tracks: List<AudioTrack>) {
    val writeToken = audioCacheWriteSeq.incrementAndGet()
    runCatching {
      val dir = File(context.filesDir, CACHE_DIR).apply { mkdirs() }
      val target = File(dir, AUDIO_CACHE_FILE)
      val tmp = File(dir, "$AUDIO_CACHE_FILE.$writeToken.tmp")
      JsonWriter(BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), StandardCharsets.UTF_8), 32768)).use { writer ->
        writer.beginArray()
        for (i in tracks.indices) {
          val t = tracks[i]
          writer.beginObject()
          writer.name("id").value(t.id)
          writer.name("uri").value(t.uri)
          writer.name("title").value(t.title)
          writer.name("artist").value(t.artist)
          writer.name("album").value(t.album)
          writer.name("albumId").value(t.albumId)
          writer.name("albumArtUri").value(t.albumArtUri)
          writer.name("durationMs").value(t.durationMs)
          writer.name("displayName").value(t.displayName)
          writer.name("path").value(t.path ?: "")
          writer.name("dateAddedSec").value(t.dateAddedSec)
          writer.name("sizeBytes").value(t.sizeBytes)
          writer.endObject()
        }
        writer.endArray()
      }
      if (commitTempFile(tmp, target)) {
        lastSavedAudioSnapshot = tracks
      } else if (tmp.exists()) {
        tmp.delete()
      }
    }
  }

  private fun saveVideoCache(context: Context, videos: List<VideoItem>) {
    val writeToken = videoCacheWriteSeq.incrementAndGet()
    runCatching {
      val dir = File(context.filesDir, CACHE_DIR).apply { mkdirs() }
      val target = File(dir, VIDEO_CACHE_FILE)
      val tmp = File(dir, "$VIDEO_CACHE_FILE.$writeToken.tmp")
      JsonWriter(BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), StandardCharsets.UTF_8), 32768)).use { writer ->
        writer.beginArray()
        for (i in videos.indices) {
          val v = videos[i]
          writer.beginObject()
          writer.name("id").value(v.id)
          writer.name("uri").value(v.uri)
          writer.name("title").value(v.title)
          writer.name("displayName").value(v.displayName)
          writer.name("path").value(v.path ?: "")
          writer.name("durationMs").value(v.durationMs)
          writer.name("sizeBytes").value(v.sizeBytes)
          writer.name("dateAddedSec").value(v.dateAddedSec)
          writer.name("width").value(v.width.toLong())
          writer.name("height").value(v.height.toLong())
          writer.name("mimeType").value(v.mimeType)
          writer.name("bucketName").value(v.bucketName)
          writer.name("thumbnailUri").value(v.thumbnailUri)
          writer.name("relativePath").value(v.relativePath)
          writer.name("volumeName").value(v.volumeName)
          writer.name("dateModifiedSec").value(v.dateModifiedSec)
          writer.name("generationAdded").value(v.generationAdded)
          writer.name("generationModified").value(v.generationModified)
          writer.name("contentSha256").value(v.contentSha256 ?: "")
          writer.name("isAccessible").value(v.isAccessible)
          writer.endObject()
        }
        writer.endArray()
      }
      if (commitTempFile(tmp, target)) {
        lastSavedVideoSnapshot = videos
      } else if (tmp.exists()) {
        tmp.delete()
      }
    }
  }

  private suspend fun runDeduplicatedMediaWork(
    map: ConcurrentHashMap<String, InFlightMediaWork>,
    key: String,
    block: suspend CoroutineScope.() -> File?,
  ): File? {
    while (true) {
      coroutineContext.ensureActive()
      val existing = map[key]
      if (existing != null) {
        val joined = synchronized(existing) {
          if (existing.deferred.isCancelled) {
            false
          } else {
            existing.waiters.incrementAndGet()
            true
          }
        }
        if (!joined) {
          map.remove(key, existing)
          continue
        }
        return awaitWithWaiterCleanup(map, key, existing)
      }

      val work = InFlightMediaWork(
        deferred = mediaWorkScope.async(start = CoroutineStart.LAZY) {
          block()
        },
        waiters = AtomicInteger(1),
      )
      val raced = map.putIfAbsent(key, work)
      if (raced != null) {
        work.deferred.cancel()
        continue
      }
      work.deferred.invokeOnCompletion {
        map.remove(key, work)
      }
      work.deferred.start()
      return awaitWithWaiterCleanup(map, key, work)
    }
  }

  private suspend fun awaitWithWaiterCleanup(
    map: ConcurrentHashMap<String, InFlightMediaWork>,
    key: String,
    work: InFlightMediaWork,
  ): File? {
    return try {
      work.deferred.await()
    } finally {
      synchronized(work) {
        if (work.waiters.decrementAndGet() <= 0 && !work.deferred.isCompleted) {
          map.remove(key, work)
          work.deferred.cancel()
        }
      }
    }
  }

  private fun indexNonEmptyFiles(
    dir: File,
    prefix: String,
    suffix: String,
  ): Pair<HashSet<String>, Long> {
    val files = dir.listFiles() ?: return HashSet<String>(0) to 0L
    val names = HashSet<String>(files.size)
    var hash = 17L
    for (file in files) {
      val name = file.name
      if (file.isFile &&
        name.startsWith(prefix) &&
        name.endsWith(suffix) &&
        file.length() > 0L
      ) {
        names.add(name)
        hash = 31L * hash + name.hashCode().toLong()
      }
    }
    return names to (hash xor (names.size.toLong() shl 32))
  }

  private fun commitTempFile(tmp: File, dest: File): Boolean {
    if (!tmp.exists() || tmp.length() <= 0L) return false
    if (tmp.renameTo(dest)) return true
    if (dest.exists()) dest.delete()
    return tmp.renameTo(dest)
  }

  private fun sanitizeThumbKey(raw: String): String {
    return raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
  }

  private fun videoThumbnailCacheFile(thumbDir: File, id: String, uri: String): File {
    val safeKey = sanitizeThumbKey(id).ifBlank { uri.hashCode().toString() }
    return File(thumbDir, "video_thumb_$safeKey.jpg")
  }

  private fun computeAudioArtSignature(track: AudioTrack): String {
    return "${track.uri}|${track.sizeBytes}|${track.dateAddedSec}"
  }

  private fun computeVideoThumbSignature(video: VideoItem): String {
    return "${video.uri}|${video.sizeBytes}|${video.dateModifiedSec}|${video.generationModified}"
  }

  private fun JsonReader.nextStringOrEmpty(): String {
    return if (peek() == JsonToken.NULL) {
      nextNull()
      ""
    } else {
      nextString().orEmpty()
    }
  }

  private fun JsonReader.nextLongOrDefault(default: Long): Long {
    return if (peek() == JsonToken.NULL) {
      nextNull()
      default
    } else {
      nextLong()
    }
  }

  private fun JsonReader.nextIntOrDefault(default: Int): Int {
    return if (peek() == JsonToken.NULL) {
      nextNull()
      default
    } else {
      nextInt()
    }
  }

  private fun JsonReader.nextBooleanOrDefault(default: Boolean): Boolean {
    return if (peek() == JsonToken.NULL) {
      nextNull()
      default
    } else {
      nextBoolean()
    }
  }
}
