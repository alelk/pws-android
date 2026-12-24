package io.github.alelk.pws.database

import io.github.alelk.pws.data.repository.room.bookstatistic.BookStatisticRepositoryImpl
import io.github.alelk.pws.data.repository.room.favorite.FavoriteRepositoryImpl
import io.github.alelk.pws.data.repository.room.history.HistoryRepositoryImpl
import io.github.alelk.pws.data.repository.room.song.SongRepositoryImpl
import io.github.alelk.pws.data.repository.room.songnumber.SongNumberRepositoryImpl
import io.github.alelk.pws.data.repository.room.songtag.SongTagRepositoryImpl
import io.github.alelk.pws.data.repository.room.tag.TagRepositoryImpl
import io.github.alelk.pws.data.repository.room.transaction.RoomTransactionRunner
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.BackupSettingsPort
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import io.github.alelk.pws.portable.backup.RestorePolicy
import io.github.alelk.pws.portable.backup.mergedWith
import io.github.alelk.pws.portable.backup.split
import io.github.alelk.pws.portable.model.Backup
import kotlinx.coroutines.flow.first

/**
 * `PendingRestore` of the shell without its files, over the real repositories of [db]: keeps the records as text, and [apply] restores
 * those of the installed books, once.
 */
internal class WaitingRecords(private val db: PwsDatabase) {
  private var text: String? = null

  /** What still waits for its books. */
  val waiting: Backup? get() = text?.let { BackupService().readFromString(it) }

  fun accept(records: Backup) {
    text = BackupService().writeAsString(waiting?.mergedWith(records) ?: records)
  }

  suspend fun apply() {
    val installed = db.installedBookDao().observeAll().first().map { it.bookId }.toSet()
    val (part, rest) = waiting?.split(installed) { book -> db.songNumberDao().getByBookId(book).map { it.number }.toSet() } ?: return
    if (part != null) restore(part, RestorePolicy.KeepExisting).fold({ error(it.toString()) }, {})
    text = rest?.let { BackupService().writeAsString(it) }
  }

  private val songs = SongRepositoryImpl(db.songDao(), db.songNumberDao())
  private val tags = TagRepositoryImpl(db.tagDao(), db.songTagDao())
  private val songTags = SongTagRepositoryImpl(db.songTagDao(), db.tagDao(), db.songDao(), db.songNumberDao())
  private val restore = RestoreBackupUseCase(
    SongNumberRepositoryImpl(db.songNumberDao()),
    songs,
    songs,
    FavoriteRepositoryImpl(db.favoriteDao()),
    tags,
    tags,
    songTags,
    songTags,
    BookStatisticRepositoryImpl(db.bookStatisticDao()),
    HistoryRepositoryImpl(db.historyDao(), db.songNumberDao()),
    NoSettings,
    RoomTransactionRunner(db),
  )
}

/** An old database has no settings. */
private object NoSettings : BackupSettingsPort {
  override suspend fun read(): Map<String, String> = emptyMap()

  override suspend fun apply(settings: Map<String, String>) = error("not expected: $settings")
}
