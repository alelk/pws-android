package io.github.alelk.pws.database.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keys that never leave their store: Android Keystore in the app. */
internal interface KeyVault {
  /** The key under [alias], or null when the vault says there is none. Any exception: the vault did not answer. */
  fun find(alias: String): VaultKey?

  /** Makes a new key under [alias]; a key that was there is gone for good. */
  fun create(alias: String): VaultKey
}

/** A key of a [KeyVault]. */
internal interface VaultKey {
  fun encrypt(plaintext: ByteArray): ByteArray

  /** Takes what [encrypt] has returned. */
  fun decrypt(encrypted: ByteArray): ByteArray
}

/** What is kept on the disk about the passphrase of the database: `SharedPreferences` in the app. */
internal interface KeyStorage {
  /** The passphrase encrypted with the key of the vault, or null when there is none. */
  fun read(): ByteArray?

  fun write(encryptedPassphrase: ByteArray)

  /** The passphrase as older versions (v1) stored it, or null when it is not there. Throws when it cannot be read. */
  fun readLegacy(): String?
}

/**
 * The passphrase of the database: which one it is and when a new one is made. No Android here, so its locks
 * (`DatabaseKeysTest`) run on a plain JVM; the Android side is [KeyManager].
 *
 * @param databaseExists is there a database that some passphrase already opens
 * @param generate makes a new passphrase
 */
internal class DatabaseKeys(
  private val vault: KeyVault,
  private val storage: KeyStorage,
  @Suppress("UnusedPrivateProperty") // the seam of step 20.1; step 20.2 decides by it whether a new passphrase may be made
  private val databaseExists: () -> Boolean,
  private val generate: () -> String = ::generatePassphrase,
) {
  /**
   * The passphrase as UTF-8 bytes. The first call makes a passphrase, encrypts it with the key of the vault and stores it;
   * all the others decrypt and return the same one.
   */
  fun getOrCreatePassphrase(): ByteArray {
    val key = vault.find(KEYSTORE_ALIAS) ?: vault.create(KEYSTORE_ALIAS)
    storage.read()?.let { return key.decrypt(it) }

    // One-time migration from EncryptedSharedPreferences (v1 storage). Failures (missing Keystore entry, corrupted file, etc.)
    // are silently swallowed so a fresh passphrase is generated instead of crashing — the user's database would be
    // inaccessible in that case, but the app remains functional.
    val passphrase = runCatching { storage.readLegacy() }.getOrNull() ?: generate()
    storage.write(key.encrypt(passphrase.toByteArray(Charsets.UTF_8)))
    return passphrase.toByteArray(Charsets.UTF_8)
  }

  companion object {
    /** Released name: the key under it decrypts the stored passphrase of every installation. Never rename. */
    const val KEYSTORE_ALIAS = "pws_db_master_key"
  }
}

/** 32 random bytes as 64 hex characters. */
internal fun generatePassphrase(): String {
  val rawKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
  return rawKey.joinToString("") { "%02x".format(it) }
}

/** AES-GCM with [key]. The encrypted form is stored by released versions: 12 bytes of IV, the ciphertext, 16 bytes of the tag. */
internal class AesGcmKey(private val key: SecretKey) : VaultKey {
  override fun encrypt(plaintext: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(AES_GCM)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv // GCM auto-generates a 12-byte IV
    return iv + cipher.doFinal(plaintext)
  }

  override fun decrypt(encrypted: ByteArray): ByteArray {
    val iv = encrypted.copyOf(GCM_IV_BYTES)
    val ciphertext = encrypted.copyOfRange(GCM_IV_BYTES, encrypted.size)
    val cipher = Cipher.getInstance(AES_GCM)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    return cipher.doFinal(ciphertext)
  }

  private companion object {
    const val AES_GCM = "AES/GCM/NoPadding"
    const val GCM_IV_BYTES = 12
    const val GCM_TAG_BITS = 128
  }
}
