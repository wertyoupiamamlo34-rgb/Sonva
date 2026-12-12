package com.example.security

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ceil

@Serializable
data class PinHashRecord(
  val formatVersion: Int = HiddenVaultCrypto.FORMAT_VERSION,
  val iterations: Int = HiddenVaultCrypto.PBKDF2_ITERATIONS,
  val saltBase64: String,
  val derivedKeyBase64: String,
)

@Serializable
data class SealedEnvelope(
  val formatVersion: Int = HiddenVaultCrypto.FORMAT_VERSION,
  val ivBase64: String,
  val ciphertextBase64: String,
)

@Serializable
data class VaultLockoutRecord(
  val failedAttempts: Int = 0,
  val lockoutDurationMs: Long = 0L,
  val lockoutStartedElapsedMs: Long = 0L,
  val bootCount: Int = -1,
)

sealed interface UnsealResult {
  data class Success(val record: PinHashRecord) : UnsealResult
  data object NotConfigured : UnsealResult
  data class CorruptedOrUnavailable(val cause: Throwable? = null) : UnsealResult
}

interface KeystoreSealer {
  fun seal(plaintext: ByteArray): SealedEnvelope
  fun unseal(envelope: SealedEnvelope): ByteArray
  fun deleteKey()
}

class AndroidKeystoreSealer(
  private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : KeystoreSealer {

  override fun seal(plaintext: ByteArray): SealedEnvelope {
    val key = getOrCreateKey()
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv ?: throw GeneralSecurityException("Missing GCM IV")
    val ciphertext = cipher.doFinal(plaintext)
    return SealedEnvelope(
      formatVersion = HiddenVaultCrypto.FORMAT_VERSION,
      ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
      ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
    )
  }

  override fun unseal(envelope: SealedEnvelope): ByteArray {
    if (envelope.formatVersion != HiddenVaultCrypto.FORMAT_VERSION) {
      throw GeneralSecurityException("Unsupported sealed envelope version: ${envelope.formatVersion}")
    }
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val key = keyStore.getKey(keyAlias, null) as? SecretKey
      ?: throw GeneralSecurityException("Missing Keystore key for hidden vault")
    val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
    val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    return cipher.doFinal(ciphertext)
  }

  override fun deleteKey() {
    runCatching {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      if (keyStore.containsAlias(keyAlias)) {
        keyStore.deleteEntry(keyAlias)
      }
    }
  }

  private fun getOrCreateKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(keyAlias, null) as? SecretKey
    if (existing != null) return existing

    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      keyAlias,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_KEY_ALIAS = "sonva_hidden_vault_aes256_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }
}

object HiddenVaultCrypto {
  const val FORMAT_VERSION = 1
  const val PIN_LENGTH = 6
  const val PBKDF2_ITERATIONS = 100_000
  const val SALT_BYTES = 16
  const val DERIVED_KEY_BYTES = 32

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }
  private val secureRandom = SecureRandom()

  fun isValidPinFormat(pin: String): Boolean =
    pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

  /**
   * Built-in RFC 2898 PBKDF2-HMAC-SHA256 implementation using JCA `HmacSHA256` directly,
   * ensuring consistent 100k-iteration SHA-256 derivation across API 24-36 without ever
   * downgrading to PBKDF2WithHmacSHA1.
   */
  fun pbkdf2HmacSha256(
    password: CharArray,
    salt: ByteArray,
    iterations: Int = PBKDF2_ITERATIONS,
    keyLengthBytes: Int = DERIVED_KEY_BYTES,
  ): ByteArray {
    require(iterations > 0) { "Iterations must be > 0" }
    require(keyLengthBytes > 0) { "Key length must be > 0" }
    val passwordBytes = String(password).toByteArray(StandardCharsets.UTF_8)
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))
    passwordBytes.fill(0)

    val hashLen = mac.macLength // 32 bytes for SHA-256
    val blocks = (keyLengthBytes + hashLen - 1) / hashLen
    val derived = ByteArray(blocks * hashLen)
    val blockInput = ByteArray(salt.size + 4)
    System.arraycopy(salt, 0, blockInput, 0, salt.size)

    var destOffset = 0
    for (blockIndex in 1..blocks) {
      blockInput[salt.size] = ((blockIndex ushr 24) and 0xFF).toByte()
      blockInput[salt.size + 1] = ((blockIndex ushr 16) and 0xFF).toByte()
      blockInput[salt.size + 2] = ((blockIndex ushr 8) and 0xFF).toByte()
      blockInput[salt.size + 3] = (blockIndex and 0xFF).toByte()

      var u = mac.doFinal(blockInput)
      val t = u.copyOf()
      for (iter in 2..iterations) {
        u = mac.doFinal(u)
        for (k in t.indices) {
          t[k] = (t[k].toInt() xor u[k].toInt()).toByte()
        }
      }
      System.arraycopy(t, 0, derived, destOffset, hashLen)
      destOffset += hashLen
    }

    return derived.copyOf(keyLengthBytes)
  }

  fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    var diff = a.size xor b.size
    val maxLen = maxOf(a.size, b.size)
    for (i in 0 until maxLen) {
      val byteA = if (i < a.size) a[i].toInt() and 0xFF else 0
      val byteB = if (i < b.size) b[i].toInt() and 0xFF else 0
      diff = diff or (byteA xor byteB)
    }
    return diff == 0
  }

  fun createPinHashRecord(
    pin: String,
    iterations: Int = PBKDF2_ITERATIONS,
  ): PinHashRecord {
    require(isValidPinFormat(pin)) { "PIN must be exactly $PIN_LENGTH ASCII digits" }
    val salt = ByteArray(SALT_BYTES)
    secureRandom.nextBytes(salt)
    val chars = pin.toCharArray()
    val derived = try {
      pbkdf2HmacSha256(chars, salt, iterations, DERIVED_KEY_BYTES)
    } finally {
      chars.fill('\u0000')
    }
    return PinHashRecord(
      formatVersion = FORMAT_VERSION,
      iterations = iterations,
      saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
      derivedKeyBase64 = Base64.encodeToString(derived, Base64.NO_WRAP),
    )
  }

  fun verifyPin(pin: String, record: PinHashRecord): Boolean {
    if (!isValidPinFormat(pin)) return false
    if (record.formatVersion != FORMAT_VERSION || record.iterations < 1) return false
    val salt = runCatching { Base64.decode(record.saltBase64, Base64.NO_WRAP) }.getOrNull() ?: return false
    val expected = runCatching { Base64.decode(record.derivedKeyBase64, Base64.NO_WRAP) }.getOrNull() ?: return false
    if (salt.isEmpty() || expected.isEmpty()) return false

    val chars = pin.toCharArray()
    val actual = try {
      pbkdf2HmacSha256(chars, salt, record.iterations, expected.size)
    } finally {
      chars.fill('\u0000')
    }
    return constantTimeEquals(actual, expected)
  }

  fun sealPinRecord(
    record: PinHashRecord,
    sealer: KeystoreSealer = AndroidKeystoreSealer(),
  ): String {
    val payloadBytes = json.encodeToString(record).toByteArray(StandardCharsets.UTF_8)
    val envelope = sealer.seal(payloadBytes)
    return json.encodeToString(envelope)
  }

  fun unsealPinRecord(
    rawEnvelope: String?,
    sealer: KeystoreSealer = AndroidKeystoreSealer(),
  ): UnsealResult {
    if (rawEnvelope.isNullOrBlank()) return UnsealResult.NotConfigured
    return try {
      val envelope = json.decodeFromString<SealedEnvelope>(rawEnvelope)
      val plainBytes = sealer.unseal(envelope)
      val record = json.decodeFromString<PinHashRecord>(String(plainBytes, StandardCharsets.UTF_8))
      if (record.formatVersion != FORMAT_VERSION || record.derivedKeyBase64.isBlank()) {
        UnsealResult.CorruptedOrUnavailable()
      } else {
        UnsealResult.Success(record)
      }
    } catch (e: AEADBadTagException) {
      UnsealResult.CorruptedOrUnavailable(e)
    } catch (e: GeneralSecurityException) {
      UnsealResult.CorruptedOrUnavailable(e)
    } catch (t: Throwable) {
      UnsealResult.CorruptedOrUnavailable(t)
    }
  }

  fun lockoutDurationMsForFailures(failedAttempts: Int): Long = when {
    failedAttempts <= 4 -> 0L
    failedAttempts == 5 -> 30_000L
    failedAttempts == 6 -> 60_000L
    failedAttempts == 7 -> 120_000L
    else -> 300_000L
  }

  fun currentBootCount(context: Context): Int {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
      }.getOrDefault(-1)
    } else {
      -1
    }
  }

  fun currentElapsedMs(): Long = SystemClock.elapsedRealtime()

  fun recordFailedAttempt(
    previous: VaultLockoutRecord,
    nowElapsedMs: Long,
    bootCount: Int,
  ): VaultLockoutRecord {
    val nextAttempts = previous.failedAttempts + 1
    val durationMs = lockoutDurationMsForFailures(nextAttempts)
    return VaultLockoutRecord(
      failedAttempts = nextAttempts,
      lockoutDurationMs = durationMs,
      lockoutStartedElapsedMs = if (durationMs > 0L) nowElapsedMs else 0L,
      bootCount = bootCount,
    )
  }

  /**
   * Computes remaining lockout milliseconds using monotonic elapsedRealtime and bootCount.
   * If a reboot occurred (`currentBootCount != record.bootCount`) or monotonic clock went
   * backwards while a lockout was active, the cooldown is NOT bypassed — the full active
   * lockout window remains enforced.
   */
  fun computeRemainingLockoutMs(
    record: VaultLockoutRecord,
    nowElapsedMs: Long,
    currentBootCount: Int,
  ): Long {
    if (record.lockoutDurationMs <= 0L) return 0L
    val bootChanged =
      (record.bootCount >= 0 && currentBootCount >= 0 && record.bootCount != currentBootCount) ||
        nowElapsedMs < record.lockoutStartedElapsedMs
    if (bootChanged) {
      return record.lockoutDurationMs
    }
    val elapsed = (nowElapsedMs - record.lockoutStartedElapsedMs).coerceAtLeast(0L)
    return (record.lockoutDurationMs - elapsed).coerceAtLeast(0L)
  }

  fun computeRemainingLockoutSec(
    record: VaultLockoutRecord,
    nowElapsedMs: Long,
    currentBootCount: Int,
  ): Long {
    val ms = computeRemainingLockoutMs(record, nowElapsedMs, currentBootCount)
    if (ms <= 0L) return 0L
    return ceil(ms / 1000.0).toLong().coerceAtLeast(1L)
  }

  fun reanchorLockoutOnRebootIfNeeded(
    record: VaultLockoutRecord,
    nowElapsedMs: Long,
    currentBootCount: Int,
  ): VaultLockoutRecord {
    if (record.lockoutDurationMs <= 0L) return record
    val bootChanged =
      (record.bootCount >= 0 && currentBootCount >= 0 && record.bootCount != currentBootCount) ||
        nowElapsedMs < record.lockoutStartedElapsedMs
    return if (bootChanged) {
      record.copy(
        lockoutStartedElapsedMs = nowElapsedMs,
        bootCount = currentBootCount,
      )
    } else {
      record
    }
  }

  fun encodeLockoutRecord(record: VaultLockoutRecord): String = json.encodeToString(record)

  fun decodeLockoutRecord(raw: String?): VaultLockoutRecord {
    if (raw.isNullOrBlank()) return VaultLockoutRecord()
    return runCatching { json.decodeFromString<VaultLockoutRecord>(raw) }
      .getOrDefault(VaultLockoutRecord())
  }
}
