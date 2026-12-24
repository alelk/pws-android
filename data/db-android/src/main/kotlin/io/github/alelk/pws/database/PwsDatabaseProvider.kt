package io.github.alelk.pws.database

import android.content.Context
import androidx.room.Room
import io.github.alelk.pws.database.security.KeyManager
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.database.security.passphraseOrThrow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

object PwsDatabaseProvider {
  @Volatile
  private var opener: DatabaseOpener<PwsDatabase>? = null

  fun getDatabase(context: Context): PwsDatabase = opener(context).open()

  private fun opener(context: Context): DatabaseOpener<PwsDatabase> = opener ?: synchronized(this) {
    opener ?: newOpener(context.applicationContext).also { opener = it }
  }

  private fun newOpener(context: Context): DatabaseOpener<PwsDatabase> {
    System.loadLibrary("sqlcipher")
    return DatabaseOpener(
      keys = { if (BuildConfig.DB_ENCRYPTED) KeyManager.keys(context).passphrase().passphraseOrThrow() else ByteArray(0) },
      openDatabase = { passphrase -> buildDatabase(context, passphrase) },
      files = DatabaseFiles(context.getDatabasePath(DATABASE_NAME)),
    )
  }

  private fun buildDatabase(context: Context, passphrase: ByteArray): PwsDatabase = Room
    .databaseBuilder(context, PwsDatabase::class.java, DATABASE_NAME)
    .openHelperFactory(SelfHealingOpenHelperFactory(SupportOpenHelperFactory(passphrase), passphrase))
    .withPwsSchema()
    .build()

  private val legacyMigrationMutex = Mutex()

  /**
   * Migrates user data from legacy database files (older app versions / the RuStore fork) into
   * [database]. Must run on a background thread, once at app start **before** anything installs
   * books (seeding, onboarding, pending backup restore) — see `LegacyMigrationGate` in the shell.
   *
   * [countAttempt] = `true` for the startup run (bounded by the retry cap); pass `false` for the
   * extra retries triggered by a book install, see [hasPendingLegacyMigration]. Runs are serialised.
   *
   * @return one outcome per legacy file found (empty when there is nothing to migrate).
   */
  suspend fun runLegacyMigration(context: Context, database: PwsDatabase, countAttempt: Boolean = true): List<LegacyMigrationOutcome> =
    legacyMigrationMutex.withLock {
      if (!hasPendingLegacyDatabase(context)) return@withLock emptyList()
      val keys = if (BuildConfig.DB_ENCRYPTED) KeyManager.keys(context) else null
      migrateDataFromPrevDatabase(
        context = context,
        currentDatabase = database,
        passphrase = keys?.passphrase()?.passphraseOrThrow() ?: ByteArray(0),
        legacyPassphrase = { keys?.legacyPassphrase() ?: LegacyPassphrase.None },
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
