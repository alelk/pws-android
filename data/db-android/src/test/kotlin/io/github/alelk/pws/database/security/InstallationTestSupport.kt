package io.github.alelk.pws.database.security

import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import java.io.File
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.IllegalBlockSizeException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/** The passphrase in the storage of today (v2) and the one of older versions (v1). On a real phone they are the same. */
internal const val STORED_PASSPHRASE = "passphrase-of-v2"
internal const val V1_PASSPHRASE = "passphrase-of-v1"

/** What the storage of today holds. */
internal enum class Stored { None, Encrypted, NotBase64, ShorterThanIv }

/** What the storage of older versions holds. [Hidden]: there is an entry, and yet the reader says "no passphrase". */
internal enum class V1 { None, Readable, Throws, Hidden }

/**
 * What Android Keystore answers about the key that is under the released alias from the start. Usually it has encrypted the
 * stored passphrase; with nothing stored it is left by a first launch that was cut off before it stored anything.
 */
internal enum class Keystore(val isFinal: Boolean = false) {
  Works,

  /** `AEADBadTagException`, a real one: another key is under the alias. */
  HasAnotherKey(isFinal = true),
  Invalidated(isFinal = true),
  HasNoKey,
  KeyUnrecoverable,
  FailsToUse,
  WrapsItsError,
}

/** A phone as `DatabaseKeys` sees it: is there a database, what is stored, what Keystore answers. */
internal class Installation(
  val database: Boolean,
  private val stored: Stored = Stored.None,
  private val v1: V1 = V1.None,
  private val keystore: Keystore = Keystore.Works,
  failures: Int = Int.MAX_VALUE,
  storageFile: File = File("no such file"),
  private val databaseExists: () -> Boolean = { database },
) {
  val vault = FakeVault(keystore, failures)
  val storage = FakeStorage(v1, storageFile)

  /** How many times `DatabaseKeys` has waited before asking again. */
  var pauses = 0

  /** Every passphrase made, with the answer to "was there a database at that moment". */
  val generated = mutableListOf<Pair<String, Boolean>>()

  init {
    val isCleanInstall = stored == Stored.None && keystore == Keystore.Works
    if (!isCleanInstall) {
      val encrypted = vault.encryptAtOldTimes(STORED_PASSPHRASE)
      when (stored) {
        Stored.None -> Unit
        Stored.Encrypted -> storage.put(encrypted)
        Stored.NotBase64 -> storage.put("*** not Base64 ***")
        Stored.ShorterThanIv -> storage.put(ByteArray(5) { 1 }.toBase64())
      }
    }
  }

  private val firstValue: String? = storage.onDisk.values.singleOrNull() as String?
  private val firstKey: SecretKey? = vault.keys[DatabaseKeys.KEYSTORE_ALIAS]

  /** As the app makes it: a new one for every question. */
  fun keys() = DatabaseKeys(vault, storage, databaseExists, generate = ::generateAndNote, pause = { pauses++ })

  private fun generateAndNote(): String = "new-passphrase-${generated.size + 1}".also { generated += it to databaseExists() }

  fun snapshot() = storage.onDisk.toMap() to vault.keys.toMap()

  /** The value that was stored at first is still on the disk, under whatever name, and so is its key. */
  fun keepsFirstValueAndItsKey(): Boolean {
    if (firstValue == null) return true
    return firstValue in storage.onDisk.values && vault.keys[DatabaseKeys.KEYSTORE_ALIAS] === firstKey
  }

  override fun toString() = "database=$database stored=$stored v1=$v1 keystore=$keystore"

  companion object {
    /** Every combination of the outcome table. */
    fun all(): List<Installation> = listOf(true, false).flatMap { database ->
      Stored.entries.flatMap { stored ->
        V1.entries.flatMap { v1 -> Keystore.entries.map { Installation(database, stored, v1, it) } }
      }
    }
  }
}

/**
 * Real AES-GCM; [trouble] is about the key that is there from the start and goes away after [failures] attempts. An attempt
 * is one [find] with what is done with the key it has returned.
 */
internal class FakeVault(private val trouble: Keystore, private var failures: Int) : KeyVault {
  val keys = mutableMapOf<String, SecretKey>()
  var canCreate = true
  private var firstKey: SecretKey? = null

  /** A new key encrypts, and then cannot decrypt what it has encrypted. */
  var newKeysAreBroken = false

  override fun find(alias: String): VaultKey? {
    val key = keys[alias] ?: return null
    val now = if (key === firstKey && failures > 0) trouble else Keystore.Works
    if (now != Keystore.Works) failures--
    return when (now) {
      Keystore.HasNoKey -> null
      Keystore.KeyUnrecoverable -> throw UnrecoverableKeyException("Failed to obtain information about key")
      else -> TroubledKey(key, now)
    }
  }

  override fun create(alias: String): VaultKey {
    if (!canCreate) throw ProviderException("Failed to generate key")
    val key = newSecretKey()
    keys[alias] = key
    return TroubledKey(key, Keystore.Works)
  }

  /** By the version of the app that has stored the passphrase. */
  fun encryptAtOldTimes(passphrase: String): String {
    val key = newSecretKey()
    firstKey = (if (trouble == Keystore.HasAnotherKey) newSecretKey() else key).also { keys[DatabaseKeys.KEYSTORE_ALIAS] = it }
    return AesGcmKey(key).encrypt(passphrase.toByteArray()).toBase64()
  }

  private inner class TroubledKey(private val key: SecretKey, private val now: Keystore) : VaultKey {
    override fun encrypt(plaintext: ByteArray): ByteArray {
      failIfTroubled()
      return AesGcmKey(key).encrypt(plaintext)
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
      failIfTroubled()
      val isBroken = newKeysAreBroken && key !== firstKey
      return AesGcmKey(if (isBroken) newSecretKey() else key).decrypt(encrypted)
    }

    private fun failIfTroubled() {
      val error = when (now) {
        Keystore.Invalidated -> withoutConstructor<KeyPermanentlyInvalidatedException>()
        Keystore.FailsToUse -> ProviderException("Keystore operation failed")
        Keystore.WrapsItsError -> IllegalBlockSizeException().apply { initCause(IllegalStateException("system error")) }
        else -> null
      }
      if (error != null) throw error
    }
  }
}

/** The storage of the app over [FakePreferences]; only the reader of v1 is not the real one. */
internal class FakeStorage private constructor(private val prefs: FakePreferences, private val legacy: FakeLegacyStorage, file: File) :
  KeyStorage by PreferencesKeyStorage(prefs, file, legacy, copiesOf(file), encode = { it.toBase64() }, decode = { Base64.getDecoder().decode(it) }) {
  constructor(v1: V1, file: File) : this(FakePreferences(), FakeLegacyStorage(v1), file)

  val onDisk: MutableMap<String, Any> get() = prefs.onDisk
  var canWrite by prefs::canWrite
  var cutsShort by prefs::cutsShort
  var v1 by legacy::v1
  val legacyReads by legacy::reads

  fun put(value: String) {
    onDisk[VALUE] = value
    restart()
  }

  fun restart() = prefs.restart()

  private companion object {
    const val VALUE = "db_passphrase"
  }
}

/** Where the copies of [file], the file of the passphrase, are put. */
internal fun copiesOf(file: File) = File("${file.path}.copies")

internal class FakeLegacyStorage(var v1: V1) : LegacyKeyStorage {
  /** How many times the library that reads v1 was called: it touches Keystore. */
  var reads = 0

  override fun hasLegacy(): Boolean = v1 != V1.None

  override fun readLegacy(): String? {
    reads++
    return when (v1) {
      V1.None, V1.Hidden -> null
      V1.Readable -> V1_PASSPHRASE
      V1.Throws -> throw SecurityException("Could not decrypt value.")
    }
  }
}

/**
 * Like `SharedPreferences`: a value that could not be written ([canWrite]) stays in the memory of the process, and only
 * [restart] shows what is on the disk.
 */
internal class FakePreferences : SharedPreferences {
  val onDisk = linkedMapOf<String, Any>()
  private var inMemory = mapOf<String, Any>()
  var canWrite = true

  /** What is written is read back without its end. */
  var cutsShort = false

  fun restart() {
    inMemory = onDisk.toMap()
  }

  override fun getAll(): Map<String, *> = inMemory
  override fun contains(key: String): Boolean = key in inMemory
  override fun getString(key: String, defValue: String?): String? = inMemory[key] as String? ?: defValue
  override fun getInt(key: String, defValue: Int): Int = inMemory[key] as Int? ?: defValue
  override fun getStringSet(key: String, defValues: Set<String>?) = notUsed()
  override fun getLong(key: String, defValue: Long) = notUsed()
  override fun getFloat(key: String, defValue: Float) = notUsed()
  override fun getBoolean(key: String, defValue: Boolean) = notUsed()
  override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = notUsed()
  override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = notUsed()

  override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
    private val changes = linkedMapOf<String, Any?>()

    override fun putString(key: String, value: String?) = apply { changes[key] = if (cutsShort) value?.dropLast(BASE64_BLOCK) else value }
    override fun putInt(key: String, value: Int) = apply { changes[key] = value }
    override fun remove(key: String) = apply { changes[key] = null }
    override fun putStringSet(key: String, values: Set<String>?) = notUsed()
    override fun putLong(key: String, value: Long) = notUsed()
    override fun putFloat(key: String, value: Float) = notUsed()
    override fun putBoolean(key: String, value: Boolean) = notUsed()
    override fun clear() = notUsed()

    override fun commit(): Boolean {
      inMemory = (inMemory + changes).mapNotNull { (name, value) -> value?.let { name to it } }.toMap()
      if (canWrite) {
        onDisk.clear()
        onDisk.putAll(inMemory)
      }
      return canWrite
    }

    override fun apply() = error("apply() does not tell whether the value is on the disk")
  }

  private fun notUsed(): Nothing = throw UnsupportedOperationException()
}

private const val BASE64_BLOCK = 4

private fun newSecretKey(): SecretKey = SecretKeySpec(Random.nextBytes(32), "AES")

private fun ByteArray.toBase64(): String = Base64.getEncoder().encodeToString(this)

/** Constructors of Android classes throw "not mocked" on a plain JVM; the class itself is what the code under test looks at. */
internal inline fun <reified T : Throwable> withoutConstructor(): T {
  val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
  return unsafe.allocateInstance(T::class.java) as T
}

/** The passphrase, or an exception: the test has no other way out. */
internal fun DatabaseKey.passphraseOrThrow(): ByteArray = when (this) {
  is DatabaseKey.Ready -> passphrase
  is DatabaseKey.Lost -> throw IllegalStateException("the passphrase of the database is lost", cause)
  is DatabaseKey.Unavailable -> throw IllegalStateException("the passphrase of the database is not available now", cause)
}
