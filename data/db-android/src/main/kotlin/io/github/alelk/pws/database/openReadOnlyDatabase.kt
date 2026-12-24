package io.github.alelk.pws.database

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteException
import io.github.alelk.pws.database.security.LegacyPassphrase
import timber.log.Timber
import java.io.File
import java.io.IOException
import android.database.sqlite.SQLiteDatabase as AndroidSQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabase as SQLCipherDatabase

/**
 * Android's default handler DELETES the file of a database that reports damage, and a previous database may be the
 * only copy of the user's data. Ours only logs: the read still fails with the SQLite exception, the file stays.
 */
private val keepDamagedFile = DatabaseErrorHandler { db ->
  Timber.e("previous database ${db.path} is damaged, the file is kept")
}

/**
 * Opens a previous on-disk database read-only as a [MigrationDbSource].
 *
 * Legacy databases (≤ 3.0.0) are plain SQLite files; databases starting from 3.2.3 are
 * SQLCipher-encrypted with the device passphrase, see [io.github.alelk.pws.database.security.KeyManager].
 *
 * We try the plain driver first and, if the file turns out to be encrypted (the plain driver
 * reports "file is not a database" on first access), fall back to SQLCipher using [passphrase], and then
 * [legacyPassphrase]: they are the same after an ordinary update, and differ when the one of older versions
 * could not be read at the first launch of this version, so the present database got a new one.
 *
 * @throws LegacyPassphraseUnavailableException the file does not open now, and may open later
 *
 * Requires the SQLCipher native library to be loaded (done in [PwsDatabaseProvider.getDatabase]).
 */
internal fun openReadOnlyDatabase(
  dbFile: File,
  passphrase: ByteArray,
  legacyPassphrase: () -> LegacyPassphrase = { LegacyPassphrase.None },
): MigrationDbSource? {
  if (!dbFile.exists() || !dbFile.isFile) return null

  // 1. Try the plain SQLite driver (unencrypted legacy databases).
  val plain = runCatching { openPlainDatabase(dbFile) }
  val error = plain.exceptionOrNull()
  return when {
    error == null -> plain.getOrThrow()

    !error.saysNotADatabase() -> {
      Timber.e(error, "openReadOnlyDatabase: error opening $dbFile as plain SQLite: ${error.message}")
      null
    }

    // 2. Fall back to SQLCipher (encrypted databases, 3.2.3+). Its default handler keeps the file.
    else -> {
      Timber.i("openReadOnlyDatabase: $dbFile is SQLCipher-encrypted — opening with device passphrase")
      runCatching {
        openWithEitherPassphrase(passphrase, legacyPassphrase) { openEncryptedDatabase(dbFile, it) }
      }.onFailure { e ->
        if (e is LegacyPassphraseUnavailableException) throw e
        Timber.e(e, "openReadOnlyDatabase: failed to open $dbFile with SQLCipher: ${e.message}")
      }.getOrNull()
    }
  }
}

private fun openPlainDatabase(dbFile: File): MigrationDbSource {
  val db = AndroidSQLiteDatabase.openDatabase(
    dbFile.toString(),
    null,
    AndroidSQLiteDatabase.OPEN_READONLY,
    keepDamagedFile,
  )
  try {
    // Probe the database — encrypted files open fine but throw on first access.
    db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() }
  } catch (e: Throwable) {
    db.close()
    throw e
  }
  return AndroidSQLiteDbSource(db)
}

private fun Throwable.saysNotADatabase(): Boolean = this is SQLiteException &&
  (message.orEmpty().contains("not a database", ignoreCase = true) || message.orEmpty().contains("SQLITE_NOTADB", ignoreCase = true))

/** The present passphrase does not fit, and the one of older versions is there and cannot be read now. */
internal class LegacyPassphraseUnavailableException(cause: Exception) : IOException("the passphrase of older versions cannot be read now", cause)

/** Calls [open] with [current], and if it throws, with [legacy]. */
@Suppress("TooGenericExceptionCaught") // whatever the driver throws, the other passphrase is worth a try
internal fun <T> openWithEitherPassphrase(current: ByteArray, legacy: () -> LegacyPassphrase, open: (ByteArray) -> T): T = try {
  open(current)
} catch (e: Exception) {
  when (val other = legacy()) {
    LegacyPassphrase.None -> throw e
    is LegacyPassphrase.Readable -> open(other.passphrase)
    is LegacyPassphrase.Unreadable -> throw LegacyPassphraseUnavailableException(other.cause).also { it.addSuppressed(e) }
  }
}

@Suppress("TooGenericExceptionCaught") // rethrown
private fun openEncryptedDatabase(dbFile: File, passphrase: ByteArray): MigrationDbSource {
  val db = SQLCipherDatabase.openDatabase(dbFile.absolutePath, passphrase, null, SQLCipherDatabase.OPEN_READONLY, null)
  try {
    db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst() }
  } catch (e: Exception) {
    db.close()
    throw e
  }
  return SqlCipherDbSource(db)
}
