package io.github.alelk.pws.database

import android.content.SharedPreferences
import io.github.alelk.pws.database.security.LegacyPassphrase
import timber.log.Timber
import java.io.File

/** Databases of older versions that are encrypted, the newest first. */
internal val ENCRYPTED_DATABASE_PREV_NAMES = listOf("pws.3.2.3.db", "pws.3.3.0.db")

/** The name of one of them in quarantine: the name itself, or with the number of a later copy. */
private val ENCRYPTED_IN_QUARANTINE = Regex("(${ENCRYPTED_DATABASE_PREV_NAMES.joinToString("|") { Regex.escape(it) }})(\\.\\d+)?")

private const val READ = "read"

/**
 * What `pws_legacy_migration` remembers about the database [quarantinedName] in quarantine: that it has been read and is never looked at
 * again, or else the version of the app that has looked at it.
 */
internal class QuarantineMark(private val prefs: SharedPreferences, quarantinedName: String) {
  private val key = "quarantine:$quarantinedName"

  fun isDue(appVersion: String): Boolean = prefs.getString(key, null).let { it != READ && it != appVersion }

  fun lookedAtBy(appVersion: String) {
    prefs.edit().putString(key, appVersion).commit()
  }

  fun read() {
    prefs.edit().putString(key, READ).commit()
  }

  fun forget() {
    prefs.edit().remove(key).commit()
  }
}

/**
 * Versions 3.3.0 – 3.8.1 made a new passphrase when the one of older versions was not read at their first launch, tried the database of
 * 3.2.x with the new one five times and put it in quarantine unread. Such a file does not open with [passphrase], the present one, and
 * opens with [legacyPassphrase]: it is migrated now. It stays where it is.
 *
 * Only that pair of answers brings anything back. A file that opens with [passphrase] has been readable all along, and is not looked at
 * again; nor is one that has been read before it went to quarantine. A database that was set aside ("start afresh") has given this phone
 * another passphrase, so that the answers tell nothing any more: then no file is looked at.
 *
 * Each file is looked at once per [appVersion], marked before anything is done with it: what takes the process down does so once. The
 * mark is taken back when there is no answer yet: the passphrase cannot be read now, the records are not written down, the disk is full.
 *
 * @param opens does the database open with this passphrase
 * @param migrate the migration of one database, which gives its records as that of any other one does
 */
internal suspend fun recheckQuarantinedDatabases(
  databases: File,
  prefs: SharedPreferences,
  appVersion: String,
  passphrase: ByteArray,
  legacyPassphrase: () -> LegacyPassphrase,
  opens: (File, ByteArray) -> Boolean,
  migrate: suspend (File, ByteArray, HandedOverKinds) -> MigrationReport,
): List<LegacyMigrationOutcome> {
  if (hasSetAsideDatabase(databases)) return emptyList()
  return quarantinedEncryptedDatabases(File(databases, LEGACY_QUARANTINE_DIR)).mapNotNull { file ->
    val mark = QuarantineMark(prefs, file.name)
    if (!mark.isDue(appVersion)) return@mapNotNull null
    mark.lookedAtBy(appVersion)
    if (opens(file, passphrase)) {
      mark.read()
      return@mapNotNull null
    }
    val name = "$LEGACY_QUARANTINE_DIR/${file.name}"
    when (val older = legacyPassphrase()) {
      LegacyPassphrase.None -> null

      is LegacyPassphrase.Unreadable -> {
        mark.forget()
        LegacyMigrationOutcome(name, LegacyMigrationOutcome.Result.WAITING_FOR_KEY, report = null, attempt = 0, durationMs = 0, cause = older.cause)
      }

      // the passphrase that has just not opened it is not another key, whatever was wrong
      is LegacyPassphrase.Readable -> if (older.passphrase.contentEquals(passphrase) || !opens(file, older.passphrase)) {
        null
      } else {
        bringBack(name, mark) { migrate(file, older.passphrase, HandedOverKinds(prefs, name)) }
      }
    }
  }
}

/** One database of the quarantine that has turned out unread. */
private suspend fun bringBack(name: String, mark: QuarantineMark, migrate: suspend () -> MigrationReport): LegacyMigrationOutcome {
  val startedAt = System.currentTimeMillis()
  val report = undoingIfCancelled(mark::forget) { catchingFailure { migrate() } }
  val error = report.exceptionOrNull()
  val isAttempt = error?.saysNothingOfTheFile() != true
  when {
    !isAttempt -> mark.forget()
    error == null -> mark.read()
  }
  if (error != null) Timber.e(error, "error migrating data from previous database $name: ${error.message}")
  return LegacyMigrationOutcome(
    sourceName = name,
    result = when {
      error != null -> LegacyMigrationOutcome.Result.FAILED_RETRY
      report.getOrNull()?.isComplete == true -> LegacyMigrationOutcome.Result.COMPLETE
      else -> LegacyMigrationOutcome.Result.PARTIAL_RETRY
    },
    report = report.getOrNull(),
    attempt = if (isAttempt) 1 else 0,
    durationMs = System.currentTimeMillis() - startedAt,
  )
}

/** By name, the newest version first; of two copies of one name, the later one first. */
private fun quarantinedEncryptedDatabases(quarantine: File): List<File> = quarantine.listFiles().orEmpty()
  .filter { it.isFile && ENCRYPTED_IN_QUARANTINE.matches(it.name) }
  .sortedWith(
    compareBy<File> { file -> ENCRYPTED_DATABASE_PREV_NAMES.indexOfFirst { file.name.startsWith(it) } }
      .thenByDescending { it.name.substringAfter(".db.", "").toIntOrNull() ?: 1 },
  )

/** A file may wait for its passphrase forever: that it waits is an error to report once per version of the app. */
internal fun List<LegacyMigrationOutcome>.reportingWaitOncePerVersion(prefs: SharedPreferences, appVersion: String): List<LegacyMigrationOutcome> =
  map { outcome ->
    if (outcome.result != LegacyMigrationOutcome.Result.WAITING_FOR_KEY) return@map outcome
    val key = "waiting-reported:${outcome.sourceName}"
    val isNewWait = prefs.getString(key, null) != appVersion
    if (isNewWait) prefs.edit().putString(key, appVersion).commit()
    outcome.copy(isNewWait = isNewWait)
  }
