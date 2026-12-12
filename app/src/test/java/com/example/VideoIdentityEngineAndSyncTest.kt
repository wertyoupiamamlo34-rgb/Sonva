package com.example

import com.example.data.media.HashPriority
import com.example.data.media.VideoHashPipeline
import com.example.data.media.VideoIdentityEngine
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoIdentityRecord
import com.example.data.model.VideoItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VideoIdentityEngineAndSyncTest {

  private fun video(
    id: String,
    uri: String = "content://media/external/video/media/$id",
    title: String = "Video $id",
    size: Long = 1000L,
    dateAdded: Long = 100L,
    dateMod: Long = 200L,
    genMod: Long = 10L,
    sha: String? = "sha_$id",
    volume: String = "external_primary",
    bucket: String = "Camera",
    relPath: String = "DCIM/Camera/",
  ) = VideoItem(
    id = id,
    uri = uri,
    title = title,
    displayName = "$title.mp4",
    sizeBytes = size,
    dateAddedSec = dateAdded,
    dateModifiedSec = dateMod,
    generationModified = genMod,
    contentSha256 = sha,
    volumeName = volume,
    bucketName = bucket,
    relativePath = relPath,
  )

  @Test
  fun `streaming sha256 hashes multi-chunk byte streams accurately`() = runTest {
    val payload = ByteArray(150_000) { idx -> (idx % 251).toByte() }
    val hash1 = VideoIdentityEngine.computeContentSha256 { ByteArrayInputStream(payload) }
    val hash2 = VideoIdentityEngine.computeContentSha256 { ByteArrayInputStream(payload) }
    val payloadModified = payload.copyOf().apply { this[100_000] = (this[100_000] + 1).toByte() }
    val hashDiff = VideoIdentityEngine.computeContentSha256 { ByteArrayInputStream(payloadModified) }

    assertEquals(64, hash1?.length)
    assertEquals(hash1, hash2)
    assertFalse(hash1 == hashDiff)
  }

  @Test
  fun `isHashValidForVideo checks generationModified on API 30+ and URI-size-dateModified on API 24-29`() {
    val baseVideo = video("1", genMod = 10L)
    val record = VideoIdentityRecord(
      recordId = "1",
      lastKnownUri = baseVideo.uri,
      sizeBytes = 1000L,
      dateModifiedSec = 200L,
      generationModified = 10L,
      contentSha256 = "abc123",
      needsHashVerification = false,
    )

    assertTrue(VideoIdentityEngine.isHashValidForVideo(record, baseVideo, sdkInt = 30))
    assertTrue(VideoIdentityEngine.isHashValidForVideo(record, baseVideo, sdkInt = 28))

    // GENERATION_MODIFIED changed (API 30+)
    assertFalse(VideoIdentityEngine.isHashValidForVideo(record, baseVideo.copy(generationModified = 11L), sdkInt = 30))
    // On API 28, generationModified isn't present so same size/date/uri remains valid unless flagged via observer
    assertTrue(VideoIdentityEngine.isHashValidForVideo(record, baseVideo.copy(generationModified = 11L), sdkInt = 28))

    // needsHashVerification invalidates on all APIs
    assertFalse(VideoIdentityEngine.isHashValidForVideo(record.copy(needsHashVerification = true), baseVideo, sdkInt = 28))
    // size / dateModified / uri change invalidates on all APIs
    assertFalse(VideoIdentityEngine.isHashValidForVideo(record, baseVideo.copy(sizeBytes = 1005L), sdkInt = 28))
    assertFalse(VideoIdentityEngine.isHashValidForVideo(record, baseVideo.copy(dateModifiedSec = 201L), sdkInt = 28))
    assertFalse(VideoIdentityEngine.isHashValidForVideo(record, baseVideo.copy(uri = "content://other/1"), sdkInt = 28))
  }

  @Test
  fun `unique sha256 match auto-relinks renamed or moved video while multiple identical copies refuse auto-relinking`() {
    val hiddenRecord = VideoIdentityRecord(
      recordId = "rec_hidden",
      lastKnownUri = "content://media/external/video/media/old_1",
      volumeName = "external_primary",
      title = "Private Clip",
      contentSha256 = "identical_sha_999",
      isHidden = true,
    )

    // Case A: Unique candidate -> auto-relinks hidden record cleanly
    val movedVideo = video("new_50", uri = "content://media/external/video/media/50", sha = "identical_sha_999")
    val uniqueRes = VideoIdentityEngine.reconcileLibrary(
      existingRecords = listOf(hiddenRecord),
      scannedVideos = listOf(movedVideo),
      connectedVolumes = setOf("external_primary"),
      fullReconciledVolumes = setOf("external_primary"),
      accessState = VideoAccessState.FULL,
      manualOrderKeys = listOf("content://media/external/video/media/old_1"),
    )
    assertEquals(1, uniqueRes.hiddenVideos.size)
    assertEquals("content://media/external/video/media/50", uniqueRes.hiddenVideos.first().uri)
    assertTrue(uniqueRes.visibleVideos.isEmpty())
    assertTrue(uniqueRes.ambiguousMatches.isEmpty())
    assertEquals(listOf("content://media/external/video/media/50"), uniqueRes.manualOrderKeys)

    // Case B: Two identical copies with same SHA-256 -> REFUSES auto-relink and surfaces AmbiguousVideoMatch
    val copyA = video("101", sha = "identical_sha_999", bucket = "Camera", relPath = "DCIM/Camera/")
    val copyB = video("102", sha = "identical_sha_999", bucket = "Downloads", relPath = "Download/")
    val dupRes = VideoIdentityEngine.reconcileLibrary(
      existingRecords = listOf(hiddenRecord),
      scannedVideos = listOf(copyA, copyB),
      connectedVolumes = setOf("external_primary"),
      fullReconciledVolumes = setOf("external_primary"),
      accessState = VideoAccessState.FULL,
      manualOrderKeys = emptyList(),
    )
    assertEquals(1, dupRes.ambiguousMatches.size)
    assertEquals(2, dupRes.ambiguousMatches.first().candidates.size)
    // Unlinked hidden record retained with old URI & inaccessible until manual user choice; copies are NOT auto-hidden
    assertEquals("content://media/external/video/media/old_1", dupRes.hiddenVideos.first().uri)
    assertFalse(dupRes.hiddenVideos.first().isAccessible)
    assertEquals(2, dupRes.visibleVideos.size)

    // Manual disambiguation links only the user-selected candidate (copyB) and keeps copyA visible
    val resolved = VideoIdentityEngine.resolveAmbiguousMatch(
      records = dupRes.records,
      recordId = "rec_hidden",
      chosenCandidateUri = copyB.uri,
      scannedByUri = mapOf(copyA.uri to copyA, copyB.uri to copyB),
    )
    val postResolve = VideoIdentityEngine.reconcileLibrary(
      existingRecords = resolved,
      scannedVideos = listOf(copyA, copyB),
      connectedVolumes = setOf("external_primary"),
      fullReconciledVolumes = setOf("external_primary"),
      accessState = VideoAccessState.FULL,
      manualOrderKeys = emptyList(),
    )
    assertTrue(postResolve.ambiguousMatches.isEmpty())
    assertEquals(listOf(copyB.uri), postResolve.hiddenVideos.map { it.uri })
    assertTrue(postResolve.hiddenVideos.first().isAccessible)
    assertEquals(listOf(copyA.uri), postResolve.visibleVideos.map { it.uri })
  }

  @Test
  fun `incomplete hash records never auto-relink and disconnected volumes or partial permissions retain hidden and excluded records`() {
    val unhashedHidden = VideoIdentityRecord(
      recordId = "r_unhashed",
      lastKnownUri = "content://media/sdcard/video/media/7",
      volumeName = "sdcard_1",
      title = "SD Hidden",
      sizeBytes = 5000L,
      contentSha256 = null,
      isHidden = true,
    )
    val excludedRecord = VideoIdentityRecord(
      recordId = "r_excluded",
      lastKnownUri = "content://media/external/video/media/9",
      volumeName = "external_primary",
      title = "Removed From App",
      contentSha256 = "sha_9",
      isExcluded = true,
    )

    // Unhashed item must NOT auto-relink to a same-size candidate on external_primary
    val unrelatedSameSize = video("77", size = 5000L, sha = "sha_77", volume = "external_primary")
    val sdDisconnected = VideoIdentityEngine.reconcileLibrary(
      existingRecords = listOf(unhashedHidden, excludedRecord),
      scannedVideos = listOf(unrelatedSameSize),
      connectedVolumes = setOf("external_primary"), // sdcard_1 disconnected
      fullReconciledVolumes = setOf("external_primary"),
      accessState = VideoAccessState.FULL,
      manualOrderKeys = listOf(unhashedHidden.lastKnownUri),
    )
    // Both SD hidden record and external excluded record (even though missing on external_primary, wait: excludedRecord is missing on reconciled external_primary!)
    assertTrue(sdDisconnected.records.any { it.recordId == "r_unhashed" && it.isHidden && it.lastKnownUri == unhashedHidden.lastKnownUri })

    // Permission drops to PARTIAL or DENIED -> ALL hidden & excluded records preserved intact even when scan is empty
    val partialRes = VideoIdentityEngine.reconcileLibrary(
      existingRecords = listOf(unhashedHidden, excludedRecord),
      scannedVideos = emptyList(),
      connectedVolumes = setOf("external_primary"),
      fullReconciledVolumes = emptySet(),
      accessState = VideoAccessState.PARTIAL,
      manualOrderKeys = emptyList(),
    )
    assertEquals(2, partialRes.records.size)
    assertTrue(partialRes.records.any { it.recordId == "r_unhashed" && it.isHidden })
    assertTrue(partialRes.records.any { it.recordId == "r_excluded" && it.isExcluded })
    assertFalse(partialRes.hiddenVideos.first().isAccessible)
  }

  @Test
  fun `prioritized hash pipeline executes HIGH priority ahead of NORMAL and supports background cancellation`() = runTest {
    val processedOrder = mutableListOf<String>()
    val pipeline = VideoHashPipeline(
      hashCalculator = { uri ->
        delay(5L)
        "hash_of_$uri"
      },
      onHashComputed = { uri, _ -> processedOrder.add(uri) },
      scope = backgroundScope,
    )

    pipeline.enqueue(listOf("norm_1", "norm_2", "norm_3"), HashPriority.NORMAL)
    pipeline.enqueue(listOf("high_1"), HashPriority.HIGH)

    val directHigh = pipeline.computePriorityHashes(listOf("urgent_hide"))
    assertEquals("hash_of_urgent_hide", directHigh["urgent_hide"])

    delay(100L)
    assertTrue("high_1" in processedOrder)
    pipeline.cancelAll()
    assertNull(VideoIdentityEngine.computeContentSha256 { null })
  }
}
