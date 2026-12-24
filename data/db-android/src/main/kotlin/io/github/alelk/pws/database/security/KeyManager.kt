package io.github.alelk.pws.database.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import io.github.alelk.pws.database.DatabaseFiles
import io.github.alelk.pws.database.PwsDatabaseProvider
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The SQLCipher passphrase of the application database on this phone. The rules are in [DatabaseKeys]; this file is their
 * Android side.
 *
 * The passphrase is 32 random bytes in hex, made at the first launch, encrypted with an AES-256-GCM key of Android Keystore
 * and kept in `SharedPreferences`.
 *
 * - One per phone: a copy of the database file is useless without the Keystore of the phone it was made on.
 * - The passphrase may be out of reach while the database is whole: Keystore does not answer, has lost the key, or the stored
 *   value is damaged. This is an answer, [DatabaseKey.Unavailable] or [DatabaseKey.Lost], and never a reason to make a new
 *   passphrase: a new one is made only when there is no database.
 * - Older versions (v1) kept the passphrase in `EncryptedSharedPreferences`. It is read when the present one is not there or
 *   is lost, and for a database of 3.2.x; it is never written or deleted. An error of reading it is not "there is none".
 */
internal object KeyManager {
  fun keys(context: Context): DatabaseKeys = DatabaseKeys(
    vault = AndroidKeystoreVault,
    storage = PreferencesKeyStorage(
      prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
      file = context.preferencesFile(PREFS_NAME),
      legacy = PreferencesLegacyKeyStorage(
        prefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE),
        file = context.preferencesFile(LEGACY_PREFS_NAME),
        decrypt = { decryptLegacyPassphrase(context) },
      ),
    ),
    databaseExists = DatabaseFiles(context.getDatabasePath(PwsDatabaseProvider.DATABASE_NAME))::exists,
  )
}

// Released names: a renamed file or entry is a lost passphrase, and with it the database of every installation.
private const val PREFS_NAME = "pws_db_security_v2"
private const val LEGACY_PREFS_NAME = "pws_db_security"
private const val KEY_PREF = "db_passphrase"

/** The alias of the Keystore key of [KEY_PREF]; not there: [DatabaseKeys.KEYSTORE_ALIAS]. */
private const val ALIAS_PREF = "db_passphrase_alias"

/** The names of androidx.security: the alias of its master key, and the two entries of its own in every file. */
private const val LEGACY_MASTER_KEY_ALIAS = "_androidx_security_master_key_"
private val LEGACY_KEYSETS = setOf(
  "__androidx_security_crypto_encrypted_prefs_key_keyset__",
  "__androidx_security_crypto_encrypted_prefs_value_keyset__",
)

/** AES-256-GCM keys of Android Keystore. */
private object AndroidKeystoreVault : KeyVault {
  private const val ANDROID_KEYSTORE = "AndroidKeyStore"

  override fun find(alias: String): VaultKey? {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).also { it.load(null) }
    return (keyStore.getKey(alias, null) as? SecretKey)?.let(::AesGcmKey)
  }

  override fun create(alias: String): VaultKey = AesGcmKey(
    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
      init(
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256)
          .build(),
      )
    }.generateKey(),
  )
}

/**
 * [KeyStorage] in the file [file] of [prefs], in Base64. A passphrase that has given way to a new one stays as
 * `db_passphrase.old.<n>` with its alias in `db_passphrase_alias.old.<n>`.
 */
internal class PreferencesKeyStorage(
  private val prefs: SharedPreferences,
  private val file: File,
  legacy: LegacyKeyStorage,
  private val encode: (ByteArray) -> String = { Base64.encodeToString(it, Base64.DEFAULT) },
  private val decode: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) },
) : KeyStorage,
  LegacyKeyStorage by legacy {
  override fun read(): EncryptedPassphrase? = value(KEY_PREF)?.let { EncryptedPassphrase(alias(), decode(it)) }

  override fun isUnread(): Boolean = prefs.isUnread(file)

  override fun aliases(): Set<String> {
    val current = setOfNotNull(value(KEY_PREF)?.let { alias() })
    return current + prefs.all.filterKeys { it.startsWith(ALIAS_PREF) }.values.map { it.toString() }
  }

  /**
   * `commit()`, because only it tells whether the value is on the disk. When it is not, `SharedPreferences` still shows the new
   * value until the process ends, so the old ones are put back: otherwise the next question would take it for a stored one.
   */
  override fun replace(passphrase: EncryptedPassphrase): Boolean {
    val old = value(KEY_PREF)
    val oldAlias = value(ALIAS_PREF)
    val edit = prefs.edit()
    val suffix = generateSequence(1) { it + 1 }.map { ".old.$it" }.first { !prefs.contains(KEY_PREF + it) }
    if (old != null) {
      edit
        .putString(KEY_PREF + suffix, old)
        .putString(ALIAS_PREF + suffix, alias())
    }
    val isOnDisk = edit
      .putString(KEY_PREF, encode(passphrase.encrypted))
      .putString(ALIAS_PREF, passphrase.alias)
      .commit()
    if (!isOnDisk) {
      prefs.edit()
        .putString(KEY_PREF, old)
        .putString(ALIAS_PREF, oldAlias)
        .remove(KEY_PREF + suffix)
        .remove(ALIAS_PREF + suffix)
        .commit()
    }
    return isOnDisk
  }

  private fun alias(): String = value(ALIAS_PREF) ?: DatabaseKeys.KEYSTORE_ALIAS

  private fun value(name: String): String? = prefs.all[name]?.toString()
}

/**
 * [LegacyKeyStorage] in a file of `EncryptedSharedPreferences`, looked at as at plain [prefs]. The file alone proves nothing:
 * versions up to 3.8.1 made it at the first launch of every new installation, with the two [LEGACY_KEYSETS] and nothing else.
 */
internal class PreferencesLegacyKeyStorage(private val prefs: SharedPreferences, private val file: File, private val decrypt: () -> String?) :
  LegacyKeyStorage {
  override fun hasLegacy(): Boolean = (prefs.all.keys - LEGACY_KEYSETS).isNotEmpty() || prefs.isUnread(file)

  /** Without its keysets the library would make new ones, and a new master key over the old one. */
  override fun readLegacy(): String? {
    check(prefs.all.keys.containsAll(LEGACY_KEYSETS)) { "the keysets of the passphrase of older versions are not there" }
    return decrypt()
  }
}

/**
 * Not through `MasterKey.Builder`: it makes a new master key over the old one whenever Keystore says "no such key", and it says
 * so after any error of its own. Given an alias and a file with keysets, the library only asks Keystore for the key.
 */
@Suppress("DEPRECATION")
private fun decryptLegacyPassphrase(context: Context): String? = EncryptedSharedPreferences.create(
  LEGACY_PREFS_NAME,
  LEGACY_MASTER_KEY_ALIAS,
  context,
  EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
  EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
).getString(KEY_PREF, null)

/** `SharedPreferences` that could not read their file are empty, as if there were no file. */
private fun SharedPreferences.isUnread(file: File): Boolean = all.isEmpty() && file.length() > 0L && !file.isEmptyMap()

private fun File.isEmptyMap(): Boolean = try {
  readText().trimEnd().endsWith("<map />")
} catch (_: IOException) {
  false
}

private fun Context.preferencesFile(name: String) = File(applicationInfo.dataDir, "shared_prefs/$name.xml")
