package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.split
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The user's data from the old phone that has not been applied yet (plan 2026-12-23, step 17). Only a folder and
 * lambdas — no Android, so its locks (`PendingRestoreTest`, `PendingRestoreSafetyTest`) run on a plain JVM.
 *
 * Every record is applied **once**, when its book is installed; after that the phone is right and the copy is not.
 * No copy is ever deleted or overwritten while it is the only one. Files (all in [dir]):
 *
 * - `pending_user_restore.yaml` — what is **not applied yet**; each pass replaces it with the rest;
 * - `….original.yaml` — the last copy as it came. Its presence says that the pending file is ours; without it the file
 *   is one of 3.4.0-3.8.1, which kept the whole copy even after applying it;
 * - `….original-next.yaml` — an `original` to be: exists only inside [prepare], or after it was cut off;
 * - `….rest-next.yaml` — the rest to be: exists only inside [apply], or after it was cut off. It never proves that the
 *   restore was committed, so the next launch deletes it and starts from the pending file, which is still whole;
 * - `….unreadable-<N>.yaml` — could not be parsed by the version with `versionCode` N; a later version tries again;
 * - `….superseded-<K>.yaml` — a newer copy came instead of it. The app never reads it.
 *
 * Errors do not get out of [accept], [prepare] and [apply] (only a cancellation does): they go to [telemetry].
 *
 * @param dir the app's `filesDir`
 * @param installedBooks the books installed right now
 * @param exportOwn what the user has on this phone
 * @param restore writes a backup into the user's data; **any** exception but a cancellation means "refused, nothing
 * written"
 * @param write puts bytes into a file, replacing it; must be atomic
 */
@Suppress("LongParameterList") // the seam of step 17 as planned: a folder, a version and four lambdas
internal class PendingRestore(
  private val dir: File,
  private val versionCode: Int,
  private val installedBooks: suspend () -> Set<BookId>,
  private val exportOwn: suspend () -> Backup,
  private val restore: suspend (Backup) -> Unit,
  private val telemetry: Telemetry,
  private val read: (String) -> Backup = BackupService()::readFromString,
  private val write: (File, ByteArray) -> Unit = ::writeDurably,
) {
  private val pending = File(dir, FILE_NAME)
  private val original = File(dir, "pending_user_restore.original.yaml")
  private val nextOriginal = File(dir, "pending_user_restore.original-next.yaml")
  private val nextRest = File(dir, "pending_user_restore.rest-next.yaml")

  /**
   * A copy has arrived from the old phone (`BackupAgent.onRestore`). It takes the place of every earlier one; those
   * stay on the disk as `superseded`. The new copy goes in first, then the earlier ones go: a kill in between loses
   * neither, and [prepare] finishes the job.
   */
  fun accept(bytes: ByteArray) = runBlocking {
    exclusively("accept") {
      keepAside(pending, unlessIt = bytes)
      write(pending, bytes)
      dir.unreadableCopies().forEach { supersede(it) }
      keepAside(original, unlessIt = bytes)
      write(original, bytes)
      if (nextOriginal.exists()) supersede(nextOriginal)
    }
  }

  /** At startup, before anything installs books or restores data: makes sure that the pending file is ours. */
  suspend fun prepare() = exclusively("prepare") {
    nextRest.delete() // if it cannot be deleted, the next pass overwrites it
    if (!pending.exists()) bringBackUnreadable()
    // A file that is there next to an unreadable one came after it: the older copy must not come back over it.
    if (pending.exists()) dir.unreadableCopies().forEach { supersede(it) }
    if (!original.exists()) adoptFileOf381()
  }

  /** At startup and after every book install: restores what belongs to the installed books and is not applied yet. */
  suspend fun apply() = exclusively("apply") {
    // Without `original` nobody knows whether 3.8.1 has already applied this file: prepare() has failed, wait for it.
    if (pending.exists() && original.exists()) applyInstalled()
  }

  private suspend fun applyInstalled() {
    // Asked before the restore: a book that gets installed during it has not got its records.
    val installed = installedBooks()
    if (installed.isEmpty()) return
    val split = readOrPutAside(pending.readBytes())?.split(installed)
    val part = split?.part ?: return
    val rest = split.rest
    // Takes its space on the disk before the restore: no space - no restore, instead of a restore at every launch.
    if (rest != null) write(nextRest, rest.toBytes())
    // The pending file changes only after the commit: a process killed in between repeats the part and loses nothing.
    // A power cut may lose the part: SQLite (WAL, synchronous=NORMAL) may drop the last commit when the rest is already
    // on the disk. Then the part is only in `original`.
    when {
      !isRestored(part) -> nextRest.delete()
      rest == null -> deletePending()
      else -> rename(nextRest, pending)
    }
  }

  private suspend fun isRestored(part: Backup): Boolean = catchingFailure { restore(part) }
    .onFailure {
      val section = if (it is BackupRestoreRefused) mapOf(TelemetryAttr.STAGE to it.section) else emptyMap()
      telemetry.recordError(it, "pending_restore_refused", section)
    }
    .isSuccess

  /**
   * A file without `original` next to it was left by 3.4.0-3.8.1. They kept the whole copy until all its books were
   * installed and applied it at every start, so: a trace of its records on the phone means that the part of the
   * installed books has been applied; no trace means that every attempt was refused. A part that can leave no trace
   * (only book preferences and settings) counts as applied: coming again, it would undo newer choices of the user.
   *
   * `original` is written last — it is what stops this check from being repeated. To have the copy whole on the disk
   * while `pending` is already the rest, it is staged as [nextOriginal] first.
   */
  private suspend fun adoptFileOf381() {
    if (wasCutOff()) return move(nextOriginal, original)
    if (!pending.exists()) return
    val bytes = pending.readBytes()
    val backup = readOrPutAside(bytes) ?: return
    val installed = installedBooks()
    val (part, rest) = backup.split(installed)
    val isApplied = installed.isNotEmpty() && part != null && (!part.canLeaveTrace() || exportOwn().hasTraceOf(part))
    write(nextOriginal, bytes)
    if (isApplied) {
      if (rest != null) write(pending, rest.toBytes()) else deletePending()
    }
    move(nextOriginal, original)
  }

  /** The staged copy is there and `pending` is not it any more: only the last rename of [adoptFileOf381] is missing. */
  private fun wasCutOff(): Boolean {
    if (!nextOriginal.exists()) return false
    return !pending.exists() || !pending.readBytes().contentEquals(nextOriginal.readBytes())
  }

  /** A copy that another version could not read gets its name back, and `original`: it has never been applied. */
  private fun bringBackUnreadable() {
    val newest = dir.unreadableCopies().maxByOrNull { it.unreadableBy() ?: 0 } ?: return
    if (newest.unreadableBy() == versionCode) return
    if (!original.exists()) write(original, newest.readBytes())
    move(newest, pending)
  }

  /** A disk that does not answer is not a bad copy: the bytes are read by the caller, outside of this check. */
  private fun readOrPutAside(bytes: ByteArray): Backup? = catchingFailure { read.parse(bytes) }
    .onFailure {
      telemetry.recordError(it, "pending_restore_unreadable")
      move(pending, File(dir, "pending_user_restore.unreadable-$versionCode.yaml"))
    }
    .getOrNull()

  /** The only place that deletes a copy: nothing is left to apply, the whole copy is in `original` or staged for it. */
  private fun deletePending() {
    if (!pending.delete()) throw IOException("${pending.name} cannot be deleted")
  }

  /** [file] is about to be replaced. Copied, not renamed: a kill before the replacement leaves it where it was. */
  private fun keepAside(file: File, unlessIt: ByteArray) {
    if (!file.exists()) return
    val content = catchingFailure { file.readBytes() }.getOrNull()
    when {
      content == null -> supersede(file) // cannot be copied, and must not stand in the way of the new copy
      !content.contentEquals(unlessIt) -> write(supersededName(), content)
    }
  }

  private fun supersede(file: File) = move(file, supersededName())

  private fun supersededName(): File = generateSequence(1) { it + 1 }
    .map { File(dir, "pending_user_restore.superseded-$it.yaml") }
    .first { !it.exists() }

  /**
   * One operation at a time, and never half of it: `AppStartupModel` cancels a pass when the number of books changes,
   * which must not happen between the database and the file. A cancellation thrown from inside still gets out.
   */
  private suspend fun exclusively(stage: String, block: suspend () -> Unit) = LOCK.withLock {
    withContext(NonCancellable) {
      catchingFailure { block() }
        .onFailure { telemetry.recordError(it, "pending_restore_failed", mapOf(TelemetryAttr.STAGE to stage)) }
    }
    Unit
  }

  companion object {
    /** Released name (3.4.0+): an update must find the file of the previous version. */
    const val FILE_NAME = "pending_user_restore.yaml"

    /** One per process, not per instance: `onRestore` works on an instance of its own, with or without Koin. */
    private val LOCK = Mutex()
  }
}

private val UNREADABLE = Regex("""pending_user_restore\.unreadable-(\d+)\.yaml""")

private fun File.unreadableCopies(): List<File> = listFiles().orEmpty().filter { UNREADABLE.matches(it.name) }

/** The `versionCode` in the name of an unreadable copy. */
private fun File.unreadableBy(): Int? = UNREADABLE.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()

/**
 * [PendingRestore] of the app. The repositories come as functions: whoever only gets a [PendingRestore], or runs it
 * without a pending copy, must not open the database.
 */
internal fun pendingRestore(
  dir: File,
  telemetry: Telemetry,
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
  exportOwn = { backupManager().exportBackup(source = "pending-restore") },
  restore = { backupManager().restoreBackup(it) },
  telemetry = telemetry,
)

/**
 * Replaces [file] with [bytes] so that a kill or a power cut at any moment leaves either the old content or the new
 * one: a temporary file next to it, forced to the disk, then a rename.
 */
internal fun writeDurably(file: File, bytes: ByteArray) {
  val temporary = File(file.parentFile, "${file.name}.tmp")
  try {
    FileOutputStream(temporary).use {
      it.write(bytes)
      it.fd.sync()
    }
    if (!temporary.renameTo(file)) throw IOException("${temporary.name} cannot be renamed to ${file.name}")
  } finally {
    temporary.delete() // only after a failure is there anything to delete
  }
}

/** `renameTo` replaces an existing file silently; here nothing may be replaced. */
private fun move(from: File, to: File) {
  if (to.exists()) throw IOException("${to.name} already exists")
  rename(from, to)
}

/** Takes the place of [to] if it exists. */
private fun rename(from: File, to: File) {
  if (!from.renameTo(to)) throw IOException("${from.name} cannot be renamed to ${to.name}")
}

/** Too deep a nesting overflows the stack of the parser: a bad copy like any other, not a crash at every launch. */
private fun ((String) -> Backup).parse(bytes: ByteArray): Backup = try {
  this(bytes.toString(Charsets.UTF_8))
} catch (e: StackOverflowError) {
  throw IllegalArgumentException("the copy is nested too deeply", e)
}

private fun Backup.toBytes(): ByteArray = BackupService().writeAsString(this).toByteArray(Charsets.UTF_8)

/** Does the backup hold a record of a kind that [hasTraceOf] looks for? */
private fun Backup.canLeaveTrace(): Boolean = listOf(favorites, history, songs, tags).any { !it.isNullOrEmpty() }

/**
 * Is there at least one record of [part] among the user's own? An edited song and a tag count by number and name: the
 * user may have gone on changing them. A view counts only with its time: the same song may have been opened here.
 */
private fun Backup.hasTraceOf(part: Backup): Boolean = favorites.meet(part.favorites) { it } ||
  history.meet(part.history) { it } ||
  songs.meet(part.songs) { it.number } ||
  tags.meet(part.tags) { it.name }

private fun <T> List<T>?.meet(others: List<T>?, key: (T) -> Any): Boolean {
  val keys = others.orEmpty().map(key).toSet()
  return orEmpty().any { key(it) in keys }
}
