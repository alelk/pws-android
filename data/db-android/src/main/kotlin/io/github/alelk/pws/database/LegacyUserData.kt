package io.github.alelk.pws.database

import android.content.SharedPreferences
import io.github.alelk.pws.database.support.HistoryItem
import io.github.alelk.pws.database.support.PwsDbDataProvider
import io.github.alelk.pws.database.support.SongChange
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.Song
import io.github.alelk.pws.portable.model.SongNumber
import io.github.alelk.pws.portable.model.Tag
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import io.github.alelk.pws.database.support.Tag as OldTag
import io.github.alelk.pws.domain.core.SongNumber as DomainSongNumber

/** A kind of the user's records in an old database. [id] is stored in the preferences. */
internal enum class LegacyKind(val id: String) {
  EDITED_SONGS("edited_songs"),
  FAVORITES("favorites"),
  HISTORY("history"),
  TAGS("tags"),
}

/** The user's records of an old database: [backup] has those of [kinds]; [failure] is why the others could not be read, null - they all are here. */
internal class LegacyUserData(val backup: Backup, val kinds: Set<LegacyKind>, val failure: Throwable?)

/**
 * Reads the user's records of [kinds]. A kind that cannot be read costs only itself; one that an old version did not have is empty.
 *
 * Nothing is said about the books: a priority of an old database is, as a rule, the one the book was shipped with and not a choice of the user.
 */
internal suspend fun PwsDbDataProvider.getUserData(kinds: Set<LegacyKind> = LegacyKind.entries.toSet()): LegacyUserData {
  val failures = mutableMapOf<LegacyKind, Throwable>()
  suspend fun <T, R> read(kind: LegacyKind, get: suspend () -> Result<List<T>>, convert: (T) -> R): List<R>? {
    if (kind !in kinds) return null
    val records = get().getOrElse { error ->
      if (error !is Exception || error is CancellationException) throw error
      failures[kind] = error
      return null
    }
    return records.distinct().map(convert).ifEmpty { null }
  }

  val backup = Backup(
    songs = read(LegacyKind.EDITED_SONGS, ::getEditedSongs, SongChange::toPortable),
    favorites = read(LegacyKind.FAVORITES, ::getFavorites, DomainSongNumber::toPortable),
    // The user's tags first: a built-in one of the same name gives its songs to them.
    tags = read(LegacyKind.TAGS, ::getTags, OldTag::toPortable)?.sortedBy { it.predefined },
    history = read(LegacyKind.HISTORY, ::getHistory, HistoryItem::toPortable),
  )
  return LegacyUserData(backup, kinds - failures.keys, failures.values.firstOrNull())
}

/**
 * Gives the user's records of an old database to [accept], which keeps them until their books are installed; after that they are in
 * [handedOver]. Kinds that are there already are not given again: by now the user may have removed something of them.
 *
 * Throws when a kind could not be read - the others have been handed over by then - and [RecordsNotAcceptedException].
 *
 * @param sourceName file name of the old database
 * @return what has been given
 */
internal suspend fun PwsDbDataProvider.handOverUserData(
  sourceName: String,
  handedOver: HandedOverKinds,
  telemetry: Telemetry,
  accept: suspend (Backup) -> Unit,
): Backup {
  val userData = getUserData(LegacyKind.entries.toSet() - handedOver.get())
  if (userData.backup != Backup()) {
    catchingFailure { accept(userData.backup) }.onFailure {
      telemetry.recordError(it, "legacy_records_not_accepted", mapOf(TelemetryAttr.SOURCE to sourceName))
      throw RecordsNotAcceptedException(it)
    }
  }
  handedOver.add(userData.kinds)
  userData.failure?.let { throw it }
  return userData.backup
}

/** The records were read and could not be written where they are to wait, e.g. the disk is full. Nothing is wrong with the old database. */
internal class RecordsNotAcceptedException(cause: Throwable) : IOException("the records of the old database are not accepted", cause)

/**
 * Which kinds of records of the old database [dbName] have been handed over. Kept while its file is in its place, so that a file that
 * cannot be read to the end, or cannot be moved away, does not bring back at every launch what the user has removed.
 */
internal class HandedOverKinds(private val prefs: SharedPreferences, dbName: String) {
  private val key = "handed-over:$dbName"

  fun get(): Set<LegacyKind> {
    val ids = prefs.getString(key, null).orEmpty().split(',')
    return LegacyKind.entries.filterTo(mutableSetOf()) { it.id in ids }
  }

  /** `commit()`: the records get into the database in this very launch, and the user may remove one at once. */
  fun add(kinds: Set<LegacyKind>) {
    prefs.edit().putString(key, (get() + kinds).joinToString(",") { it.id }).commit()
  }

  fun areAll(): Boolean = get().size == LegacyKind.entries.size

  fun forget() {
    prefs.edit().remove(key).commit()
  }
}

/** The end of the list: a tag that comes from an old database does not go before those of this phone. */
private const val PRIORITY_OF_USER_TAG = 1000

private fun DomainSongNumber.toPortable() = SongNumber(bookId, number)

private fun HistoryItem.toPortable() = Backup.HistoryEntry(songNumber.toPortable(), timestamp)

/** The version and the language are not known here, and a restore does not read them. */
private fun SongChange.toPortable() = Song(
  number = number.toPortable(),
  version = Version(0, 0),
  locale = Locale.RU,
  name = name,
  lyric = lyric,
  tonalities = tonalities,
  author = author,
  translator = translator,
  composer = composer,
  bibleRef = bibleRef,
  year = year,
)

private fun OldTag.toPortable() = Tag(
  id = id,
  name = name,
  color = color,
  priority = if (predefined) 0 else PRIORITY_OF_USER_TAG,
  predefined = predefined,
  songs = songNumbers.flatMap { (bookId, numbers) -> numbers.map { SongNumber(bookId, it) } }.toSet(),
)
