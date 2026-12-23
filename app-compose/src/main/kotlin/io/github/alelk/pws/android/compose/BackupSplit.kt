package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.github.alelk.pws.portable.model.Song
import io.github.alelk.pws.portable.model.SongNumber
import io.github.alelk.pws.portable.model.Tag

/**
 * A backup divided by the installed books: [part] can be restored now, [rest] waits for its books. A half without
 * records is null. Moves to pws-core in step 19.3 of plan 2026-12-23.
 */
internal data class BackupSplit(val part: Backup?, val rest: Backup?)

/**
 * Songs, favorites, history and book preferences go by their book. A tag goes to both halves, each with its own songs;
 * a tag without songs and the settings do not depend on books and are restored now. The book of a song is the one of
 * `song.number`: the restore looks it up by the same number.
 */
internal fun Backup.split(installed: Set<BookId>): BackupSplit {
  fun <T> List<T>?.divide(book: (T) -> BookId) = orEmpty().partition { book(it) in installed }
  val (songsNow, songsLater) = songs.divide { it.number.bookId }
  val (favoritesNow, favoritesLater) = favorites.divide { it.bookId }
  val (preferencesNow, preferencesLater) = bookPreferences.divide { it.bookId }
  val (historyNow, historyLater) = history.divide { it.songNumber.bookId }
  val (tagsNow, tagsLater) = tags.orEmpty().map { it.divide(installed) }.unzip()
  return BackupSplit(
    part = recordsOrNull(songsNow, favoritesNow, tagsNow.filterNotNull(), preferencesNow, historyNow, settings),
    rest = recordsOrNull(songsLater, favoritesLater, tagsLater.filterNotNull(), preferencesLater, historyLater, null),
  )
}

/** The tag with its songs of installed books and with the others; null - nothing of the tag belongs to that half. */
private fun Tag.divide(installed: Set<BookId>): Pair<Tag?, Tag?> {
  val (now, later) = songs.partition { it.bookId in installed }
  return when {
    later.isEmpty() -> this to null
    now.isEmpty() -> null to this
    else -> withSongs(now) to withSongs(later)
  }
}

private fun Tag.withSongs(songs: List<SongNumber>): Tag {
  val id = id ?: return Tag(name, color, songs.toSet())
  return Tag(id, name, color, priority, predefined, songs.toSet())
}

@Suppress("LongParameterList") // one parameter per kind of record a backup carries
private fun Backup.recordsOrNull(
  songs: List<Song>,
  favorites: List<SongNumber>,
  tags: List<Tag>,
  bookPreferences: List<BookPreference>,
  history: List<Backup.HistoryEntry>,
  settings: Map<String, String>?,
): Backup? = Backup(
  metadata = metadata,
  songs = songs.ifEmpty { null },
  favorites = favorites.ifEmpty { null },
  tags = tags.ifEmpty { null },
  bookPreferences = bookPreferences.ifEmpty { null },
  history = history.ifEmpty { null },
  settings = settings?.ifEmpty { null },
).takeIf { it != Backup(metadata = metadata) }
