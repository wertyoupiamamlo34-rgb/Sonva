package com.example.data.lyrics

import com.example.data.model.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Queries lrclib.net public lyrics catalog over OkHttp for synced/plain lyrics when no
 * custom, sibling file, or embedded ID3 lyrics are present locally.
 */
object LrclibApiClient {

  private val client = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

  suspend fun searchLyrics(
    title: String,
    artist: String,
    durationMs: Long,
  ): List<LyricLine> = withContext(Dispatchers.IO) {
    val cleanTitle = cleanQuery(title)
    if (cleanTitle.isBlank()) return@withContext emptyList()
    val cleanArtist = cleanQuery(artist).let {
      if (it.equals("Unknown Artist", true) || it == "<unknown>") "" else it
    }

    val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
      .addQueryParameter("track_name", cleanTitle)
      .apply {
        if (cleanArtist.isNotBlank()) addQueryParameter("artist_name", cleanArtist)
      }
      .build()

    val request = Request.Builder()
      .url(url)
      .header("User-Agent", "SonvaAndroid/1.0")
      .build()

    runCatching {
      client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use emptyList()
        val body = response.body?.string().orEmpty()
        if (body.isBlank()) return@use emptyList()
        val array = JSONArray(body)
        if (array.length() == 0) return@use emptyList()

        val durationSec = durationMs / 1000.0
        var bestSynced: String? = null
        var bestPlain: String? = null
        var bestScore = Double.MAX_VALUE

        for (i in 0 until array.length()) {
          val obj = array.optJSONObject(i) ?: continue
          val synced = obj.optString("syncedLyrics", "").trim()
          val plain = obj.optString("plainLyrics", "").trim()
          if (synced.isEmpty() && plain.isEmpty()) continue
          val itemDuration = obj.optDouble("duration", -1.0)
          val diff = if (durationSec > 1.0 && itemDuration > 1.0) abs(durationSec - itemDuration) else 0.0
          val bonus = if (synced.isNotEmpty()) 0.0 else 50.0
          val score = diff + bonus
          if (score < bestScore) {
            bestScore = score
            if (synced.isNotEmpty()) bestSynced = synced
            if (plain.isNotEmpty()) bestPlain = plain
          }
        }

        val chosen = bestSynced ?: bestPlain ?: return@use emptyList()
        LyricsParser.parseSmart(chosen)
      }
    }.getOrDefault(emptyList())
  }

  private fun cleanQuery(input: String): String {
    return input
      .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
      .replace(Regex("(?i)\\b(official|video|audio|lyrics|hd|4k|mp3)\\b"), " ")
      .replace(Regex("\\s+"), " ")
      .trim()
  }
}
