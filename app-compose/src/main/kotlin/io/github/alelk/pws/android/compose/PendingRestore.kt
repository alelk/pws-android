package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.domain.telemetry.TelemetryResult
import io.github.alelk.pws.portable.BackupReading
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.RestorePolicy
import io.github.alelk.pws.portable.backup.RestoreReport
import io.github.alelk.pws.portable.backup.mergedWith
import io.github.alelk.pws.portable.backup.split
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The user's data that has not been applied yet, because its books are not installed: the copy from the old phone (plan
 * 2026-12-23, step 17), what a manual import has brought for missing books (step 19.5), the records of a database of an older version
 * (step 21.3). Only a folder and lambdas — no Android, so its locks (`PendingRestoreTest`, `PendingRestoreSafetyTest`,
 * `PendingRestoreImportTest`, `LegacyRecordsAtFirstLaunchTest`) run on a plain JVM.
 *
 * Every record is applied **once**, when its book is installed; after that the phone is right and the copy is not.
 * No copy is ever deleted or overwritten while it is the only one. Files (all in the app's `filesDir`):
 *
 * - `pending_user_restore.yaml` — what is **not applied yet**; each pass replaces it with the rest;
 * - `….original.yaml` — the last copy as it came. Its presence says that the pending file is ours; without it the file
 *   is one of 3.4.0-3.8.1, which kept the whole copy even after applying it;
 * - `….original-next.yaml` — an `original` to be: exists only inside [prepare], or after it was cut off;
 * - `….rest-next.yaml` — the rest to be: exists only inside [apply] and [import], or after they were cut off. It never proves
 *   that the restore was committed, so the next launch deletes it and starts from the pending file, which is still whole;
 * - `….unreadable-<N>.yaml` — could not be parsed by the version with `versionCode` N; a later version tries again;
 * - `….superseded-<K>.yaml` — a newer copy came instead of it, or it had records that could not be read. The app never
 *   reads it.
 *
 * **At the same time.** Everything here runs one at a time in the process ([LOCK]) - [exportWithPending] too, so an export never
 * sees a record both gone from the file and not yet in the database. Whatever [exportOwn], [restore] and [installedBooks]
 * call must therefore not come back here: that is an error, not a second turn. These functions read and parse files: not for the main thread.
 *
 * Errors do not get out of [accept], [prepare] and [apply] (only a cancellation does): they go to [telemetry]. They do get out
 * of [add] and [import], whose callers still have the data.
 *
 * @param dir the app's `filesDir`
 * @param installedBooks the books installed right now
 * @param exportOwn what is in the **database** of this phone, without the pending file: it is asked whether 3.8.1 has applied the file
 * @param restore writes a backup into the user's data; **any** exception but a cancellation means "refused, nothing
 * written"
 * @param isDatabaseOpen may [installedBooks] and [exportOwn] be asked; only [add] is called when they may not
 * @param write puts bytes into a file, replacing it; must be atomic
 */
@Suppress("LongParameterList") // the seam of step 17 as planned: a folder, a version and four lambdas
internal class PendingRestore(
  dir: File,
  private val versionCode: Int,
  private val installedBooks: suspend () -> Set<BookId>,
  private val exportOwn: suspend () -> Backup,
  private val restore: suspend (Backup, RestorePolicy) -> RestoreReport,
  private val telemetry: Telemetry,
  private val isDatabaseOpen: () -> Boolean = { true },
  private val read: (String) -> BackupReading = BackupService()::read,
  write: (File, ByteArray) -> Unit = ::writeDurably,
) {
  private val files = PendingRestoreFiles(dir, write)
  private val events = BackupRestoreEvents(telemetry)

  /**
   * A copy has arrived from the old phone (`BackupAgent.onRestore`). It takes the place of every earlier one; those
   * stay on the disk as `superseded`. The new copy goes in first, then the earlier ones go: a kill in between loses
   * neither, and [prepare] finishes the job.
   */
  fun accept(bytes: ByteArray) = runBlocking {
    exclusively("accept") {
      with(files) {
        keepAside(pending, unlessIt = bytes)
        write(pending, bytes)
        supersedeUnreadable()
        keepAside(original, unlessIt = bytes)
        write(original, bytes)
        if (nextOriginal.exists()) supersede(nextOriginal)
      }
    }
  }

  /** At startup, before anything installs books or restores data: makes sure that the pending file is ours. */
  suspend fun prepare() = exclusively("prepare") { makeOurs() }

  /** At startup and after every book install: restores what belongs to the installed books and is not applied yet. */
  suspend fun apply() = exclusively("apply") {
    // Without `original` nobody knows whether 3.8.1 has already applied this file: prepare() has failed, wait for it.
    if (files.pending.exists() && files.original.exists()) {
      catchingFailure {
        // Asked before the restore: a book that gets installed during it has not got its records.
        val installed = installedBooks()
        if (installed.isNotEmpty()) applyTo(installed)
      }
        .onFailure { events.stopped(RestoreSource.Cloud, TelemetryResult.FAILED) }
        .getOrThrow()
    }
  }

  /**
   * Leaves [data] to be applied by [apply], next to what is waiting already. Where the two disagree, [newWins] says who is right.
   * Throws if it could not be written; then the pending file is as it was. What is written is read back: after this the caller may part
   * with the place where [data] came from.
   *
   * Works without the database too, and never opens it: then no book counts as installed, and a file of 3.8.1 as not applied. It may
   * be applied for the second time, nothing of it is lost.
   */
  suspend fun add(data: Backup, newWins: Boolean) = oneAtATime {
    if (data.recordCount() > 0) {
      makeOurs(if (isDatabaseOpen()) installedBooks else ({ emptySet() }))
      val all = withWaiting(data, newWins)
      if (!files.original.exists()) files.write(files.original, data.toBytes())
      val bytes = all.toBytes()
      files.write(files.pending, bytes)
      if (!files.pending.readBytes().contentEquals(bytes)) throw IOException("${files.pending.name} is read back as another one")
    }
  }

  /**
   * The file the user has picked: what belongs to the installed books is restored now and overwrites what the phone has, the rest
   * waits. All or nothing: after an exception the user's data and the pending file are as they were (except for a rename that fails
   * after the commit: then the first half is in, and the same file can be imported again).
   *
   * The leftovers of 3.8.1 are settled first: afterwards the imported records would pass for a trace of that file (DS6).
   */
  suspend fun import(text: String): ImportedBackup = oneAtATime {
    val reading = catchingFailure { read.parse(text) }
      .onFailure { events.stopped(RestoreSource.File, TelemetryResult.UNREADABLE) }
      .getOrThrow()
    importReading(reading)
  }

  private suspend fun importReading(reading: BackupReading): ImportedBackup {
    var stopped = TelemetryResult.FAILED
    var isOriginalNew = false
    return catchingFailure {
      makeOurs()
      val (part, rest) = reading.backup.split(installedBooks())
      if (rest != null) {
        // Both take their space on the disk before the restore, see applyTo.
        files.write(files.nextRest, withWaiting(rest, newWins = true).toBytes())
        isOriginalNew = !files.original.exists()
        if (isOriginalNew) files.write(files.original, reading.backup.toBytes())
      }
      stopped = TelemetryResult.REFUSED
      val report = part?.let { restore(it, RestorePolicy.Overwrite) } ?: RestoreReport()
      stopped = TelemetryResult.FAILED
      if (rest != null) rename(files.nextRest, files.pending)
      events.restored(RestoreSource.File, reading.unread, part, report, rest)
      ImportedBackup(unread = reading.unread, isWaiting = rest != null)
    }.onFailure {
      // Written a moment ago from the file that the user still has.
      files.nextRest.delete()
      if (isOriginalNew) files.original.delete()
      events.stopped(RestoreSource.File, stopped)
    }.getOrThrow()
  }

  /**
   * Everything the user has: [exportOwn], the database alone, and what waits for its books; where they disagree, the database is right
   * (DS9). A pending file that cannot be read costs only itself: the error is recorded, the copy is the database. [onIncomplete] is
   * called when something of the pending file is not in the result, for whatever reason.
   */
  suspend fun exportWithPending(onIncomplete: () -> Unit = {}, exportOwn: suspend () -> Backup): Backup = oneAtATime {
    val own = exportOwn()
    catchingFailure { notApplied(onIncomplete)?.let { own.mergedWith(it) } ?: own }
      .onFailure {
        onIncomplete()
        telemetry.recordError(it, "backup_export_without_pending")
      }
      .getOrDefault(own)
  }

  /**
   * What is in the pending file and not on the phone. In two states the records of the installed books may have been applied, and
   * the user may have removed some of them since, so only the others are taken: a file of 3.8.1 that [prepare] has not seen yet, and
   * a pass that was cut off (the staged rest is there). The file itself is left alone, the next launch settles it. A pass cut off
   * with no rest to stage cannot be told from one that has not begun; the next launch brings its records back to the phone anyway.
   */
  private suspend fun notApplied(onLeftOut: () -> Unit): Backup? {
    if (!files.pending.exists()) return null
    val reading = read.parse(files.pending.readText())
    val isSettled = files.original.exists() && !files.nextRest.exists()
    val split = if (isSettled) null else reading.backup.split(installedBooks())
    if (reading.unread > 0 || split?.part != null) onLeftOut()
    return if (split == null) reading.backup else split.rest
  }

  /** After this a pending file, if there is one, is ours: with `original` next to it, and only what is not applied yet. */
  private suspend fun makeOurs(installedBooks: suspend () -> Set<BookId> = this.installedBooks) {
    files.nextRest.delete() // if it cannot be deleted, the next pass overwrites it
    if (!files.pending.exists()) files.bringBackUnreadable(versionCode)
    // A file that is there next to an unreadable one came after it: the older copy must not come back over it.
    if (files.pending.exists()) files.supersedeUnreadable()
    if (!files.original.exists()) adoptFileOf381(installedBooks)
  }

  private suspend fun applyTo(installed: Set<BookId>) {
    val bytes = files.pending.readBytes()
    val reading = readOrPutAside(bytes) ?: return
    val (part, rest) = reading.backup.split(installed)
    if (part == null) return
    if (reading.unread > 0) files.keepWholePending(bytes)
    // Takes its space on the disk before the restore: no space - no restore, instead of a restore at every launch.
    if (rest != null) files.write(files.nextRest, rest.toBytes())
    // The pending file changes only after the commit: a process killed in between repeats the part and loses nothing.
    // A power cut may lose the part: SQLite (WAL, synchronous=NORMAL) may drop the last commit when the rest is already
    // on the disk. Then the part is only in `original`.
    catchingFailure { restore(part, RestorePolicy.KeepExisting) }
      .onFailure {
        val section = if (it is BackupRestoreRefused) mapOf(TelemetryAttr.STAGE to it.section) else emptyMap()
        telemetry.recordError(it, "pending_restore_refused", section)
        events.stopped(RestoreSource.Cloud, TelemetryResult.REFUSED)
        files.nextRest.delete()
      }
      .onSuccess { report ->
        if (rest == null) files.deletePending() else rename(files.nextRest, files.pending)
        events.restored(RestoreSource.Cloud, reading.unread, part, report, rest)
      }
  }

  /**
   * A file without `original` next to it was left by 3.4.0-3.8.1. They kept the whole copy until all its books were
   * installed and applied it at every start, so: a trace of its records on the phone means that the part of the
   * installed books has been applied; no trace means that every attempt was refused. A part that can leave no trace
   * (only book preferences and settings) counts as applied: coming again, it would undo newer choices of the user.
   * A file with a record that cannot be read was not applied, whatever is on the phone: they read it whole or not at all.
   *
   * `original` is written last — it is what stops this check from being repeated. To have the copy whole on the disk
   * while `pending` is already the rest, it is staged as `original-next` first.
   */
  private suspend fun adoptFileOf381(installedBooks: suspend () -> Set<BookId>) {
    if (files.isAdoptionCutOff()) return move(files.nextOriginal, files.original)
    if (!files.pending.exists()) return
    val bytes = files.pending.readBytes()
    val reading = readOrPutAside(bytes) ?: return
    val installed = installedBooks()
    val (part, rest) = reading.backup.split(installed)
    val tried = part.takeIf { installed.isNotEmpty() && reading.unread == 0 }
    val isApplied = tried != null && (!tried.canLeaveTrace() || exportOwn().hasTraceOf(tried))
    files.write(files.nextOriginal, bytes)
    if (isApplied) {
      if (rest != null) files.write(files.pending, rest.toBytes()) else files.deletePending()
    }
    move(files.nextOriginal, files.original)
  }

  /** [data] and what waits already. What could not be read of the latter stays in a file of its own, and is counted here. */
  private fun withWaiting(data: Backup, newWins: Boolean): Backup {
    if (!files.pending.exists()) return data
    val bytes = files.pending.readBytes()
    val waiting = readOrPutAside(bytes) ?: return data
    if (waiting.unread > 0) {
      files.keepWholePending(bytes)
      events.restored(RestoreSource.Cloud, waiting.unread, part = null, RestoreReport(), rest = waiting.backup)
    }
    return if (newWins) data.mergedWith(waiting.backup) else waiting.backup.mergedWith(data)
  }

  /** A disk that does not answer is not a bad copy: the bytes are read by the caller, outside of this check. */
  private fun readOrPutAside(bytes: ByteArray): BackupReading? = catchingFailure { read.parse(bytes.toString(Charsets.UTF_8)) }
    .onFailure {
      telemetry.recordError(it, "pending_restore_unreadable")
      events.stopped(RestoreSource.Cloud, TelemetryResult.UNREADABLE)
      files.putAsideUnreadable(versionCode)
    }
    .getOrNull()

  private suspend fun exclusively(stage: String, block: suspend () -> Unit) = oneAtATime {
    catchingFailure { block() }
      .onFailure { telemetry.recordError(it, "pending_restore_failed", mapOf(TelemetryAttr.STAGE to stage)) }
    Unit
  }

  companion object {
    /** Released name (3.4.0+): an update must find the file of the previous version. */
    const val FILE_NAME = "pending_user_restore.yaml"
  }
}

/** What a manual import has come to: [unread] records could not be read; [isWaiting] - some wait for their books. */
internal class ImportedBackup(val unread: Int, val isWaiting: Boolean)

/** One per process, not per instance: `onRestore` works on an instance of its own, with or without Koin. */
private val LOCK = Mutex()

/**
 * One operation at a time, and never half of it: `AppStartupModel` cancels a pass when the number of books changes, a rotation
 * of the screen cancels an import, and neither must happen between the database and the file. A cancellation thrown from inside
 * still gets out. A call from inside another one would wait for itself forever, and everybody after it: it is an error at once.
 */
private suspend fun <T> oneAtATime(block: suspend () -> T): T {
  check(currentCoroutineContext()[InsideLock] == null) { "called from inside another operation on the pending file" }
  return LOCK.withLock { withContext(NonCancellable + InsideLock()) { block() } }
}

/** Marks the coroutine that holds [LOCK]. */
private class InsideLock : AbstractCoroutineContextElement(InsideLock) {
  companion object Key : CoroutineContext.Key<InsideLock>
}

/** A copy with records, none of which can be read, is as bad as one that is not a backup at all. */
private fun ((String) -> BackupReading).parse(text: String): BackupReading = this(text).also {
  require(it.unread == 0 || it.backup.recordCount() > 0) { "none of the records can be read" }
}

/** How many records could not be read. */
private val BackupReading.unread: Int get() = skipped.values.sum()

/**
 * [PendingRestore] of the app. The repositories come as functions: whoever only gets a [PendingRestore], or runs it
 * without a pending copy, must not open the database.
 */
internal fun pendingRestore(
  dir: File,
  telemetry: Telemetry,
  isDatabaseOpen: () -> Boolean,
  books: () -> BookReadRepository,
  installedBooks: () -> InstalledBookObserveRepository,
  backupManager: () -> BackupManager,
) = PendingRestore(
  dir = dir,
  versionCode = BuildConfig.VERSION_CODE,
  // "No books yet" has always been asked of the catalogue; both tables are written in one transaction.
  installedBooks = {
    if (books().count() == 0) emptySet() else installedBooks().observeAll().first().map { it.bookId }.toSet()
  },
  exportOwn = { backupManager().exportDatabase(source = "pending-restore") },
  restore = { copy, policy -> backupManager().restoreBackup(copy, policy) },
  telemetry = telemetry,
  isDatabaseOpen = isDatabaseOpen,
)

private fun Backup.toBytes(): ByteArray = BackupService().writeAsString(this).toByteArray(Charsets.UTF_8)

/** Does the backup hold a record of a kind that [hasTraceOf] looks for? */
private fun Backup.canLeaveTrace(): Boolean = listOf(favorites, history, songs, tags).any { !it.isNullOrEmpty() }

/**
 * Is there at least one record of [part] among the user's own? An edited song and a tag count by number and name: the
 * user may have gone on changing them. A view counts only with its time: the same song may have been opened here. The built-in
 * tags of the phone do not count: they come with the books, and 3.8.1 kept only the user's own in its copies.
 */
private fun Backup.hasTraceOf(part: Backup): Boolean = favorites.meet(part.favorites) { it } ||
  history.meet(part.history) { it } ||
  songs.meet(part.songs) { it.number } ||
  tags.orEmpty().filterNot { it.predefined }.meet(part.tags) { it.name }

private fun <T> List<T>?.meet(others: List<T>?, key: (T) -> Any): Boolean {
  val keys = others.orEmpty().map(key).toSet()
  return orEmpty().any { key(it) in keys }
}
