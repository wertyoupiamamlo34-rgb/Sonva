package com.example.data.media

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object AppApkShareHelper {
  private const val SHARED_APK_DIR = "shared_apk"
  private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

  internal fun buildApkFileName(versionName: String?): String {
    val cleanVersion = versionName
      ?.trim()
      ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
      ?.trim('_')
      .orEmpty()
    return if (cleanVersion.isEmpty()) "Sonva.apk" else "Sonva_v${cleanVersion}.apk"
  }

  internal fun resolveBaseApkFile(context: Context): File? {
    val appInfo = runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getApplicationInfo(
          context.packageName,
          PackageManager.ApplicationInfoFlags.of(0L),
        )
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(context.packageName, 0)
      }
    }.getOrNull() ?: context.applicationInfo

    val candidates = listOfNotNull(appInfo?.publicSourceDir, appInfo?.sourceDir).distinct()
    return candidates
      .map { File(it) }
      .firstOrNull { it.exists() && it.isFile && it.canRead() && it.length() > 0L }
  }

  internal fun copyApkToShareCache(
    context: Context,
    sourceApk: File,
    versionName: String?,
  ): File? = runCatching {
    val targetDir = File(context.cacheDir, SHARED_APK_DIR).apply { mkdirs() }
    targetDir.listFiles()?.forEach { old ->
      if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
        old.delete()
      }
    }
    val destFile = File(targetDir, buildApkFileName(versionName))
    sourceApk.inputStream().use { input ->
      destFile.outputStream().use { output ->
        input.copyTo(output, bufferSize = 64 * 1024)
      }
    }
    destFile.takeIf { it.exists() && it.length() > 0L }
  }.getOrNull()

  suspend fun prepareShareApkIntent(
    context: Context,
    chooserTitle: String,
    versionName: String? = null,
  ): Intent = withContext(Dispatchers.IO) {
    val baseApk = resolveBaseApkFile(context)
    if (baseApk != null) {
      val exportedFile = copyApkToShareCache(context, baseApk, versionName)
      if (exportedFile != null) {
        val contentUri = runCatching {
          FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            exportedFile,
          )
        }.getOrNull()
        if (contentUri != null) {
          val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, exportedFile.name)
            putExtra(Intent.EXTRA_TITLE, exportedFile.name)
            clipData = ClipData.newRawUri(exportedFile.name, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
          return@withContext Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
        }
      }
    }

    val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, chooserTitle)
      putExtra(Intent.EXTRA_TEXT, "Sonva Audio Player (${context.packageName})")
    }
    Intent.createChooser(fallbackIntent, chooserTitle).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }
}
