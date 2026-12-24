package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.BackupReading
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.time.Duration.Companion.minutes

/**
 * `filesDir/user_data_safety_copy.yaml`: the user's data next to the database (plan 2026-12-23, DS16, step 20.4). When the file of the
 * database is gone, [DatabaseStartup] hands the copy to [PendingRestore]. The content is the one of every copy that leaves the
 * database (DS9), plain YAML in the app's private folder.
 *
 * It is brought up to date after the user has left the app, at most once in [INTERVAL] - a leaving that comes sooner waits for the
 * end of it - and written only if something but the time has changed. Never:
 * - without a ready database;
 * - an empty copy over one that has, or may have, records of the user;
 * - an export that has left something out over any copy. The copy for the cloud keeps to the same rule ([copyForCloud]).
 *
 * A copy that cannot be read whole is kept as `user_data_safety_copy.unreadable-<versionCode>.yaml` before it gives way: the first
 * one of a version, the app never reads it.
 *
 * No Android in the class, so its locks (`SafetyCopyTest`) run on a plain JVM.
 *
 * @param export the database and what waits for its songs; calls `onIncomplete` when a part of the latter is not in the result
 * @param write puts bytes into a file, replacing it; must be atomic
 */
@Suppress("LongParameterList") // the seams of the class: a folder, a version, a scope and lambdas
internal class SafetyCopy(
  private val dir: File,
  private val versionCode: Int,
  scope: CoroutineScope,
  private val isReady: () -> Boolean,
  private val export: suspend (onIncomplete: () -> Unit) -> Backup,
  private val telemetry: Telemetry,
  private val read: (String) -> BackupReading = BackupService()::read,
  private val write: (File, ByteArray) -> Unit = ::writeDurably,
) {
  private val file = File(dir, FILE_NAME)
  private val leavings = Channel<Unit>(Channel.CONFLATED)

  init {
    scope.launch {
      leavings.consumeEach {
        if (isReady()) {
          // A coroutine of its own: a cancellation from inside one update does not end the later ones.
          launch { catchingFailure { update() }.onFailure { telemetry.recordError(it, "safety_copy_failed") } }.join()
          delay(INTERVAL)
        }
      }
    }
  }

  /** The user has left the app. Returns at once, the work is done in the background. */
  fun onLeave() {
    leavings.trySend(Unit)
  }

  /**
   * The copy for a startup without a database: null when there is none, or nothing of it can ever be read. Throws when the file is
   * there and the disk does not give it: a later attempt may.
   */
  fun restorable(): Backup? = if (file.exists()) parse(file.readBytes())?.backup else null

  private suspend fun update() {
    var isExportWhole = true
    val data = export { isExportWhole = false }
    if (!file.exists()) return write(file, data.encode())

    val old = file.readBytes()
    val reading = parse(old)
    if (reading != null && data.madeAt(reading.backup.metadata).encode().contentEquals(old)) return
    val isOldWhole = reading != null && reading.skipped.isEmpty()
    val mayHoldUserData = reading == null || !isOldWhole || reading.backup.hasUserData()
    when {
      !isExportWhole -> telemetry.recordError(IllegalStateException("the export is not whole"), "safety_copy_not_replaced")
      mayHoldUserData && !data.hasUserData() -> Unit
      else -> {
        if (!isOldWhole) keepAside(old)
        write(file, data.encode())
      }
    }
  }

  /** Null when [bytes] are not a backup. What cannot be read is recorded. */
  private fun parse(bytes: ByteArray): BackupReading? = catchingFailure { read(bytes.toString(Charsets.UTF_8)) }
    .onSuccess { if (it.skipped.isNotEmpty()) telemetry.recordError(IllegalStateException("records skipped"), "safety_copy_unreadable") }
    .onFailure { telemetry.recordError(it, "safety_copy_unreadable") }
    .getOrNull()

  private fun keepAside(old: ByteArray) {
    val aside = File(dir, "user_data_safety_copy.unreadable-$versionCode.yaml")
    if (!aside.exists()) write(aside, old)
  }

  companion object {
    const val FILE_NAME = "user_data_safety_copy.yaml"
    val INTERVAL = 1.minutes
  }
}

/** This data with the time of [other]: what is left to differ is a change. */
private fun Backup.madeAt(other: Backup.Metadata): Backup = copy(metadata = metadata.copy(createdAt = other.createdAt))

/**
 * A copy is empty without an edited song, a favorite, a view and a tag of the user's own. Priorities of books, the theme and the songs
 * of built-in tags are there without the user having made anything.
 */
internal fun Backup.hasUserData(): Boolean =
  !songs.isNullOrEmpty() || !favorites.isNullOrEmpty() || !history.isNullOrEmpty() || tags.orEmpty().any { !it.predefined }

private fun Backup.encode(): ByteArray = BackupService().writeAsString(this).toByteArray(Charsets.UTF_8)
