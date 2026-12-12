package com.example.playback

import android.util.Log
import com.example.data.model.BassBoostMode
import com.example.data.model.EqualizerState
import com.example.data.pegel.PegelSessionPolicy
import com.example.data.pegel.PegelSettings
import com.example.playback.pegel.AndroidEffectChainFactory
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.ChainPlan
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.EffectChainFactory
import com.example.playback.pegel.EffectEngine
import com.example.playback.pegel.EngineState
import com.example.playback.pegel.GAIN_LIMIT_DB
import com.example.playback.pegel.GLOBAL_SESSION
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SessionMode
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.playback.pegel.Tuning
import com.example.playback.pegel.planFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PEGEL_LOG_TAG = "SonvaPegel"

enum class PegelSessionStrategy {
  IDLE,
  WAITING_FOR_SESSION,
  PRIVATE_SESSION,
  GLOBAL_SESSION,
  GLOBAL_MIX_FALLBACK,
  FAILED,
}

data class PegelRuntimeStatus(
  val strategy: PegelSessionStrategy = PegelSessionStrategy.IDLE,
  val target: Target = Target.None,
  val audioSessionId: Int = 0,
  val isEffectsActive: Boolean = false,
  val isPlaybackPlaying: Boolean = false,
  val chainStatus: ChainStatus? = null,
  val verification: PegelChainVerification? = null,
  val privateSessionError: String? = null,
  val globalFallbackError: String? = null,
  val sessionPolicy: PegelSessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
  val frameDurationMs: Int = 10,
  val failedPrivateSessions: Map<Int, String> = emptyMap(),
  val soundState: SoundState = SoundState(),
  val tuning: Tuning = Tuning(),
  val masterEnabled: Boolean = false,
)

/**
 * Legacy adapter converting SONVA's pre-Phase-3 [EqualizerState] into Pegel [SoundState] + [Tuning].
 * Kept strictly at the SONVA compatibility boundary for the untouched Phase 2 `EqualizerScreen`
 * and Phase 1 regression tests; [PegelAudioCoordinator]'s core operates purely on [SoundState] and [Tuning].
 */
object SonvaLegacyEqAdapter {
  fun toPegelInputs(
    state: EqualizerState,
    loudnessOn: Boolean = false,
    loudnessStrength: Float = 0.3f,
    reverb: ReverbRoom = ReverbRoom.NONE,
    tuningOverride: Tuning? = null,
  ): Pair<SoundState, Tuning> {
    val gains = List(BAND_COUNT) { idx ->
      val band = state.bandsDb.getOrElse(idx) { 0f }
      val trebleTilt = if (idx >= 7) state.trebleDb * 0.7f else 0f
      (band + trebleTilt).coerceIn(-GAIN_LIMIT_DB, GAIN_LIMIT_DB)
    }
    val soundState = SoundState(
      eqOn = state.enabled,
      gainsDb = gains,
      presetId = state.selectedPreset.lowercase(),
      bassOn = state.bassDb > 0.05f,
      bassStrength = (state.bassDb / 10f).coerceIn(0f, 1f),
      loudnessOn = loudnessOn,
      loudnessStrength = loudnessStrength.coerceIn(0f, 1f),
      virtualizerOn = state.virtualizerEnabled,
      virtualizerStrength = (state.virtualBass / 10f).coerceIn(0f, 1f),
      reverb = reverb,
      balance = 0f,
    ).normalized()

    val bassCutoffHz = when (state.bassMode) {
      BassBoostMode.DEEP -> 50
      BassBoostMode.WARM -> 90
      BassBoostMode.PUNCHY -> 110
    }
    val tuning = (tuningOverride ?: Tuning(
      bassCutoffHz = bassCutoffHz,
      bassMaxDb = 15,
      loudnessMaxDb = 20,
    )).copy(bassCutoffHz = bassCutoffHz).normalized()
    return soundState to tuning
  }
}

/**
 * Coordinates Pegel's unmodified [EffectEngine] inside SONVA using Pegel's full [SoundState] and
 * [Tuning] directly without SONVA rescaling or clipping.
 *
 * Supported [PegelSessionPolicy] modes:
 * - [PegelSessionPolicy.PRIVATE_FIRST] (default): waits (`WAITING_FOR_SESSION`) while
 *   `audioSessionId <= 0`; attaches privately (`SessionMode.PLAYERS_ONLY`) when `sessionId > 0`;
 *   explicitly catches `EffectChainFactory.create() == null` and verification/control-loss failures;
 *   records failed session ID + reason to avoid retry loops; falls back to `GLOBAL_MIX_FALLBACK`
 *   only after genuine private failure; returns to Private Session on a new session ID or [retryPrivateSession].
 * - [PegelSessionPolicy.PLAYERS_ONLY]: private sessions only; NEVER falls back to Global Session 0.
 * - [PegelSessionPolicy.GLOBAL_ONLY]: Pegel's `GLOBAL_ONLY` semantics (`GLOBAL_SESSION = 0`).
 * - [PegelSessionPolicy.AUTO]: Pegel's original `AUTO` semantics (Global Mix first when granted,
 *   falling back to announced player sessions otherwise).
 *
 * Also manages full lifecycle (pause, `STATE_IDLE`, shutdown, resume) and safe engine + chain
 * recreation when `frameDurationMs` changes.
 */
class PegelAudioCoordinator(
  private val fixedFactory: EffectChainFactory? = null,
  private val chainFactoryProvider: ((frameDurationMs: Int) -> EffectChainFactory)? = null,
  private val logger: (String) -> Unit = { msg -> Log.i(PEGEL_LOG_TAG, msg) },
  private val externalReverbManaged: Boolean = false,
) {

  constructor(
    chainFactory: EffectChainFactory,
    logger: (String) -> Unit = { msg -> Log.i(PEGEL_LOG_TAG, msg) },
    externalReverbManaged: Boolean = false,
  ) : this(
    fixedFactory = chainFactory,
    chainFactoryProvider = null,
    logger = logger,
    externalReverbManaged = externalReverbManaged,
  )

  private var currentFrameDurationMs: Int = 10
  private var chainTracker: SonvaPegelChainTracker = createTracker(currentFrameDurationMs)
  private var engine: EffectEngine = EffectEngine(chainTracker)

  private val _status = MutableStateFlow(PegelRuntimeStatus())
  val status: StateFlow<PegelRuntimeStatus> = _status.asStateFlow()

  private var packageName: String = "com.example"
  private var currentSessionId: Int = 0
  private var isPlaying: Boolean = false
  private var masterEnabled: Boolean = false
  private var sessionPolicy: PegelSessionPolicy = PegelSessionPolicy.PRIVATE_FIRST
  private var currentSoundState: SoundState = SoundState()
  private var currentTuning: Tuning = Tuning()

  private val failedPrivateSessions = LinkedHashMap<Int, String>()
  private var lastChainCreateFailureSessionId: Int? = null
  private var lastChainCreateFailureReason: String? = null
  private var usingGlobalFallback: Boolean = false
  private var isReconciling: Boolean = false
  private var lastPrivateError: String? = null
  private var lastGlobalError: String? = null
  private var lastVerification: PegelChainVerification? = null
  private var lastStrategy: PegelSessionStrategy = PegelSessionStrategy.IDLE

  // Optional legacy-bridge test overrides preserved only for Phase 1 regression tests
  private var legacyLoudnessOverrideEnabled: Boolean = false
  private var legacyLoudnessOverrideStrength: Float = 0.3f
  private var legacyReverbOverride: ReverbRoom = ReverbRoom.NONE

  private fun resolveFactory(frameDurationMs: Int): EffectChainFactory =
    fixedFactory ?: chainFactoryProvider?.invoke(frameDurationMs)
      ?: AndroidEffectChainFactory { frameDurationMs.toFloat() }

  private fun createTracker(frameDurationMs: Int): SonvaPegelChainTracker =
    SonvaPegelChainTracker(
      delegateFactory = resolveFactory(frameDurationMs),
      onControlLostObserved = { lostSessionId -> onTrackerControlLost(lostSessionId) },
      onChainCreateFailed = { failedSessionId, reason ->
        onTrackerCreateFailed(failedSessionId, reason)
      },
    )

  /**
   * Primary Phase 2 initialization operating directly on Pegel's full [SoundState], [Tuning],
   * [PegelSessionPolicy], and `frameDurationMs`.
   */
  @Synchronized
  fun initialize(
    packageName: String,
    audioSessionId: Int,
    soundState: SoundState,
    tuning: Tuning = Tuning(),
    sessionPolicy: PegelSessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
    frameDurationMs: Int = 10,
    masterEnabled: Boolean = true,
    playing: Boolean,
  ) {
    this.packageName = packageName.ifBlank { "com.example" }
    this.currentSessionId = audioSessionId.coerceAtLeast(0)
    this.currentSoundState = soundState.normalized()
    this.currentTuning = tuning.normalized()
    this.sessionPolicy = sessionPolicy
    this.masterEnabled = masterEnabled
    this.isPlaying = playing
    this.usingGlobalFallback = false
    this.failedPrivateSessions.clear()
    this.lastChainCreateFailureSessionId = null
    this.lastChainCreateFailureReason = null
    this.lastPrivateError = null
    this.lastGlobalError = null
    this.lastVerification = null

    val cleanFrameMs = frameDurationMs.coerceIn(PegelSettings.FRAME_MIN_MS, PegelSettings.FRAME_MAX_MS)
    if (cleanFrameMs != this.currentFrameDurationMs) {
      rebuildEngineForFrameDurationLocked(cleanFrameMs)
    }

    logger(
      "Initialized Pegel coordinator (policy=$sessionPolicy, sessionId=${this.currentSessionId}, " +
        "playing=$playing, masterEnabled=$masterEnabled, frameMs=$currentFrameDurationMs)"
    )
    reconcileLocked()
  }

  /**
   * Phase 1 compatibility overload delegating through [SonvaLegacyEqAdapter].
   */
  @Deprecated("Use initialize() with SoundState, Tuning, and PegelSessionPolicy directly")
  @Synchronized
  fun initialize(
    packageName: String,
    audioSessionId: Int,
    eqState: EqualizerState,
    playing: Boolean,
  ) {
    val (soundState, tuning) = SonvaLegacyEqAdapter.toPegelInputs(
      state = eqState,
      loudnessOn = legacyLoudnessOverrideEnabled,
      loudnessStrength = legacyLoudnessOverrideStrength,
      reverb = legacyReverbOverride,
    )
    initialize(
      packageName = packageName,
      audioSessionId = audioSessionId,
      soundState = soundState,
      tuning = tuning,
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      frameDurationMs = currentFrameDurationMs,
      masterEnabled = eqState.enabled,
      playing = playing,
    )
  }

  @Synchronized
  fun updateSoundState(soundState: SoundState) {
    this.currentSoundState = soundState.normalized()
    reconcileLocked()
  }

  @Synchronized
  fun updateTuning(tuning: Tuning) {
    this.currentTuning = tuning.normalized()
    reconcileLocked()
  }

  @Synchronized
  fun updateSoundAndTuning(
    soundState: SoundState,
    tuning: Tuning,
    masterEnabled: Boolean = this.masterEnabled,
  ) {
    this.currentSoundState = soundState.normalized()
    this.currentTuning = tuning.normalized()
    this.masterEnabled = masterEnabled
    reconcileLocked()
  }

  @Synchronized
  fun setMasterEnabled(enabled: Boolean) {
    if (this.masterEnabled == enabled) return
    this.masterEnabled = enabled
    logger("Pegel masterEnabled=$enabled")
    reconcileLocked()
  }

  @Synchronized
  fun updateSessionPolicy(policy: PegelSessionPolicy) {
    if (this.sessionPolicy == policy) return
    this.sessionPolicy = policy
    this.usingGlobalFallback = false
    this.lastPrivateError = null
    this.lastGlobalError = null
    // Re-evaluate fresh with the new policy (resetting old session attachments cleanly)
    engine.setEnabled(false)
    if (currentSessionId > 0) {
      engine.onSessionClosed(currentSessionId)
    }
    engine.forgetPlayers()
    logger("Pegel sessionPolicy updated -> $policy")
    reconcileLocked()
  }

  /**
   * Safely disables the engine, releases existing chains, recreates the factory & engine with
   * [newFrameDurationMs], and re-applies [currentSoundState] and [currentTuning] without losing state.
   */
  @Synchronized
  fun updateFrameDurationMs(newFrameDurationMs: Int) {
    val cleanFrameMs = newFrameDurationMs.coerceIn(PegelSettings.FRAME_MIN_MS, PegelSettings.FRAME_MAX_MS)
    if (cleanFrameMs == currentFrameDurationMs) return
    logger("Recreating Pegel engine for frameDurationMs=$currentFrameDurationMs -> $cleanFrameMs")
    rebuildEngineForFrameDurationLocked(cleanFrameMs)
    // Fresh factory & DynamicsProcessing config -> allow private session cleanly again
    failedPrivateSessions.clear()
    usingGlobalFallback = false
    lastPrivateError = null
    lastGlobalError = null
    lastVerification = null
    reconcileLocked()
  }

  private fun rebuildEngineForFrameDurationLocked(cleanFrameMs: Int) {
    engine.setEnabled(false)
    if (currentSessionId > 0) {
      engine.onSessionClosed(currentSessionId)
    }
    engine.shutdown()
    chainTracker.clear()
    currentFrameDurationMs = cleanFrameMs
    chainTracker = createTracker(cleanFrameMs)
    engine = EffectEngine(chainTracker)
  }

  @Synchronized
  fun retryPrivateSession() {
    if (currentSessionId > 0) {
      failedPrivateSessions.remove(currentSessionId)
    }
    usingGlobalFallback = false
    lastPrivateError = null
    lastGlobalError = null
    lastChainCreateFailureSessionId = null
    lastChainCreateFailureReason = null
    logger("Retry private session requested (sessionId=$currentSessionId)")
    reconcileLocked()
  }

  /**
   * Detaches from an active player-specific session (e.g., if stuck on a stale session) and
   * returns to the global mix under [PegelSessionPolicy.PRIVATE_FIRST] or [PegelSessionPolicy.AUTO].
   */
  @Synchronized
  fun detachPlayers() {
    if (currentSessionId > 0) {
      engine.onSessionClosed(currentSessionId)
    }
    engine.forgetPlayers()
    if (sessionPolicy == PegelSessionPolicy.PRIVATE_FIRST) {
      usingGlobalFallback = true
    }
    logger("Detached player sessions (policy=$sessionPolicy, sessionId=$currentSessionId)")
    reconcileLocked()
  }

  @Synchronized
  fun onAudioSessionIdChanged(newSessionId: Int) {
    val cleanId = newSessionId.coerceAtLeast(0)
    if (cleanId == currentSessionId) return
    val oldId = currentSessionId
    if (oldId > 0) {
      engine.onSessionClosed(oldId)
    }
    currentSessionId = cleanId
    // When ExoPlayer assigns a fresh session ID not in failedPrivateSessions, always try Private Session again.
    if (cleanId <= 0 || cleanId !in failedPrivateSessions) {
      usingGlobalFallback = false
      lastPrivateError = null
    }
    logger("Audio session changed: $oldId -> $cleanId")
    reconcileLocked()
  }

  @Synchronized
  fun onPlayingChanged(playing: Boolean) {
    if (this.isPlaying == playing) return
    this.isPlaying = playing
    logger("Playback playing=$playing (sessionId=$currentSessionId, policy=$sessionPolicy, strategy=$lastStrategy)")
    reconcileLocked()
  }

  @Synchronized
  fun onPlaybackEnded() {
    isPlaying = false
    logger("Playback ended -> releasing active Pegel chains")
    reconcileLocked()
  }

  @Synchronized
  fun onPlaybackStopped() {
    isPlaying = false
    logger("Playback idle/stopped -> releasing active Pegel chains")
    reconcileLocked()
  }

  @Deprecated("Use updateSoundState / updateSoundAndTuning directly")
  @Synchronized
  fun updateEqualizerState(state: EqualizerState) {
    val (soundState, tuning) = SonvaLegacyEqAdapter.toPegelInputs(
      state = state,
      loudnessOn = legacyLoudnessOverrideEnabled,
      loudnessStrength = legacyLoudnessOverrideStrength,
      reverb = legacyReverbOverride,
      tuningOverride = currentTuning,
    )
    this.currentSoundState = soundState
    this.currentTuning = tuning
    this.masterEnabled = state.enabled
    reconcileLocked()
  }

  @Deprecated("Use SoundState.loudnessOn / loudnessStrength directly")
  @Synchronized
  fun setLoudnessTestOverride(enabled: Boolean, strength: Float = 0.3f) {
    this.legacyLoudnessOverrideEnabled = enabled
    this.legacyLoudnessOverrideStrength = strength.coerceIn(0f, 1f)
    this.currentSoundState = this.currentSoundState.copy(
      loudnessOn = enabled,
      loudnessStrength = this.legacyLoudnessOverrideStrength,
    ).normalized()
    reconcileLocked()
  }

  @Deprecated("Use SoundState.reverb directly")
  @Synchronized
  fun setReverbTestOverride(room: ReverbRoom) {
    this.legacyReverbOverride = room
    this.currentSoundState = this.currentSoundState.copy(reverb = room).normalized()
    reconcileLocked()
  }

  /**
   * Checks whether control was lost asynchronously (e.g. another equalizer took control) and
   * updates coordinator strategy according to the active [PegelSessionPolicy].
   */
  @Synchronized
  fun checkControlHealth() {
    val shouldBeActive = masterEnabled && isPlaying
    if (!shouldBeActive) return
    val engState = engine.state.value
    when (sessionPolicy) {
      PegelSessionPolicy.PRIVATE_FIRST -> {
        if (currentSessionId <= 0) return
        if (lastStrategy == PegelSessionStrategy.PRIVATE_SESSION && engState.target == Target.None) {
          val reason = "Lost control on private audioSessionId=$currentSessionId"
          lastPrivateError = reason
          failedPrivateSessions[currentSessionId] = reason
          usingGlobalFallback = true
          logger("$reason -> falling back to Global Mix (0)")
          reconcileLocked()
        } else if (lastStrategy == PegelSessionStrategy.GLOBAL_MIX_FALLBACK && engState.target == Target.None) {
          lastGlobalError = "Lost control on Global Mix (session 0)"
          publishLocked(PegelSessionStrategy.FAILED, engState)
        }
      }
      PegelSessionPolicy.PLAYERS_ONLY -> {
        if (currentSessionId <= 0) return
        if (lastStrategy == PegelSessionStrategy.PRIVATE_SESSION && engState.target == Target.None) {
          val reason = "Lost control on private audioSessionId=$currentSessionId (PLAYERS_ONLY)"
          lastPrivateError = reason
          failedPrivateSessions[currentSessionId] = reason
          engine.setEnabled(false)
          logger(reason)
          publishLocked(PegelSessionStrategy.FAILED, engine.state.value)
        }
      }
      PegelSessionPolicy.GLOBAL_ONLY -> {
        if ((lastStrategy == PegelSessionStrategy.GLOBAL_SESSION || lastStrategy == PegelSessionStrategy.GLOBAL_MIX_FALLBACK) &&
          engState.target == Target.None
        ) {
          lastGlobalError = "Lost control on Global Mix (session 0)"
          publishLocked(PegelSessionStrategy.FAILED, engState)
        }
      }
      PegelSessionPolicy.AUTO -> {
        val rawPlan = planFor(currentSoundState, currentTuning)
        val enginePlan = if (externalReverbManaged) rawPlan.copy(reverb = ReverbRoom.NONE) else rawPlan
        reconcileAutoPostEngineStateLocked(enginePlan, engState)
      }
    }
  }

  @Synchronized
  fun shutdown() {
    isPlaying = false
    if (currentSessionId > 0) {
      engine.onSessionClosed(currentSessionId)
    }
    engine.shutdown()
    chainTracker.clear()
    currentSessionId = 0
    usingGlobalFallback = false
    failedPrivateSessions.clear()
    lastChainCreateFailureSessionId = null
    lastChainCreateFailureReason = null
    lastVerification = null
    lastStrategy = PegelSessionStrategy.IDLE
    logger("Pegel coordinator shut down; all native effects released")
    publishLocked(PegelSessionStrategy.IDLE, engine.state.value)
  }

  /**
   * Direct passthrough to Pegel's [planFor] without SONVA scaling or truncation.
   */
  fun currentPlan(): ChainPlan = planFor(currentSoundState, currentTuning)

  @Synchronized
  private fun onTrackerCreateFailed(failedSessionId: Int, reason: String) {
    lastChainCreateFailureSessionId = failedSessionId
    lastChainCreateFailureReason = reason
    logger("Explicit EffectChainFactory.create() null failure detected: $reason")
  }

  @Synchronized
  private fun onTrackerControlLost(lostSessionId: Int) {
    if (isReconciling) return
    val shouldBeActive = masterEnabled && isPlaying
    if (!shouldBeActive) return
    when (sessionPolicy) {
      PegelSessionPolicy.PRIVATE_FIRST,
      PegelSessionPolicy.PLAYERS_ONLY -> {
        if (lostSessionId == currentSessionId && lastStrategy == PegelSessionStrategy.PRIVATE_SESSION) {
          checkControlHealth()
        } else if (lostSessionId == GLOBAL_SESSION && lastStrategy == PegelSessionStrategy.GLOBAL_MIX_FALLBACK) {
          checkControlHealth()
        }
      }
      PegelSessionPolicy.GLOBAL_ONLY -> {
        if (lostSessionId == GLOBAL_SESSION) {
          checkControlHealth()
        }
      }
      PegelSessionPolicy.AUTO -> {
        checkControlHealth()
      }
    }
  }

  private fun reconcileLocked() {
    isReconciling = true
    try {
      val plan: ChainPlan = planFor(currentSoundState, currentTuning)
      val enginePlan: ChainPlan = if (externalReverbManaged) {
        plan.copy(reverb = ReverbRoom.NONE)
      } else {
        plan
      }
      engine.setPlan(enginePlan)

      val shouldBeActive = masterEnabled && isPlaying
      if (!shouldBeActive) {
        engine.setEnabled(false)
        lastVerification = null
        publishLocked(PegelSessionStrategy.IDLE, engine.state.value)
        return
      }

      when (sessionPolicy) {
        PegelSessionPolicy.PRIVATE_FIRST -> reconcilePrivateFirstLocked(enginePlan)
        PegelSessionPolicy.PLAYERS_ONLY -> reconcilePlayersOnlyLocked(enginePlan)
        PegelSessionPolicy.GLOBAL_ONLY -> reconcileGlobalOnlyLocked(enginePlan)
        PegelSessionPolicy.AUTO -> reconcileAutoLocked(enginePlan)
      }
    } finally {
      isReconciling = false
    }
  }

  private fun reconcilePrivateFirstLocked(plan: ChainPlan) {
    if (currentSessionId <= 0) {
      engine.setEnabled(false)
      lastVerification = null
      if (lastStrategy != PegelSessionStrategy.WAITING_FOR_SESSION) {
        logger("Waiting for ExoPlayer audioSessionId > 0 before attaching Pegel effects")
      }
      publishLocked(PegelSessionStrategy.WAITING_FOR_SESSION, engine.state.value)
      return
    }

    val canTryPrivate = currentSessionId !in failedPrivateSessions && !usingGlobalFallback
    if (canTryPrivate) {
      lastChainCreateFailureSessionId = null
      lastChainCreateFailureReason = null

      engine.setMode(SessionMode.PLAYERS_ONLY)
      engine.onSessionOpened(currentSessionId, packageName)
      engine.setEnabled(true)

      val engState = engine.state.value
      val verification = chainTracker.verifySession(
        sessionId = currentSessionId,
        expectedPlan = plan,
        expectedEnabled = true,
        engineState = engState,
        expectedTargetMatches = engState.target is Target.Players,
      )
      val createReturnedNull = lastChainCreateFailureSessionId == currentSessionId ||
        verification.createReturnedNull

      if (!createReturnedNull && !engState.failed && engState.target is Target.Players && verification.passed) {
        lastVerification = verification
        lastPrivateError = null
        logger(
          "Pegel ACTIVE on PRIVATE sessionId=$currentSessionId " +
            "(dynamics=${engState.status?.dynamics}, virt=${engState.status?.virtualizer}, reverb=${engState.status?.reverb})"
        )
        publishLocked(PegelSessionStrategy.PRIVATE_SESSION, engState)
        return
      }

      val reason = when {
        createReturnedNull ->
          lastChainCreateFailureReason
            ?: verification.failureReason
            ?: "EffectChainFactory.create($currentSessionId) returned null"
        verification.failureReason != null -> verification.failureReason
        engState.failed -> "EffectEngine failed on private sessionId=$currentSessionId"
        else -> "Private sessionId=$currentSessionId verification did not pass"
      }
      lastPrivateError = reason
      failedPrivateSessions[currentSessionId] = reason
      engine.onSessionClosed(currentSessionId)
      usingGlobalFallback = true
      logger("Private sessionId=$currentSessionId failed ($reason) -> falling back to Global Mix (0)")
    }

    // Fallback ONLY after actual private failure or control loss
    attachGlobalLocked(plan, strategyOnSuccess = PegelSessionStrategy.GLOBAL_MIX_FALLBACK)
  }

  private fun reconcilePlayersOnlyLocked(plan: ChainPlan) {
    if (currentSessionId <= 0) {
      engine.setEnabled(false)
      lastVerification = null
      publishLocked(PegelSessionStrategy.WAITING_FOR_SESSION, engine.state.value)
      return
    }

    val recordedFailure = failedPrivateSessions[currentSessionId]
    if (recordedFailure != null) {
      // Already failed on this session ID: do not loop uncontrollably, and NEVER use Global 0.
      engine.setEnabled(false)
      lastPrivateError = recordedFailure
      publishLocked(PegelSessionStrategy.FAILED, engine.state.value)
      return
    }

    lastChainCreateFailureSessionId = null
    lastChainCreateFailureReason = null

    engine.setMode(SessionMode.PLAYERS_ONLY)
    engine.onSessionOpened(currentSessionId, packageName)
    engine.setEnabled(true)

    val engState = engine.state.value
    val verification = chainTracker.verifySession(
      sessionId = currentSessionId,
      expectedPlan = plan,
      expectedEnabled = true,
      engineState = engState,
      expectedTargetMatches = engState.target is Target.Players,
    )
    lastVerification = verification

    val createReturnedNull = lastChainCreateFailureSessionId == currentSessionId ||
      verification.createReturnedNull

    if (!createReturnedNull && !engState.failed && engState.target is Target.Players && verification.passed) {
      lastPrivateError = null
      publishLocked(PegelSessionStrategy.PRIVATE_SESSION, engState)
    } else {
      val reason = when {
        createReturnedNull ->
          lastChainCreateFailureReason
            ?: verification.failureReason
            ?: "EffectChainFactory.create($currentSessionId) returned null"
        verification.failureReason != null -> verification.failureReason
        engState.failed -> "EffectEngine failed on private sessionId=$currentSessionId"
        else -> "Private sessionId=$currentSessionId unavailable in PLAYERS_ONLY"
      }
      lastPrivateError = reason
      failedPrivateSessions[currentSessionId] = reason
      engine.onSessionClosed(currentSessionId)
      engine.setEnabled(false)
      logger("PLAYERS_ONLY failed on sessionId=$currentSessionId ($reason); Global Mix NOT used")
      publishLocked(PegelSessionStrategy.FAILED, engine.state.value)
    }
  }

  private fun reconcileGlobalOnlyLocked(plan: ChainPlan) {
    attachGlobalLocked(plan, strategyOnSuccess = PegelSessionStrategy.GLOBAL_SESSION)
  }

  private fun reconcileAutoLocked(plan: ChainPlan) {
    if (currentSessionId > 0 && currentSessionId !in failedPrivateSessions) {
      engine.onSessionOpened(currentSessionId, packageName)
    }
    engine.setMode(SessionMode.AUTO)
    engine.setEnabled(true)
    reconcileAutoPostEngineStateLocked(plan, engine.state.value)
  }

  private fun reconcileAutoPostEngineStateLocked(plan: ChainPlan, engState: EngineState) {
    when (engState.target) {
      Target.GlobalMix -> {
        val verification = chainTracker.verifySession(
          sessionId = GLOBAL_SESSION,
          expectedPlan = plan,
          expectedEnabled = true,
          engineState = engState,
          expectedTargetMatches = true,
        )
        lastVerification = verification
        if (!engState.failed && verification.passed) {
          lastGlobalError = null
          publishLocked(PegelSessionStrategy.GLOBAL_SESSION, engState)
        } else {
          lastGlobalError = verification.failureReason ?: "Global Mix verification failed under AUTO"
          publishLocked(PegelSessionStrategy.FAILED, engState)
        }
      }
      is Target.Players -> {
        val verification = chainTracker.verifySession(
          sessionId = currentSessionId,
          expectedPlan = plan,
          expectedEnabled = true,
          engineState = engState,
          expectedTargetMatches = true,
        )
        lastVerification = verification
        if (!engState.failed && verification.passed) {
          lastPrivateError = null
          publishLocked(PegelSessionStrategy.PRIVATE_SESSION, engState)
        } else {
          val reason = verification.failureReason ?: "Private session verification failed under AUTO"
          lastPrivateError = reason
          if (currentSessionId > 0) failedPrivateSessions[currentSessionId] = reason
          publishLocked(PegelSessionStrategy.FAILED, engState)
        }
      }
      Target.None -> {
        lastVerification = null
        val reason = lastChainCreateFailureReason
          ?: chainTracker.lastCreateFailureReason(GLOBAL_SESSION)
          ?: if (currentSessionId > 0) chainTracker.lastCreateFailureReason(currentSessionId) else null
          ?: "No audio effect target granted under AUTO"
        lastGlobalError = reason
        publishLocked(PegelSessionStrategy.FAILED, engState)
      }
    }
  }

  private fun attachGlobalLocked(plan: ChainPlan, strategyOnSuccess: PegelSessionStrategy) {
    lastChainCreateFailureSessionId = null
    lastChainCreateFailureReason = null

    engine.setMode(SessionMode.GLOBAL_ONLY)
    engine.setEnabled(true)

    val globalState = engine.state.value
    val globalVerification = chainTracker.verifySession(
      sessionId = GLOBAL_SESSION,
      expectedPlan = plan,
      expectedEnabled = true,
      engineState = globalState,
      expectedTargetMatches = globalState.target == Target.GlobalMix,
    )
    lastVerification = globalVerification

    val createReturnedNull = lastChainCreateFailureSessionId == GLOBAL_SESSION ||
      globalVerification.createReturnedNull

    if (!createReturnedNull && !globalState.failed && globalState.target == Target.GlobalMix && globalVerification.passed) {
      lastGlobalError = null
      logger(
        "Pegel ACTIVE on GLOBAL_SESSION=0 ($strategyOnSuccess, " +
          "dynamics=${globalState.status?.dynamics}, virt=${globalState.status?.virtualizer})"
      )
      publishLocked(strategyOnSuccess, globalState)
    } else {
      val reason = when {
        createReturnedNull ->
          lastChainCreateFailureReason
            ?: globalVerification.failureReason
            ?: "EffectChainFactory.create(0) returned null"
        globalVerification.failureReason != null -> globalVerification.failureReason
        else -> "Global Audio Mix (session 0) unavailable or control denied"
      }
      lastGlobalError = reason
      logger("Pegel FAILED on Global Mix (session 0): $reason")
      publishLocked(PegelSessionStrategy.FAILED, globalState)
    }
  }

  private fun publishLocked(strategy: PegelSessionStrategy, engState: EngineState) {
    lastStrategy = strategy
    val active = engState.target != Target.None && !engState.failed && isPlaying && masterEnabled
    val effectiveChainStatus = engState.status?.let { st ->
      if (externalReverbManaged) st.copy(reverb = true) else st
    }
    _status.value = PegelRuntimeStatus(
      strategy = strategy,
      target = engState.target,
      audioSessionId = when (engState.target) {
        Target.GlobalMix -> GLOBAL_SESSION
        is Target.Players -> currentSessionId
        Target.None -> currentSessionId
      },
      isEffectsActive = active,
      isPlaybackPlaying = isPlaying,
      chainStatus = effectiveChainStatus,
      verification = lastVerification,
      privateSessionError = lastPrivateError,
      globalFallbackError = lastGlobalError,
      sessionPolicy = sessionPolicy,
      frameDurationMs = currentFrameDurationMs,
      failedPrivateSessions = failedPrivateSessions.toMap(),
      soundState = currentSoundState,
      tuning = currentTuning,
      masterEnabled = masterEnabled,
    )
  }
}
