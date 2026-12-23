package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.backup.ExportBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreReport
import io.github.alelk.pws.portable.model.Backup

/**
 * The shell's entry to the backup use cases (`:portable-data`): the file picker ([platform.BackupFileActions]) and
 * Auto Backup ([PwsBackupAgent], [PendingRestore]) call it. A refused restore is thrown as [BackupRestoreRefused] and
 * has written nothing (the restore is one transaction).
 */
class BackupManager(private val export: ExportBackupUseCase, private val restore: RestoreBackupUseCase) {

  suspend fun exportBackup(source: String): Backup = export(source)

  suspend fun restoreBackup(backup: Backup): RestoreReport = restore(backup).fold(
    { throw BackupRestoreRefused(it.section, "Backup restore failed (${it.section}): ${it.message}") },
    { it },
  )
}

/** [section] is one of the fixed names of [RestoreBackupUseCase] and may go to telemetry; the message may not. */
class BackupRestoreRefused(val section: String, message: String) : IllegalStateException(message)
