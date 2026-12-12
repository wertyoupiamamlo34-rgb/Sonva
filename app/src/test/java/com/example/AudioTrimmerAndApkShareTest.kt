package com.example

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.data.media.AppApkShareHelper
import com.example.data.media.AudioTrimActionMode
import com.example.data.media.AudioTrimmer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioTrimmerAndApkShareTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun `normalizeDecodedPcmTo16Bit converts float PCM and downmixes 6ch to stereo`() {
    val channels = 6
    val raw = ByteArray(channels * 4) // 1 frame of 6-channel float PCM
    val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    bb.putFloat(0.5f)   // ch 0 -> L
    bb.putFloat(-0.5f)  // ch 1 -> R
    bb.putFloat(0.5f)   // ch 2 -> L
    bb.putFloat(-0.5f)  // ch 3 -> R
    bb.putFloat(0.5f)   // ch 4 -> L
    bb.putFloat(-0.5f)  // ch 5 -> R

    val normalized = AudioTrimmer.normalizeDecodedPcmTo16Bit(
      raw = raw,
      srcChannels = channels,
      pcmEncoding = AudioFormat.ENCODING_PCM_FLOAT,
    )

    assertEquals(2, normalized.channels)
    assertEquals(4, normalized.data.size)

    val out = ByteBuffer.wrap(normalized.data).order(ByteOrder.LITTLE_ENDIAN)
    val left = out.getShort(0).toInt()
    val right = out.getShort(2).toInt()
    assertTrue("Expected positive left channel near 16383, got $left", left in 16_000..16_500)
    assertTrue("Expected negative right channel near -16383, got $right", right in -16_500..-16_000)
  }

  @Test
  fun `nearestSupportedAacSampleRate clamps hi-res rate and resampler halves frame count cleanly`() {
    assertEquals(44100, AudioTrimmer.nearestSupportedAacSampleRate(44100))
    assertEquals(48000, AudioTrimmer.nearestSupportedAacSampleRate(96000))

    val srcFrames = 100
    val srcPcm = ByteArray(srcFrames * 2)
    val bb = ByteBuffer.wrap(srcPcm).order(ByteOrder.LITTLE_ENDIAN)
    repeat(srcFrames) { bb.putShort(1234.toShort()) }

    val resampled = AudioTrimmer.resamplePcm16Linear(
      pcm = srcPcm,
      channels = 1,
      srcRate = 96000,
      dstRate = 48000,
    )

    assertEquals(50 * 2, resampled.size)
    val out = ByteBuffer.wrap(resampled).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(1234, out.getShort(0).toInt())
    assertEquals(1234, out.getShort(48 * 2).toInt())
  }

  @Test
  fun `buildRelativePathCandidates provides multi-level MediaStore fallbacks`() {
    val savePaths = AudioTrimmer.buildRelativePathCandidates(AudioTrimActionMode.SAVE)
    assertEquals(
      listOf(
        "${Environment.DIRECTORY_MUSIC}/Sonva/Clips",
        "${Environment.DIRECTORY_MUSIC}/Sonva",
        Environment.DIRECTORY_MUSIC,
      ),
      savePaths,
    )

    val ringPaths = AudioTrimmer.buildRelativePathCandidates(AudioTrimActionMode.RINGTONE)
    assertEquals(
      listOf(
        "${Environment.DIRECTORY_RINGTONES}/Sonva",
        Environment.DIRECTORY_RINGTONES,
      ),
      ringPaths,
    )
  }

  @Test
  fun `buildApkFileName sanitizes version name cleanly`() {
    assertEquals("Sonva_v1.2.3.apk", AppApkShareHelper.buildApkFileName("1.2.3"))
    assertEquals("Sonva_v2.0_beta.apk", AppApkShareHelper.buildApkFileName(" 2.0/beta "))
    assertEquals("Sonva.apk", AppApkShareHelper.buildApkFileName("   "))
    assertEquals("Sonva.apk", AppApkShareHelper.buildApkFileName(null))
  }

  @Test
  fun `copyApkToShareCache copies APK and removes older stale APKs`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val shareDir = File(context.cacheDir, "shared_apk").apply { mkdirs() }
    val staleApk = File(shareDir, "Sonva_v0.9.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    val sourceApk = tempFolder.newFile("base.apk").apply {
      writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 10, 20, 30))
    }

    val copied = AppApkShareHelper.copyApkToShareCache(context, sourceApk, "1.5.0")

    assertNotNull(copied)
    assertTrue(copied!!.exists())
    assertEquals("Sonva_v1.5.0.apk", copied.name)
    assertFalse("Old cached APK should be deleted", staleApk.exists())
    assertTrue(copied.readBytes().contentEquals(sourceApk.readBytes()))
  }

  @Test
  fun `prepareShareApkIntent exports FileProvider APK URI when base apk is readable`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val fakeApk = tempFolder.newFile("sonva-release.apk").apply {
      writeBytes("PK\u0003\u0004SONVA_TEST_APK".toByteArray())
    }
    context.applicationInfo.sourceDir = fakeApk.absolutePath
    context.applicationInfo.publicSourceDir = fakeApk.absolutePath

    val chooser = AppApkShareHelper.prepareShareApkIntent(
      context = context,
      chooserTitle = "Share Sonva",
      versionName = "2.1",
    )

    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    @Suppress("DEPRECATION")
    val wrappedIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
      chooser.getParcelableExtra(Intent.EXTRA_INTENT)
    }
    assertNotNull(wrappedIntent)
    assertEquals(Intent.ACTION_SEND, wrappedIntent!!.action)
    assertEquals("application/vnd.android.package-archive", wrappedIntent.type)
    assertTrue((wrappedIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

    @Suppress("DEPRECATION")
    val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      wrappedIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
      wrappedIntent.getParcelableExtra(Intent.EXTRA_STREAM)
    }
    assertNotNull(streamUri)
    assertEquals("content", streamUri!!.scheme)
    assertTrue(streamUri.toString().contains("${context.packageName}.fileprovider"))
    assertTrue(streamUri.toString().endsWith("Sonva_v2.1.apk"))
  }

  @Test
  fun `prepareShareApkIntent falls back cleanly when base apk is missing`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    context.applicationInfo.sourceDir = "/nonexistent/missing_base.apk"
    context.applicationInfo.publicSourceDir = null

    val chooser = AppApkShareHelper.prepareShareApkIntent(
      context = context,
      chooserTitle = "Share Sonva",
      versionName = "1.0",
    )

    @Suppress("DEPRECATION")
    val wrappedIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
      chooser.getParcelableExtra(Intent.EXTRA_INTENT)
    }
    assertNotNull(wrappedIntent)
    assertEquals("text/plain", wrappedIntent!!.type)
  }
}
