package io.github.alelk.pws.database

import android.content.Context
import android.content.SharedPreferences
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.database.support.PwsDb1xDataProvider
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.SongNumber
import timber.log.Timber
import java.io.File

/** The newest version first: where two of them disagree about a song, the one that is read first is right. */
internal val DATABASE_PREV_NAMES =
  arrayOf(
    // encrypted (SQLCipher) — versioned filename used before the switch to stable `pws.db`
    "pws.3.2.3.db",
    // plain SQLite — was unencrypted before SQLCipher was introduced
    "pws.3.0.0.db",
    // plain SQLite, Room v11 — the RuStore fork `pws-android-rustore` 2.3.1 (same applicationId as
    // the `rustore` flavor, so an in-place update finds it next to the new `pws.db`)
    "pws.2.3.0.db",
    "pws.2.0.0.db",
    "pws.1.8.0.db",
    "pws.1.2.0.db",
    "pws.1.1.0.db",
    "pws.0.9.1.db",
  )

/** Sub-directory of the databases dir where legacy files are moved instead of deleted, once their records have been handed over. */
internal const val LEGACY_QUARANTINE_DIR = "legacy-migrated"

/**
 * After this many startup attempts that could not read the file to the end, it is quarantined anyway — otherwise a damaged
 * database would be tried on every launch forever.
 */
internal const val LEGACY_MAX_ATTEMPTS = 5

private const val PREFS_NAME = "pws_legacy_migration"
private fun attemptsKey(dbName: String) = "attempts:$dbName"

/** How many records of one kind the legacy database had, and how many of them have their song in the current one. */
data class MigrationCount(val found: Int, val migrated: Int) {
  val isComplete: Boolean get() = migrated >= found

  companion object {
    val EMPTY = MigrationCount(0, 0)
  }
}

/** Per-kind outcome of one [migrateDataTo] run. Counts only — never content. */
data class MigrationReport(
  val favorites: MigrationCount = MigrationCount.EMPTY,
  val history: MigrationCount = MigrationCount.EMPTY,
  val editedSongs: MigrationCount = MigrationCount.EMPTY,
  val tags: MigrationCount = MigrationCount.EMPTY,
) {
  val found: Int get() = favorites.found + history.found + editedSongs.found + tags.found
  val migrated: Int get() = favorites.migrated + history.migrated + editedSongs.migrated + tags.migrated

  /** Every legacy record has its song in the current database. */
  val isComplete: Boolean
    get() = favorites.isComplete && history.isComplete && editedSongs.isComplete && tags.isComplete
}

/** What happened to one legacy database file during a migration run. */
data class LegacyMigrationOutcome(
  /** File name of the legacy database, e.g. `pws.2.3.0.db`. Not personal data. */
  val sourceName: String,
  val result: Result,
  /** Null when the run failed before a report could be produced. */
  val report: MigrationReport?,
  /** 1-based startup attempt number for this file (0 for runs that do not count as an attempt). */
  val attempt: Int,
  val durationMs: Long,
  /** Why the file waits, for [Result.WAITING_FOR_KEY]. */
  val cause: Throwable? = null,
) {
  enum class Result(val id: String) {
    /** Every record has its song here; the file was moved to quarantine. */
    COMPLETE("complete"),

    /**
     * Some records have no song here: they wait for their books in the pending restore, and the file was moved to quarantine. The id is
     * older than that way of waiting.
     */
    PARTIAL_RETRY("partial_retry"),

    /** The run threw; the file stays in place and the migration will be retried. */
    FAILED_RETRY("failed_retry"),

    /** The run kept failing within [LEGACY_MAX_ATTEMPTS]; quarantined anyway. */
    FAILED_GAVE_UP("failed_gave_up"),

    /** The passphrase of the file is there and cannot be read now; the file stays in place, no attempt is counted. */
    WAITING_FOR_KEY("waiting_for_key"),
  }
}

/**
 * Migrates user data from every legacy database file found next to the current one: its books go into [currentDatabase], when that
 * one is empty, and the user's records to [accept], which must have written them down when it returns. Nothing of them is in
 * [currentDatabase] yet: the caller applies them, those of missing books when the books come.
 *
 * A source file is never deleted. When its records have been accepted it is moved to `databases/legacy-migrated/` (quarantine), so the
 * data stays recoverable and the file is no longer picked up by [DATABASE_PREV_NAMES].
 *
 * A file that opens neither with [passphrase] nor with [legacyPassphrase] fails like any other; one whose
 * [legacyPassphrase] is there and cannot be read now waits, however many launches it takes.
 */
internal suspend fun migrateDataFromPrevDatabase(
  context: Context,
  currentDatabase: PwsDatabase,
  passphrase: ByteArray,
  transactions: TransactionRunner,
  telemetry: Telemetry,
  legacyPassphrase: () -> LegacyPassphrase = { LegacyPassphrase.None },
  accept: suspend (Backup) -> Unit,
): List<LegacyMigrationOutcome> {
  val files = DATABASE_PREV_NAMES.mapNotNull { context.getDatabasePath(it) }
  return migrateLegacyFiles(files, context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)) { dbFile, handedOver ->
    val prevDb = checkNotNull(openReadOnlyDatabase(dbFile, passphrase, legacyPassphrase)) { "cannot open previous database $dbFile" }
    prevDb.use { it.migrateDataTo(currentDatabase, transactions, telemetry, handedOver, accept).getOrThrow() }
  }
}

/** Runs [migrate] over those of [files] that are there. One that has nothing more to give is only moved to quarantine, and has no outcome. */
internal suspend fun migrateLegacyFiles(
  files: List<File>,
  prefs: SharedPreferences,
  migrate: suspend (dbFile: File, handedOver: HandedOverKinds) -> MigrationReport,
): List<LegacyMigrationOutcome> = files.filter { it.isFile }.mapNotNull { dbFile ->
  if (HandedOverKinds(prefs, dbFile.name).areAll()) {
    retire(dbFile, prefs)
    null
  } else {
    migrateLegacyFile(dbFile, prefs) { migrate(dbFile, it) }
  }
}

/** One run of [migrate] over [dbFile]: counts the attempt in [prefs] and decides whether the file stays or goes to quarantine. */
internal suspend fun migrateLegacyFile(
  dbFile: File,
  prefs: SharedPreferences,
  migrate: suspend (handedOver: HandedOverKinds) -> MigrationReport,
): LegacyMigrationOutcome {
  val dbName = dbFile.name
  val startedAt = System.currentTimeMillis()
  val attempt = prefs.getInt(attemptsKey(dbName), 0) + 1
  prefs.edit().putInt(attemptsKey(dbName), attempt).commit()

  val report: Result<MigrationReport> = catchingFailure { migrate(HandedOverKinds(prefs, dbName)) }.onFailure { e ->
    Timber.e(e, "error migrating data from previous database $dbName: ${e.message}")
  }

  val waitsForKey = report.exceptionOrNull() as? LegacyPassphraseUnavailableException
  // Nothing is wrong with the file: giving up on it would lose what the next launch can read.
  val isAttempt = waitsForKey == null && report.exceptionOrNull() !is RecordsNotAcceptedException
  // Counted before the run, so that a crash counts.
  if (!isAttempt) prefs.edit().putInt(attemptsKey(dbName), attempt - 1).commit()

  val result = when {
    waitsForKey != null -> LegacyMigrationOutcome.Result.WAITING_FOR_KEY
    report.isFailure && isAttempt && attempt >= LEGACY_MAX_ATTEMPTS -> LegacyMigrationOutcome.Result.FAILED_GAVE_UP
    report.isFailure -> LegacyMigrationOutcome.Result.FAILED_RETRY
    report.getOrNull()?.isComplete == true -> LegacyMigrationOutcome.Result.COMPLETE
    else -> LegacyMigrationOutcome.Result.PARTIAL_RETRY
  }
  when (result) {
    LegacyMigrationOutcome.Result.FAILED_RETRY, LegacyMigrationOutcome.Result.WAITING_FOR_KEY ->
      Timber.w("previous database $dbName kept for retry ($result, attempt $attempt)")

    else -> {
      Timber.i("previous database $dbName migrated ($result): ${report.getOrNull()}, move to quarantine...")
      retire(dbFile, prefs)
    }
  }
  return LegacyMigrationOutcome(
    sourceName = dbName,
    result = result,
    report = report.getOrNull(),
    attempt = if (isAttempt) attempt else 0,
    durationMs = System.currentTimeMillis() - startedAt,
    cause = waitsForKey,
  )
}

/** Nothing more is expected of [dbFile]. If it cannot be moved to quarantine, later launches try only that and do not read it again. */
private fun retire(dbFile: File, prefs: SharedPreferences) {
  val handedOver = HandedOverKinds(prefs, dbFile.name)
  catchingFailure { quarantineLegacyDatabase(dbFile) }
    .onSuccess {
      prefs.edit().remove(attemptsKey(dbFile.name)).commit()
      handedOver.forget()
    }
    .onFailure { e ->
      handedOver.add(LegacyKind.entries.toSet())
      Timber.e(e, "failed to quarantine previous database ${dbFile.name}: ${e.message}")
    }
}

/**
 * Moves [dbFile] and its SQLite side files into `<databases>/legacy-migrated/`. Replaces a previous
 * quarantined copy of the same name. Falls back to copy + delete when a rename is not possible.
 */
internal fun quarantineLegacyDatabase(dbFile: File) {
  val dir = File(dbFile.parentFile, LEGACY_QUARANTINE_DIR)
  if (!dir.exists()) check(dir.mkdirs() || dir.exists()) { "failed to create quarantine dir $dir" }
  listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
    val source = File(dbFile.path + suffix)
    if (!source.exists()) return@forEach
    val target = File(dir, source.name)
    if (target.exists()) target.delete()
    if (!source.renameTo(target)) {
      source.copyTo(target, overwrite = true)
      source.delete()
    }
    Timber.i("quarantined $source → $target")
  }
}

/** One old database: its books into an empty [currentDatabase], its records to [accept]; see [handOverUserData]. */
internal suspend fun MigrationDbSource.migrateDataTo(
  currentDatabase: PwsDatabase,
  transactions: TransactionRunner,
  telemetry: Telemetry,
  handedOver: HandedOverKinds,
  accept: suspend (Backup) -> Unit,
): Result<MigrationReport> = catchingFailure {
  Timber.i("found previous database $path ($version), migrate user data to...")
  val dataProviders = listOf(PwsDb1xDataProvider(this), PwsDb2xDataProvider(this))
  val dataProvider = dataProviders.find { this.version in it.dbVersions }
  checkNotNull(dataProvider) { "no data provider found for database version $version" }
  val sourceName = File(path).name

  // Only into a database without books. The app shell runs this migration strictly before seeding built-in books, so on an
  // upgrade the target is still empty here.
  if (currentDatabase.bookDao().count() == 0) {
    installLegacyBooks(sourceName, dataProvider, RoomLegacyBooksTarget(currentDatabase), transactions, telemetry)
  }
  val records = dataProvider.handOverUserData(sourceName, handedOver, telemetry, accept)
  // Last: if the count fails, the records are safe, and the next launch only moves the file away.
  currentDatabase.reportOf(records)
}

/** How many of [records] have their song here. An edited song is counted under each of its numbers, a tag as its songs. */
private suspend fun PwsDatabase.reportOf(records: Backup): MigrationReport {
  val favorites = records.favorites.orEmpty()
  val history = records.history.orEmpty().map { it.songNumber }
  val songs = records.songs.orEmpty().map { it.number }
  val tags = records.tags.orEmpty().flatMap { it.songs }
  val present = (favorites + history + songs + tags).groupBy({ it.bookId }, { it.number }).flatMap { (bookId, numbers) ->
    // SQLite limits the number of parameters of one query.
    numbers.distinct().chunked(NUMBERS_IN_QUERY).flatMap { songNumberDao().getByBookIdAndSongNumbers(bookId, it) }
  }.mapTo(HashSet()) { SongNumber(it.bookId, it.number) }
  fun count(numbers: List<SongNumber>) = MigrationCount(found = numbers.size, migrated = numbers.count { it in present })
  return MigrationReport(favorites = count(favorites), history = count(history), editedSongs = count(songs), tags = count(tags))
}

private const val NUMBERS_IN_QUERY = 500
