package com.example.data.media

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import com.example.data.model.AmbiguousVideoMatch
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoIdentityRecord
import com.example.data.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class VideoReconcileResult(
  val records: List<VideoIdentityRecord>,
  val visibleVideos: List<VideoItem>,
  val hiddenVideos: List<VideoItem>,
  val ambiguousMatches: List<AmbiguousVideoMatch>,
  val manualOrderKeys: List<String>,
  val hiddenManualOrderKeys: List<String> = emptyList(),
)

object VideoIdentityEngine {

  const val DEFAULT_VOLUME = "external"
  private const val HASH_BUFFER_BYTES = 64 * 1024

  suspend fun computeContentSha256(
    resolver: ContentResolver,
    uriString: String,
  ): String? {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
    return computeContentSha256 {
      resolver.openInputStream(uri)
    }
  }

  suspend fun computeContentSha256(
    openStream: () -> InputStream?,
  ): String? {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(HASH_BUFFER_BYTES)
    val stream = runCatching { openStream() }.getOrNull() ?: return null
    return stream.use { input ->
      while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
      }
      digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
  }

  /**
   * Determines whether an existing stored SHA-256 hash can still be trusted without recomputing.
   * On API 30+, checks `GENERATION_MODIFIED` in addition to URI, size, dateModified, and
   * `needsHashVerification`. On API 24-29, `GENERATION_MODIFIED` is unavailable, so validity relies
   * on URI, size, dateModified, and `needsHashVerification` (flagged via ContentObserver / version change).
   */
  fun isHashValidForVideo(
    record: VideoIdentityRecord,
    video: VideoItem,
    sdkInt: Int = Build.VERSION.SDK_INT,
  ): Boolean {
    if (record.contentSha256.isNullOrBlank()) return false
    if (record.needsHashVerification) return false
    if (record.lastKnownUri != video.uri) return false
    if (record.sizeBytes != video.sizeBytes) return false
    if (record.dateModifiedSec != video.dateModifiedSec) return false
    if (sdkInt >= Build.VERSION_CODES.R && record.generationModified != video.generationModified) {
      return false
    }
    return true
  }

  fun reconcileLibrary(
    existingRecords: List<VideoIdentityRecord>,
    scannedVideos: List<VideoItem>,
    connectedVolumes: Set<String>,
    fullReconciledVolumes: Set<String>,
    accessState: VideoAccessState,
    manualOrderKeys: List<String>,
    hiddenManualOrderKeys: List<String> = emptyList(),
    markExistingNeedsVerification: Boolean = false,
    sdkInt: Int = Build.VERSION.SDK_INT,
    uriAccessibilityChecker: (VideoIdentityRecord) -> Boolean = { accessState == VideoAccessState.FULL },
  ): VideoReconcileResult {
    val scannedByUri = scannedVideos.associateBy { it.uri }
    val claimedUris = HashSet<String>(scannedVideos.size)
    val updatedRecords = ArrayList<VideoIdentityRecord>(existingRecords.size + scannedVideos.size)
    val uriRemapping = HashMap<String, String>()
    val pendingAmbiguous = ArrayList<AmbiguousVideoMatch>()
    val allScannedHashesReady = scannedVideos.all { !it.contentSha256.isNullOrBlank() }

    // Pass 1: Match existing records by exact URI
    val unmatchedRecords = ArrayList<VideoIdentityRecord>()
    for (record in existingRecords) {
      val live = scannedByUri[record.lastKnownUri]
      if (live != null) {
        claimedUris.add(live.uri)
        val mergedSha = live.contentSha256?.takeIf { it.isNotBlank() } ?: record.contentSha256
        val candidateRecord = record.copy(contentSha256 = mergedSha)
        val stillValid = !markExistingNeedsVerification &&
          isHashValidForVideo(candidateRecord, live, sdkInt)
        updatedRecords.add(
          candidateRecord.copy(
            volumeName = live.volumeName.ifBlank { record.volumeName },
            relativePath = live.relativePath.ifBlank { record.relativePath },
            displayName = live.displayName.ifBlank { record.displayName },
            title = live.title.ifBlank { record.title },
            durationMs = if (live.durationMs > 0L) live.durationMs else record.durationMs,
            sizeBytes = live.sizeBytes,
            dateAddedSec = if (live.dateAddedSec > 0L) live.dateAddedSec else record.dateAddedSec,
            dateModifiedSec = live.dateModifiedSec,
            generationModified = live.generationModified,
            needsHashVerification = !stillValid,
            width = if (live.width > 0) live.width else record.width,
            height = if (live.height > 0) live.height else record.height,
            mimeType = live.mimeType.ifBlank { record.mimeType },
            bucketName = live.bucketName.ifBlank { record.bucketName },
            thumbnailUri = live.thumbnailUri.ifBlank { record.thumbnailUri },
            ambiguousCandidateUris = emptyList(),
          )
        )
      } else {
        unmatchedRecords.add(record)
      }
    }

    val unclaimedScanned = scannedVideos.filter { it.uri !in claimedUris }

    // Pass 2: Handle records whose lastKnownUri is absent from current scan
    for (record in unmatchedRecords) {
      val vol = record.volumeName.ifBlank { DEFAULT_VOLUME }
      val volumeConnected = connectedVolumes.isEmpty() || vol in connectedVolumes
      val canReconcileExternalDeletion =
        accessState == VideoAccessState.FULL &&
          volumeConnected &&
          vol in fullReconciledVolumes

      if (!canReconcileExternalDeletion) {
        // Critical Guard: Never treat missing items as deleted when volume is disconnected (e.g., SD removed)
        // or access is PARTIAL / DENIED. Preserve hidden, excluded, and manual order records intact.
        updatedRecords.add(record)
        continue
      }

      // Incomplete hash guard: never auto-relink an unhashed record to a different URI
      val recordSha = record.contentSha256?.takeIf { it.isNotBlank() }
      if (recordSha == null) {
        val isProtected = record.isHidden || record.isExcluded ||
          record.recordId in manualOrderKeys || record.lastKnownUri in manualOrderKeys
        if (isProtected) {
          updatedRecords.add(record)
        }
        continue
      }

      val shaCandidates = unclaimedScanned.filter { candidate ->
        candidate.contentSha256 == recordSha
      }

      when {
        shaCandidates.size == 1 -> {
          // Unique verified SHA-256 match -> safe to auto-relink
          val target = shaCandidates.first()
          claimedUris.add(target.uri)
          uriRemapping[record.lastKnownUri] = target.uri
          updatedRecords.add(
            record.copy(
              lastKnownUri = target.uri,
              volumeName = target.volumeName.ifBlank { record.volumeName },
              relativePath = target.relativePath.ifBlank { record.relativePath },
              displayName = target.displayName.ifBlank { record.displayName },
              title = target.title.ifBlank { record.title },
              durationMs = if (target.durationMs > 0L) target.durationMs else record.durationMs,
              sizeBytes = target.sizeBytes,
              dateAddedSec = if (target.dateAddedSec > 0L) target.dateAddedSec else record.dateAddedSec,
              dateModifiedSec = target.dateModifiedSec,
              generationModified = target.generationModified,
              needsHashVerification = false,
              width = if (target.width > 0) target.width else record.width,
              height = if (target.height > 0) target.height else record.height,
              mimeType = target.mimeType.ifBlank { record.mimeType },
              bucketName = target.bucketName.ifBlank { record.bucketName },
              thumbnailUri = target.thumbnailUri.ifBlank { record.thumbnailUri },
              ambiguousCandidateUris = emptyList(),
            )
          )
        }
        shaCandidates.size > 1 -> {
          // Strict Identical-Copy Policy: refuse auto-relinking!
          // Preserve unlinked state + candidate list for explicit user disambiguation.
          val unresolved = record.copy(
            ambiguousCandidateUris = shaCandidates.map { it.uri },
          )
          updatedRecords.add(unresolved)
          if (record.isHidden || record.isExcluded) {
            pendingAmbiguous.add(AmbiguousVideoMatch(record = unresolved, candidates = shaCandidates))
          }
        }
        else -> {
          // Zero SHA-256 matches on a connected FULL-access reconciled volume.
          // If unclaimed videos still have pending hashes, hold protected records until hashing finishes.
          val isProtected = record.isHidden || record.isExcluded ||
            record.recordId in manualOrderKeys || record.lastKnownUri in manualOrderKeys
          if (isProtected && !allScannedHashesReady && unclaimedScanned.isNotEmpty()) {
            updatedRecords.add(record)
          }
          // Otherwise, full reconciliation confirms the file was externally deleted.
        }
      }
    }

    // Pass 3: Add remaining unclaimed scanned videos as new records
    for (video in scannedVideos) {
      if (video.uri !in claimedUris) {
        val hashPresent = !video.contentSha256.isNullOrBlank()
        updatedRecords.add(
          VideoIdentityRecord(
            recordId = video.id.ifBlank { UUID.randomUUID().toString() },
            lastKnownUri = video.uri,
            volumeName = video.volumeName.ifBlank { DEFAULT_VOLUME },
            relativePath = video.relativePath,
            displayName = video.displayName,
            title = video.title,
            durationMs = video.durationMs,
            sizeBytes = video.sizeBytes,
            dateAddedSec = video.dateAddedSec,
            dateModifiedSec = video.dateModifiedSec,
            generationModified = video.generationModified,
            contentSha256 = video.contentSha256,
            needsHashVerification = !hashPresent,
            width = video.width,
            height = video.height,
            mimeType = video.mimeType,
            bucketName = video.bucketName,
            thumbnailUri = video.thumbnailUri,
            isHidden = false,
            isExcluded = false,
            ambiguousCandidateUris = emptyList(),
          )
        )
      }
    }

    val updatedManualOrder = manualOrderKeys.map { key ->
      uriRemapping[key] ?: key
    }.distinct()
    val updatedHiddenManualOrder = hiddenManualOrderKeys.map { key ->
      uriRemapping[key] ?: key
    }.distinct()

    val visibleVideos = ArrayList<VideoItem>()
    val hiddenVideos = ArrayList<VideoItem>()

    for (rec in updatedRecords) {
      if (rec.isExcluded) continue
      val live = scannedByUri[rec.lastKnownUri]
      if (rec.isHidden) {
        val accessible = if (live != null) {
          accessState == VideoAccessState.FULL || uriAccessibilityChecker(rec)
        } else {
          false
        }
        val item = if (live != null) {
          live.copy(
            contentSha256 = rec.contentSha256 ?: live.contentSha256,
            isAccessible = accessible,
          )
        } else {
          rec.toFallbackVideoItem(isAccessible = accessible)
        }
        hiddenVideos.add(item)
      } else if (live != null) {
        visibleVideos.add(
          live.copy(
            contentSha256 = rec.contentSha256 ?: live.contentSha256,
            isAccessible = true,
          )
        )
      }
    }

    return VideoReconcileResult(
      records = updatedRecords,
      visibleVideos = visibleVideos,
      hiddenVideos = hiddenVideos,
      ambiguousMatches = pendingAmbiguous,
      manualOrderKeys = updatedManualOrder,
      hiddenManualOrderKeys = updatedHiddenManualOrder,
    )
  }

  fun resolveAmbiguousMatch(
    records: List<VideoIdentityRecord>,
    recordId: String,
    chosenCandidateUri: String,
    scannedByUri: Map<String, VideoItem>,
  ): List<VideoIdentityRecord> {
    val targetVideo = scannedByUri[chosenCandidateUri] ?: return records
    return records.mapNotNull { rec ->
      when {
        rec.recordId == recordId -> {
          rec.copy(
            lastKnownUri = targetVideo.uri,
            volumeName = targetVideo.volumeName.ifBlank { rec.volumeName },
            relativePath = targetVideo.relativePath.ifBlank { rec.relativePath },
            displayName = targetVideo.displayName.ifBlank { rec.displayName },
            title = targetVideo.title.ifBlank { rec.title },
            durationMs = if (targetVideo.durationMs > 0L) targetVideo.durationMs else rec.durationMs,
            sizeBytes = targetVideo.sizeBytes,
            dateAddedSec = if (targetVideo.dateAddedSec > 0L) targetVideo.dateAddedSec else rec.dateAddedSec,
            dateModifiedSec = targetVideo.dateModifiedSec,
            generationModified = targetVideo.generationModified,
            contentSha256 = targetVideo.contentSha256 ?: rec.contentSha256,
            needsHashVerification = targetVideo.contentSha256.isNullOrBlank(),
            width = if (targetVideo.width > 0) targetVideo.width else rec.width,
            height = if (targetVideo.height > 0) targetVideo.height else rec.height,
            mimeType = targetVideo.mimeType.ifBlank { rec.mimeType },
            bucketName = targetVideo.bucketName.ifBlank { rec.bucketName },
            thumbnailUri = targetVideo.thumbnailUri.ifBlank { rec.thumbnailUri },
            ambiguousCandidateUris = emptyList(),
          )
        }
        // Remove the auto-created duplicate placeholder record for the chosen URI if it wasn't hidden/excluded
        rec.lastKnownUri == chosenCandidateUri && !rec.isHidden && !rec.isExcluded -> null
        else -> rec
      }
    }
  }
}

enum class HashPriority {
  HIGH,
  NORMAL,
}

/**
 * Non-blocking, cancellable, prioritized background SHA-256 pipeline.
 * Priority HIGH tasks (hide / remove-from-app operations) always run ahead of NORMAL
 * background library hashing. Does not block manual drag-and-drop ordering.
 */
class VideoHashPipeline(
  private val hashCalculator: suspend (uri: String) -> String?,
  private val onHashComputed: suspend (uri: String, sha256: String) -> Unit,
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
  private val queueMutex = Mutex()
  private val highPriorityQueue = ArrayDeque<String>()
  private val normalPriorityQueue = ArrayDeque<String>()
  private val queuedUris = HashSet<String>()
  private var workerJob: Job? = null

  fun enqueue(uris: Collection<String>, priority: HashPriority = HashPriority.NORMAL) {
    if (uris.isEmpty()) return
    scope.launch {
      queueMutex.withLock {
        uris.forEach { uri ->
          if (uri.isBlank()) return@forEach
          if (priority == HashPriority.HIGH) {
            normalPriorityQueue.remove(uri)
            if (uri !in highPriorityQueue) {
              highPriorityQueue.addLast(uri)
            }
            queuedUris.add(uri)
          } else if (uri !in queuedUris) {
            normalPriorityQueue.addLast(uri)
            queuedUris.add(uri)
          }
        }
        if (workerJob?.isActive != true) {
          workerJob = scope.launch { processQueue() }
        }
      }
    }
  }

  /**
   * Computes hashes immediately with HIGH priority for hide/exclude flows without waiting
   * for the rest of the library queue, while remaining cleanly cancellable.
   */
  suspend fun computePriorityHashes(uris: Collection<String>): Map<String, String> {
    if (uris.isEmpty()) return emptyMap()
    val results = LinkedHashMap<String, String>(uris.size)
    for (uri in uris) {
      currentCoroutineContext().ensureActive()
      val sha = hashCalculator(uri)
      if (!sha.isNullOrBlank()) {
        results[uri] = sha
      }
    }
    return results
  }

  fun cancelPendingBackground() {
    scope.launch {
      queueMutex.withLock {
        normalPriorityQueue.clear()
        queuedUris.retainAll(highPriorityQueue.toSet())
        if (highPriorityQueue.isEmpty()) {
          workerJob?.cancel()
          workerJob = null
        }
      }
    }
  }

  fun cancelAll() {
    workerJob?.cancel()
    workerJob = null
    scope.launch {
      queueMutex.withLock {
        highPriorityQueue.clear()
        normalPriorityQueue.clear()
        queuedUris.clear()
      }
    }
  }

  private suspend fun processQueue() {
    while (true) {
      currentCoroutineContext().ensureActive()
      val nextUri = queueMutex.withLock {
        val next = when {
          highPriorityQueue.isNotEmpty() -> highPriorityQueue.removeFirst()
          normalPriorityQueue.isNotEmpty() -> normalPriorityQueue.removeFirst()
          else -> null
        }
        if (next != null) queuedUris.remove(next)
        next
      } ?: break

      try {
        val sha = hashCalculator(nextUri)
        if (!sha.isNullOrBlank()) {
          onHashComputed(nextUri, sha)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Throwable) {
        // Skip unreadable URI safely without crashing background pipeline
      }
    }
  }
}
