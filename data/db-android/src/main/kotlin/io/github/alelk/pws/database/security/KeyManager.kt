package io.github.alelk.pws.database.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import io.github.alelk.pws.database.DatabaseFiles
import io.github.alelk.pws.database.PwsDatabaseProvider
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Manages the SQLCipher passphrase for the application database.
 *
 * A random 32-byte key is generated on the first launch, encrypted with an AES-256-GCM key
 * stored in Android Keystore, and persisted in SharedPreferences. On every subsequent launch
 * the key is decrypted and returned as a UTF-8 hex string.
 *
 * Security properties:
 * - Unique per device — copying the .db file from another device is useless without its Keystore.
 * - Survives app updates as long as the Keystore entry is not cleared.
 * - Lost only if the user does a factory reset or clears app data (in which case the DB is gone anyway).
 *
 * Migration: on first launch after upgrading from the EncryptedSharedPreferences-based storage
 * (v1), the legacy passphrase is read from the old prefs file and re-encrypted in the new format
 * so that existing databases remain accessible.
 *
 * The rules are in [DatabaseKeys]; this file is their Android side.
 */
internal object KeyManager {
  /**
   * Returns the SQLCipher passphrase as UTF-8 bytes, suitable for passing directly to
   * [net.zetetic.database.sqlcipher.SupportOpenHelperFactory].
   */
  fun getOrCreatePassphrase(context: Context): ByteArray = DatabaseKeys(
    vault = AndroidKeystoreVault,
    storage = PreferencesKeyStorage(context),
    databaseExists = DatabaseFiles(context.getDatabasePath(PwsDatabaseProvider.DATABASE_NAME))::exists,
  ).getOrCreatePassphrase()

  /** Overload for testing: accepts a plain [SharedPreferences] to avoid Keystore dependency. */
  internal fun getOrCreatePassphrase(prefs: SharedPreferences): ByteArray {
    val existing = prefs.getString(KEY_PREF, null)
    if (existing != null) return existing.toByteArray(Charsets.UTF_8)

    val passphrase = generatePassphrase()
    prefs.edit().putString(KEY_PREF, passphrase).apply()
    return passphrase.toByteArray(Charsets.UTF_8)
  }
}

// Released names: a renamed file or entry is a lost passphrase, and with it the database of every installation.
private const val PREFS_NAME = "pws_db_security_v2"
private const val LEGACY_PREFS_NAME = "pws_db_security"
private const val KEY_PREF = "db_passphrase"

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

/** The encrypted passphrase in Base64; v1 is a file of `EncryptedSharedPreferences`. */
private class PreferencesKeyStorage(private val context: Context) : KeyStorage {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun read(): ByteArray? = prefs.getString(KEY_PREF, null)?.let { Base64.decode(it, Base64.DEFAULT) }

  override fun write(encryptedPassphrase: ByteArray) {
    prefs.edit().putString(KEY_PREF, Base64.encodeToString(encryptedPassphrase, Base64.DEFAULT)).apply()
  }

  @Suppress("DEPRECATION")
  override fun readLegacy(): String? {
    val masterKey = MasterKey.Builder(context)
      .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
      .build()
    return EncryptedSharedPreferences.create(
      context,
      LEGACY_PREFS_NAME,
      masterKey,
      EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
      EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    ).getString(KEY_PREF, null)
  }
}
