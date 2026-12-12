package com.example.data.pegel

import com.example.playback.pegel.Preset
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.SoundStateJson
import com.example.playback.pegel.Tuning
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

sealed interface BackupError {
  data object Empty : BackupError
  data object NotJson : BackupError
  data object NotPegel : BackupError
  data object WrongKind : BackupError
  data class NewerFormat(val format: Int) : BackupError
}

class BackupException(val error: BackupError) : Exception(error.toString())

data class BackupProfile(val name: String, val state: SoundState, val updatedAt: Long)

data class BackupPreset(val name: String, val gainsDb: List<Float>)

data class BackupDevice(
  val key: String,
  val label: String,
  val profileName: String?,
  val lastSeen: Long,
  val type: String? = null,
  val suggestion: String? = null,
)

data class BackupData(
  val profiles: List<BackupProfile>,
  val presets: List<BackupPreset>,
  val settings: PegelSettings,
  val devices: List<BackupDevice>,
)

/**
 * Upstream-compatible Pegel JSON backup & single-profile codec (`app = "pegel"`, `format = 1`).
 * Round-trips SONVA extensions (`sonva_session_policy`, `sonva_master_volume_percent`) when present
 * while remaining 100% compatible with standard Pegel `.pegel` and backup JSON files.
 */
object BackupCodec {
  private const val APP = "pegel"
  const val BACKUP_FORMAT = 1
  const val PROFILE_FORMAT = 1
  private const val KIND_BACKUP = "backup"
  private const val KIND_PROFILE = "profile"

  fun encode(
    profiles: List<PegelProfile>,
    presets: List<Preset>,
    settings: PegelSettings,
    devices: List<PegelSavedDevice>,
  ): String {
    val namesById = profiles.associate { it.id to it.name }
    val root = JSONObject().apply {
      put("app", APP)
      put("format", BACKUP_FORMAT)
      put("kind", KIND_BACKUP)
      put(
        "profiles",
        JSONArray().apply {
          profiles.forEach { p ->
            put(
              JSONObject().apply {
                put("name", p.name)
                put("state", SoundStateJson.toJson(p.state))
                put("updatedAt", p.updatedAt)
              }
            )
          }
        },
      )
      put(
        "presets",
        JSONArray().apply {
          presets.filterNot { it.builtIn }.forEach { preset ->
            put(
              JSONObject().apply {
                put("name", preset.name)
                put(
                  "gains",
                  JSONArray().apply {
                    preset.gainsDb.forEach { put(it.toDouble()) }
                  },
                )
              }
            )
          }
        },
      )
      put(
        "settings",
        JSONObject().apply {
          val modeWire = when (settings.sessionPolicy) {
            PegelSessionPolicy.PRIVATE_FIRST -> "auto"
            PegelSessionPolicy.AUTO -> "auto"
            PegelSessionPolicy.PLAYERS_ONLY -> "players_only"
            PegelSessionPolicy.GLOBAL_ONLY -> "global_only"
          }
          put("mode", modeWire)
          put("sonva_session_policy", settings.sessionPolicy.name)
          put("sonva_master_volume_percent", settings.masterVolumePercent)
          put("bassCutoffHz", settings.tuning.bassCutoffHz)
          put("bassMaxDb", settings.tuning.bassMaxDb)
          put("loudnessMaxDb", settings.tuning.loudnessMaxDb)
          put("showReverb", settings.showReverb)
          put("showBalance", settings.showBalance)
          put("frameDurationMs", settings.frameDurationMs)
        },
      )
      put(
        "devices",
        JSONArray().apply {
          devices.forEach { d ->
            put(
              JSONObject().apply {
                put("key", d.key)
                put("name", d.label)
                put("profile", d.profileId?.let(namesById::get) ?: JSONObject.NULL)
                put("lastSeen", d.lastSeen)
                put("type", d.type ?: JSONObject.NULL)
                put("suggestion", d.suggestion ?: JSONObject.NULL)
              }
            )
          }
        },
      )
    }
    return root.toString(2)
  }

  fun decode(text: String): Result<BackupData> {
    val root = envelope(text, KIND_BACKUP, BACKUP_FORMAT).getOrElse { return Result.failure(it) }
    val profiles = objects(root.optJSONArray("profiles")).mapNotNull { o ->
      val name = SonvaPegelRepository.cleanName(o.optString("name")) ?: return@mapNotNull null
      val state = SoundStateJson.fromJson(o.optJSONObject("state")) ?: return@mapNotNull null
      val updatedAt = o.optLong("updatedAt", 0L).coerceAtLeast(0L)
      BackupProfile(name = name, state = state, updatedAt = updatedAt)
    }
    val presets = objects(root.optJSONArray("presets")).mapNotNull { o ->
      val name = SonvaPegelRepository.cleanName(o.optString("name")) ?: return@mapNotNull null
      val gains = SoundStateJson.gains(o.optJSONArray("gains")) ?: return@mapNotNull null
      BackupPreset(name = name, gainsDb = SoundState(gainsDb = gains).normalized().gainsDb)
    }
    val sObj = root.optJSONObject("settings")
    val def = PegelSettings()
    val settings = if (sObj == null) {
      def
    } else {
      val explicitPolicy = text(sObj, "sonva_session_policy")?.let { wire ->
        PegelSessionPolicy.entries.firstOrNull { it.name == wire }
      }
      val resolvedPolicy = explicitPolicy ?: when (sObj.optString("mode")) {
        "global_only" -> PegelSessionPolicy.GLOBAL_ONLY
        "players_only" -> PegelSessionPolicy.PLAYERS_ONLY
        "auto" -> PegelSessionPolicy.AUTO
        else -> PegelSessionPolicy.PRIVATE_FIRST
      }
      val volPercent = if (sObj.has("sonva_master_volume_percent")) {
        sObj.optInt("sonva_master_volume_percent", def.masterVolumePercent)
      } else {
        def.masterVolumePercent
      }
      PegelSettings(
        enabled = def.enabled,
        sessionPolicy = resolvedPolicy,
        tuning = Tuning(
          bassCutoffHz = sObj.optInt("bassCutoffHz", def.tuning.bassCutoffHz),
          bassMaxDb = sObj.optInt("bassMaxDb", def.tuning.bassMaxDb),
          loudnessMaxDb = sObj.optInt("loudnessMaxDb", def.tuning.loudnessMaxDb),
        ),
        showReverb = sObj.optBoolean("showReverb", def.showReverb),
        showBalance = sObj.optBoolean("showBalance", def.showBalance),
        frameDurationMs = sObj.optInt("frameDurationMs", def.frameDurationMs),
        masterVolumePercent = volPercent,
      ).normalized()
    }
    val devices = objects(root.optJSONArray("devices")).mapNotNull { o ->
      val key = o.optString("key").trim().ifEmpty { return@mapNotNull null }
      val label = o.optString("name", o.optString("label", "")).trim()
      val profileName = text(o, "profile")
      val lastSeen = o.optLong("lastSeen", 0L).coerceAtLeast(0L)
      val type = text(o, "type")
      val suggestion = text(o, "suggestion")
      BackupDevice(
        key = key,
        label = label,
        profileName = profileName,
        lastSeen = lastSeen,
        type = type,
        suggestion = suggestion,
      )
    }
    return Result.success(BackupData(profiles, presets, settings, devices))
  }

  fun encodeProfile(profile: PegelProfile): String = JSONObject().apply {
    put("app", APP)
    put("format", PROFILE_FORMAT)
    put("kind", KIND_PROFILE)
    put("name", profile.name)
    put("state", SoundStateJson.toJson(profile.state))
  }.toString(2)

  fun decodeProfile(text: String): Result<BackupProfile> {
    val root = envelope(text, KIND_PROFILE, PROFILE_FORMAT).getOrElse { return Result.failure(it) }
    val name = SonvaPegelRepository.cleanName(root.optString("name")) ?: return fail(BackupError.NotPegel)
    val state = SoundStateJson.fromJson(root.optJSONObject("state")) ?: return fail(BackupError.NotPegel)
    return Result.success(BackupProfile(name = name, state = state, updatedAt = 0L))
  }

  private fun envelope(text: String, kind: String, maxFormat: Int): Result<JSONObject> {
    if (text.isBlank()) return fail(BackupError.Empty)
    val o = try {
      JSONObject(text)
    } catch (_: JSONException) {
      return fail(BackupError.NotJson)
    }
    if (o.optString("app") != APP) return fail(BackupError.NotPegel)
    val format = o.opt("format") as? Int ?: return fail(BackupError.NotPegel)
    if (format > maxFormat) return fail(BackupError.NewerFormat(format))
    if (format < 1) return fail(BackupError.NotPegel)
    if (o.optString("kind") != kind) return fail(BackupError.WrongKind)
    return Result.success(o)
  }

  private fun <T> fail(e: BackupError): Result<T> = Result.failure(BackupException(e))

  private fun objects(a: JSONArray?): List<JSONObject> =
    if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

  private fun text(o: JSONObject, key: String): String? =
    if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }
}
