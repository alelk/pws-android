package io.github.alelk.pws.database.support

import android.database.Cursor
import io.github.alelk.pws.database.MigrationDbSource
import java.lang.reflect.Proxy

/** A song of an old database, its fields as they are stored. [numbers] are like `PV3300#1`. */
internal data class OldSong(
  val numbers: List<String>,
  val lyric: String = "A lyric",
  val isEdited: Boolean = false,
  val name: String = "A name",
  val author: String? = null,
  val translator: String? = null,
  val composer: String? = null,
  val tonalities: String? = null,
  val year: String? = null,
  val bibleRef: String? = null,
)

/** A tag of an old database, its fields as they are stored. */
internal data class OldTag(
  val id: String,
  val name: String,
  val color: String = "#d3d3d3",
  val isPredefined: Boolean = false,
  val priority: Int = 0,
  val songs: List<String> = emptyList(),
)

/**
 * A database of an older version for a plain JVM: the tables of schema [version] in memory, and as much SQL as the readers of old
 * databases need - `from` with joins by equal columns, `where column=?`. Anything else, and a table or a column that this schema does
 * not have, is an error, as in SQLite.
 *
 * @param favorites numbers in the order of the user
 * @param history numbers with the stored time
 * @param priorities stored priorities of books; the rest have 1. A book named only here has no songs
 * @param damagedTable reading it fails
 */
internal class OldDatabase(
  override val version: Int,
  private val songs: List<OldSong> = emptyList(),
  private val favorites: List<String> = emptyList(),
  private val history: List<Pair<String, String>> = emptyList(),
  private val tags: List<OldTag> = emptyList(),
  private val priorities: Map<String, Int> = emptyMap(),
  private val damagedTable: String? = null,
) : MigrationDbSource {
  private val numbers: List<OldNumber> = songs.flatMapIndexed { index, song ->
    song.numbers.map { OldNumber(id = 0, songId = index + 1L, bookId = it.substringBefore('#'), number = it.substringAfter('#').toInt()) }
  }.mapIndexed { index, number -> number.copy(id = index + 1L) }

  private val books: List<String> = (numbers.map { it.bookId } + priorities.keys).distinct()

  private val tables: Map<String, List<Row>> = if (version < FIRST_VERSION_OF_2X) tablesOf1x() else tablesOf2x()

  override val path: String = "pws.old.db"

  override fun close() = Unit

  override fun query(
    distinct: Boolean,
    table: String,
    columns: Array<String>,
    selection: String?,
    selectionArgs: Array<String>?,
    groupBy: String?,
    having: String?,
    orderBy: String?,
    limit: String?,
  ): Cursor {
    val unsupported = listOfNotNull(groupBy, having, orderBy, limit)
    require(!distinct && unsupported.isEmpty()) { "not supported by this fake: distinct=$distinct $unsupported" }
    val rows = from(table).filter { row -> selection == null || row.matches(selection, selectionArgs.orEmpty().toList()) }
    return cursorOf(rows.map { row -> columns.flatMap { select(it, row) }.toMap() })
  }

  /** The rows of `a as x inner join b as y on x.k=y.k left join …`; a joined row is a map of aliases to the rows of their tables. */
  private fun from(sql: String): List<Map<String, Row?>> {
    val parts = sql.trim().split(Regex("""\s+(?=(?:inner|left)\s+join\s)""", RegexOption.IGNORE_CASE))
    val (firstAlias, firstRows) = tableOf(parts.first())
    return parts.drop(1).fold(firstRows.map { mapOf<String, Row?>(firstAlias to it) }) { joined, part ->
      val match = requireNotNull(JOIN.matchEntire(part.trim())) { "not supported by this fake: $part" }
      val (kind, table, on) = match.destructured
      val (alias, rows) = tableOf(table)
      joined.flatMap { left ->
        val matching = rows.map { left + (alias to it) }.filter { row -> on.split(AND).all { row.areEqual(it) } }
        if (matching.isEmpty() && kind.equals("left", ignoreCase = true)) listOf(left + (alias to null)) else matching
      }
    }
  }

  private fun tableOf(sql: String): Pair<String, List<Row>> {
    val words = sql.trim().split(Regex("""\s+""")).filterNot { it.equals("as", ignoreCase = true) }
    val name = words.first()
    check(name != damagedTable) { "database disk image is malformed" }
    return words.last() to checkNotNull(tables[name]) { "no such table: $name" }
  }

  private fun select(sql: String, row: Map<String, Row?>): List<Pair<String, Any?>> {
    if (sql == "*") return row.values.single().orEmpty().toList()
    val (expression, name) = sql.split(Regex("""\s+as\s+""", RegexOption.IGNORE_CASE))
    val coalesced = COALESCE.matchEntire(expression)
    return listOf(name to if (coalesced == null) row.value(expression) else row.value(coalesced.groupValues[1]) ?: "")
  }

  private fun Map<String, Row?>.value(column: String): Any? {
    val (alias, name) = column.trim().split('.')
    check(alias in this) { "no such column: $column" }
    val row = this[alias] ?: return null
    check(name in row) { "no such column: $column" }
    return row[name]
  }

  private fun Map<String, Row?>.areEqual(condition: String): Boolean {
    val (left, right) = condition.split('=').map { value(it) }
    return left != null && left == right
  }

  private fun Map<String, Row?>.matches(selection: String, args: List<String>): Boolean {
    require(selection.endsWith("=?") && args.size == 1) { "not supported by this fake: $selection" }
    return value(selection.removeSuffix("=?")).toString() == args.single()
  }

  private fun tablesOf1x(): Map<String, List<Row>> {
    val numberIds = numbers.associate { it.toString() to it.id }
    val bookIds = books.withIndex().associate { (index, book) -> book to index + 1L }
    val psalms = songRows(id = "_id", lyric = "text").map { if (version < FIRST_VERSION_WITH_EDITS) it - "edited" else it }
    return buildMap {
      put("books", books.map { mapOf("_id" to bookIds[it], "version" to "1.0", "locale" to "ru", "name" to it, "displayname" to it, "edition" to it) })
      put("bookstatistic", books.map { mapOf("_id" to bookIds[it], "bookid" to bookIds[it], "userpref" to (priorities[it] ?: 1)) })
      put("psalms", psalms)
      put("psalmnumbers", numbers.map { mapOf("_id" to it.id, "number" to it.number, "psalmid" to it.songId, "bookid" to bookIds[it.bookId]) })
      put(
        "favorites",
        favorites.mapIndexed { index, number -> mapOf("_id" to index + 1L, "position" to index + 1, "psalmnumberid" to numberIds.getValue(number)) },
      )
      put(
        "history",
        history.mapIndexed { index, (number, time) -> mapOf("_id" to index + 1L, "psalmnumberid" to numberIds.getValue(number), "accesstimestamp" to time) },
      )
      if (version >= FIRST_VERSION_WITH_TAGS) {
        put("tags", tagRows())
        put("song_number_tags", tags.flatMap { tag -> tag.songs.map { mapOf("song_number_id" to numberIds.getValue(it), "tag_id" to tag.id) } })
      }
    }
  }

  private fun tablesOf2x(): Map<String, List<Row>> {
    val songIds = numbers.associate { it.toString() to it.songId }
    fun ids(number: String): Row = mapOf("song_id" to songIds.getValue(number), "book_id" to number.substringBefore('#'))
    return mapOf(
      "books" to books.map { mapOf("id" to it, "version" to "1.0", "name" to it, "display_short_name" to it, "display_name" to it) },
      "book_statistic" to books.map { mapOf("id" to it, "priority" to (priorities[it] ?: 1)) },
      "songs" to songRows(id = "id", lyric = "lyric"),
      "song_numbers" to numbers.map { mapOf("book_id" to it.bookId, "song_id" to it.songId, "number" to it.number, "priority" to 0) },
      "favorites" to favorites.mapIndexed { index, number -> ids(number) + ("position" to index + 1) },
      "history" to history.mapIndexed { index, (number, time) -> ids(number) + mapOf("id" to index + 1L, "access_timestamp" to time) },
      "tags" to tagRows(),
      "song_tags" to tags.flatMap { tag -> tag.songs.map { mapOf("song_id" to songIds.getValue(it), "tag_id" to tag.id, "priority" to 0) } },
    )
  }

  private fun songRows(id: String, lyric: String): List<Row> = songs.mapIndexed { index, song ->
    mapOf(
      id to index + 1L,
      "version" to "1.0",
      "locale" to "ru",
      "name" to song.name,
      lyric to song.lyric,
      "author" to song.author,
      "translator" to song.translator,
      "composer" to song.composer,
      "tonalities" to song.tonalities,
      "year" to song.year,
      "bibleref" to song.bibleRef,
      "edited" to if (song.isEdited) 1 else 0,
    )
  }

  private fun tagRows(): List<Row> = tags.map {
    mapOf("id" to it.id, "name" to it.name, "priority" to it.priority, "color" to it.color, "predefined" to if (it.isPredefined) 1 else 0)
  }
}

private typealias Row = Map<String, Any?>

private data class OldNumber(val id: Long, val songId: Long, val bookId: String, val number: Int) {
  override fun toString() = "$bookId#$number"
}

/** 2.0.0: its schema has ids of books and songs instead of `psalmnumbers`. */
internal const val FIRST_VERSION_OF_2X = 11
private const val FIRST_VERSION_WITH_EDITS = 4
private const val FIRST_VERSION_WITH_TAGS = 6

private val JOIN = Regex("""(inner|left)\s+join\s+(.+?)\s+on\s+(.+)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val AND = Regex("""\s+and\s+""", RegexOption.IGNORE_CASE)
private val COALESCE = Regex("""COALESCE\((.+), ''\)""", RegexOption.IGNORE_CASE)

/** `MatrixCursor` is a stub on a plain JVM; the readers call only these methods of [Cursor]. */
private fun cursorOf(rows: List<Row>): Cursor {
  var position = -1
  val names = rows.firstOrNull()?.keys.orEmpty().toList()
  fun value(index: Any?) = rows[position][names[index as Int]]
  return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
    when (method.name) {
      "moveToFirst" -> rows.isNotEmpty().also { position = 0 }
      "moveToNext" -> ++position < rows.size
      "getColumnIndex" -> names.indexOf(args.single())
      "getColumnIndexOrThrow" -> names.indexOf(args.single()).also { require(it >= 0) { "column '${args.single()}' does not exist" } }
      "isNull" -> value(args.single()) == null
      "getString" -> value(args.single())?.toString()
      "getInt" -> value(args.single()).toString().toInt()
      "getLong" -> value(args.single()).toString().toLong()
      "close" -> null
      else -> throw UnsupportedOperationException("not supported by this fake: Cursor.${method.name}")
    }
  } as Cursor
}
