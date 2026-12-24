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
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

class PwsBackupAgent : BackupAgent() {

  override fun onBackup(oldState: ParcelFileDescriptor, data: BackupDataOutput, newState: ParcelFileDescriptor) {
    // Key/value backup runs the app's Application (and so Koin) normally. Nothing written - without Koin, without the database,
    // without a record of the user or without all of what waits - means that the transport keeps the previous backup data of this key.
    val koin = GlobalContext.getOrNull() ?: return
    val bytes = runBlocking {
      koin.get<DatabaseStartup>().copyForCloud { onIncomplete ->
        koin.get<BackupManager>().exportBackup(source = "android-backup") {
          koin.get<Telemetry>().recordError(IllegalStateException("the export is not whole"), "cloud_copy_not_sent")
          onIncomplete()
        }
      }
    } ?: return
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
    database = PendingRestore.Database(
      installedBooks = { emptySet() },
      numbersOf = { emptySet() },
      exportOwn = { Backup() },
      restore = { _, _ -> error("no database while a copy is being accepted") },
      makeDurable = { error("no database while a copy is being accepted") },
      isOpen = { false },
    ),
    telemetry = telemetry,
  )

  private companion object {
    const val KEY = "user_data_v1"
  }
}

/**
 * The copy that goes to the cloud, or null when the database is not ready, the copy has no record of the user, or [export] has called
 * `onIncomplete`: an empty or partial copy must not take the place of the one that is there, which after "start afresh" or a new
 * installation may be all that is left. The process may have been started for this backup, so the startup gets its time, but less than the system gives
 * the agent (30 s) before it kills the process.
 */
internal suspend fun DatabaseStartup.copyForCloud(export: suspend (onIncomplete: () -> Unit) -> Backup): ByteArray? {
  val isReady = withTimeoutOrNull(STARTUP_TIMEOUT) { outcome() } == DatabaseState.Ready
  var isWhole = true
  val copy = if (isReady) export { isWhole = false }.takeIf { it.hasUserData() } else null
  return copy?.takeIf { isWhole }?.let { BackupService().writeAsString(it).toByteArray(Charsets.UTF_8) }
}

private val STARTUP_TIMEOUT = 20.seconds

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
