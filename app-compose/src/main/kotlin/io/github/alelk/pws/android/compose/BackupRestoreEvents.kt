package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.domain.telemetry.TelemetryEvent
import io.github.alelk.pws.domain.telemetry.TelemetryResult
import io.github.alelk.pws.portable.backup.RestoreReport
import io.github.alelk.pws.portable.model.Backup

/** Where the records of a restore come from, for [TelemetryAttr.SOURCE]. */
internal enum class RestoreSource(val id: String) {
  /** The pending file: the copy from the old phone, and what a manual import has left to wait for its books. */
  Cloud("cloud"),

  /** A file the user has picked. */
  File("file"),
}

/** Sends `backup_restore` (`docs/monitoring.md` §2): counts and the words of a closed list, nothing of the data. */
internal class BackupRestoreEvents(private val telemetry: Telemetry) {

  /**
   * [part] has been restored with [report], [rest] waits for its books, [unread] records could not be read. A record whose song is
   * not in the installed book has been skipped, too: `items_found` = migrated + skipped + pending. Nothing at all - no event.
   */
  fun restored(source: RestoreSource, unread: Int, part: Backup?, report: RestoreReport, rest: Backup?) {
    val tried = part?.recordCount() ?: 0
    val pending = rest?.recordCount() ?: 0
    val skipped = unread + tried - report.foundCount()
    val found = unread + tried + pending
    if (found == 0) return
    telemetry.event(
      TelemetryEvent.BACKUP_RESTORE,
      mapOf(
        TelemetryAttr.SOURCE to source.id,
        TelemetryAttr.RESULT to if (skipped > 0) TelemetryResult.SKIPPED else TelemetryResult.OK,
        TelemetryAttr.ITEMS_FOUND to found,
        TelemetryAttr.ITEMS_MIGRATED to report.foundCount(),
        TelemetryAttr.ITEMS_SKIPPED to skipped,
        TelemetryAttr.ITEMS_PENDING to pending,
      ),
    )
  }

  /** Nothing has been restored; [result] is one of the words of [TelemetryResult]. */
  fun stopped(source: RestoreSource, result: String) = telemetry.event(
    TelemetryEvent.BACKUP_RESTORE,
    mapOf(TelemetryAttr.SOURCE to source.id, TelemetryAttr.RESULT to result),
  )
}

/** Records of every kind, a setting is one; a tag is one however many songs it has. */
internal fun Backup.recordCount(): Int = listOf(songs, favorites, tags, bookPreferences, history).sumOf { it.orEmpty().size } + settings.orEmpty().size

private fun RestoreReport.foundCount(): Int = songs + favorites + tags + bookPreferences + history + if (themeRestored) 1 else 0
