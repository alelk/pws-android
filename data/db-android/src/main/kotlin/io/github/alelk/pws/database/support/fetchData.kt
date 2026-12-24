package io.github.alelk.pws.database.support

import android.database.Cursor
import io.github.alelk.pws.database.MigrationDbSource
import io.github.alelk.pws.database.catchingFailure
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import timber.log.Timber

/**
 * The rows of [table] as [extractor] reads them. A row that it cannot read is left out and told to [onUnreadable], so that whoever needs all
 * of them knows that these are not; an error of the database itself is a failure of the whole.
 */
@Suppress("LongParameterList") // a query of SQLiteDatabase, and what its rows are
internal suspend fun <T> MigrationDbSource.fetchData(
  collectionName: String,
  table: String,
  columns: Array<String>,
  dbVersion: IntRange,
  selection: String? = null,
  selectionArgs: Array<String>? = null,
  onUnreadable: (Throwable) -> Unit = {},
  extractor: (cursor: Cursor) -> T,
): Result<List<T>> = catchingFailure {
  if (this.version !in dbVersion) {
    Timber.d("skip fetching '$collectionName' from pws database version=$version, path=$path (supported database version: $dbVersion)")
    emptyList()
  } else {
    Timber.i("get '$collectionName' from pws database version=$version, path=$path ...")
    val entities =
      query(false, table, columns, selection, selectionArgs, null, null, null, null)
        .use { cursor ->
          if (!cursor.moveToFirst()) {
            emptyList()
          } else {
            flow {
              do {
                val data = catchingFailure { extractor(cursor) }
                emit(data)
              } while (cursor.moveToNext())
            }.toList()
              .distinct()
              .also { Timber.i("${it.filter { v -> v.isSuccess }.size} '$collectionName' fetched from pws database version=$version, path=$path") }
          }
        }
    val unreadable = entities.mapNotNull { it.exceptionOrNull() }
    unreadable.forEach(onUnreadable)
    val errors = unreadable.distinctBy { it.message }
    if (errors.isNotEmpty()) {
      Timber.e(
        errors.first(),
        "error fetching '$collectionName' from pws database version=$version, path=$path: " +
          errors.take(3).joinToString(",") { it.message.toString() },
      )
    }
    entities.mapNotNull { it.getOrNull() }
  }
}.onFailure { exc -> Timber.e(exc, "error fetching '$collectionName' from pws database version=$version, path=$path: ${exc.message}") }
