package com.example

import android.util.Base64
import com.example.security.HiddenVaultCrypto
import com.example.security.KeystoreSealer
import com.example.security.SealedEnvelope
import com.example.security.UnsealResult
import com.example.security.VaultLockoutRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HiddenVaultCryptoTest {

  private class InMemoryAesGcmSealer(
    var simulateCorruptedOnUnseal: Boolean = false,
  ) : KeystoreSealer {
    private var key: SecretKey? = generateKey()

    private fun generateKey(): SecretKey = KeyGenerator.getInstance("AES").apply {
      init(256)
    }.generateKey()

    override fun seal(plaintext: ByteArray): SealedEnvelope {
      val activeKey = key ?: generateKey().also { key = it }
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, activeKey)
      val iv = cipher.iv
      val ct = cipher.doFinal(plaintext)
      return SealedEnvelope(
        formatVersion = HiddenVaultCrypto.FORMAT_VERSION,
        ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
        ciphertextBase64 = Base64.encodeToString(ct, Base64.NO_WRAP),
      )
    }

    override fun unseal(envelope: SealedEnvelope): ByteArray {
      if (simulateCorruptedOnUnseal) throw AEADBadTagException("Simulated Keystore mismatch")
      val activeKey = key ?: throw IllegalStateException("Key deleted")
      val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
      val ct = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, activeKey, GCMParameterSpec(128, iv))
      return cipher.doFinal(ct)
    }

    override fun deleteKey() {
      key = null
    }
  }

  @Test
  fun `pbkdf2 hmac sha256 uses 100k iterations, format version 1, and verifies in constant time`() {
    val record = HiddenVaultCrypto.createPinHashRecord("482910")
    assertEquals(1, record.formatVersion)
    assertEquals(100_000, record.iterations)
    assertTrue(HiddenVaultCrypto.isValidPinFormat("482910"))
    assertFalse(HiddenVaultCrypto.isValidPinFormat("48291"))
    assertFalse(HiddenVaultCrypto.isValidPinFormat("48291a"))

    assertTrue(HiddenVaultCrypto.verifyPin("482910", record))
    assertFalse(HiddenVaultCrypto.verifyPin("482911", record))

    val record2 = HiddenVaultCrypto.createPinHashRecord("482910")
    assertNotEquals("Salts must be random per creation", record.saltBase64, record2.saltBase64)
  }

  @Test
  fun `sealing and fail-closed recovery on AEADBadTagException never succeeds silently`() {
    val sealer = InMemoryAesGcmSealer()
    val record = HiddenVaultCrypto.createPinHashRecord("135790")
    val envelope = HiddenVaultCrypto.sealPinRecord(record, sealer)

    val ok = HiddenVaultCrypto.unsealPinRecord(envelope, sealer)
    assertTrue(ok is UnsealResult.Success)
    assertTrue(HiddenVaultCrypto.verifyPin("135790", (ok as UnsealResult.Success).record))

    // Simulate Keystore invalidation / AEADBadTagException
    sealer.simulateCorruptedOnUnseal = true
    val corrupted = HiddenVaultCrypto.unsealPinRecord(envelope, sealer)
    assertTrue(corrupted is UnsealResult.CorruptedOrUnavailable)

    // Missing / malformed envelopes fail closed cleanly
    assertTrue(HiddenVaultCrypto.unsealPinRecord(null, sealer) is UnsealResult.NotConfigured)
    assertTrue(HiddenVaultCrypto.unsealPinRecord("not-json-@@@", sealer) is UnsealResult.CorruptedOrUnavailable)
  }

  @Test
  fun `progressive lockout durations follow 0s 30s 60s 120s 300s and guard against elapsed clock tampering`() {
    assertEquals(0L, HiddenVaultCrypto.lockoutDurationMsForFailures(4))
    assertEquals(30_000L, HiddenVaultCrypto.lockoutDurationMsForFailures(5))
    assertEquals(60_000L, HiddenVaultCrypto.lockoutDurationMsForFailures(6))
    assertEquals(120_000L, HiddenVaultCrypto.lockoutDurationMsForFailures(7))
    assertEquals(300_000L, HiddenVaultCrypto.lockoutDurationMsForFailures(8))
    assertEquals(300_000L, HiddenVaultCrypto.lockoutDurationMsForFailures(11))

    var rec = VaultLockoutRecord()
    val nowMs = 10_000L
    val boot = 3

    // Attempts 1..4 produce no lockout
    repeat(4) {
      rec = HiddenVaultCrypto.recordFailedAttempt(rec, nowMs, boot)
      assertEquals(0L, HiddenVaultCrypto.computeRemainingLockoutSec(rec, nowMs, boot))
    }

    // 5th attempt triggers 30s lockout
    rec = HiddenVaultCrypto.recordFailedAttempt(rec, nowMs, boot)
    assertEquals(5, rec.failedAttempts)
    assertEquals(30L, HiddenVaultCrypto.computeRemainingLockoutSec(rec, nowMs, boot))

    // 15s later -> 15s remaining
    assertEquals(15L, HiddenVaultCrypto.computeRemainingLockoutSec(rec, nowMs + 15_000L, boot))

    // Clock rollback tamper (nowMs < lockoutStartedElapsedMs on same boot) -> keeps full duration
    assertEquals(30L, HiddenVaultCrypto.computeRemainingLockoutSec(rec, 1_000L, boot))

    // Reboot (bootCount changes) -> re-anchors remaining lockout without bypassing
    val reanchored = HiddenVaultCrypto.reanchorLockoutOnRebootIfNeeded(rec, nowElapsedMs = 2_000L, currentBootCount = boot + 1)
    assertEquals(2_000L, reanchored.lockoutStartedElapsedMs)
    assertTrue(HiddenVaultCrypto.computeRemainingLockoutSec(reanchored, 2_000L, boot + 1) > 0L)
  }
}
