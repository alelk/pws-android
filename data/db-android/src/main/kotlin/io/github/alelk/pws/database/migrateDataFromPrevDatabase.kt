package io.github.alelk.pws.database

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteFullException
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.database.support.PwsDb1xDataProvider
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.SongNumber
import timber.log.Timber
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** The newest database first: where two of them disagree about a song, the one that is read first is right. */
internal val DATABASE_PREV_NAMES =
  arrayOf(
    // encrypted (SQLCipher) — versioned filename used before the switch to stable `pws.db`
    "pws.3.2.3.db",
    // encrypted — 3.2.0-rc.1 … rc.7; older than 3.2.3 though the number is higher
    "pws.3.3.0.db",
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
 * database would be tried on every launch forever. An attempt is a run that says something about the file: it did not open, or
 * it opened and the migration failed; or the process died in the middle of it.
 */
internal const val LEGACY_MAX_ATTEMPTS = 5

private const val PREFS_NAME = "pws_legacy_migration"

/** Not `attempts:<name>`: versions up to 3.8.1 count under it the runs that have left some records without a song, too. */
private fun attemptsKey(dbName: String) = "attempts-v2:$dbName"

/** How many records of one kind the legacy database had, and how many of them have their song in the current one. */
data class MigrationCount(val found: Int, val migrated: Int) {
  val isComplete: Boolean get() = migrated >= found

  companion object {
    val EMPTY = MigrationCount(0, 0)
  }
}

/** Per-kind outcome of one [migrateDataTo] run. Counts only — never content. [skipped] records of the database could not be read, in this run or before. */
data class MigrationReport(
  val favorites: MigrationCount = MigrationCount.EMPTY,
  val history: MigrationCount = MigrationCount.EMPTY,
  val editedSongs: MigrationCount = MigrationCount.EMPTY,
  val tags: MigrationCount = MigrationCount.EMPTY,
  val skipped: Int = 0,
) {
  val found: Int get() = favorites.found + history.found + editedSongs.found + tags.found + skipped
  val migrated: Int get() = favorites.migrated + history.migrated + editedSongs.migrated + tags.migrated

  /** Every legacy record was read and has its song in the current database. */
  val isComplete: Boolean
    get() = skipped == 0 && favorites.isComplete && history.isComplete && editedSongs.isComplete && tags.isComplete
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
  /** For [Result.WAITING_FOR_KEY]: false when this version of the app has reported the wait already. */
  val isNewWait: Boolean = true,
) {
  enum class Result(val id: String) {
    /** Every record has its song here; the file was moved to quarantine. */
    COMPLETE("complete"),

    /**
     * Some records have no song here: they wait for their books in the pending restore. Or some could not be read, see
     * [MigrationReport.skipped]. The file was moved to quarantine either way. The id is older than that way of waiting.
     */
    PARTIAL_RETRY("partial_retry"),

    /** The run threw; the file stays where it is and the migration will be retried. */
    FAILED_RETRY("failed_retry"),

    /** The run kept failing, or never ended, within [LEGACY_MAX_ATTEMPTS]; quarantined anyway. */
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
 *
 * Databases that are in quarantine unread come first, see [recheckQuarantinedDatabases].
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
  val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  val appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

  suspend fun migrate(dbFile: File, handedOver: HandedOverKinds, itsPassphrase: ByteArray, olderOne: () -> LegacyPassphrase): MigrationReport {
    val prevDb = checkNotNull(openReadOnlyDatabase(dbFile, itsPassphrase, olderOne)) { "cannot open previous database $dbFile" }
    return prevDb.use { it.migrateDataTo(currentDatabase, transactions, telemetry, handedOver, accept).getOrThrow() }
  }

  // Before the files in their places: an encrypted database is newer than any other one.
  val returned = recheckQuarantinedDatabases(
    databases = checkNotNull(files.first().parentFile),
    prefs = prefs,
    appVersion = appVersion,
    passphrase = passphrase,
    legacyPassphrase = legacyPassphrase,
    opens = { file, itsPassphrase -> openReadOnlyDatabase(file, itsPassphrase)?.use { true } == true },
    migrate = { file, itsPassphrase, handedOver -> migrate(file, handedOver, itsPassphrase) { LegacyPassphrase.None } },
  )
  val migrated = migrateLegacyFiles(files, prefs) { dbFile, handedOver -> migrate(dbFile, handedOver, passphrase, legacyPassphrase) }
  return (returned + migrated).reportingWaitOncePerVersion(prefs, appVersion)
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
  val attempts = prefs.getInt(attemptsKey(dbName), 0)
  if (attempts >= LEGACY_MAX_ATTEMPTS) return giveUpWithoutRunning(dbFile, prefs, attempts)
  val attempt = attempts + 1
  prefs.edit().putInt(attemptsKey(dbName), attempt).commit()
  // Counted before the run, so that a crash counts.
  fun uncount() {
    prefs.edit().putInt(attemptsKey(dbName), attempts).commit()
  }

  val report: Result<MigrationReport> = undoingIfCancelled(::uncount) {
    catchingFailure { migrate(HandedOverKinds(prefs, dbName)) }
  }.onFailure { e ->
    Timber.e(e, "error migrating data from previous database $dbName: ${e.message}")
  }

  val waitsForKey = report.exceptionOrNull() as? LegacyPassphraseUnavailableException
  // Nothing is wrong with the file: giving up on it would lose what the next launch can read.
  val isAttempt = waitsForKey == null && report.exceptionOrNull()?.saysNothingOfTheFile() != true
  if (!isAttempt) uncount()

  val result = resultOf(report, isLastAttempt = isAttempt && attempt >= LEGACY_MAX_ATTEMPTS)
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

private fun resultOf(report: Result<MigrationReport>, isLastAttempt: Boolean): LegacyMigrationOutcome.Result = when {
  report.exceptionOrNull() is LegacyPassphraseUnavailableException -> LegacyMigrationOutcome.Result.WAITING_FOR_KEY
  report.isFailure && isLastAttempt -> LegacyMigrationOutcome.Result.FAILED_GAVE_UP
  report.isFailure -> LegacyMigrationOutcome.Result.FAILED_RETRY
  report.getOrNull()?.isComplete == true -> LegacyMigrationOutcome.Result.COMPLETE
  else -> LegacyMigrationOutcome.Result.PARTIAL_RETRY
}

/** The earlier runs never ended, e.g. the file takes the process down: one more would do the same, at every launch. */
private fun giveUpWithoutRunning(dbFile: File, prefs: SharedPreferences, attempts: Int): LegacyMigrationOutcome {
  Timber.w("previous database ${dbFile.name}: $attempts runs, none has ended; move to quarantine...")
  retire(dbFile, prefs)
  return LegacyMigrationOutcome(dbFile.name, LegacyMigrationOutcome.Result.FAILED_GAVE_UP, report = null, attempt = attempts, durationMs = 0)
}

/** Runs [block]; a cancellation, which is neither a success nor a failure, calls [undo] on its way out. */
internal inline fun <T> undoingIfCancelled(undo: () -> Unit, block: () -> T): T = try {
  block()
} catch (e: CancellationException) {
  undo()
  throw e
}

/** The records were not written down, or the disk is full: a later run may well succeed with the same file. */
internal fun Throwable.saysNothingOfTheFile(): Boolean =
  this is RecordsNotAcceptedException || generateSequence(this) { it.cause }.take(MAX_CAUSES).any { it is SQLiteFullException }

private const val MAX_CAUSES = 8

/** Nothing more is expected of [dbFile]. If it cannot be moved to quarantine, later launches try only that and do not read it again. */
private fun retire(dbFile: File, prefs: SharedPreferences) {
  val handedOver = HandedOverKinds(prefs, dbFile.name)
  val wasRead = handedOver.get().isNotEmpty()
  catchingFailure {
    // Written before the move: whatever cuts it off, a database that has been read is not taken for an unread one.
    quarantineLegacyDatabase(dbFile) { target -> if (wasRead && dbFile.name in ENCRYPTED_DATABASE_PREV_NAMES) QuarantineMark(prefs, target.name).read() }
  }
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
 * Moves [dbFile] and its SQLite side files into `<databases>/legacy-migrated/`, to a name that no file there has: what is in
 * quarantine is never replaced. Falls back to copy + delete when a rename is not possible.
 *
 * @param beforeMove is told where the database goes
 */
internal fun quarantineLegacyDatabase(dbFile: File, beforeMove: (target: File) -> Unit = {}) {
  val dir = File(dbFile.parentFile, LEGACY_QUARANTINE_DIR)
  if (!dir.exists()) check(dir.mkdirs() || dir.exists()) { "failed to create quarantine dir $dir" }
  val target = freeName(dir, dbFile.name)
  beforeMove(target)
  SQLITE_FILE_SUFFIXES.forEach { suffix ->
    val source = File(dbFile.path + suffix)
    if (!source.exists()) return@forEach
    val moved = File(target.path + suffix)
    if (!source.renameTo(moved)) {
      source.copyTo(moved)
      source.delete()
    }
    Timber.i("quarantined $source → $moved")
  }
}

private val SQLITE_FILE_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

/** `<name>`, else `<name>.2`, `<name>.3`…: free with all its side files, or a `-wal` of another database would be read as part of this one. */
private fun freeName(dir: File, name: String): File = generateSequence(1) { it + 1 }
  .map { File(dir, if (it == 1) name else "$name.$it") }
  .first { candidate -> SQLITE_FILE_SUFFIXES.none { File(candidate.path + it).exists() } }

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
  currentDatabase.reportOf(records, handedOver.skipped())
}

/** How many of [records] have their song here. An edited song is counted under each of its numbers, a tag as its songs. */
private suspend fun PwsDatabase.reportOf(records: Backup, skipped: Int): MigrationReport {
  val favorites = records.favorites.orEmpty()
  val history = records.history.orEmpty().map { it.songNumber }
  val songs = records.songs.orEmpty().map { it.number }
  val tags = records.tags.orEmpty().flatMap { it.songs }
  val present = (favorites + history + songs + tags).groupBy({ it.bookId }, { it.number }).flatMap { (bookId, numbers) ->
    // SQLite limits the number of parameters of one query.
    numbers.distinct().chunked(NUMBERS_IN_QUERY).flatMap { songNumberDao().getByBookIdAndSongNumbers(bookId, it) }
  }.mapTo(HashSet()) { SongNumber(it.bookId, it.number) }
  fun count(numbers: List<SongNumber>) = MigrationCount(found = numbers.size, migrated = numbers.count { it in present })
  return MigrationReport(favorites = count(favorites), history = count(history), editedSongs = count(songs), tags = count(tags), skipped = skipped)
}

private const val NUMBERS_IN_QUERY = 500
