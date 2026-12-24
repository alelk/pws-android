package io.github.alelk.pws.database

import io.github.alelk.pws.database.song.SongEntity
import io.github.alelk.pws.database.song_number.SongNumberEntity
import io.github.alelk.pws.database.support.BookMigrationData
import io.github.alelk.pws.database.support.PwsDbDataProvider
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.SongId
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

/** What the installation of the books of an old database reads and writes in the current one; a seam for tests. */
internal interface LegacyBooksTarget {
  suspend fun insertSongs(songs: List<SongEntity>)

  suspend fun hasBook(id: BookId): Boolean

  /** The book with its statistic, its song numbers and the record of its installation. */
  suspend fun insertBook(book: BookMigrationData)
}

/** [LegacyBooksTarget] over the DAOs of [database]. */
internal class RoomLegacyBooksTarget(private val database: PwsDatabase) : LegacyBooksTarget {
  override suspend fun insertSongs(songs: List<SongEntity>) = database.songDao().insertOrReplace(songs)

  override suspend fun hasBook(id: BookId): Boolean = database.bookDao().getById(id) != null

  override suspend fun insertBook(book: BookMigrationData) {
    database.bookDao().update(book.book)
    database.bookStatisticDao().upsert(book.bookStatistic)
    database.songNumberDao().insert(book.songNumbers)
    database.installedBookDao().upsert(book.installedBook)
  }
}

/**
 * Installs the books of an old database in one transaction: all of them or none. A failed insert is not caught here, the transaction
 * cannot go on after it, so what the database would refuse (a number or a song twice in a book) is left out before.
 *
 * Books that cannot be read are reported and none is installed; the user's records are migrated all the same.
 *
 * @param sourceName file name of the old database
 */
internal suspend fun installLegacyBooks(
  sourceName: String,
  provider: PwsDbDataProvider,
  target: LegacyBooksTarget,
  transactions: TransactionRunner,
  telemetry: Telemetry,
) {
  val books = provider.getBooks().getOrElse { error ->
    if (error !is Exception || error is CancellationException) throw error
    telemetry.recordError(error, "legacy_books_not_read", mapOf(TelemetryAttr.SOURCE to sourceName))
    return
  }
  Timber.i("installing ${books.size} books from old DB $sourceName into empty target DB...")
  transactions.inRwTransaction {
    // Songs first, each once: replacing a song deletes its song numbers (ON DELETE CASCADE), and a song may be in several books.
    target.insertSongs(books.flatMap { it.songs }.distinctBy { it.id })
    books.forEach { book ->
      if (!target.hasBook(book.book.id)) target.insertBook(book.copy(songNumbers = book.songNumbers.withoutDuplicates()))
    }
  }
  Timber.i("books installed from old DB $sourceName")
}

/** A book has one song under a number and a song under one number: of those that say otherwise, the first stays. */
private fun List<SongNumberEntity>.withoutDuplicates(): List<SongNumberEntity> {
  val numbers = mutableSetOf<Int>()
  val songs = mutableSetOf<SongId>()
  return filter { entry ->
    val isFree = entry.number !in numbers && entry.songId !in songs
    if (isFree) {
      numbers += entry.number
      songs += entry.songId
    } else {
      Timber.w("skip duplicate song number ${entry.bookId}#${entry.number}")
    }
    isFree
  }
}
