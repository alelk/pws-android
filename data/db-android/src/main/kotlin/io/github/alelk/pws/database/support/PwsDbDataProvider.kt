package io.github.alelk.pws.database.support

import io.github.alelk.pws.domain.core.SongNumber

/**
 * What an old database holds. A record that cannot be read is left out of the list and told to `onUnreadable`, one call for each row; a
 * failure is that of the whole kind.
 */
internal interface PwsDbDataProvider {
  /** PWS database versions supported by this provider. */
  val dbVersions: IntRange

  /** Get books with all songs and song numbers — used to seed an empty target DB before user data
   *  migration so that favorites / history / tags can be linked by (bookId, songNumber). */
  suspend fun getBooks(): Result<List<BookMigrationData>>

  /** Get songs favorites. */
  suspend fun getFavorites(onUnreadable: (Throwable) -> Unit = {}): Result<List<SongNumber>>

  /** Get songs history. */
  suspend fun getHistory(onUnreadable: (Throwable) -> Unit = {}): Result<List<HistoryItem>>

  /** Get edited songs. */
  suspend fun getEditedSongs(onUnreadable: (Throwable) -> Unit = {}): Result<List<SongChange>>

  /** Get song tags. */
  suspend fun getTags(onUnreadable: (Throwable) -> Unit = {}): Result<List<Tag>>
}
