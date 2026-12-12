package com.example.playback

import android.media.audiofx.AudioEffect
import com.example.playback.pegel.ChainPlan
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.EffectChain
import com.example.playback.pegel.EffectChainFactory
import com.example.playback.pegel.EngineState
import java.util.UUID

/**
 * SONVA-side verification report for a Pegel [EffectChain].
 *
 * Architectural constraint: Pegel's `AndroidEffectChain` keeps its native `DynamicsProcessing`,
 * `Virtualizer`, and `PresetReverb` fields private, and SONVA intentionally prohibits both
 * modifying Pegel's interfaces and using reflection. Therefore:
 * - Direct per-band/input-gain/limiter readback on Pegel's internal `DynamicsProcessing` instance
 *   is not performed (`directNativeReadbackAvailable = false`).
 * - Verification relies on stable public Pegel + Android contracts:
 *   1. Chain creation succeeded (`chainCreated`, and `!createReturnedNull`).
 *   2. Required DSP support was granted (`chain.status.dynamics`).
 *   3. `EffectEngine` dispatched `apply(plan, enabled)` to the chain matching the expected
 *      `ChainPlan` and `enabled` flag without throwing (`planApplied`, `appliedPlanMatches`,
 *      `appliedEnabledMatches`).
 *   4. No control loss was reported synchronously or via `ControlStatusListener -> onControlLost`
 *      (`!controlLostObserved` and `!released`).
 *   5. `EffectEngine.state` confirms the expected active `Target` (`engineTargetMatched`).
 *   6. Optional platform descriptor check via `AudioEffect.queryEffects()` when available on Android.
 */
data class PegelChainVerification(
  val sessionId: Int,
  val chainCreated: Boolean,
  val dynamicsSupportedByChain: Boolean,
  val virtualizerSupportedByChain: Boolean,
  val reverbSupportedByChain: Boolean,
  val dynamicsDescriptorAvailable: Boolean?,
  val planApplied: Boolean,
  val appliedPlanMatches: Boolean,
  val appliedEnabledMatches: Boolean,
  val controlLostObserved: Boolean,
  val released: Boolean,
  val engineTargetMatched: Boolean,
  val directNativeReadbackAvailable: Boolean = false,
  val nativeReadbackConstraint: String = DEFAULT_NATIVE_READBACK_CONSTRAINT,
  val failureReason: String? = null,
  val createReturnedNull: Boolean = false,
) {
  val passed: Boolean
    get() = chainCreated &&
      !createReturnedNull &&
      dynamicsSupportedByChain &&
      planApplied &&
      appliedPlanMatches &&
      appliedEnabledMatches &&
      !controlLostObserved &&
      !released &&
      engineTargetMatched

  companion object {
    const val DEFAULT_NATIVE_READBACK_CONSTRAINT =
      "Direct native AudioEffect readback (hasControl/PreEQ/PostEQ/InputGain/Limiter) is omitted " +
        "because Pegel encapsulates native instances privately and both modifying Pegel and using " +
        "reflection are prohibited; verified via ChainStatus, EffectEngine state, synchronous apply(), " +
        "ControlStatusListener->onControlLost, and AudioEffect.queryEffects()."
  }
}

/**
 * SONVA wrapper around Pegel's [EffectChainFactory] that tracks applied [ChainPlan]s, lifecycle
 * release, explicit `create() == null` creation failures, and `onControlLost` events without
 * touching any file in `com.example.playback.pegel`.
 */
class SonvaPegelChainTracker(
  private val delegateFactory: EffectChainFactory,
  private val onControlLostObserved: (sessionId: Int) -> Unit = {},
  private val onChainCreateFailed: (sessionId: Int, reason: String) -> Unit = { _, _ -> },
) : EffectChainFactory {

  private val lock = Any()
  private val trackedChains = LinkedHashMap<Int, TrackedEffectChain>()
  private val failedCreateReasons = LinkedHashMap<Int, String>()

  override fun create(sessionId: Int): EffectChain? {
    val delegate = delegateFactory.create(sessionId)
    if (delegate == null) {
      val reason = "EffectChainFactory.create($sessionId) returned null"
      synchronized(lock) {
        trackedChains.remove(sessionId)
        failedCreateReasons[sessionId] = reason
      }
      onChainCreateFailed(sessionId, reason)
      return null
    }
    val tracked = TrackedEffectChain(delegate)
    synchronized(lock) {
      failedCreateReasons.remove(sessionId)
      trackedChains[sessionId] = tracked
    }
    return tracked
  }

  fun lastCreateFailureReason(sessionId: Int): String? =
    synchronized(lock) { failedCreateReasons[sessionId] }

  fun clear() {
    synchronized(lock) {
      trackedChains.clear()
      failedCreateReasons.clear()
    }
  }

  fun verifySession(
    sessionId: Int,
    expectedPlan: ChainPlan,
    expectedEnabled: Boolean,
    engineState: EngineState,
    expectedTargetMatches: Boolean,
  ): PegelChainVerification {
    val tracked: TrackedEffectChain?
    val createFailureReason: String?
    synchronized(lock) {
      tracked = trackedChains[sessionId]
      createFailureReason = failedCreateReasons[sessionId]
    }
    val descriptorAvailable = queryDynamicsDescriptorAvailable()

    if (tracked == null) {
      val returnedNull = createFailureReason != null
      val reason = when {
        createFailureReason != null -> createFailureReason
        descriptorAvailable == false ->
          "Device AudioEffect.queryEffects() reports no DynamicsProcessing support"
        else ->
          "No active Pegel EffectChain created for sessionId=$sessionId"
      }
      return PegelChainVerification(
        sessionId = sessionId,
        chainCreated = false,
        dynamicsSupportedByChain = false,
        virtualizerSupportedByChain = false,
        reverbSupportedByChain = false,
        dynamicsDescriptorAvailable = descriptorAvailable,
        planApplied = false,
        appliedPlanMatches = false,
        appliedEnabledMatches = false,
        controlLostObserved = false,
        released = false,
        engineTargetMatched = expectedTargetMatches,
        failureReason = reason,
        createReturnedNull = returnedNull,
      )
    }

    val status = tracked.status
    val appliedPlan = tracked.lastAppliedPlan
    val appliedEnabled = tracked.lastAppliedEnabled
    val planApplied = tracked.applyCount > 0 && appliedPlan != null
    val planMatches = appliedPlan == expectedPlan
    val enabledMatches = appliedEnabled == expectedEnabled
    val lost = tracked.controlLostObserved
    val isReleased = tracked.released

    val failure = when {
      lost -> "EffectChain reported control lost on sessionId=$sessionId"
      isReleased -> "EffectChain already released on sessionId=$sessionId"
      !status.dynamics -> "DynamicsProcessing unavailable in ChainStatus on sessionId=$sessionId"
      !planApplied -> "ChainPlan was never applied on sessionId=$sessionId"
      !planMatches -> "Applied ChainPlan mismatch on sessionId=$sessionId"
      !enabledMatches -> "Applied enabled state mismatch (expected=$expectedEnabled, actual=$appliedEnabled)"
      !expectedTargetMatches || engineState.failed ->
        "EffectEngine target mismatch (${engineState.target}, failed=${engineState.failed})"
      else -> null
    }

    return PegelChainVerification(
      sessionId = sessionId,
      chainCreated = true,
      dynamicsSupportedByChain = status.dynamics,
      virtualizerSupportedByChain = status.virtualizer,
      reverbSupportedByChain = status.reverb,
      dynamicsDescriptorAvailable = descriptorAvailable,
      planApplied = planApplied,
      appliedPlanMatches = planMatches,
      appliedEnabledMatches = enabledMatches,
      controlLostObserved = lost,
      released = isReleased,
      engineTargetMatched = expectedTargetMatches && !engineState.failed,
      failureReason = failure,
      createReturnedNull = false,
    )
  }

  private fun queryDynamicsDescriptorAvailable(): Boolean? {
    val effects = runCatching { AudioEffect.queryEffects() }.getOrNull() ?: return null
    if (effects.isEmpty()) return null
    return effects.any { descriptor ->
      descriptor.type == DYNAMICS_PROCESSING_TYPE_UUID
    }
  }

  private inner class TrackedEffectChain(
    private val delegate: EffectChain,
  ) : EffectChain {

    override val sessionId: Int
      get() = delegate.sessionId

    override val status: ChainStatus
      get() = delegate.status

    @Volatile
    var lastAppliedPlan: ChainPlan? = null
      private set

    @Volatile
    var lastAppliedEnabled: Boolean? = null
      private set

    @Volatile
    var applyCount: Int = 0
      private set

    @Volatile
    var controlLostObserved: Boolean = false
      private set

    @Volatile
    var released: Boolean = false
      private set

    override var onControlLost: (() -> Unit)?
      get() = delegate.onControlLost
      set(value) {
        delegate.onControlLost = if (value == null) {
          null
        } else {
          {
            controlLostObserved = true
            value.invoke()
            onControlLostObserved(sessionId)
          }
        }
      }

    override fun apply(plan: ChainPlan, enabled: Boolean) {
      lastAppliedPlan = plan
      lastAppliedEnabled = enabled
      applyCount++
      delegate.apply(plan, enabled)
    }

    override fun release() {
      released = true
      delegate.release()
    }
  }

  private companion object {
    // Standard Android AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING UUID (API 28+)
    val DYNAMICS_PROCESSING_TYPE_UUID: UUID =
      UUID.fromString("7261676f-6d75-7369-6364-28e2fd3ac39e")
  }
}
