package io.github.alelk.pws.database.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import timber.log.Timber
import java.io.IOException
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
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

/** The passphrase encrypted with the key that is under [alias] in the vault. */
internal class EncryptedPassphrase(val alias: String, val encrypted: ByteArray)

/** What is kept on the disk about the passphrase of the database: `SharedPreferences` in the app. */
internal interface KeyStorage : LegacyKeyStorage {
  /** The stored passphrase, or null when there is none. `IllegalArgumentException`: there is one, and it is damaged. */
  fun read(): EncryptedPassphrase?

  /** There is something on the disk and it was not read, so "there is no passphrase" is not known. */
  fun isUnread(): Boolean

  /** The aliases of all stored passphrases, the put aside ones too: the keys under them are never replaced. */
  fun aliases(): Set<String>

  /**
   * Stores [passphrase]; the one that was there stays under another name, with its alias. False: it is not on the disk, and
   * [read] returns what it returned before.
   */
  fun replace(passphrase: EncryptedPassphrase): Boolean
}

/** The passphrase as older versions (v1) stored it. Nothing here is ever written, and no key is ever made. */
internal interface LegacyKeyStorage {
  /** Is there an entry, whether or not it can be read now. */
  fun hasLegacy(): Boolean

  /** Null: the reader does not see the entry. Any exception: it cannot be read now. */
  fun readLegacy(): String?
}

/** The answer to "what is the passphrase of the database". */
internal sealed interface DatabaseKey {
  /**
   * [insteadOf]: the stored passphrase is out of reach now, and this older one is there to try. When it does not open the database, the
   * answer is [insteadOf]: nothing is known to be wrong with the file.
   */
  class Ready(val passphrase: ByteArray, val insteadOf: Unavailable? = null) : DatabaseKey

  /** There is a database, and its passphrase will not come back. */
  class Lost(val cause: Exception) : DatabaseKey

  /**
   * The passphrase is not known now, a later attempt may find it. [cause] is [PassphraseNotSavedException] when the disk has
   * refused a new one; anything else is Keystore or a file that was not read.
   */
  class Unavailable(val cause: Exception) : DatabaseKey
}

internal class KeyNotFoundException : UnrecoverableKeyException("Keystore has no key of the stored passphrase")

internal class PassphraseNotSavedException : IOException("the encrypted passphrase did not get to the disk")

/** The passphrase of older versions (v1): a database of 3.2.x is encrypted with it. */
internal sealed interface LegacyPassphrase {
  data object None : LegacyPassphrase
  class Readable(val passphrase: ByteArray) : LegacyPassphrase

  /** It is there, and it cannot be read now. */
  class Unreadable(val cause: Exception) : LegacyPassphrase
}

/**
 * The passphrase of the database: which one it is and when a new one is made. **A new one is made only when there is no
 * database**, and nothing that was stored, nor a key that has encrypted it, is ever overwritten. No Android here, so its
 * locks (`DatabaseKeysTest`) run on a plain JVM; the Android side is [KeyManager].
 *
 * @param databaseExists is there a database that some passphrase already opens
 * @param generate makes a new passphrase
 * @param pause between two attempts to get an answer from the vault
 */
internal class DatabaseKeys(
  private val vault: KeyVault,
  private val storage: KeyStorage,
  private val databaseExists: () -> Boolean,
  private val generate: () -> String = ::generatePassphrase,
  private val pause: () -> Unit = { Thread.sleep(PAUSE_MS) },
) {
  /** The passphrase as UTF-8 bytes. Without a database the answer is never [DatabaseKey.Lost]: there is nothing to lose. */
  fun passphrase(): DatabaseKey {
    val stored = decryptStored()
    return when {
      stored is DatabaseKey.Ready -> stored
      !databaseExists() -> withoutDatabase()
      stored == null -> withNothingStored()
      stored is DatabaseKey.Lost -> rescuedByLegacy(stored)
      stored is DatabaseKey.Unavailable && stored.cause is KeyNotFoundException -> legacyInsteadOf(stored)
      else -> stored
    }
  }

  /** The old database has been put aside: a new passphrase under a new alias; the old one stays, for the old database. */
  fun renew(): DatabaseKey {
    check(!databaseExists()) { "a new passphrase would lock out the database that is there" }
    return save(generate().toByteArray(Charsets.UTF_8))
  }

  @Suppress("TooGenericExceptionCaught") // Keystore and Tink throw checked and unchecked exceptions alike
  fun legacyPassphrase(): LegacyPassphrase {
    if (!storage.hasLegacy()) return LegacyPassphrase.None
    return try {
      storage.readLegacy()?.let { LegacyPassphrase.Readable(it.toByteArray(Charsets.UTF_8)) }
        ?: LegacyPassphrase.Unreadable(IllegalStateException("the passphrase of older versions is there and is not found by its name"))
    } catch (e: Exception) {
      Timber.e(e, "the passphrase of older versions is there and cannot be read")
      LegacyPassphrase.Unreadable(e)
    }
  }

  /** Null: nothing is stored. */
  private fun decryptStored(): DatabaseKey? {
    val stored = try {
      storage.read()
    } catch (e: IllegalArgumentException) {
      return DatabaseKey.Lost(e)
    }
    return when {
      stored == null -> null
      stored.encrypted.size < GCM_IV_BYTES + GCM_TAG_BYTES -> DatabaseKey.Lost(IllegalArgumentException("the stored passphrase is cut short"))
      else -> decrypt(stored)
    }
  }

  private fun decrypt(stored: EncryptedPassphrase): DatabaseKey {
    var answer = tryToDecrypt(stored)
    repeat(ATTEMPTS - 1) {
      if (answer is DatabaseKey.Unavailable) {
        pause()
        answer = tryToDecrypt(stored)
      }
    }
    return answer
  }

  /** `UnrecoverableKeyException` and "no such key" are not final: Android says so for any error of Keystore. */
  @Suppress("TooGenericExceptionCaught") // Keystore throws checked and unchecked exceptions alike
  private fun tryToDecrypt(stored: EncryptedPassphrase): DatabaseKey = try {
    vault.find(stored.alias)?.let { DatabaseKey.Ready(it.decrypt(stored.encrypted)) }
      ?: DatabaseKey.Unavailable(KeyNotFoundException())
  } catch (e: AEADBadTagException) {
    DatabaseKey.Lost(e)
  } catch (e: KeyPermanentlyInvalidatedException) {
    DatabaseKey.Lost(e)
  } catch (e: Exception) {
    DatabaseKey.Unavailable(e)
  }

  /** A database of 3.2.x may be waiting for the passphrase of older versions, so that one goes first. */
  private fun withoutDatabase(): DatabaseKey = when (val legacy = legacyPassphrase()) {
    is LegacyPassphrase.Readable -> save(legacy.passphrase)
    else -> save(generate().toByteArray(Charsets.UTF_8))
  }

  private fun withNothingStored(): DatabaseKey {
    val legacy = legacyPassphrase()
    if (storage.isUnread()) {
      // v1 opens the database without writing; otherwise "start afresh" would write over a passphrase that has only not been read
      return (legacy as? LegacyPassphrase.Readable)?.let { DatabaseKey.Ready(it.passphrase) }
        ?: DatabaseKey.Unavailable(IOException("the file of the passphrase was not read"))
    }
    return when (legacy) {
      LegacyPassphrase.None -> DatabaseKey.Lost(IllegalStateException("there is a database, and no passphrase is stored"))
      is LegacyPassphrase.Unreadable -> DatabaseKey.Unavailable(legacy.cause)
      // not saved is no reason not to open the database: the next launch reads v1 again
      is LegacyPassphrase.Readable -> save(legacy.passphrase) as? DatabaseKey.Ready ?: DatabaseKey.Ready(legacy.passphrase)
    }
  }

  /** After an update from an older version both are the same passphrase. Not the same — the database says "not a database". */
  private fun rescuedByLegacy(lost: DatabaseKey.Lost): DatabaseKey = when (val legacy = legacyPassphrase()) {
    LegacyPassphrase.None -> lost
    is LegacyPassphrase.Readable -> DatabaseKey.Ready(legacy.passphrase)
    // it may be read later: not the time to offer "start afresh"
    is LegacyPassphrase.Unreadable -> DatabaseKey.Unavailable(legacy.cause)
  }

  /** The key may be gone for good or come back, so v1 is only given and never stored: the stored passphrase stays the present one. */
  private fun legacyInsteadOf(stored: DatabaseKey.Unavailable): DatabaseKey =
    (legacyPassphrase() as? LegacyPassphrase.Readable)?.let { DatabaseKey.Ready(it.passphrase, insteadOf = stored) } ?: stored

  @Suppress("TooGenericExceptionCaught") // Keystore throws checked and unchecked exceptions alike
  private fun save(passphrase: ByteArray): DatabaseKey = try {
    val aliases = storage.aliases()
    val alias = generateSequence(1) { it + 1 }.map { if (it == 1) KEYSTORE_ALIAS else "$KEYSTORE_ALIAS.$it" }.first { it !in aliases }
    val encrypted = vault.create(alias).encrypt(passphrase)
    // before anything is written: a key that does not decrypt must not take the place of what is stored
    check(vault.find(alias)?.decrypt(encrypted).contentEquals(passphrase)) { "the new key does not decrypt what it has encrypted" }
    if (!storage.replace(EncryptedPassphrase(alias, encrypted))) throw PassphraseNotSavedException()
    check(storage.read()?.encrypted.contentEquals(encrypted)) { "the stored passphrase is read back as another one" }
    DatabaseKey.Ready(passphrase)
  } catch (e: Exception) {
    Timber.e(e, "the passphrase was not saved")
    DatabaseKey.Unavailable(e)
  }

  companion object {
    /**
     * Released name: the key under it decrypts the stored passphrase of every installation. Never rename. Keys made after it,
     * for a passphrase that takes the place of a stored one, are under `<name>.2`, `<name>.3`…
     */
    const val KEYSTORE_ALIAS = "pws_db_master_key"

    private const val ATTEMPTS = 3
    private const val PAUSE_MS = 200L
  }
}

private const val GCM_IV_BYTES = 12
private const val GCM_TAG_BYTES = 16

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
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BYTES * Byte.SIZE_BITS, iv))
    return cipher.doFinal(ciphertext)
  }

  private companion object {
    const val AES_GCM = "AES/GCM/NoPadding"
  }
}
