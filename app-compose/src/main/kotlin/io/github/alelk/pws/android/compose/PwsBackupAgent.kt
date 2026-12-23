package io.github.alelk.pws.android.compose

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.content.Context
import android.os.ParcelFileDescriptor
import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext
import java.io.File

class PwsBackupAgent : BackupAgent() {

  override fun onBackup(oldState: ParcelFileDescriptor, data: BackupDataOutput, newState: ParcelFileDescriptor) {
    // Key/value backup runs the app's Application (and so Koin) normally. Should Koin still be missing, write
    // nothing: the transport keeps the previous backup data of this key.
    val backupManager = GlobalContext.getOrNull()?.get<BackupManager>() ?: return
    val yaml = runBlocking {
      val backup = backupManager.exportBackup(source = "android-backup")
      BackupService().writeAsString(backup)
    }
    val bytes = yaml.toByteArray(Charsets.UTF_8)
    data.writeEntityHeader(KEY, bytes.size)
    data.writeEntityData(bytes, bytes.size)
  }

  override fun onRestore(data: BackupDataInput, appVersionCode: Int, newState: ParcelFileDescriptor) {
    while (data.readNextHeader()) {
      if (data.key == KEY) {
        val bytes = ByteArray(data.dataSize)
        data.readEntityData(bytes, 0, data.dataSize)
        folderOnly(applicationContext).accept(bytes)
      } else {
        data.skipEntityData()
      }
    }
  }

  companion object {
    private const val KEY = "user_data_v1"

    fun pendingRestoreFile(context: Context): File = File(context.filesDir, PendingRestore.FILE_NAME)

    /** For [onRestore]: Koin may be missing there, and accepting a copy needs only the folder. */
    private fun folderOnly(context: Context) = PendingRestore(
      dir = context.filesDir,
      versionCode = BuildConfig.VERSION_CODE,
      installedBooks = { emptySet() },
      exportOwn = { Backup() },
      restore = { error("no database while a copy is being accepted") },
      telemetry = NoOpTelemetry,
    )

    /** Thin wrapper over [PendingRestore.apply]. No telemetry, as before 17.2. */
    suspend fun applyPendingRestoreIfNeeded(
      context: Context,
      books: BookReadRepository,
      installedBooks: InstalledBookObserveRepository,
      backupManager: BackupManager,
    ) = PendingRestore(
      dir = context.filesDir,
      versionCode = BuildConfig.VERSION_CODE,
      // "No books yet" has always been asked of the catalogue; both tables are written in one transaction.
      installedBooks = {
        if (books.count() == 0) emptySet() else installedBooks.observeAll().first().map { it.bookId }.toSet()
      },
      exportOwn = { backupManager.exportBackup(source = "pending-restore") },
      restore = { backupManager.restoreBackup(it) },
      telemetry = NoOpTelemetry,
    ).apply()
  }
}
