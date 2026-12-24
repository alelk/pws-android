package io.github.alelk.pws.database

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteFullException
import io.github.alelk.pws.database.security.DatabaseKey
import io.github.alelk.pws.database.security.PassphraseNotSavedException
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import timber.log.Timber
import java.io.File

/**
 * Opens the database once and remembers it. A failure is an answer with a reason, not an exception: what has been made is
 * closed and not remembered, the next call tries again. An `Error` (no native library) is not an answer and gets out.
 * No Android here, so its locks (`DatabaseOpenerTest`) run on a plain JVM; the Android side is [PwsDatabaseProvider].
 *
 * @param keys the passphrase of the database
 * @param makeDatabase makes a database out of the passphrase; may put off opening the file until the first question
 * @param ask one question to the database, so that whatever is wrong with it comes out here and not on the first screen
 */
internal class DatabaseOpener<D : Any>(
  private val keys: () -> DatabaseKey,
  private val makeDatabase: (passphrase: ByteArray) -> D,
  private val ask: (D) -> Unit,
  private val close: (D) -> Unit,
  private val files: DatabaseFiles,
) {
  /** An open [database] and the [passphrase] that has opened it. */
  class Opened<D : Any>(val database: D, val passphrase: ByteArray)

  /** Null until [open] has succeeded; never asks for anything. */
  @Volatile
  var opened: Opened<D>? = null
    private set

  fun open(): DatabaseOpening<D> = synchronized(this) {
    opened?.let { DatabaseOpening.Ready(it.database) } ?: attempt()
  }

  /**
   * The user starts afresh: the files of the database that does not open are moved away and kept, then [renewKey] makes a passphrase
   * for the next one. Null when both are done; what has been moved stays so when only the passphrase has failed, and [open] goes on
   * from there. Never with an open database.
   */
  @Suppress("TooGenericExceptionCaught") // like in attempt()
  fun setAside(renewKey: () -> DatabaseKey, rename: (File, File) -> Boolean = File::renameTo): DatabaseOpening.Failed? = synchronized(this) {
    check(opened == null) { "the database is open" }
    try {
      files.setAside(rename)
      renewKey().refusal()
    } catch (e: Exception) {
      DatabaseOpening.Failed(e.failure(), e)
    }.also { if (it != null) Timber.e(it.cause, "the database was not set aside: ${it.reason}") }
  }

  @Suppress("TooGenericExceptionCaught") // whatever the driver, Room or Keystore throws is the answer
  private fun attempt(): DatabaseOpening<D> = try {
    files.ensureDirectory()
    files.settle()
    val key = keys()
    if (key is DatabaseKey.Ready) openWith(key) else checkNotNull(key.refusal())
  } catch (e: Exception) {
    DatabaseOpening.Failed(e.failure(), e)
  }.also { if (it is DatabaseOpening.Failed) Timber.e(it.cause, "the database did not open: ${it.reason}") }

  /** A file that an older passphrase does not open is not unreadable: that would offer to start afresh, and the stored one may come back. */
  @Suppress("TooGenericExceptionCaught") // like in attempt()
  private fun openWith(key: DatabaseKey.Ready): DatabaseOpening<D> = try {
    openWith(key.passphrase)
  } catch (e: Exception) {
    val refusal = key.insteadOf?.takeIf { e.failure() == DatabaseFailure.Unreadable }?.refusal() ?: throw e
    refusal.also { it.cause.addSuppressed(e) }
  }

  private fun openWith(passphrase: ByteArray): DatabaseOpening<D> {
    val database = makeDatabase(passphrase)
    var hasAnswered = false
    try {
      ask(database)
      hasAnswered = true
    } finally {
      if (!hasAnswered) runCatching { close(database) }.onFailure { Timber.w(it, "the database that did not open was not closed") }
    }
    opened = Opened(database, passphrase)
    return DatabaseOpening.Ready(database)
  }
}

/** Null: there is a passphrase. */
private fun DatabaseKey.refusal(): DatabaseOpening.Failed? = when (this) {
  is DatabaseKey.Ready -> null
  is DatabaseKey.Lost -> DatabaseOpening.Failed(DatabaseFailure.KeyLost, cause)
  is DatabaseKey.Unavailable ->
    DatabaseOpening.Failed(if (cause is PassphraseNotSavedException) DatabaseFailure.NoSpace else DatabaseFailure.KeyUnavailable, cause)
}

/** Only what is known to be final is [DatabaseFailure.Unreadable]: it offers the user to start afresh at once. */
private fun Exception.failure(): DatabaseFailure {
  val causes = generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSES).toList()
  return when {
    causes.any { it is SQLiteFullException } -> DatabaseFailure.NoSpace
    causes.any { it is SQLiteNotADatabaseException || it is SQLiteDatabaseCorruptException || it.isRefusalOfRoom() } -> DatabaseFailure.Unreadable
    else -> DatabaseFailure.KeyUnavailable
  }
}

/** Room has no exception of its own for a schema it does not accept, and `IllegalStateException` is also a closed connection pool. */
private fun Throwable.isRefusalOfRoom(): Boolean = this is IllegalStateException && REFUSALS_OF_ROOM.any { it in message.orEmpty() }

/** Parts of the messages of `androidx.room.BaseRoomConnectionManager`; `DatabaseOpenerTest` looks for them in the library. */
internal val REFUSALS_OF_ROOM = listOf(
  "Room cannot verify the data integrity",
  "Migration didn't properly handle",
  "was required but not found",
  "Pre-packaged database has an invalid schema",
)

private const val MAX_CAUSES = 8
