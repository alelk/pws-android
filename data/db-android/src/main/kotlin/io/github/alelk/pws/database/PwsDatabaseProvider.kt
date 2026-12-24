package io.github.alelk.pws.database

import android.content.Context
import androidx.room.Room
import io.github.alelk.pws.database.security.DatabaseKey
import io.github.alelk.pws.database.security.DatabaseKeys
import io.github.alelk.pws.database.security.KeyManager
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * The one door to `pws.db`. [open] is called by the startup of the app alone (`DatabaseStartup` in the shell); everybody else gets
 * the database that is already open, and never opens it by asking for it.
 */
object PwsDatabaseProvider {
  /** [keys] gives null in a build without encryption. */
  private class Door(val keys: () -> DatabaseKeys?, val opener: DatabaseOpener<PwsDatabase>)

  @Volatile
  private var door: Door? = null

  /** Blocks: Keystore, the disk, migrations of the schema. The native library that is not there is an `Error`, not an answer. */
  fun open(context: Context): DatabaseOpening<PwsDatabase> = door(context).opener.open()

  /**
   * The user starts afresh: `pws.db` that does not open goes to `databases/unopened/<time>/` and a new passphrase takes the place of the
   * stored one; nothing is deleted. Null when it is done, then comes [open]. Only `DatabaseStartup` may call it: the copy of the user's
   * data must have been handed over by then.
   */
  fun setAside(context: Context): DatabaseOpening.Failed? = door(context).run {
    opener.setAside(renewKey = { keys()?.renew() ?: DatabaseKey.Ready(ByteArray(0)) })
  }

  /** Throws when the database is not open. */
  fun getDatabase(): PwsDatabase = opened.database

  val isOpen: Boolean get() = door?.opener?.opened != null

  /** Is there a file of the database on the disk; an empty one does not count. */
  fun databaseExists(context: Context): Boolean = files(context).exists()

  private val opened: DatabaseOpener.Opened<PwsDatabase> get() = checkNotNull(door?.opener?.opened) { "the database is not open" }

  private fun door(context: Context): Door = door ?: synchronized(this) {
    door ?: newDoor(context.applicationContext).also { door = it }
  }

  private fun newDoor(context: Context): Door {
    System.loadLibrary("sqlcipher")
    val keys = { if (BuildConfig.DB_ENCRYPTED) KeyManager.keys(context) else null }
    val opener = DatabaseOpener(
      keys = { keys()?.passphrase() ?: DatabaseKey.Ready(ByteArray(0)) },
      makeDatabase = { passphrase -> buildDatabase(context, passphrase) },
      ask = { database -> runBlocking { database.bookDao().count() } },
      close = PwsDatabase::close,
      files = files(context),
    )
    return Door(keys, opener)
  }

  private fun files(context: Context) = DatabaseFiles(context.getDatabasePath(DATABASE_NAME))

  private fun buildDatabase(context: Context, passphrase: ByteArray): PwsDatabase = Room
    .databaseBuilder(context, PwsDatabase::class.java, DATABASE_NAME)
    .openHelperFactory(SelfHealingOpenHelperFactory(SupportOpenHelperFactory(passphrase), passphrase))
    .withPwsSchema()
    .build()

  private val legacyMigrationMutex = Mutex()

  /**
   * Migrates user data from legacy database files (older app versions / the RuStore fork) into
   * the open database. Must run on a background thread, once at app start **before** anything installs
   * books (seeding, onboarding, pending backup restore) — see `LegacyMigrationGate` in the shell.
   * Throws when the database is not open.
   *
   * The books of an old database go into the current one in one transaction of [transactions], which must be that of the open
   * database; books that cannot be read are reported to [telemetry].
   *
   * [countAttempt] = `true` for the startup run (bounded by the retry cap); pass `false` for the
   * extra retries triggered by a book install, see [hasPendingLegacyMigration]. Runs are serialised.
   *
   * @return one outcome per legacy file found (empty when there is nothing to migrate).
   */
  suspend fun runLegacyMigration(
    context: Context,
    transactions: TransactionRunner,
    telemetry: Telemetry,
    countAttempt: Boolean = true,
  ): List<LegacyMigrationOutcome> = legacyMigrationMutex.withLock {
    if (!hasPendingLegacyDatabase(context)) return@withLock emptyList()
    val current = opened
    migrateDataFromPrevDatabase(
      context = context,
      currentDatabase = current.database,
      passphrase = current.passphrase,
      transactions = transactions,
      telemetry = telemetry,
      legacyPassphrase = { door?.keys?.invoke()?.legacyPassphrase() ?: LegacyPassphrase.None },
      countAttempt = countAttempt,
    )
  }

  /**
   * True while a legacy database file is still waiting (e.g. a previous run could not match
   * records of books that were not installed yet). Cheap: file existence checks only.
   */
  fun hasPendingLegacyMigration(context: Context): Boolean = hasPendingLegacyDatabase(context)

  const val DATABASE_NAME = "pws.db"
}
