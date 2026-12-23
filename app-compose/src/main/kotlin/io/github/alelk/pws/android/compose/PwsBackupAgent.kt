package io.github.alelk.pws.android.compose

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.os.ParcelFileDescriptor
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext
import java.io.IOException

class PwsBackupAgent : BackupAgent() {

  override fun onBackup(oldState: ParcelFileDescriptor, data: BackupDataOutput, newState: ParcelFileDescriptor) {
    // Key/value backup runs the app's Application (and so Koin) normally. Should Koin still be missing, write
    // nothing: the transport keeps the previous backup data of this key. The startup may still be running: the export waits
    // for its step with the pending file and knows a file that startup has not seen yet ([PendingRestore.exportWithPending]).
    val backupManager = GlobalContext.getOrNull()?.get<BackupManager>() ?: return
    val yaml = runBlocking {
      val backup = backupManager.exportBackup(source = "android-backup")
      BackupService().writeAsString(backup)
    }
    val bytes = yaml.toByteArray(Charsets.UTF_8)
    data.writeEntityHeader(KEY, bytes.size)
    data.writeEntityData(bytes, bytes.size)
  }

  /** Only puts the copy into the folder; it is applied by the app itself, see [PendingRestore]. */
  override fun onRestore(data: BackupDataInput, appVersionCode: Int, newState: ParcelFileDescriptor) {
    while (data.readNextHeader()) {
      if (data.key == KEY) accept(data) else data.skipEntityData()
    }
  }

  private fun accept(data: BackupDataInput) {
    // The system may start the process for a restore without the app's Application: then there is no Koin.
    val telemetry = GlobalContext.getOrNull()?.getOrNull<Telemetry>() ?: NoOpTelemetry
    catchingFailure { readWhole(data.dataSize, data::readEntityData) }
      .onSuccess { folderOnly(telemetry).accept(it) }
      .onFailure { telemetry.recordError(it, "pending_restore_failed", mapOf(TelemetryAttr.STAGE to "receive")) }
  }

  /** Accepting a copy needs only the folder: no database, no books. */
  private fun folderOnly(telemetry: Telemetry) = PendingRestore(
    dir = applicationContext.filesDir,
    versionCode = BuildConfig.VERSION_CODE,
    installedBooks = { emptySet() },
    exportOwn = { Backup() },
    restore = { _, _ -> error("no database while a copy is being accepted") },
    telemetry = telemetry,
  )

  private companion object {
    const val KEY = "user_data_v1"
  }
}

/**
 * Exactly [size] bytes: one call of [read] (buffer, offset, count; returns how many it gave) may give fewer. Fewer in
 * all is an error — a cut-off YAML often parses, and half of the user's data would pass for the whole.
 */
internal fun readWhole(size: Int, read: (ByteArray, Int, Int) -> Int): ByteArray {
  val bytes = ByteArray(size)
  var done = 0
  while (done < size) {
    val count = read(bytes, done, size - done)
    if (count <= 0) throw IOException("the copy ended after $done of $size bytes")
    done += count
  }
  return bytes
}
