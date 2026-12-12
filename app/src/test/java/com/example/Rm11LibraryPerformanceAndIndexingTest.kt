package com.example

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.MediaStoreRepository
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.data.model.SortDirection
import com.example.data.model.TrackSortOrder
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.SonvaMediaBitmapLoader
import com.example.ui.viewmodel.SonvaLibraryViewModel
import com.example.ui.viewmodel.VideoOrderCoordinator
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureNanoTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Rm11LibraryPerformanceAndIndexingTest {

  private lateinit var app: Application
  private lateinit var mediaProvider: FakeMediaStoreProvider
  private val createdStores = mutableListOf<ViewModelStore>()

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    Shadows.shadowOf(app).grantPermissions(
      Manifest.permission.READ_MEDIA_AUDIO,
      Manifest.permission.READ_MEDIA_VIDEO,
      Manifest.permission.READ_EXTERNAL_STORAGE,
    )
    mediaProvider = FakeMediaStoreProvider().apply {
      attachInfo(app, ProviderInfo().apply { authority = "media" })
    }
    ShadowContentResolver.registerProviderInternal("media", mediaProvider)

    clearRuntimeAndDiskCaches()
    UserPreferencesRepository.setInstanceForTesting(null)
    MediaEngineHolder.resetForTesting()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }

  @After
  fun tearDown() {
    createdStores.forEach { it.clear() }
    createdStores.clear()
    MediaStoreRepository.resetRuntimeCachesForTesting(app)
    SonvaMediaBitmapLoader.clearMemoryCacheForTesting()
    MediaEngineHolder.resetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    clearRuntimeAndDiskCaches()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }

  private fun clearRuntimeAndDiskCaches() {
    MediaStoreRepository.resetRuntimeCachesForTesting(app)
    SonvaMediaBitmapLoader.clearMemoryCacheForTesting()
    File(app.filesDir, "sonva_media_cache").deleteRecursively()
    File(app.cacheDir, "album_art").deleteRecursively()
    File(app.cacheDir, "video_thumbnails").deleteRecursively()
    app.getSharedPreferences("sonva_thumb_sigs_v1", Context.MODE_PRIVATE).edit().clear().commit()
    app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
  }

  private fun createViewModel(): SonvaLibraryViewModel {
    val store = ViewModelStore()
    createdStores += store
    val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
    val vm = ViewModelProvider(store, factory)[SonvaLibraryViewModel::class.java]
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    return vm
  }

  private fun <T> awaitFlow(
    flow: StateFlow<T>,
    timeoutMs: Long = 10_000L,
    predicate: (T) -> Boolean,
  ): T {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      val value = flow.value
      if (predicate(value)) return value
      Thread.sleep(10L)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    val finalValue = flow.value
    assertTrue("Timed out waiting for StateFlow condition; last value=$finalValue", predicate(finalValue))
    return finalValue
  }

  private fun awaitJob(job: Job, timeoutMs: Long = 10_000L) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!job.isCompleted && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10L)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue("Timed out waiting for coroutine Job completion", job.isCompleted)
  }

  private fun <T> awaitFuture(future: ListenableFuture<T>, timeoutMs: Long = 10_000L): T {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!future.isDone && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10L)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    return future.get(1L, TimeUnit.SECONDS)
  }

  private fun seedAudioLibrary(
    count: Int,
    duplicateRows: Int = 0,
    shortClipRows: Int = 0,
    artFilesCount: Int = 0,
  ) {
    val artDir = File(app.cacheDir, "album_art").apply { mkdirs() }
    val rows = ArrayList<FakeAudioRow>(count + duplicateRows + shortClipRows)
    for (i in 1..count) {
      val id = i.toLong()
      val artistIdx = (i % 50) + 1
      val albumIdx = (i % 80) + 1
      rows += FakeAudioRow(
        id = id,
        title = "Track ${i.toString().padStart(4, '0')}",
        artist = "Artist $artistIdx",
        album = "Album $albumIdx",
        albumId = (albumIdx + 100).toLong(),
        durationMs = 180_000L + (i % 90) * 1000L,
        displayName = "track_$i.mp3",
        data = "/storage/emulated/0/Music/track_$i.mp3",
        dateAddedSec = 1_700_000_000L + i,
        sizeBytes = 4_000_000L + i * 1024L,
        isMusic = 1,
      )
      if (i <= artFilesCount) {
        File(artDir, "audio_art_$i.jpg").writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2))
      }
    }
    for (d in 1..duplicateRows) {
      rows += rows[d - 1]
    }
    for (s in 1..shortClipRows) {
      rows += FakeAudioRow(
        id = (count + 1000 + s).toLong(),
        title = "Short $s",
        artist = "FX",
        album = "Clips",
        albumId = 9999L,
        durationMs = 500L,
        displayName = "short_$s.mp3",
        data = "/storage/emulated/0/Music/short_$s.mp3",
        dateAddedSec = 1_700_010_000L + s,
        sizeBytes = 12_000L,
        isMusic = 1,
      )
    }
    mediaProvider.audioRows = rows
  }

  private fun seedVideoLibrary(count: Int, volume: String = "external") {
    val rows = ArrayList<FakeVideoRow>(count)
    for (i in 1..count) {
      rows += FakeVideoRow(
        id = i.toLong(),
        title = "Video ${i.toString().padStart(4, '0')}",
        displayName = "video_$i.mp4",
        data = "/storage/emulated/0/Movies/video_$i.mp4",
        durationMs = 60_000L + (i % 120) * 1000L,
        sizeBytes = 25_000_000L + (i % 40) * 1_000_000L,
        dateAddedSec = 1_700_100_000L + i,
        dateModifiedSec = 1_700_200_000L + i,
        width = 1920,
        height = 1080,
        mimeType = "video/mp4",
        bucketName = "Camera",
        relativePath = "Movies/",
        volumeName = volume,
      )
    }
    mediaProvider.videoRows = rows
  }

  private fun buildAudioTracks(count: Int): List<AudioTrack> = (1..count).map { i ->
    AudioTrack(
      id = i.toString(),
      uri = "content://media/external/audio/media/$i",
      title = "Track ${i.toString().padStart(4, '0')}",
      artist = "Artist ${(i % 50) + 1}",
      album = "Album ${(i % 80) + 1}",
      albumId = ((i % 80) + 100).toString(),
      albumArtUri = if (i <= 800) {
        "file://${File(File(app.cacheDir, "album_art"), "audio_art_$i.jpg").absolutePath}"
      } else {
        "content://media/external/audio/albumart/${(i % 80) + 100}"
      },
      durationMs = 180_000L + (i % 90) * 1000L,
      displayName = "track_$i.mp3",
      path = "/storage/emulated/0/Music/track_$i.mp3",
      dateAddedSec = 1_700_000_000L + i,
      sizeBytes = 4_000_000L + i * 1024L,
    )
  }

  private fun buildVideoItems(count: Int): List<VideoItem> = (1..count).map { i ->
    VideoItem(
      id = "external:$i",
      uri = "content://media/external/video/media/$i",
      title = "Video ${i.toString().padStart(4, '0')}",
      displayName = "video_$i.mp4",
      durationMs = 60_000L + (i % 120) * 1000L,
      sizeBytes = 25_000_000L + (i % 40) * 1_000_000L,
      dateAddedSec = 1_700_100_000L + i,
      dateModifiedSec = 1_700_200_000L + i,
      width = 1920,
      height = 1080,
      mimeType = "video/mp4",
      bucketName = "Camera",
    )
  }

  @Test
  fun largeLibraryAudioScan_indexesOver1500Tracks_deduplicatesAndFiltersShort_andSkipsUnchangedCacheRewrite() = runBlocking {
    seedAudioLibrary(count = 1600, duplicateRows = 50, shortClipRows = 30, artFilesCount = 800)

    val first = MediaStoreRepository.scanAudioWithResult(app)
    assertEquals(1600, first.tracks.size)
    assertTrue(first.tracksChanged)
    assertFalse(first.skippedByGeneration)

    val localArtCount = first.tracks.count { it.albumArtUri.startsWith("file://") }
    assertEquals(800, localArtCount)
    assertTrue(first.tracks.last().albumArtUri.startsWith("content://media/external/audio/albumart/"))

    val cacheFile = File(File(app.filesDir, "sonva_media_cache"), "audio_tracks_v1.json")
    assertTrue(cacheFile.exists() && cacheFile.length() > 0L)
    val initialModified = cacheFile.lastModified()

    val cached = MediaStoreRepository.loadCachedAudio(app)
    assertEquals(first.tracks, cached)

    Thread.sleep(20L)
    val second = MediaStoreRepository.scanAudioWithResult(app, forceFullScan = true)
    assertEquals(1600, second.tracks.size)
    assertFalse(second.tracksChanged)
    assertEquals(initialModified, cacheFile.lastModified())
  }

  @Test
  fun audioContentObserver_ignoresVideoMediaNotifications() = runBlocking {
    val audioEvents = AtomicInteger(0)
    val collectorStarted = CompletableDeferred<Unit>()
    val collectJob = launch(Dispatchers.IO) {
      collectorStarted.complete(Unit)
      MediaStoreRepository.observeAudioMediaChanges(app)
        .take(1)
        .toList()
        .let { audioEvents.addAndGet(it.size) }
    }
    collectorStarted.await()
    Thread.sleep(50L)
    Shadows.shadowOf(Looper.getMainLooper()).idle()

    // Notify Video MediaStore URI -> must NOT trigger audio observer
    app.contentResolver.notifyChange(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    Thread.sleep(50L)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertEquals(0, audioEvents.get())

    // Notify Audio MediaStore URI -> must trigger audio observer
    app.contentResolver.notifyChange(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null)
    awaitJob(collectJob)
    assertEquals(1, audioEvents.get())
  }

  @Test
  fun scanCancellationAndNewerScanPrecedence_andManualOrderPreservationAcrossRefresh() = runBlocking {
    val vm = createViewModel()
    vm.prefs.saveAllTracksOrder(emptyList())

    val slowGate = CompletableDeferred<Unit>()
    val slowStarted = CompletableDeferred<Unit>()
    val staleTracks = listOf(
      AudioTrack("stale", "content://media/external/audio/media/999", "Stale", "Old", "Album", durationMs = 120_000L),
    )
    val newerTracks = listOf(
      AudioTrack("1", "content://media/external/audio/media/1", "Alpha", "Art A", "Alb", durationMs = 120_000L),
      AudioTrack("2", "content://media/external/audio/media/2", "Beta", "Art B", "Alb", durationMs = 120_000L),
      AudioTrack("3", "content://media/external/audio/media/3", "Gamma", "Art C", "Alb", durationMs = 120_000L),
    )

    vm.audioScanOverrideForTesting = {
      slowStarted.complete(Unit)
      slowGate.await()
      staleTracks
    }
    val slowJob = vm.triggerAudioOnlyScan()
    withTimeout(5_000L) { slowStarted.await() }

    vm.audioScanOverrideForTesting = { newerTracks }
    val fastJob = vm.triggerAudioOnlyScan()
    awaitJob(fastJob)
    assertTrue(slowJob.isCancelled)

    // Unblock stale coroutine if suspended anywhere; newer tracks must remain intact
    slowGate.complete(Unit)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    val observedNewer = awaitFlow(vm.audioTracks) { it.map(AudioTrack::id) == listOf("1", "2", "3") }
    assertEquals(listOf("1", "2", "3"), observedNewer.map(AudioTrack::id))

    // Persist manual order [3, 1, 2]
    vm.prefs.saveAllTracksOrder(listOf("3", "1", "2"))
    // Activate filteredSortedTracks subscription and verify manual order applied
    val collectDisplay = launch(Dispatchers.Main.immediate) {
      vm.filteredSortedTracks.collect {}
    }
    val orderedInitial = awaitFlow(vm.filteredSortedTracks) { it.map(AudioTrack::id) == listOf("3", "1", "2") }
    assertEquals(listOf("3", "1", "2"), orderedInitial.map(AudioTrack::id))

    // Refresh MediaStore: drop "2" and add "4" -> preserved relative order [3, 1] followed by new "4"
    val refreshedTracks = listOf(
      AudioTrack("4", "content://media/external/audio/media/4", "Delta", "Art D", "Alb", durationMs = 120_000L),
      AudioTrack("1", "content://media/external/audio/media/1", "Alpha", "Art A", "Alb", durationMs = 120_000L),
      AudioTrack("3", "content://media/external/audio/media/3", "Gamma", "Art C", "Alb", durationMs = 120_000L),
    )
    vm.audioScanOverrideForTesting = { refreshedTracks }
    awaitJob(vm.triggerAudioOnlyScan())

    val orderedAfterRefresh = awaitFlow(vm.filteredSortedTracks) { it.map(AudioTrack::id) == listOf("3", "1", "4") }
    assertEquals(listOf("3", "1", "4"), orderedAfterRefresh.map(AudioTrack::id))

    collectDisplay.cancel()
    vm.prefs.saveAllTracksOrder(emptyList())
    vm.audioScanOverrideForTesting = null
  }

  @Test
  fun sortingCorrectness_searchPreservesManualOrder_videoSorts_andQueueCompatibility() {
    val t1 = AudioTrack("t1", "content://media/external/audio/media/1", "Alpha Dawn", "Zed", "Alb", durationMs = 100_000L)
    val t2 = AudioTrack("t2", "content://media/external/audio/media/2", "Alpha Echo", "Amy", "Alb", durationMs = 100_000L)
    val t3 = AudioTrack("t3", "content://media/external/audio/media/3", "Beta", "Bob", "Alb", durationMs = 100_000L)
    val manualOrder = listOf("t2", "t3", "t1")

    // Search in DEFAULT preserves manual ordering rank ([t2, t1])
    val searchDefault = SonvaLibraryViewModel.filterAndSortTracks(
      tracks = listOf(t1, t2, t3),
      query = "alpha",
      sort = TrackSortOrder.DEFAULT,
      savedOrder = manualOrder,
    )
    assertEquals(listOf("t2", "t1"), searchDefault.map { it.id })

    // TITLE sort orders alphabetically ([t1, t2, t3])
    val titleSorted = SonvaLibraryViewModel.filterAndSortTracks(
      tracks = listOf(t3, t2, t1),
      query = "",
      sort = TrackSortOrder.TITLE,
      savedOrder = manualOrder,
    )
    assertEquals(listOf("t1", "t2", "t3"), titleSorted.map { it.id })

    // ARTIST sort orders by displayArtist ([t2 (Amy), t3 (Bob), t1 (Zed)])
    val artistSorted = SonvaLibraryViewModel.filterAndSortTracks(
      tracks = listOf(t1, t2, t3),
      query = "",
      sort = TrackSortOrder.ARTIST,
      savedOrder = manualOrder,
    )
    assertEquals(listOf("t2", "t3", "t1"), artistSorted.map { it.id })

    // Strict-rank monotonic fast-path returns the exact same List reference
    val alreadyRanked = listOf(t2, t3, t1)
    val fastPathResult = SonvaLibraryViewModel.filterAndSortTracks(
      tracks = alreadyRanked,
      query = "",
      sort = TrackSortOrder.DEFAULT,
      savedOrder = manualOrder,
    )
    assertSame(alreadyRanked, fastPathResult)

    // Video sorting across all 5 fields
    val v1 = VideoItem("v1", "content://media/external/video/media/1", "Bravo", "b.mp4", durationMs = 20_000L, sizeBytes = 500L, dateAddedSec = 100L)
    val v2 = VideoItem("v2", "content://media/external/video/media/2", "Alpha", "a.mp4", durationMs = 50_000L, sizeBytes = 200L, dateAddedSec = 300L)
    val v3 = VideoItem("v3", "content://media/external/video/media/3", "Charlie", "c.mp4", durationMs = 10_000L, sizeBytes = 900L, dateAddedSec = 200L)
    val videoManual = listOf(v3.identityKey, v1.identityKey, v2.identityKey)

    assertEquals(
      listOf("v3", "v1", "v2"),
      VideoOrderCoordinator.filterAndSortVideos(
        listOf(v1, v2, v3),
        "",
        VideoSortSpec(VideoSortField.MANUAL_DEFAULT, SortDirection.ASCENDING),
        videoManual,
      ).map { it.id },
    )
    assertEquals(
      listOf("v2", "v3", "v1"),
      VideoOrderCoordinator.filterAndSortVideos(
        listOf(v1, v2, v3),
        "",
        VideoSortSpec(VideoSortField.DATE_ADDED, SortDirection.DESCENDING),
        videoManual,
      ).map { it.id },
    )
    assertEquals(
      listOf("v2", "v1", "v3"),
      VideoOrderCoordinator.filterAndSortVideos(
        listOf(v1, v2, v3),
        "",
        VideoSortSpec(VideoSortField.TITLE, SortDirection.ASCENDING),
        videoManual,
      ).map { it.id },
    )
    assertEquals(
      listOf("v2", "v1", "v3"),
      VideoOrderCoordinator.filterAndSortVideos(
        listOf(v1, v2, v3),
        "",
        VideoSortSpec(VideoSortField.DURATION, SortDirection.DESCENDING),
        videoManual,
      ).map { it.id },
    )
    assertEquals(
      listOf("v3", "v1", "v2"),
      VideoOrderCoordinator.filterAndSortVideos(
        listOf(v1, v2, v3),
        "",
        VideoSortSpec(VideoSortField.SIZE, SortDirection.DESCENDING),
        videoManual,
      ).map { it.id },
    )

    // Playback queue compatibility: prepareForAppLaunch -> loadQueue -> syncLibraryTrackMove
    MediaEngineHolder.prepareForAppLaunch(app)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    MediaEngineHolder.loadQueue(
      tracks = listOf(t1, t2, t3),
      source = QueueSource.ALL_SONGS,
      startIndex = 0,
      autoPlay = false,
    )
    val loadedState = awaitFlow(MediaEngineHolder.playbackState) { it.queue.size == 3 }
    assertEquals(listOf("t1", "t2", "t3"), loadedState.queue.map { it.id })

    val moveApplied = CompletableDeferred<Boolean>()
    MediaEngineHolder.syncLibraryTrackMove(
      movedTrackId = "t3",
      newLibraryOrderIds = listOf("t3", "t1", "t2"),
    ) { ok ->
      moveApplied.complete(ok)
    }
    val moveDeadline = System.currentTimeMillis() + 5_000L
    while (!moveApplied.isCompleted && System.currentTimeMillis() < moveDeadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10L)
    }
    assertTrue(moveApplied.isCompleted && moveApplied.getCompleted())
    assertEquals(listOf("t3", "t1", "t2"), MediaEngineHolder.playbackState.value.queue.map { it.id })
  }

  @Test
  @UnstableApi
  fun thumbnailDeduplication_cancellationSafety_signatureInvalidation_andBitmapLoaderCache() = runBlocking {
    val track = AudioTrack(
      id = "777",
      uri = "content://media/external/audio/media/777",
      title = "Artwork Song",
      artist = "Artist",
      album = "Album",
      durationMs = 200_000L,
      sizeBytes = 5_000_000L,
      dateAddedSec = 1_700_000_777L,
    )

    // 1. 8 concurrent calls -> 1 extractor invocation (LAZY deduplication)
    val extractorCalls = AtomicInteger(0)
    val gate = CompletableDeferred<Unit>()
    val started = CompletableDeferred<Unit>()
    MediaStoreRepository.trackArtExtractorForTesting = { _, _, destTmp ->
      extractorCalls.incrementAndGet()
      started.complete(Unit)
      gate.await()
      writeJpeg(destTmp, width = 1200, height = 1200)
      true
    }

    val results = coroutineScope {
      val deferreds = (1..8).map {
        async(Dispatchers.IO) { MediaStoreRepository.resolveTrackArtworkFile(app, track) }
      }
      withTimeout(5_000L) { started.await() }
      gate.complete(Unit)
      deferreds.awaitAll()
    }
    assertEquals(1, extractorCalls.get())
    assertTrue(results.all { it != null && it.exists() && it.length() > 0L })

    // 2. Single-waiter cancellation safety while 7 waiters remain active
    val track2 = track.copy(id = "778", uri = "content://media/external/audio/media/778")
    val calls2 = AtomicInteger(0)
    val started2 = CompletableDeferred<Unit>()
    val gate2 = CompletableDeferred<Unit>()
    MediaStoreRepository.trackArtExtractorForTesting = { _, _, destTmp ->
      calls2.incrementAndGet()
      started2.complete(Unit)
      gate2.await()
      writeJpeg(destTmp, width = 200, height = 200)
      true
    }
    coroutineScope {
      val firstJob = async(Dispatchers.IO) {
        MediaStoreRepository.resolveTrackArtworkFile(app, track2)
      }
      val others = (2..8).map {
        async(Dispatchers.IO) {
          MediaStoreRepository.resolveTrackArtworkFile(app, track2)
        }
      }
      withTimeout(5_000L) {
        started2.await()
        while (MediaStoreRepository.inFlightTrackArtWaiterCountForTesting(track2.id) < 8) {
          kotlinx.coroutines.delay(5L)
        }
      }
      firstJob.cancel()
      gate2.complete(Unit)
      val okResults = others.awaitAll()
      assertTrue(okResults.all { it != null && it.exists() })
    }
    assertEquals(1, calls2.get())

    // 3. All-waiters cancellation aborts extraction cleanly
    val track3 = track.copy(id = "779", uri = "content://media/external/audio/media/779")
    val cancelledObserved = CompletableDeferred<Boolean>()
    val started3 = CompletableDeferred<Unit>()
    val hang = CompletableDeferred<Unit>()
    MediaStoreRepository.trackArtExtractorForTesting = { _, _, _ ->
      started3.complete(Unit)
      try {
        hang.await()
        true
      } catch (ce: CancellationException) {
        cancelledObserved.complete(true)
        throw ce
      }
    }
    val doomed = launch(Dispatchers.IO) { MediaStoreRepository.resolveTrackArtworkFile(app, track3) }
    withTimeout(5_000L) { started3.await() }
    doomed.cancel()
    awaitJob(doomed)
    assertTrue(withTimeout(5_000L) { cancelledObserved.await() })

    // 4. Signature invalidation when sizeBytes changes re-runs extractor
    val updatedCalls = AtomicInteger(0)
    MediaStoreRepository.trackArtExtractorForTesting = { _, _, destTmp ->
      updatedCalls.incrementAndGet()
      writeJpeg(destTmp, width = 1200, height = 1200)
      true
    }
    val updatedTrack = track.copy(sizeBytes = track.sizeBytes + 512L)
    val updatedArt = MediaStoreRepository.resolveTrackArtworkFile(app, updatedTrack)
    assertNotNull(updatedArt)
    assertEquals(1, updatedCalls.get())

    // 5. SonvaMediaBitmapLoader scales <= 512px and hits LruCache on second call
    MediaEngineHolder.prepareForAppLaunch(app)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    MediaEngineHolder.loadQueue(listOf(updatedTrack), startIndex = 0, autoPlay = false)
    awaitFlow(MediaEngineHolder.playbackState) { it.queue.firstOrNull()?.id == updatedTrack.id }

    SonvaMediaBitmapLoader.clearMemoryCacheForTesting()
    val loader = SonvaMediaBitmapLoader(app)
    val artSchemeUri = Uri.Builder()
      .scheme(SonvaMediaBitmapLoader.SCHEME_TRACK_ART)
      .authority("track")
      .appendPath(updatedTrack.id)
      .build()

    val bmp1 = awaitFuture(loader.loadBitmap(artSchemeUri))
    assertTrue(bmp1.width <= 512 && bmp1.height <= 512)
    assertEquals(0, SonvaMediaBitmapLoader.memoryCacheHitCountForTesting())

    val bmp2 = awaitFuture(loader.loadBitmap(artSchemeUri))
    assertSame(bmp1, bmp2)
    assertEquals(1, SonvaMediaBitmapLoader.memoryCacheHitCountForTesting())
  }

  @Test
  @Config(sdk = [28])
  fun videoScanPreQ_skipsSynchronousThumbExtraction_andResolvesLazily() = runBlocking {
    seedVideoLibrary(count = 25, volume = "external")
    val thumbCalls = AtomicInteger(0)
    MediaStoreRepository.videoThumbExtractorForTesting = { _, _, destTmp ->
      thumbCalls.incrementAndGet()
      writeJpeg(destTmp, width = 320, height = 180)
      true
    }

    val scanResult = MediaStoreRepository.scanVideosWithSync(
      context = app,
      savedVolumeStates = emptyMap(),
      existingVideos = emptyList(),
      forceFullReconcile = true,
    )
    assertEquals(25, scanResult.videos.size)
    assertEquals(0, thumbCalls.get())

    val thumbFile = MediaStoreRepository.resolveVideoThumbnailFile(app, scanResult.videos.first())
    assertNotNull(thumbFile)
    assertTrue(thumbFile!!.exists() && thumbFile.length() > 0L)
    assertEquals(1, thumbCalls.get())
  }

  @Test
  fun largeLibraryAfterBenchmark_1600AudioTracksAnd500Videos() = runBlocking {
    seedAudioLibrary(count = 1600, artFilesCount = 800)

    val scanTimesMs = DoubleArray(3) { idx ->
      if (idx > 0) clearRuntimeAndDiskCaches()
      if (idx > 0) seedAudioLibrary(count = 1600, artFilesCount = 800)
      val ns = measureNanoTime {
        val res = MediaStoreRepository.scanAudio(app)
        assertEquals(1600, res.size)
      }
      ns / 1_000_000.0
    }
    val scanAvgMs = scanTimesMs.average()

    val coldCacheNs = measureNanoTime {
      val loaded = MediaStoreRepository.loadCachedAudio(app)
      assertEquals(1600, loaded.size)
    }
    val warmCacheMs = DoubleArray(3) {
      val ns = measureNanoTime {
        val loaded = MediaStoreRepository.loadCachedAudio(app)
        assertEquals(1600, loaded.size)
      }
      ns / 1_000_000.0
    }.average()

    val tracks1600 = buildAudioTracks(1600)
    val reversedIds = tracks1600.asReversed().map { it.id }
    val strictIds = tracks1600.map { it.id }

    // Warm up JIT slightly
    SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "", TrackSortOrder.TITLE, emptyList())

    val audioManualShuffleMs = (1..3).map {
      measureNanoTime {
        val sorted = SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "", TrackSortOrder.DEFAULT, reversedIds)
        assertEquals(1600, sorted.size)
      } / 1_000_000.0
    }.average()

    val audioManualFastPathMs = (1..3).map {
      measureNanoTime {
        val sorted = SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "", TrackSortOrder.DEFAULT, strictIds)
        assertSame(tracks1600, sorted)
      } / 1_000_000.0
    }.average()

    val audioTitleMs = (1..3).map {
      measureNanoTime {
        val sorted = SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "", TrackSortOrder.TITLE, emptyList())
        assertEquals(1600, sorted.size)
      } / 1_000_000.0
    }.average()

    val audioArtistMs = (1..3).map {
      measureNanoTime {
        val sorted = SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "", TrackSortOrder.ARTIST, emptyList())
        assertEquals(1600, sorted.size)
      } / 1_000_000.0
    }.average()

    val audioSearchMs = (1..3).map {
      measureNanoTime {
        val found = SonvaLibraryViewModel.filterAndSortTracks(tracks1600, "artist 4", TrackSortOrder.DEFAULT, reversedIds)
        assertTrue(found.isNotEmpty())
      } / 1_000_000.0
    }.average()

    // Measure 20 smart-list reads backed by cached background StateFlows
    val vm = createViewModel()
    vm.audioScanOverrideForTesting = { tracks1600 }
    val favSet = (1..200).map { it.toString() }.toSet()
    vm.prefs.syncFavorites(favSet)
    awaitJob(vm.triggerAudioOnlyScan())
    awaitFlow(vm.favoriteTracksState) { it.size == 200 }

    val smartLists20TicksMs = measureNanoTime {
      repeat(20) {
        val favs = vm.favoriteTracksState.value
        val most = vm.mostPlayedTracksState.value
        val recent = vm.recentlyPlayedTracksState.value
        assertEquals(200, favs.size)
        assertTrue(most.size >= 0 && recent.size >= 0)
      }
    } / 1_000_000.0

    val videos500 = buildVideoItems(500)
    val videoManualIds = videos500.asReversed().map { it.identityKey }
    val vidManualMs = measureNanoTime {
      val out = VideoOrderCoordinator.filterAndSortVideos(
        videos500,
        "",
        VideoSortSpec(VideoSortField.MANUAL_DEFAULT, SortDirection.ASCENDING),
        videoManualIds,
      )
      assertEquals(500, out.size)
    } / 1_000_000.0
    val vidTitleMs = measureNanoTime {
      val out = VideoOrderCoordinator.filterAndSortVideos(
        videos500,
        "",
        VideoSortSpec(VideoSortField.TITLE, SortDirection.ASCENDING),
        emptyList(),
      )
      assertEquals(500, out.size)
    } / 1_000_000.0
    val vidDateMs = measureNanoTime {
      val out = VideoOrderCoordinator.filterAndSortVideos(
        videos500,
        "",
        VideoSortSpec(VideoSortField.DATE_ADDED, SortDirection.DESCENDING),
        emptyList(),
      )
      assertEquals(500, out.size)
    } / 1_000_000.0

    println(
      String.format(
        Locale.US,
        "RM11_AFTER_BENCHMARK | scanAudio_avg_ms=%.2f | scan_runs=[%.2f,%.2f,%.2f] | " +
          "loadCachedAudio_cold_ms=%.2f | loadCachedAudio_warm_ms=%.2f | " +
          "audioManualShuffle_ms=%.2f | audioManualFastPath_ms=%.2f | audioTitle_ms=%.2f | " +
          "audioArtist_ms=%.2f | audioSearch_ms=%.2f | smartLists20Ticks_ms=%.2f | " +
          "vidManual_ms=%.2f | vidTitle_ms=%.2f | vidDate_ms=%.2f",
        scanAvgMs,
        scanTimesMs[0],
        scanTimesMs[1],
        scanTimesMs[2],
        coldCacheNs / 1_000_000.0,
        warmCacheMs,
        audioManualShuffleMs,
        audioManualFastPathMs,
        audioTitleMs,
        audioArtistMs,
        audioSearchMs,
        smartLists20TicksMs,
        vidManualMs,
        vidTitleMs,
        vidDateMs,
      )
    )

    vm.prefs.syncFavorites(emptySet())
    vm.audioScanOverrideForTesting = null
  }

  private fun writeJpeg(dest: File, width: Int, height: Int) {
    dest.parentFile?.mkdirs()
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(Color.MAGENTA)
    FileOutputStream(dest).use { out ->
      bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
    }
    bmp.recycle()
  }

  private data class FakeAudioRow(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val displayName: String,
    val data: String,
    val dateAddedSec: Long,
    val sizeBytes: Long,
    val isMusic: Int,
  )

  private data class FakeVideoRow(
    val id: Long,
    val title: String,
    val displayName: String,
    val data: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val bucketName: String,
    val relativePath: String,
    val volumeName: String,
  )

  private class FakeMediaStoreProvider : ContentProvider() {
    var audioRows: List<FakeAudioRow> = emptyList()
    var videoRows: List<FakeVideoRow> = emptyList()

    override fun onCreate(): Boolean = true

    override fun query(
      uri: Uri,
      projection: Array<out String>?,
      selection: String?,
      selectionArgs: Array<out String>?,
      sortOrder: String?,
    ): Cursor? {
      val path = uri.path.orEmpty()
      return when {
        path.contains("/audio/media") -> buildAudioCursor(projection)
        path.contains("/video/media") -> buildVideoCursor(projection)
        else -> null
      }
    }

    private fun buildAudioCursor(projection: Array<out String>?): Cursor {
      val cols = projection ?: arrayOf(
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
      val cursor = MatrixCursor(cols, audioRows.size)
      for (row in audioRows) {
        val values = Array<Any?>(cols.size) { idx ->
          when (cols[idx]) {
            MediaStore.Audio.Media._ID -> row.id
            MediaStore.Audio.Media.TITLE -> row.title
            MediaStore.Audio.Media.ARTIST -> row.artist
            MediaStore.Audio.Media.ALBUM -> row.album
            MediaStore.Audio.Media.ALBUM_ID -> row.albumId
            MediaStore.Audio.Media.DURATION -> row.durationMs
            MediaStore.Audio.Media.DISPLAY_NAME -> row.displayName
            MediaStore.Audio.Media.DATA -> row.data
            MediaStore.Audio.Media.DATE_ADDED -> row.dateAddedSec
            MediaStore.Audio.Media.SIZE -> row.sizeBytes
            MediaStore.Audio.Media.IS_MUSIC -> row.isMusic
            else -> null
          }
        }
        cursor.addRow(values)
      }
      return cursor
    }

    private fun buildVideoCursor(projection: Array<out String>?): Cursor {
      val cols = projection ?: arrayOf(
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
      )
      val cursor = MatrixCursor(cols, videoRows.size)
      for (row in videoRows) {
        val values = Array<Any?>(cols.size) { idx ->
          when (cols[idx]) {
            MediaStore.Video.Media._ID -> row.id
            MediaStore.Video.Media.TITLE -> row.title
            MediaStore.Video.Media.DISPLAY_NAME -> row.displayName
            MediaStore.Video.Media.DATA -> row.data
            MediaStore.Video.Media.DURATION -> row.durationMs
            MediaStore.Video.Media.SIZE -> row.sizeBytes
            MediaStore.Video.Media.DATE_ADDED -> row.dateAddedSec
            MediaStore.Video.Media.DATE_MODIFIED -> row.dateModifiedSec
            MediaStore.Video.Media.WIDTH -> row.width
            MediaStore.Video.Media.HEIGHT -> row.height
            MediaStore.Video.Media.MIME_TYPE -> row.mimeType
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME -> row.bucketName
            MediaStore.Video.Media.RELATIVE_PATH -> row.relativePath
            MediaStore.MediaColumns.GENERATION_ADDED -> 1L
            MediaStore.MediaColumns.GENERATION_MODIFIED -> 1L
            else -> null
          }
        }
        cursor.addRow(values)
      }
      return cursor
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
  }
}
