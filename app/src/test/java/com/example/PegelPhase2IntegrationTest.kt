package com.example

import com.example.data.pegel.PegelSessionPolicy
import com.example.playback.PegelAudioCoordinator
import com.example.playback.PegelSessionStrategy
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.ChainPlan
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.EffectChain
import com.example.playback.pegel.EffectChainFactory
import com.example.playback.pegel.GLOBAL_SESSION
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.playback.pegel.Tuning
import com.example.playback.pegel.planFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PegelPhase2IntegrationTest {

  private class FakeEffectChain(
    override val sessionId: Int,
    override val status: ChainStatus,
    val frameDurationMs: Int,
    private val failApplyWithControlLoss: Boolean = false,
  ) : EffectChain {
    val applied = mutableListOf<Pair<ChainPlan, Boolean>>()
    var releasedCount = 0
    override var onControlLost: (() -> Unit)? = null

    override fun apply(plan: ChainPlan, enabled: Boolean) {
      applied += plan to enabled
      if (failApplyWithControlLoss && enabled) {
        onControlLost?.invoke()
      }
    }

    override fun release() {
      releasedCount++
    }
  }

  private class FakeFactoryRegistry {
    val createdFactories = mutableListOf<Pair<Int, PerFrameFactory>>()
    val failingSessions = mutableSetOf<Int>()
    val controlLossOnApplySessions = mutableSetOf<Int>()
    var statusProvider: (Int) -> ChainStatus = { sid ->
      ChainStatus(dynamics = true, virtualizer = true, reverb = sid != GLOBAL_SESSION)
    }

    fun provider(): (Int) -> EffectChainFactory = { frameMs ->
      PerFrameFactory(frameMs).also { createdFactories += frameMs to it }
    }

    inner class PerFrameFactory(val frameDurationMs: Int) : EffectChainFactory {
      val createdChains = mutableListOf<FakeEffectChain>()
      val createAttempts = mutableListOf<Int>()

      override fun create(sessionId: Int): EffectChain? {
        createAttempts += sessionId
        if (sessionId in failingSessions) return null
        val chain = FakeEffectChain(
          sessionId = sessionId,
          status = statusProvider(sessionId),
          frameDurationMs = frameDurationMs,
          failApplyWithControlLoss = sessionId in controlLossOnApplySessions,
        )
        createdChains += chain
        return chain
      }

      val live: List<FakeEffectChain> get() = createdChains.filter { it.releasedCount == 0 }
    }

    val allLiveChains: List<FakeEffectChain>
      get() = createdFactories.flatMap { it.second.live }
  }

  @Test
  fun `passes full SoundState and Tuning directly to Pegel planFor without rescaling or loss`() {
    val reg = FakeFactoryRegistry()
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})

    val fullSound = SoundState(
      eqOn = true,
      gainsDb = listOf(-12f, -6.5f, -3f, 0f, 2.5f, 5f, 7.5f, 10f, 11.5f, 12f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.85f,
      loudnessOn = true,
      loudnessStrength = 0.7f,
      virtualizerOn = true,
      virtualizerStrength = 0.6f,
      reverb = ReverbRoom.LARGE_HALL,
      balance = -0.5f,
    )
    val fullTuning = Tuning(
      bassCutoffHz = 130,
      bassMaxDb = 30,
      loudnessMaxDb = 25,
    )

    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 1234,
      soundState = fullSound,
      tuning = fullTuning,
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      frameDurationMs = 20,
      masterEnabled = true,
      playing = true,
    )

    val expectedPlan = planFor(fullSound, fullTuning)
    val liveChain = reg.allLiveChains.single()
    val (appliedPlan, appliedEnabled) = liveChain.applied.last()
    assertTrue(appliedEnabled)
    assertEquals(expectedPlan, appliedPlan)
    assertEquals(fullSound.gainsDb, appliedPlan.postEqGainsDb)
    assertEquals(130f, appliedPlan.bassCutoffHz, 0.001f)
    assertEquals(0.85f * 30f, appliedPlan.bassGainDb, 0.001f) // 25.5 dB, NOT clipped to SONVA 10 dB
    assertEquals(0.7f * 25f, appliedPlan.loudnessGainDb, 0.001f) // 17.5 dB
    assertEquals(600, appliedPlan.virtualizerStrength)
    assertEquals(ReverbRoom.LARGE_HALL, appliedPlan.reverb)
    assertTrue(appliedPlan.rightGainDb < -5f) // balance = -0.5 attenuates right channel
    assertEquals(0f, appliedPlan.leftGainDb, 0.001f)
    assertEquals(20, liveChain.frameDurationMs)
    assertFalse(coordinator.status.value.verification!!.directNativeReadbackAvailable)
  }

  @Test
  fun `PRIVATE_FIRST stays in WAITING_FOR_SESSION without Global 0 and detects create()==null explicitly`() {
    val reg = FakeFactoryRegistry()
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})

    // Temporary missing audioSessionId -> WAITING_FOR_SESSION, never creates Session 0
    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 0,
      soundState = SoundState(bassOn = true),
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      playing = true,
    )
    assertEquals(PegelSessionStrategy.WAITING_FOR_SESSION, coordinator.status.value.strategy)
    assertEquals(Target.None, coordinator.status.value.target)
    assertTrue(reg.createdFactories.single().second.createAttempts.isEmpty())

    // Now private session 4001 fails inside EffectChainFactory.create() returning null
    reg.failingSessions += 4001
    coordinator.onAudioSessionIdChanged(4001)

    val st = coordinator.status.value
    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, st.strategy)
    assertEquals(Target.GlobalMix, st.target)
    assertEquals(GLOBAL_SESSION, st.audioSessionId)
    assertTrue(st.failedPrivateSessions.containsKey(4001))
    assertTrue(st.privateSessionError!!.contains("returned null"))
    assertEquals(listOf(GLOBAL_SESSION), reg.allLiveChains.map { it.sessionId })

    // Assigning a brand-new private session 4002 returns cleanly to PRIVATE_SESSION
    coordinator.onAudioSessionIdChanged(4002)
    val recovered = coordinator.status.value
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, recovered.strategy)
    assertEquals(Target.Players(listOf("com.example")), recovered.target)
    assertEquals(4002, recovered.audioSessionId)
    assertEquals(listOf(4002), reg.allLiveChains.map { it.sessionId })
  }

  @Test
  fun `PRIVATE_FIRST returns to Private Session on explicit retryPrivateSession`() {
    val reg = FakeFactoryRegistry().apply { failingSessions += 5001 }
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})
    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 5001,
      soundState = SoundState(),
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      playing = true,
    )
    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, coordinator.status.value.strategy)

    // Session 5001 becomes available and user requests retry
    reg.failingSessions.remove(5001)
    coordinator.retryPrivateSession()
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, coordinator.status.value.strategy)
    assertEquals(5001, coordinator.status.value.audioSessionId)
    assertEquals(listOf(5001), reg.allLiveChains.map { it.sessionId })
  }

  @Test
  fun `PLAYERS_ONLY never opens Global 0 even when create() returns null or control is lost`() {
    val reg = FakeFactoryRegistry().apply { failingSessions += 6001 }
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})
    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 6001,
      soundState = SoundState(),
      sessionPolicy = PegelSessionPolicy.PLAYERS_ONLY,
      playing = true,
    )

    val failed = coordinator.status.value
    assertEquals(PegelSessionStrategy.FAILED, failed.strategy)
    assertFalse(failed.isEffectsActive)
    assertEquals(Target.None, failed.target)
    assertTrue(failed.privateSessionError!!.contains("returned null"))
    assertFalse(
      "PLAYERS_ONLY must NEVER touch GLOBAL_SESSION=0",
      reg.createdFactories.single().second.createAttempts.contains(GLOBAL_SESSION),
    )

    // Repeated state changes on the same failed sessionId must NOT loop create()
    val attemptsBefore = reg.createdFactories.single().second.createAttempts.size
    coordinator.updateSoundState(SoundState(bassOn = true))
    val attemptsAfter = reg.createdFactories.single().second.createAttempts.size
    assertEquals("No retry loop on already-failed session", attemptsBefore, attemptsAfter)

    // New healthy session succeeds, then async onControlLost must fail without Global fallback
    coordinator.onAudioSessionIdChanged(6002)
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, coordinator.status.value.strategy)
    reg.allLiveChains.single().onControlLost?.invoke()
    assertEquals(PegelSessionStrategy.FAILED, coordinator.status.value.strategy)
    assertFalse(reg.createdFactories.single().second.createAttempts.contains(GLOBAL_SESSION))
  }

  @Test
  fun `GLOBAL_ONLY and AUTO preserve original Pegel semantics including sync and async control loss`() {
    // GLOBAL_ONLY attaches directly to Session 0 even when player sessionId == 0
    val regGlobal = FakeFactoryRegistry()
    val globalCoord = PegelAudioCoordinator(chainFactoryProvider = regGlobal.provider(), logger = {})
    globalCoord.initialize(
      packageName = "com.example",
      audioSessionId = 0,
      soundState = SoundState(eqOn = true),
      sessionPolicy = PegelSessionPolicy.GLOBAL_ONLY,
      playing = true,
    )
    assertEquals(PegelSessionStrategy.GLOBAL_SESSION, globalCoord.status.value.strategy)
    assertEquals(Target.GlobalMix, globalCoord.status.value.target)
    assertEquals(listOf(GLOBAL_SESSION), regGlobal.allLiveChains.map { it.sessionId })

    // AUTO tries Global Mix first, and falls back to announced Player session if Global is lost asynchronously
    val regAuto = FakeFactoryRegistry()
    val autoCoord = PegelAudioCoordinator(chainFactoryProvider = regAuto.provider(), logger = {})
    autoCoord.initialize(
      packageName = "com.example",
      audioSessionId = 7001,
      soundState = SoundState(eqOn = true),
      sessionPolicy = PegelSessionPolicy.AUTO,
      playing = true,
    )
    assertEquals(PegelSessionStrategy.GLOBAL_SESSION, autoCoord.status.value.strategy)
    assertEquals(Target.GlobalMix, autoCoord.status.value.target)

    // Async control loss on Global Mix -> Pegel AUTO moves to announced player 7001
    regAuto.allLiveChains.single().onControlLost?.invoke()
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, autoCoord.status.value.strategy)
    assertEquals(Target.Players(listOf("com.example")), autoCoord.status.value.target)
    assertEquals(listOf(7001), regAuto.allLiveChains.map { it.sessionId })

    // Synchronous control loss on apply under PRIVATE_FIRST -> fallback to Global 0
    val regSyncLoss = FakeFactoryRegistry().apply { controlLossOnApplySessions += 7002 }
    val syncCoord = PegelAudioCoordinator(chainFactoryProvider = regSyncLoss.provider(), logger = {})
    syncCoord.initialize(
      packageName = "com.example",
      audioSessionId = 7002,
      soundState = SoundState(),
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      playing = true,
    )
    assertEquals(PegelSessionStrategy.GLOBAL_MIX_FALLBACK, syncCoord.status.value.strategy)
    assertEquals(listOf(GLOBAL_SESSION), regSyncLoss.allLiveChains.map { it.sessionId })
  }

  @Test
  fun `changing frameDurationMs disables engine releases old chains recreates factory and reapplies SoundState and Tuning`() {
    val reg = FakeFactoryRegistry()
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})

    val sound = SoundState(
      eqOn = true,
      gainsDb = List(BAND_COUNT) { if (it < 3) 4.5f else -1f },
      bassOn = true,
      bassStrength = 0.6f,
      loudnessOn = true,
      loudnessStrength = 0.5f,
      virtualizerOn = true,
      virtualizerStrength = 0.4f,
      reverb = ReverbRoom.PLATE,
      balance = 0.25f,
    )
    val tuning = Tuning(bassCutoffHz = 100, bassMaxDb = 20, loudnessMaxDb = 15)

    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 8001,
      soundState = sound,
      tuning = tuning,
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      frameDurationMs = 10,
      masterEnabled = true,
      playing = true,
    )

    val oldChain = reg.allLiveChains.single()
    assertEquals(10, oldChain.frameDurationMs)
    assertEquals(0, oldChain.releasedCount)

    // Change frameDurationMs -> old chain MUST be released, new factory & chain created with 50ms, state preserved
    coordinator.updateFrameDurationMs(50)

    assertTrue("Old chain must be released when frameDurationMs changes", oldChain.releasedCount >= 1)
    assertEquals(2, reg.createdFactories.size)
    assertEquals(50, reg.createdFactories[1].first)
    val newChain = reg.allLiveChains.single()
    assertEquals(50, newChain.frameDurationMs)
    assertEquals(planFor(sound, tuning), newChain.applied.last().first)
    assertEquals(50, coordinator.status.value.frameDurationMs)
    assertEquals(sound.normalized(), coordinator.status.value.soundState)
    assertEquals(tuning.normalized(), coordinator.status.value.tuning)
  }

  @Test
  fun `releases all chains on pause STATE_IDLE and service shutdown and restores on resume`() {
    val reg = FakeFactoryRegistry()
    val coordinator = PegelAudioCoordinator(chainFactoryProvider = reg.provider(), logger = {})
    val sound = SoundState(eqOn = true, bassOn = true, bassStrength = 0.7f)

    coordinator.initialize(
      packageName = "com.example",
      audioSessionId = 9001,
      soundState = sound,
      sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
      frameDurationMs = 15,
      masterEnabled = true,
      playing = true,
    )
    assertEquals(1, reg.allLiveChains.size)

    // Pause -> release
    coordinator.onPlayingChanged(false)
    assertTrue(reg.allLiveChains.isEmpty())
    assertEquals(PegelSessionStrategy.IDLE, coordinator.status.value.strategy)

    // Resume -> recreate private chain with saved state
    coordinator.onPlayingChanged(true)
    assertEquals(1, reg.allLiveChains.size)
    assertEquals(PegelSessionStrategy.PRIVATE_SESSION, coordinator.status.value.strategy)
    assertEquals(planFor(sound, Tuning()), reg.allLiveChains.single().applied.last().first)

    // STATE_IDLE -> release
    coordinator.onPlaybackStopped()
    assertTrue(reg.allLiveChains.isEmpty())
    assertEquals(PegelSessionStrategy.IDLE, coordinator.status.value.strategy)

    // Resume again then service shutdown -> release all
    coordinator.onPlayingChanged(true)
    assertEquals(1, reg.allLiveChains.size)
    coordinator.shutdown()
    assertTrue(reg.allLiveChains.isEmpty())
    assertEquals(PegelSessionStrategy.IDLE, coordinator.status.value.strategy)
  }
}
