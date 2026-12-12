package com.example

import com.example.data.model.BassBoostMode
import com.example.data.model.EqualizerState
import com.example.playback.PegelAudioCoordinator
import com.example.playback.PegelSessionStrategy
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.ChainPlan
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.EffectChain
import com.example.playback.pegel.EffectChainFactory
import com.example.playback.pegel.GLOBAL_SESSION
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.playback.pegel.Tuning
import com.example.playback.pegel.inputGainsDb
import com.example.playback.pegel.planFor
import com.example.playback.resolveSonvaPlayerVolume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PegelEngineIntegrationTest {

  private class TestEffectChain(
    override val sessionId: Int,
    override val status: ChainStatus,
    private val failApplyByControlLoss: Boolean = false,
  ) : EffectChain {
    val applied = mutableListOf<Pair<ChainPlan, Boolean>>()
    var releasedCount = 0
    override var onControlLost: (() -> Unit)? = null

    override fun apply(plan: ChainPlan, enabled: Boolean) {
      applied += plan to enabled
      if (failApplyByControlLoss && enabled) {
        // Mirrors AndroidEffectChain.apply() calling onControlLost when platform throws
        onControlLost?.invoke()
      }
    }

    override fun release() {
      releasedCount++
    }
  }

  private class TestEffectChainFactory : EffectChainFactory {
    val created = mutableListOf<TestEffectChain>()
    val failingSessions = mutableSetOf<Int>()
    val controlLossOnApplySessions = mutableSetOf<Int>()
    var statusProvider: (Int) -> ChainStatus = {
      ChainStatus(dynamics = true, virtualizer = true, reverb = it != GLOBAL_SESSION)
    }

    override fun create(sessionId: Int): EffectChain? {
      if (sessionId in failingSessions) return null
      val chain = TestEffectChain(
        sessionId = sessionId,
        status = statusProvider(sessionId),
        failApplyByControlLoss = sessionId in controlLossOnApplySessions,
      )
      created += chain
      return chain
    }

    val live: List<TestEffectChain> get() = created.filter { it.releasedCount == 0 }
    fun liveOn(sessionId: Int): TestEffectChain = live.single { it.sessionId == sessionId }
  }

  @Test
  fun `stays in WAITING_FOR_SESSION when audioSessionId is 0 and never uses Global 0 until private session arrives or fails`() {
    val factory = TestEffectChainFactory()
    val coordinator = PegelAudioCoordinator(chainFactory = factory, logger = {})
    val eqState = EqualizerState(enabled = true, bassDb = 5f)

    // ExoPlayer hasn't assigned audioSessionId yet (0), even though playing = true
    coordinator.initialize("com.example", audioSessionId = 0, eqState = eqState, playing = true)
    val waiting = coordinator.status.value
    assertEquals(PegelSessionStrategy.WAITING_FOR_SESSION, waiting.strategy)
    assertEquals(Target.None, waiting.target)
    assertFalse(waiting.isEffectsActive)
    assertNull(waiting.privateSessionError)
    assertTrue("Global Session 0 must NOT be touched while waiting for sessionId", factory.created.isEmpty())

    // Once ExoPlayer emits a valid private audioSessionId, attaches directly to Private Session
    val privateSid = 5150
    coordinator.onAudioSessionIdChanged(privateSid)
    val active = coordinator.status.value
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, active.strategy)
    assertEquals(Target.Players(listOf("com.example")), active.target)
    assertEquals(privateSid, active.audioSessionId)
    assertTrue(active.isEffectsActive)
    assertEquals(listOf(privateSid), factory.live.map { it.sessionId })
    assertFalse(factory.created.any { it.sessionId == GLOBAL_SESSION })
  }

  @Test
  fun `attaches to private SONVA audioSessionId first and releases on pause or STATE_IDLE stop`() {
    val factory = TestEffectChainFactory()
    val coordinator = PegelAudioCoordinator(chainFactory = factory, logger = {})
    val privateSid = 4242

    val eqState = EqualizerState(
      enabled = true,
      bandsDb = listOf(4f, 3f, 1f, 0f, -1f, 2f, 3f, 4f, 5f, 6f),
      bassDb = 8f,
      bassMode = BassBoostMode.DEEP,
      trebleDb = 3f,
      virtualizerEnabled = true,
      virtualBass = 7f,
    )

    // Before playback starts, Pegel must NOT attach effects yet
    coordinator.initialize("com.example", privateSid, eqState, playing = false)
    assertTrue(factory.live.isEmpty())
    assertEquals(PegelSessionStrategy.IDLE, coordinator.status.value.strategy)
    assertFalse(coordinator.status.value.isEffectsActive)

    // Playback starts -> attaches strictly to private session 4242, NOT global 0
    coordinator.onPlayingChanged(true)
    val activeStatus = coordinator.status.value
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, activeStatus.strategy)
    assertEquals(Target.Players(listOf("com.example")), activeStatus.target)
    assertEquals(privateSid, activeStatus.audioSessionId)
    assertTrue(activeStatus.isEffectsActive)
    val verification = activeStatus.verification
    assertNotNull(verification)
    assertTrue(verification!!.passed)
    assertFalse(verification.directNativeReadbackAvailable)
    assertEquals(listOf(privateSid), factory.live.map { it.sessionId })

    val chain = factory.liveOn(privateSid)
    val (appliedPlan, appliedEnabled) = chain.applied.last()
    assertTrue(appliedEnabled)
    assertEquals(50f, appliedPlan.bassCutoffHz, 0.01f) // DEEP -> 50Hz
    assertEquals(12f, appliedPlan.bassGainDb, 0.01f) // 0.8 * 15 dB = 12 dB
    assertEquals(700, appliedPlan.virtualizerStrength)
    assertEquals(BAND_COUNT, appliedPlan.postEqGainsDb.size)

    // Pause -> releases/disables all active chains immediately
    coordinator.onPlayingChanged(false)
    assertTrue(factory.live.isEmpty())
    assertEquals(1, chain.releasedCount)
    assertFalse(coordinator.status.value.isEffectsActive)

    // Resume -> re-initializes & enables private session again
    coordinator.onPlayingChanged(true)
    assertEquals(listOf(privateSid), factory.live.map { it.sessionId })
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, coordinator.status.value.strategy)
    assertTrue(coordinator.status.value.isEffectsActive)

    // Player.STATE_IDLE stop -> releases everything cleanly
    coordinator.onPlaybackStopped()
    assertTrue(factory.live.isEmpty())
    assertEquals(PegelSessionStrategy.IDLE, coordinator.status.value.strategy)
    assertFalse(coordinator.status.value.isEffectsActive)

    coordinator.shutdown()
    assertTrue(factory.live.isEmpty())
  }

  @Test
  fun `falls back to Global Session 0 when private session creation fails and enforces strict pause-stop lifecycle`() {
    val factory = TestEffectChainFactory().apply {
      failingSessions += 777
    }
    val coordinator = PegelAudioCoordinator(chainFactory = factory, logger = {})

    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 777,
      eqState = EqualizerState(enabled = true, bassDb = 6f),
      playing = true,
    )

    val st = coordinator.status.value
    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, st.strategy)
    assertEquals(Target.GlobalMix, st.target)
    assertEquals(GLOBAL_SESSION, st.audioSessionId)
    assertTrue(st.isEffectsActive)
    assertNotNull(st.privateSessionError)
    assertEquals(listOf(GLOBAL_SESSION), factory.live.map { it.sessionId })

    // Pause MUST release Global Session 0 so other apps are unaffected
    coordinator.onPlayingChanged(false)
    assertTrue("Global mix must be released while paused", factory.live.isEmpty())
    assertFalse(coordinator.status.value.isEffectsActive)

    // Resume re-initializes Global Session 0
    coordinator.onPlayingChanged(true)
    assertEquals(listOf(GLOBAL_SESSION), factory.live.map { it.sessionId })
    assertTrue(coordinator.status.value.isEffectsActive)

    // EQ Master switch OFF releases Global Session 0 even while playing
    coordinator.updateEqualizerState(EqualizerState(enabled = false, bassDb = 6f))
    assertTrue(factory.live.isEmpty())
    assertFalse(coordinator.status.value.isEffectsActive)

    // EQ Master switch ON re-activates Global Session 0
    coordinator.updateEqualizerState(EqualizerState(enabled = true, bassDb = 6f))
    assertEquals(listOf(GLOBAL_SESSION), factory.live.map { it.sessionId })
    assertTrue(coordinator.status.value.isEffectsActive)

    coordinator.shutdown()
    assertTrue(factory.live.isEmpty())
  }

  @Test
  fun `does not trust partial construction or synchronous apply control loss - falls back to Global 0`() {
    // Case A: Partial chain where DynamicsProcessing is unavailable on private session (only Virtualizer created)
    val partialFactory = TestEffectChainFactory().apply {
      statusProvider = { sid ->
        if (sid == 888) ChainStatus(dynamics = false, virtualizer = true, reverb = true)
        else ChainStatus(dynamics = true, virtualizer = true, reverb = false)
      }
    }
    val partialCoordinator = PegelAudioCoordinator(chainFactory = partialFactory, logger = {})
    partialCoordinator.initialize("com.example", 888, EqualizerState(enabled = true), playing = true)

    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, partialCoordinator.status.value.strategy)
    assertEquals(listOf(GLOBAL_SESSION), partialFactory.live.map { it.sessionId })
    assertTrue(partialCoordinator.status.value.privateSessionError!!.contains("DynamicsProcessing"))

    // Case B: Chain created with dynamics=true, but apply() immediately loses control via onControlLost
    val controlLossFactory = TestEffectChainFactory().apply {
      controlLossOnApplySessions += 889
    }
    val lossCoordinator = PegelAudioCoordinator(chainFactory = controlLossFactory, logger = {})
    lossCoordinator.initialize("com.example", 889, EqualizerState(enabled = true), playing = true)

    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, lossCoordinator.status.value.strategy)
    assertEquals(listOf(GLOBAL_SESSION), controlLossFactory.live.map { it.sessionId })
  }

  @Test
  fun `reacts immediately to async onControlLost and handles Loudness headroom and ExoPlayer 1f volume`() {
    val factory = TestEffectChainFactory()
    factory.statusProvider = { ChainStatus(dynamics = true, virtualizer = false, reverb = false) }
    val coordinator = PegelAudioCoordinator(chainFactory = factory, logger = {})
    val sid = 909

    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = sid,
      eqState = EqualizerState(enabled = true, bandsDb = listOf(6f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), virtualizerEnabled = true),
      playing = true,
    )
    coordinator.setLoudnessTestOverride(enabled = true, strength = 0.5f) // 10 dB loudness vs 6 dB headroom -> +4 dB input gain

    val chain = factory.liveOn(sid)
    val plan = chain.applied.last().first
    val (leftDb, rightDb) = inputGainsDb(plan)
    assertEquals(10f, plan.loudnessGainDb, 0.01f)
    assertEquals(6f, plan.headroomDb, 0.01f)
    assertEquals(4f, leftDb, 0.01f)
    assertEquals(4f, rightDb, 0.01f)
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, coordinator.status.value.strategy)

    // Verify ExoPlayer volume remains pinned to 1f in Pegel mode (eliminating 0.7f attenuation & jump)
    assertEquals(1f, resolveSonvaPlayerVolume(usePegelOnly = true, EqualizerState(enabled = true, masterVolume = 0.7f)), 0.001f)
    assertEquals(1f, resolveSonvaPlayerVolume(usePegelOnly = true, EqualizerState(enabled = false, masterVolume = 0.7f)), 0.001f)
    assertEquals(0.7f, resolveSonvaPlayerVolume(usePegelOnly = false, EqualizerState(enabled = true, masterVolume = 0.7f)), 0.001f)

    // Asynchronous control loss on private session -> tracker triggers immediate fallback WITHOUT checkControlHealth()
    chain.onControlLost?.invoke()
    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, coordinator.status.value.strategy)
    assertEquals(listOf(GLOBAL_SESSION), factory.live.map { it.sessionId })

    // Simulate total failure even on Global 0 -> graceful FAILED state, no crash
    factory.failingSessions += GLOBAL_SESSION
    factory.liveOn(GLOBAL_SESSION).onControlLost?.invoke()
    assertEquals(PegelSessionStrategy.FAILED, coordinator.status.value.strategy)
    assertFalse(coordinator.status.value.isEffectsActive)

    // Verify Pegel direct planFor baseline unchanged
    val directPlan = planFor(SoundState(eqOn = true, bassOn = true, bassStrength = 0.5f), Tuning())
    assertEquals(7.5f, directPlan.bassGainDb, 0.01f)
  }
}
