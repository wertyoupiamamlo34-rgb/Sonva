package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.data.media.MediaStoreRepository
import com.example.data.media.VideoSyncScanResult
import com.example.data.model.AppLanguage
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.SonvaMediaBitmapLoader
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.clearAlbumArtSignatureCacheForTesting
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.screens.VideoGridItemCard
import com.example.ui.screens.VideoListItemCard
import com.example.ui.screens.VideoQueueBottomSheet
import com.example.ui.screens.resolveVideoChromePalette
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.VideoLibraryController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class Rm11TargetedCorrectionsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  private lateinit var app: Application

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    MediaStoreRepository.resetRuntimeCachesForTesting(app)
    SonvaMediaBitmapLoader.clearMemoryCacheForTesting()
    clearAlbumArtSignatureCacheForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    File(app.cacheDir, "video_thumbnails").deleteRecursively()
    app.getSharedPreferences("sonva_thumb_sigs_v1", Context.MODE_PRIVATE).edit().clear().commit()
    Coil.setImageLoader(ImageLoader.Builder(app).build())
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }

  @After
  fun tearDown() {
    MediaStoreRepository.resetRuntimeCachesForTesting(app)
    SonvaMediaBitmapLoader.clearMemoryCacheForTesting()
    clearAlbumArtSignatureCacheForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    File(app.cacheDir, "video_thumbnails").deleteRecursively()
    app.getSharedPreferences("sonva_thumb_sigs_v1", Context.MODE_PRIVATE).edit().clear().commit()
    Coil.setImageLoader(ImageLoader.Builder(app).build())
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }

  private fun video(
    id: String,
    title: String = "Video $id",
    thumbnailUri: String = "",
    accessible: Boolean = true,
    sizeBytes: Long = 2_048L,
    dateModifiedSec: Long = 1_700_000_000L,
  ) = VideoItem(
    id = id,
    uri = "content://media/external/video/media/$id",
    title = title,
    displayName = "$title.mp4",
    durationMs = 60_000L,
    sizeBytes = sizeBytes,
    dateAddedSec = dateModifiedSec - 10L,
    dateModifiedSec = dateModifiedSec,
    width = 1920,
    height = 1080,
    volumeName = "external_primary",
    thumbnailUri = thumbnailUri,
    isAccessible = accessible,
    contentSha256 = "sha_$id",
  )

  private fun writeSolidPng(file: File, width: Int, height: Int, color: Int, lastModifiedMs: Long) {
    file.parentFile?.mkdirs()
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(color)
    FileOutputStream(file).use { out ->
      bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
      out.fd.sync()
    }
    bmp.recycle()
    file.setLastModified(lastModifiedMs)
  }

  private fun awaitUiCondition(
    timeoutMs: Long = 8_000L,
    message: String = "Timed out waiting for UI/Coil condition",
    condition: () -> Boolean,
  ) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeRule.waitForIdle()
      if (condition()) return
      Thread.sleep(10L)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    composeRule.waitForIdle()
    assertTrue(message, condition())
  }

  // ---------------------------------------------------------------------------
  // Correction 1: Video scan stale-result protection inside stateMutex
  // ---------------------------------------------------------------------------

  @Test
  fun `videoLibraryController stale scan inside stateMutex cannot overwrite newer scan and preserves order`() = runBlocking {
    val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val storeFile = tempFolder.newFile("sonva_rm11_sync_race.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = controllerScope) { storeFile }
    val repo = UserPreferencesRepository.createForTesting(app, dataStore)

    val initialOrder = listOf(
      "content://media/external/video/media/new_b",
      "content://media/external/video/media/new_a",
    )
    repo.saveVideoManualOrder(initialOrder)

    val controller = VideoLibraryController(
      context = app,
      prefs = repo,
      scope = controllerScope,
      hashCalculator = { uri -> "sha_of_$uri" },
      uriAccessibilityChecker = { true },
    )

    try {
      val scanCallCount = AtomicInteger(0)
      val scan1EnteredBeforeCommit = CountDownLatch(1)
      val releaseScan1BeforeCommit = CountDownLatch(1)
      val hookArmed = AtomicBoolean(true)
      val scan2OverrideCompleted = CountDownLatch(1)

      controller.onAfterReconcileBeforeCommitForTesting = {
        if (hookArmed.compareAndSet(true, false)) {
          scan1EnteredBeforeCommit.countDown()
          releaseScan1BeforeCommit.await(5, TimeUnit.SECONDS)
        }
      }

      controller.videoSyncScanOverrideForTesting = { _ ->
        when (scanCallCount.incrementAndGet()) {
          1 -> VideoSyncScanResult(
            videos = listOf(video("stale_1", title = "Stale Video")),
            connectedVolumes = setOf("external_primary"),
            fullReconciledVolumes = setOf("external_primary"),
            updatedVolumeStates = emptyMap(),
            versionChanged = false,
            accessState = VideoAccessState.FULL,
          )
          else -> {
            val res = VideoSyncScanResult(
              videos = listOf(
                video("new_a", title = "New Alpha"),
                video("new_b", title = "New Bravo"),
              ),
              connectedVolumes = setOf("external_primary"),
              fullReconciledVolumes = setOf("external_primary"),
              updatedVolumeStates = emptyMap(),
              versionChanged = false,
              accessState = VideoAccessState.FULL,
            )
            scan2OverrideCompleted.countDown()
            res
          }
        }
      }

      // Launch Scan 1 and pause right inside stateMutex after reconcileLibrary(), immediately before committing.
      val scan1Job = async(Dispatchers.Default) {
        controller.syncVideos(forceFullReconcile = true)
      }
      assertTrue(
        "Scan 1 must reach post-reconcile commit gate",
        scan1EnteredBeforeCommit.await(5, TimeUnit.SECONDS),
      )

      // Launch Scan 2 while Scan 1 holds stateMutex right before commit: Scan 2 increments videoSyncSeq to 2
      // and suspends waiting for stateMutex.
      val scan2Job = async(Dispatchers.Default) {
        controller.syncVideos(forceFullReconcile = true)
      }
      assertTrue(
        "Scan 2 must complete scan override and advance videoSyncSeq",
        scan2OverrideCompleted.await(5, TimeUnit.SECONDS),
      )

      // Release Scan 1 inside stateMutex -> revalidates videoSyncSeq (now 2 != 1) and aborts commit,
      // then releases stateMutex so Scan 2 proceeds and commits [new_a, new_b].
      Thread.sleep(40L)
      releaseScan1BeforeCommit.countDown()

      withTimeout(5_000L) {
        scan1Job.await()
        scan2Job.await()
      }

      // Allow StateFlow pipeline to emit final sorted list
      val deadline = System.currentTimeMillis() + 5_000L
      while (controller.displayedVideos.value.map { it.id } != listOf("new_b", "new_a") &&
        System.currentTimeMillis() < deadline
      ) {
        Thread.sleep(10L)
      }

      assertEquals(listOf("new_b", "new_a"), controller.displayedVideos.value.map { it.id })
      val committedIds = repo.getVideoIdentityRecordsSnapshot().map { it.lastKnownUri }
      assertFalse("Stale video record must not be persisted", committedIds.any { it.endsWith("/stale_1") })
      assertEquals(
        setOf(
          "content://media/external/video/media/new_a",
          "content://media/external/video/media/new_b",
        ),
        committedIds.toSet(),
      )
    } finally {
      controller.onAfterReconcileBeforeCommitForTesting = null
      controller.videoSyncScanOverrideForTesting = null
      controller.clearAllTasks()
      controllerScope.cancel()
    }
  }

  // ---------------------------------------------------------------------------
  // Correction 2: No synchronous File I/O in Compose, immediate reset & cancel
  // ---------------------------------------------------------------------------

  @Test
  fun `compose video cards and queue sheet resolve thumbnails off main thread reset immediately and cancel stale work`() {
    val thumbFileA = tempFolder.newFile("video_a_thumb.png").also {
      writeSolidPng(it, 16, 16, Color.GREEN, 1_700_000_001_000L)
    }
    val videoA = video("va", title = "Alpha Clip", thumbnailUri = Uri.fromFile(thumbFileA).toString())
    val videoB = video("vb", title = "Bravo Clip", thumbnailUri = "")

    val extractCallsForA = AtomicInteger(0)
    val extractCallsForB = AtomicInteger(0)
    val ranOnMainThread = AtomicBoolean(false)
    val bEntered = CountDownLatch(1)
    val releaseB = CompletableDeferred<Boolean>()
    val bCancelled = CountDownLatch(1)

    MediaStoreRepository.videoThumbExtractorForTesting = { _, item, outTmp ->
      if (Looper.getMainLooper().isCurrentThread) {
        ranOnMainThread.set(true)
      }
      when (item.id) {
        "va" -> {
          extractCallsForA.incrementAndGet()
          false
        }
        "vb" -> {
          extractCallsForB.incrementAndGet()
          bEntered.countDown()
          try {
            val proceed = releaseB.await()
            if (proceed) {
              writeSolidPng(outTmp, 16, 16, Color.BLUE, 1_700_000_002_000L)
            }
            proceed
          } catch (ce: CancellationException) {
            bCancelled.countDown()
            throw ce
          }
        }
        else -> false
      }
    }

    val recordedRequests = CopyOnWriteArrayList<ImageRequest>()
    val testImageLoader = ImageLoader.Builder(app)
      .components {
        add(
          Fetcher.Factory<File> { file, options, _ ->
            Fetcher {
              val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.GREEN)
              }
              DrawableResult(
                drawable = BitmapDrawable(options.context.resources, bmp),
                isSampled = false,
                dataSource = DataSource.DISK,
              )
            }
          },
        )
      }
      .eventListener(
        object : EventListener {
          override fun onStart(request: ImageRequest) {
            recordedRequests += request
          }
        },
      )
      .build()
    Coil.setImageLoader(testImageLoader)

    var currentListVideo by mutableStateOf(videoA)
    var showListCard by mutableStateOf(true)
    var showGridCard by mutableStateOf(false)
    var showQueueSheet by mutableStateOf(false)

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        val strings = LocalSonvaStrings.current
        val glass = LocalSonvaGlass.current
        val chrome = resolveVideoChromePalette(glass, MaterialTheme.colorScheme.primary)
        if (showListCard) {
          VideoListItemCard(
            video = currentListVideo,
            selectionMode = false,
            isSelected = false,
            isDragging = false,
            showDragHandle = false,
            onClick = {},
            onShare = {},
          )
        }
        if (showGridCard) {
          Box(modifier = androidx.compose.ui.Modifier.width(180.dp)) {
            VideoGridItemCard(
              video = videoA,
              isCompactThreeCol = false,
              selectionMode = false,
              isSelected = false,
              isDragging = false,
              onClick = {},
              onShare = {},
            )
          }
        }
        if (showQueueSheet) {
          VideoQueueBottomSheet(
            queue = listOf(videoA),
            currentIndex = 0,
            strings = strings,
            chrome = chrome,
            accent = MaterialTheme.colorScheme.primary,
            onSelectIndex = {},
            onDismiss = {},
          )
        }
      }
    }

    awaitUiCondition(message = "vlist thumbnail request should start") {
      recordedRequests.any { it.memoryCacheKey?.key?.startsWith("vlist:va:") == true }
    }
    assertEquals(0, extractCallsForA.get())

    // Switch item synchronously from videoA (which had a resolved file) to videoB (slow background extraction).
    // Immediately upon item change, resolvedThumbData must reset (no request for videoB emitted yet,
    // and no duplicate extractor calls).
    val requestsBeforeSwitch = recordedRequests.size
    composeRule.runOnUiThread {
      currentListVideo = videoB
    }
    composeRule.waitForIdle()

    assertTrue("videoB extraction should start on Dispatchers.IO", bEntered.await(5, TimeUnit.SECONDS))
    assertFalse("Extractor must never run on Main thread", ranOnMainThread.get())
    assertEquals("videoB extraction must only run once (no duplicate check)", 1, extractCallsForB.get())
    assertEquals(
      "No stale thumbnail request may fire for videoB before background resolution finishes",
      requestsBeforeSwitch,
      recordedRequests.size,
    )

    // Remove card while videoB extraction is still in-flight -> LaunchedEffect must cancel background work.
    composeRule.runOnUiThread {
      showListCard = false
    }
    composeRule.waitForIdle()
    assertTrue(
      "Removing card must cancel in-flight thumbnail extraction",
      bCancelled.await(5, TimeUnit.SECONDS),
    )

    // Verify VideoGridItemCard and VideoQueueBottomSheet also resolve off-main-thread cleanly
    val beforeGridCount = recordedRequests.size
    composeRule.runOnUiThread {
      showGridCard = true
    }
    awaitUiCondition(message = "vgrid thumbnail request should start") {
      recordedRequests.size > beforeGridCount &&
        recordedRequests.any { it.memoryCacheKey?.key?.startsWith("vgrid:va:") == true }
    }

    val beforeQueueCount = recordedRequests.size
    composeRule.runOnUiThread {
      showGridCard = false
      showQueueSheet = true
    }
    composeRule.onNodeWithTag("video_queue_sheet").assertIsDisplayed()
    awaitUiCondition(message = "vqueue thumbnail request should start") {
      recordedRequests.size > beforeQueueCount &&
        recordedRequests.any { it.memoryCacheKey?.key?.startsWith("vqueue:va:") == true }
    }
    assertFalse(ranOnMainThread.get())
  }

  // ---------------------------------------------------------------------------
  // Correction 3a: SonvaMediaBitmapLoader last-waiter cancellation vs new-waiter race
  // ---------------------------------------------------------------------------

  @Test
  fun `bitmapLoader last waiter cancellation race prevents new waiter from joining cancelled future`() {
    val loader = SonvaMediaBitmapLoader(app)
    val uri = Uri.parse("https://example.local/race_art.jpg")

    val loadCount = AtomicInteger(0)
    val call1Started = CountDownLatch(1)
    val releaseCall1 = CountDownLatch(1)
    val call2Started = CountDownLatch(1)
    val releaseCall2 = CountDownLatch(1)

    val hookEntered = CountDownLatch(1)
    val releaseHook = CountDownLatch(1)
    val hookFiredOnce = AtomicBoolean(false)

    val bmp1 = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val bmp2 = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

    loader.internalLoaderForTesting = {
      val idx = loadCount.incrementAndGet()
      if (idx == 1) {
        call1Started.countDown()
        releaseCall1.await(5, TimeUnit.SECONDS)
        bmp1
      } else {
        call2Started.countDown()
        releaseCall2.await(5, TimeUnit.SECONDS)
        bmp2
      }
    }

    loader.onBeforeInFlightCancelRemoveForTesting = {
      if (hookFiredOnce.compareAndSet(false, true)) {
        hookEntered.countDown()
        releaseHook.await(5, TimeUnit.SECONDS)
      }
    }

    val future1 = loader.loadBitmap(uri)
    assertTrue("First load should enter worker", call1Started.await(5, TimeUnit.SECONDS))

    // Trigger Waiter 1 cancellation in background so it pauses inside releaseWaiter after
    // synchronized(entry) marks cancelled/removed = true, right before inFlightLoads.remove & future.cancel.
    val cancelExecutor = Executors.newSingleThreadExecutor()
    val future2Holder = AtomicReference<com.google.common.util.concurrent.ListenableFuture<Bitmap>?>(null)
    val waiter2Executor = Executors.newSingleThreadExecutor()
    try {
      cancelExecutor.execute {
        future1.cancel(true)
      }
      assertTrue("Cancellation hook must engage", hookEntered.await(5, TimeUnit.SECONDS))

      // While Waiter 1 is paused mid-cancellation, Waiter 2 tries to acquireOrJoinInFlightLoad for the same URI.
      val waiter2Started = CountDownLatch(1)
      waiter2Executor.execute {
        future2Holder.set(loader.loadBitmap(uri))
        waiter2Started.countDown()
      }
      assertTrue("Waiter 2 must not block waiting for Waiter 1 removal", waiter2Started.await(5, TimeUnit.SECONDS))

      // Release Waiter 1 removal hook, and complete both loads
      releaseHook.countDown()
      assertTrue("Waiter 2 must start a fresh load instead of joining cancelled entry", call2Started.await(5, TimeUnit.SECONDS))
      releaseCall2.countDown()
      releaseCall1.countDown()

      val future2 = future2Holder.get()
      assertNotNull(future2)
      assertTrue("First future must remain cancelled", future1.isCancelled)
      val resultBitmap = future2!!.get(5, TimeUnit.SECONDS)
      assertFalse("Result bitmap must not be recycled", resultBitmap.isRecycled)
      assertEquals("Both Waiter 1 (cancelled) and Waiter 2 (fresh) must have invoked loader", 2, loadCount.get())

      // Wait briefly for Waiter 1 worker finally cleanup
      val deadline = System.currentTimeMillis() + 5_000L
      while (SonvaMediaBitmapLoader.inFlightCountForTesting() != 0 && System.currentTimeMillis() < deadline) {
        Thread.sleep(10L)
      }
      assertEquals(0, SonvaMediaBitmapLoader.inFlightCountForTesting())
    } finally {
      loader.internalLoaderForTesting = null
      loader.onBeforeInFlightCancelRemoveForTesting = null
      cancelExecutor.shutdownNow()
      waiter2Executor.shutdownNow()
    }
  }

  // ---------------------------------------------------------------------------
  // Correction 3b: All waiters cancelled (uninterruptible + interruptible decode)
  // ---------------------------------------------------------------------------

  @Test
  fun `bitmapLoader cancelling all waiters suppresses cache publish preserves bitmap ownership and interrupts worker`() {
    val loader = SonvaMediaBitmapLoader(app)
    val uninterruptibleUri = Uri.parse("https://example.local/uninterruptible.jpg")
    val producedBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

    val decodeStarted = CountDownLatch(1)
    val allowDecodeReturn = CountDownLatch(1)
    val finishBarrier = AtomicReference(CountDownLatch(1))
    val loadCalls = AtomicInteger(0)

    loader.internalLoaderForTesting = {
      loadCalls.incrementAndGet()
      decodeStarted.countDown()
      // Uninterruptible wait: ignore interrupts until test releases allowDecodeReturn
      val deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
      while (System.nanoTime() < deadlineNs) {
        try {
          if (allowDecodeReturn.await(100, TimeUnit.MILLISECONDS)) break
        } catch (_: InterruptedException) {
          // Simulate native decoder that does not abort on Thread.interrupt()
        }
      }
      producedBitmap
    }
    loader.onAfterInFlightFinishForTesting = {
      finishBarrier.get().countDown()
    }

    try {
      val f1 = loader.loadBitmap(uninterruptibleUri)
      val f2 = loader.loadBitmap(uninterruptibleUri)
      assertTrue(decodeStarted.await(5, TimeUnit.SECONDS))
      assertEquals("Two waiters must coalesce into one in-flight entry", 1, SonvaMediaBitmapLoader.inFlightCountForTesting())

      // Cancelling Waiter 1 while Waiter 2 is still active must NOT cancel entry
      f1.cancel(true)
      assertEquals(1, SonvaMediaBitmapLoader.inFlightCountForTesting())

      // Cancelling Waiter 2 (final waiter) must clear in-flight entry
      f2.cancel(true)
      assertEquals(0, SonvaMediaBitmapLoader.inFlightCountForTesting())

      // Unblock uninterruptible decode: result must NOT be cached or published, and bitmap must NOT be recycled
      allowDecodeReturn.countDown()
      assertTrue(finishBarrier.get().await(5, TimeUnit.SECONDS))

      assertFalse(
        "Cancelled decode result must never be inserted into memory cache",
        SonvaMediaBitmapLoader.isCachedForTesting(uninterruptibleUri, loader),
      )
      assertFalse(
        "Shared bitmap ownership must be preserved (never recycled while potentially held elsewhere)",
        producedBitmap.isRecycled,
      )
      assertEquals(0, SonvaMediaBitmapLoader.memoryCacheHitCountForTesting())

      // Subsequent load must trigger a new decode (zero cache hits)
      finishBarrier.set(CountDownLatch(1))
      val f3 = loader.loadBitmap(uninterruptibleUri)
      val b3 = f3.get(5, TimeUnit.SECONDS)
      assertTrue(finishBarrier.get().await(5, TimeUnit.SECONDS))
      assertFalse(b3.isRecycled)
      assertEquals(2, loadCalls.get())
      assertEquals(0, SonvaMediaBitmapLoader.memoryCacheHitCountForTesting())

      // Verify interruptible background work is actively interrupted when all waiters cancel
      val interruptUri = Uri.parse("https://example.local/interruptible.jpg")
      val interruptStarted = CountDownLatch(1)
      val workerInterrupted = CountDownLatch(1)
      finishBarrier.set(CountDownLatch(1))
      loader.internalLoaderForTesting = {
        interruptStarted.countDown()
        try {
          Thread.sleep(5_000L)
        } catch (_: InterruptedException) {
          workerInterrupted.countDown()
        }
        Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
      }
      val cancelTarget = loader.loadBitmap(interruptUri)
      assertTrue(interruptStarted.await(5, TimeUnit.SECONDS))
      cancelTarget.cancel(true)
      assertTrue("workerFuture.cancel(true) must interrupt worker thread", workerInterrupted.await(5, TimeUnit.SECONDS))
      assertTrue(finishBarrier.get().await(5, TimeUnit.SECONDS))
      assertFalse(SonvaMediaBitmapLoader.isCachedForTesting(interruptUri, loader))
    } finally {
      loader.internalLoaderForTesting = null
      loader.onAfterInFlightFinishForTesting = null
    }
  }

  // ---------------------------------------------------------------------------
  // Correction 4: AlbumArtImage cache invalidation when same-URI file changes
  // ---------------------------------------------------------------------------

  @Test
  fun `albumArtImage invalidates Coil cache key when local artwork file size and mtime change at same URI`() {
    val coverFile = File(tempFolder.root, "same_uri_cover.png")
    writeSolidPng(coverFile, 24, 24, Color.RED, 1_700_000_100_000L)
    val sig1 = "${coverFile.length()}:${coverFile.lastModified()}"

    val fetchCount = AtomicInteger(0)
    val successes = CopyOnWriteArrayList<SuccessResult>()

    val testLoader = ImageLoader.Builder(app)
      .memoryCache { MemoryCache.Builder(app).maxSizePercent(0.1).build() }
      .components {
        add(
          Fetcher.Factory<File> { file, options, _ ->
            Fetcher {
              fetchCount.incrementAndGet()
              val bytes = file.readBytes()
              val decodedColor = if (bytes.size == coverFile.length().toInt() && bytes.size > 0) {
                // Distinguish payload size/content reliably
                if (file.lastModified() >= 1_700_000_200_000L) Color.BLUE else Color.RED
              } else {
                Color.GRAY
              }
              val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
                eraseColor(decodedColor)
              }
              DrawableResult(
                drawable = BitmapDrawable(options.context.resources, bmp),
                isSampled = false,
                dataSource = DataSource.DISK,
              )
            }
          },
        )
      }
      .eventListener(
        object : EventListener {
          override fun onSuccess(request: ImageRequest, result: SuccessResult) {
            successes += result
          }
        },
      )
      .build()
    Coil.setImageLoader(testLoader)

    val artUri = Uri.fromFile(coverFile).toString()
    var showArt by mutableStateOf(true)

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        if (showArt) {
          AlbumArtImage(artUri = artUri)
        }
      }
    }

    awaitUiCondition(message = "Initial AlbumArtImage load should succeed") {
      successes.size >= 1
    }

    val firstResult = successes[0]
    val firstKey = firstResult.request.memoryCacheKey?.key.orEmpty()
    assertTrue("First memoryCacheKey should include sig1 ($sig1), was=$firstKey", firstKey.endsWith(":$sig1"))
    assertEquals(1, fetchCount.get())
    assertEquals(Color.RED, (firstResult.drawable as BitmapDrawable).bitmap.getPixel(0, 0))

    // Replace the artwork file at the exact same path/URI with a different dimensions -> different size & lastModified
    composeRule.runOnUiThread { showArt = false }
    composeRule.waitForIdle()

    writeSolidPng(coverFile, 64, 64, Color.BLUE, 1_700_000_250_000L)
    val sig2 = "${coverFile.length()}:${coverFile.lastModified()}"
    assertFalse("Replacement file must have a distinct signature", sig1 == sig2)

    composeRule.runOnUiThread { showArt = true }
    awaitUiCondition(message = "Updated AlbumArtImage load should succeed with new key") {
      successes.any { it.request.memoryCacheKey?.key?.endsWith(":$sig2") == true }
    }

    val secondResult = successes.last()
    val secondKey = secondResult.request.memoryCacheKey?.key.orEmpty()
    assertTrue("Second memoryCacheKey should include sig2 ($sig2), was=$secondKey", secondKey.endsWith(":$sig2"))
    assertEquals(
      "Coil must miss old cache entry and fetch updated artwork",
      DataSource.DISK,
      secondResult.dataSource,
    )
    assertEquals(2, fetchCount.get())
    assertEquals(Color.BLUE, (secondResult.drawable as BitmapDrawable).bitmap.getPixel(0, 0))
  }
}
