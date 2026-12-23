package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import java.io.File

/**
 * The user's data from the old phone that has not been applied yet (plan 2026-12-23, step 17). Only a folder and
 * lambdas — no Android, so its locks (`PendingRestoreTest`) run on a plain JVM.
 *
 * Stage 17.1 moved the code of `PwsBackupAgent` here **as it was, defects included** (P1–P3, P5, P6, P9); stage 17.2
 * changes the behaviour and starts using [versionCode], [exportOwn] and [telemetry].
 *
 * @param dir the app's `filesDir`
 * @param installedBooks the books installed right now
 * @param exportOwn what the user has on this phone
 * @param restore writes a backup into the user's data; **any** exception but a cancellation means "refused, nothing
 * written"
 * @param write puts bytes into a file, replacing it
 */
@Suppress("LongParameterList", "UnusedPrivateProperty") // the seam of step 17 as planned; the unused half is for 17.2
internal class PendingRestore(
  dir: File,
  private val versionCode: Int,
  private val installedBooks: suspend () -> Set<BookId>,
  private val exportOwn: suspend () -> Backup,
  private val restore: suspend (Backup) -> Unit,
  private val telemetry: Telemetry,
  private val read: (String) -> Backup = BackupService()::readFromString,
  private val write: (File, ByteArray) -> Unit = File::writeBytes,
) {
  private val pending = File(dir, FILE_NAME)

  /** A copy has arrived from the old phone (`BackupAgent.onRestore`). */
  fun accept(bytes: ByteArray) = write(pending, bytes)

  /** At startup, before anything installs books or restores data. Nothing to do until 17.2. */
  suspend fun prepare() = Unit

  /** At startup and after every book install: restores what can be restored now. */
  suspend fun apply() {
    if (!pending.exists()) return
    // Defer restore until at least one book is installed — restoring user data
    // (favorites, history) against an empty book catalog silently loses all records
    // because song lookup by (bookId, number) returns nothing.
    if (installedBooks().isEmpty()) return
    val backup = readOrDelete() ?: return
    // A refused restore is rolled back as a whole (a Left rolls the transaction back): the file is then the only
    // copy of the user's data from the old device — keep it for the next attempt instead of deleting it (R16A-1).
    if (catchingFailure { restore(backup) }.isSuccess) deleteOnceEveryBookIsInstalled(backup)
  }

  private fun readOrDelete(): Backup? {
    val backup = catchingFailure { read(pending.readText(Charsets.UTF_8)) }.getOrNull()
    if (backup == null) pending.delete()
    return backup
  }

  /**
   * Keep the file until every book referenced in the backup is installed so that
   * re-applying on subsequent book installs picks up the remaining records.
   */
  private suspend fun deleteOnceEveryBookIsInstalled(backup: Backup) {
    val backupBookIds = (
      (backup.favorites?.map { it.bookId } ?: emptyList()) +
        (backup.history?.map { it.songNumber.bookId } ?: emptyList()) +
        (backup.songs?.map { it.number.bookId } ?: emptyList())
      ).toSet()
    val installedBookIds = installedBooks()
    if (backupBookIds.isEmpty() || backupBookIds.all { it in installedBookIds }) pending.delete()
  }

  companion object {
    /** Released name (3.4.0+): an update must find the file of the previous version. */
    const val FILE_NAME = "pending_user_restore.yaml"
  }
}
