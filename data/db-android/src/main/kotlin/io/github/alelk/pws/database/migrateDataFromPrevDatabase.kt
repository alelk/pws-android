package io.github.alelk.pws.database

import android.content.Context
import android.content.SharedPreferences
import io.github.alelk.pws.database.history.HistoryEntity
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.database.song_tag.SongTagEntity
import io.github.alelk.pws.database.support.HistoryItem
import io.github.alelk.pws.database.support.PwsDb1xDataProvider
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.database.support.SongChange
import io.github.alelk.pws.database.support.Tag
import io.github.alelk.pws.database.tag.TagEntity
import io.github.alelk.pws.domain.core.SongNumber
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.io.File

internal val DATABASE_PREV_NAMES =
  arrayOf(
    // encrypted (SQLCipher) — versioned filename used before the switch to stable `pws.db`
    "pws.3.2.3.db",
    // plain SQLite — was unencrypted before SQLCipher was introduced
    "pws.1.8.0.db",
    "pws.1.2.0.db",
    "pws.1.1.0.db",
    "pws.0.9.1.db",
    "pws.2.0.0.db",
    "pws.3.0.0.db",
    // plain SQLite, Room v11 — the RuStore fork `pws-android-rustore` 2.3.1 (same applicationId as
    // the `rustore` flavor, so an in-place update finds it next to the new `pws.db`)
    "pws.2.3.0.db",
  )

/** Sub-directory of the databases dir where fully migrated legacy files are moved instead of deleted. */
internal const val LEGACY_QUARANTINE_DIR = "legacy-migrated"

/**
 * After this many startup attempts that could not match every legacy record, the source file is
 * quarantined anyway — otherwise a record that can never match (e.g. a book no longer in the
 * catalog) would make the migration re-run on every launch forever.
 */
internal const val LEGACY_MAX_ATTEMPTS = 5

private const val PREFS_NAME = "pws_legacy_migration"
private fun attemptsKey(dbName: String) = "attempts:$dbName"

/** How many records of one kind the legacy database had, and how many landed in the current one. */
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

  /** Every legacy record was matched in the current database. */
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
    /** Everything matched; the file was moved to quarantine. */
    COMPLETE("complete"),

    /** Some records did not match; the file stays in place and the migration will be retried. */
    PARTIAL_RETRY("partial_retry"),

    /** Some records never matched within [LEGACY_MAX_ATTEMPTS]; quarantined anyway. */
    PARTIAL_GAVE_UP("partial_gave_up"),

    /** The run threw; the file stays in place and the migration will be retried. */
    FAILED_RETRY("failed_retry"),

    /** The run kept failing within [LEGACY_MAX_ATTEMPTS]; quarantined anyway. */
    FAILED_GAVE_UP("failed_gave_up"),

    /** The passphrase of the file is there and cannot be read now; the file stays in place, no attempt is counted. */
    WAITING_FOR_KEY("waiting_for_key"),
  }
}

/** True when at least one legacy database file is still waiting to be migrated. */
internal fun hasPendingLegacyDatabase(context: Context): Boolean = DATABASE_PREV_NAMES.any { context.getDatabasePath(it)?.isFile == true }

/**
 * Migrates user data from every legacy database file found next to the current one.
 *
 * A source file is never deleted. When all of its records have been matched it is moved to
 * `databases/legacy-migrated/` (quarantine), so the data stays recoverable and the file is no longer
 * picked up by [DATABASE_PREV_NAMES]. When some records could not be matched (their book is not
 * installed yet) the file stays in place and the migration re-runs on the next launch and after the
 * next book install; [countAttempt] runs (app start) are capped by [LEGACY_MAX_ATTEMPTS].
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
  countAttempt: Boolean = true,
  legacyPassphrase: () -> LegacyPassphrase = { LegacyPassphrase.None },
): List<LegacyMigrationOutcome> {
  val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return DATABASE_PREV_NAMES.mapNotNull { dbName ->
    val dbFile = context.getDatabasePath(dbName)
    if (dbFile == null || !dbFile.isFile) {
      Timber.d("no previous database $dbFile found")
      return@mapNotNull null
    }
    migrateLegacyFile(dbFile, prefs, countAttempt) {
      val prevDb = checkNotNull(openReadOnlyDatabase(dbFile, passphrase, legacyPassphrase)) { "cannot open previous database $dbFile" }
      prevDb.use { it.migrateDataTo(currentDatabase, transactions, telemetry).getOrThrow() }
    }
  }
}

/** One run of [migrate] over [dbFile]: counts the attempt in [prefs] and decides whether the file stays or goes to quarantine. */
internal suspend fun migrateLegacyFile(
  dbFile: File,
  prefs: SharedPreferences,
  countAttempt: Boolean,
  migrate: suspend () -> MigrationReport,
): LegacyMigrationOutcome {
  val dbName = dbFile.name
  val startedAt = System.currentTimeMillis()
  val attempt = if (countAttempt) prefs.getInt(attemptsKey(dbName), 0) + 1 else 0
  if (countAttempt) prefs.edit().putInt(attemptsKey(dbName), attempt).commit()

  val report: Result<MigrationReport> = catchingFailure { migrate() }.onFailure { e ->
    Timber.e(e, "error migrating data from previous database $dbName: ${e.message}")
  }

  val waitsForKey = report.exceptionOrNull() as? LegacyPassphraseUnavailableException
  // Counted before the run, so that a crash counts; this one has not tried anything.
  if (waitsForKey != null && countAttempt) prefs.edit().putInt(attemptsKey(dbName), attempt - 1).commit()

  val exhausted = attempt >= LEGACY_MAX_ATTEMPTS
  val result = when {
    waitsForKey != null -> LegacyMigrationOutcome.Result.WAITING_FOR_KEY
    report.getOrNull()?.isComplete == true -> LegacyMigrationOutcome.Result.COMPLETE
    report.isSuccess -> if (exhausted) LegacyMigrationOutcome.Result.PARTIAL_GAVE_UP else LegacyMigrationOutcome.Result.PARTIAL_RETRY
    else -> if (exhausted) LegacyMigrationOutcome.Result.FAILED_GAVE_UP else LegacyMigrationOutcome.Result.FAILED_RETRY
  }
  when (result) {
    LegacyMigrationOutcome.Result.PARTIAL_RETRY, LegacyMigrationOutcome.Result.FAILED_RETRY, LegacyMigrationOutcome.Result.WAITING_FOR_KEY ->
      Timber.w("previous database $dbName kept for retry ($result, attempt $attempt): ${report.getOrNull()}")

    else -> {
      Timber.i("previous database $dbName migrated ($result): ${report.getOrNull()}, move to quarantine...")
      // A failed move leaves the file in place: the (idempotent) migration simply runs again.
      catchingFailure { quarantineLegacyDatabase(dbFile) }
        .onSuccess { prefs.edit().remove(attemptsKey(dbName)).commit() }
        .onFailure { e -> Timber.e(e, "failed to quarantine previous database $dbName: ${e.message}") }
    }
  }
  return LegacyMigrationOutcome(
    sourceName = dbName,
    result = result,
    report = report.getOrNull(),
    attempt = if (waitsForKey == null) attempt else 0,
    durationMs = System.currentTimeMillis() - startedAt,
    cause = waitsForKey,
  )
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

internal suspend fun MigrationDbSource.migrateDataTo(
  currentDatabase: PwsDatabase,
  transactions: TransactionRunner,
  telemetry: Telemetry,
): Result<MigrationReport> = catchingFailure {
  Timber.i("found previous database $path ($version), migrate user data to...")
  val dataProviders = listOf(PwsDb1xDataProvider(this), PwsDb2xDataProvider(this))
  val dataProvider = dataProviders.find { this.version in it.dbVersions }
  checkNotNull(dataProvider) { "no data provider found for database version $version" }

  // Phase 1: install books from old DB if the target DB has no books yet.
  // This ensures (bookId, songNumber) lookups in Phase 2 can succeed even when
  // onboarding has not yet run (e.g. after a silent APK update on a device that
  // had one of the legacy named databases). The app shell runs this migration strictly before
  // seeding built-in books, so on an upgrade the target is still empty here.
  if (currentDatabase.bookDao().count() == 0) {
    installLegacyBooks(File(path).name, dataProvider, RoomLegacyBooksTarget(currentDatabase), transactions, telemetry)
  }

  // Phase 2: migrate user data (favorites, history, edited songs, tags). Every step is
  // idempotent, so a retry after a partial run (see migrateDataFromPrevDatabase) only adds what
  // could not be matched before.
  val favorites = dataProvider.getFavorites()
  val history = dataProvider.getHistory()
  val editedSongs = dataProvider.getEditedSongs()
  val tags = dataProvider.getTags()

  Timber.i("upsert user data from $path...")
  val favoritesCount = favorites.getOrNull()?.distinct()?.let { currentDatabase.migrateFavorites(it) }
  val historyCount = history.getOrNull()?.distinct()?.let { currentDatabase.migrateHistory(it) }
  val editedSongsCount = editedSongs.getOrNull()?.distinctBy { it.number }?.let { currentDatabase.migrateEditedSongs(it) }
  val tagsCount = tags.getOrNull()?.let { currentDatabase.migrateTags(it) }

  // A kind that could not be read fails the whole run (after the other kinds were migrated), so
  // the source file is kept and the migration retried.
  favorites.getOrThrow()
  history.getOrThrow()
  editedSongs.getOrThrow()
  tags.getOrThrow()
  MigrationReport(
    favorites = checkNotNull(favoritesCount),
    history = checkNotNull(historyCount),
    editedSongs = checkNotNull(editedSongsCount),
    tags = checkNotNull(tagsCount),
  )
}

private suspend fun PwsDatabase.songNumberEntities(songNumbers: List<SongNumber>) = songNumbers
  .groupBy { it.bookId }
  .mapValues { (_, values) -> values.map { it.number }.distinct() }
  .flatMap { (bookId, sn) -> songNumberDao().getByBookIdAndSongNumbers(bookId, sn) }

private suspend fun PwsDatabase.migrateFavorites(songNumbers: List<SongNumber>): MigrationCount {
  val songNumberIds = songNumberEntities(songNumbers).map { it.id }
  val countUpserted = songNumberIds.map { id ->
    catchingFailure {
      favoriteDao().addToFavorites(id)
    }.onFailure { e -> Timber.e("error upserting song $id to favorite: ${e.message}") }
  }.count { it.isSuccess }
  Timber.i("$countUpserted of ${songNumbers.size} favorites upserted")
  return MigrationCount(found = songNumbers.size, migrated = countUpserted)
}

/** Rows already present (same song, same access time) are kept as they are. */
private suspend fun PwsDatabase.migrateHistory(historyItems: List<HistoryItem>): MigrationCount {
  val existing = historyDao().getAllFlow().first()
    .mapTo(HashSet()) { Triple(it.bookId, it.songId, it.accessTimestamp) }
  val results = historyItems.map { item ->
    val songNumberId =
      songNumberDao().getByBookIdAndSongNumber(item.songNumber.bookId, item.songNumber.number)?.id
        ?: return@map false
    if (Triple(songNumberId.bookId, songNumberId.songId, item.timestamp) in existing) return@map true
    catchingFailure {
      historyDao().insert(HistoryEntity(songNumberId, accessTimestamp = item.timestamp))
    }.onFailure { e -> Timber.e("error upserting history item $item to history: ${e.message}") }
      .isSuccess
  }
  Timber.i("${results.count { it }} of ${historyItems.size} history records present")
  return MigrationCount(found = historyItems.size, migrated = results.count { it })
}

/** Counted per legacy (book, number) entry - one edited song is listed once per book it is in. */
private suspend fun PwsDatabase.migrateEditedSongs(songs: List<SongChange>): MigrationCount {
  val songIdBySongNumber =
    songNumberEntities(songs.map { it.number }).associate { SongNumber(it.bookId, it.number) to it.songId }
  val songChangeBySongId =
    songs.mapNotNull { change ->
      val songId = songIdBySongNumber[change.number]
      songId?.let { it to change }
    }.toMap()
  val updatedSongIds = songChangeBySongId.filter { (songId, change) ->
    catchingFailure {
      val song = checkNotNull(songDao().getById(songId)) { "song $songId not found" }
      songDao()
        .update(song.copy(lyric = change.lyric, bibleRef = change.bibleRef, tonalities = change.tonalities, edited = true))
    }.onFailure { e -> Timber.e("error updating song #$songId (${change.number}): ${e.message}") }
      .isSuccess
  }.keys
  Timber.i("${updatedSongIds.size} songs has been updated")
  return MigrationCount(found = songs.size, migrated = songs.count { songIdBySongNumber[it.number] in updatedSongIds })
}

/** Counted as tag↔song links. */
private suspend fun PwsDatabase.migrateTags(allTags: List<Tag>): MigrationCount {
  val songNumbersByTagId = allTags.associate { t -> t.id to t.songNumbers.flatMap { (bookId, numbers) -> numbers.map { SongNumber(bookId, it) } } }
  val allSongNumbers = songNumbersByTagId.values.flatten().distinct()
  val songIdBySongNumber = songNumberEntities(allSongNumbers).associate { SongNumber(it.bookId, it.number) to it.songId }
  val predefinedTags = allTags.filter { it.predefined }
  val customTags = allTags - predefinedTags.toSet()
  val found = songNumbersByTagId.values.sumOf { it.size }
  var migrated = 0
  val customSongIdsByTagId =
    customTags.mapNotNull { tag -> upsertCustomTag(tag)?.let { it to (songNumbersByTagId[tag.id] ?: emptyList()) } }
  val predefinedSongIdsByTagId =
    predefinedTags.mapNotNull { tag -> upsertPredefinedTag(tag)?.let { it to (songNumbersByTagId[tag.id] ?: emptyList()) } }
  (customSongIdsByTagId + predefinedSongIdsByTagId).forEach { (tagId, songNumbers) ->
    val matched = songNumbers.filter { it in songIdBySongNumber }
    val tagEntities = matched.mapNotNull { songIdBySongNumber[it] }.distinct().map { SongTagEntity(it, tagId) }
    catchingFailure {
      songTagDao().insertIfMissing(tagEntities)
    }.onSuccess { migrated += matched.size }
      .onFailure { e -> Timber.e("error inserting ${tagEntities.size} tag entities for tag $tagId: ${e.message}") }
  }
  Timber.i("$migrated of $found tag links upserted")
  return MigrationCount(found = found, migrated = migrated)
}

/** The id of the user's tag of the same name, which takes the colour of [tag], or of a new one; null when it cannot be written. */
private suspend fun PwsDatabase.upsertCustomTag(tag: Tag): TagId? = catchingFailure {
  val existingTag = tagDao().getAllByName(tag.name).firstOrNull()
  if (existingTag != null) {
    Timber.d("existing custom tag '${tag.name}' (${existingTag.id}) found, update tag color")
    tagDao().update(existingTag.copy(color = tag.color))
    existingTag.id
  } else {
    val tagId = tagDao().getNextCustomTagId()
    tagDao().insert(TagEntity(id = tagId, name = tag.name, color = tag.color, priority = 1000, predefined = false))
    Timber.d("new custom tag '${tag.name}' created: $tagId")
    tagId
  }
}.onFailure { e -> Timber.e("error upserting  custom tag ${tag.name}: ${e.message}") }
  .getOrNull()

/**
 * Predefined tags normally arrive with book bundles; one the new database does not have yet is created from the legacy row, so
 * the user's links to it are not lost to the foreign key. Null when it cannot be written.
 */
private suspend fun PwsDatabase.upsertPredefinedTag(tag: Tag): TagId? = catchingFailure {
  tagDao().getById(tag.id)?.id
    ?: tagDao().getAllByName(tag.name).firstOrNull()?.id
    ?: tag.id.also {
      tagDao().insert(TagEntity(id = tag.id, name = tag.name, color = tag.color, priority = 0, predefined = true))
      Timber.d("predefined tag '${tag.name}' (${tag.id}) created from the previous database")
    }
}.onFailure { e -> Timber.e("error upserting predefined tag ${tag.name}: ${e.message}") }
  .getOrNull()
