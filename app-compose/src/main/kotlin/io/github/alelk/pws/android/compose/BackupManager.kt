package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.backup.ExportBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import io.github.alelk.pws.portable.backup.RestorePolicy
import io.github.alelk.pws.portable.backup.RestoreReport
import io.github.alelk.pws.portable.model.Backup

/**
 * The shell's entry to the backup use cases (`:portable-data`): the file picker ([platform.BackupFileActions]) and
 * Auto Backup ([PwsBackupAgent], [PendingRestore]) call it. A refused restore is thrown as [BackupRestoreRefused] and
 * has written nothing (the restore is one transaction).
 *
 * @param withPending adds the records that wait for their songs to the export it is given ([PendingRestore.exportWithPending])
 * and calls `onIncomplete` when it could not add all of them
 */
class BackupManager(
  private val export: ExportBackupUseCase,
  private val restore: RestoreBackupUseCase,
  private val withPending: suspend (onIncomplete: () -> Unit, exportOwn: suspend () -> Backup) -> Backup,
) {

  /**
   * The one export of every copy that leaves the database, by hand, to the cloud or next to the database ([SafetyCopy]): the database
   * and what waits for its songs. Not for [PendingRestore] itself, which would find its own file in it.
   */
  suspend fun exportBackup(source: String, onIncomplete: () -> Unit = {}): Backup = withPending(onIncomplete) { exportDatabase(source) }

  /** The database alone. */
  suspend fun exportDatabase(source: String): Backup = export(source)

  suspend fun restoreBackup(backup: Backup, policy: RestorePolicy = RestorePolicy.Overwrite): RestoreReport = restore(backup, policy).fold(
    { throw BackupRestoreRefused(it.section, "Backup restore failed (${it.section}): ${it.message}") },
    { it },
  )
}

/** [section] is one of the fixed names of [RestoreBackupUseCase] and may go to telemetry; the message may not. */
class BackupRestoreRefused(val section: String, message: String) : IllegalStateException(message)
