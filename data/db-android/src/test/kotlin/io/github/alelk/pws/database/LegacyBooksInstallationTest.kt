package io.github.alelk.pws.database

import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.database.song.SongEntity
import io.github.alelk.pws.database.support.BookMigrationData
import io.github.alelk.pws.database.support.FIRST_VERSION_OF_2X
import io.github.alelk.pws.database.support.OldDatabase
import io.github.alelk.pws.database.support.OldSong
import io.github.alelk.pws.database.support.PwsDb1xDataProvider
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.core.Year
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.transaction.RoTransactionScope
import io.github.alelk.pws.domain.core.transaction.RwTransactionScope
import io.github.alelk.pws.domain.core.transaction.TransactionRunner
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * The books of an old database go into the current one all together or not at all, and the file of the old one stays until they do
 * (plan 2026-12-23, step 21.2). The current database here is in memory: it refuses what `song_numbers` refuses, and its
 * transaction puts back what was there. The same on a real database: `MigrateLegacyDatabaseFileTest`.
 */
class LegacyBooksInstallationTest :
  FunSpec({
    test("an insert that fails in the middle: no book at all, and the file of the old database stays") {
      val old = OldDatabase(13, songs = listOf(OldSong(listOf("PV3300#1")), OldSong(listOf("PV800#1")), OldSong(listOf("PV2001#1"))))
      val current = CurrentBooks(refusedBook = BookId.parse("PV800"))
      val file = File(tempdir(), "pws.3.0.0.db").apply { writeText("favorites") }

      val outcome = migrateLegacyFile(file, FakePreferences(), countAttempt = true) {
        current.install(old)
        MigrationReport()
      }

      outcome.result shouldBe LegacyMigrationOutcome.Result.FAILED_RETRY
      current.books.keys.shouldBeEmpty()
      current.songs.shouldBeEmpty()
      file.readText() shouldBe "favorites"
    }

    test("a number or a song twice in a book is left out before the insert, the first stays") {
      val songs = listOf(
        OldSong(listOf("PV3300#1")),
        OldSong(listOf("PV3300#1")),
        OldSong(listOf("PV3300#2", "PV3300#3")),
        OldSong(listOf("PV3300#3")),
      )
      val current = CurrentBooks()

      current.install(OldDatabase(13, songs = songs))

      current.books.getValue(BookId.parse("PV3300")).songNumbers.associate { it.number to it.songId.value } shouldContainExactly
        mapOf(1 to 1L, 2 to 3L, 3 to 4L)
      current.transactions shouldBe 1
    }

    test("books that cannot be read are reported, none is installed, and the migration goes on") {
      (1..3).forEach { version ->
        withClue("version $version") {
          val current = CurrentBooks()

          current.install(OldDatabase(version, songs = listOf(OldSong(listOf("PV3300#1")))))

          current.telemetry.errors shouldContainExactly listOf("legacy_books_not_read" to mapOf(TelemetryAttr.SOURCE to "pws.old.db"))
          current.books.keys.shouldBeEmpty()
          current.transactions shouldBe 0
        }
      }
    }

    test("the year of a song comes with its book; one that cannot be read is left out, the book comes") {
      (4..13).forEach { version ->
        withClue("version $version") {
          val songs = listOf("1890", "XIX", "", null).mapIndexed { index, year -> OldSong(listOf("PV3300#${index + 1}"), year = year) }
          val current = CurrentBooks()

          current.install(OldDatabase(version, songs = songs))

          current.songs.map { it.year } shouldContainExactly listOf(Year(1890), null, null, null)
        }
      }
    }

    test("a cancellation while the books are read is not an unreadable database") {
      val old = OldDatabase(13)
      val cancelled = object : MigrationDbSource by old {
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
        ) = throw CancellationException("left")
      }
      val current = CurrentBooks()

      shouldThrow<CancellationException> { current.install(cancelled) }
      current.telemetry.errors.shouldBeEmpty()
    }

    test("a cancelled run is not a failed one, and an Error is not a failure of the file") {
      listOf(CancellationException("left"), OutOfMemoryError("no memory")).forEach { thrown ->
        withClue(thrown.toString()) {
          val file = File(tempdir(), "pws.3.0.0.db").apply { writeText("favorites") }
          val attempts = FakePreferences().apply { edit().putInt("attempts:pws.3.0.0.db", LEGACY_MAX_ATTEMPTS - 1).commit() }

          shouldThrow<Throwable> { migrateLegacyFile(file, attempts, countAttempt = true) { throw thrown } } shouldBe thrown
          file.exists() shouldBe true
        }
      }
    }
  })

/** The books of the current database, in memory. Inserting [refusedBook] fails, after the books before it. */
private class CurrentBooks(private val refusedBook: BookId? = null) :
  LegacyBooksTarget,
  TransactionRunner {
  var songs: List<SongEntity> = emptyList()
    private set
  var books: Map<BookId, BookMigrationData> = emptyMap()
    private set
  var transactions = 0
    private set
  private var isInTransaction = false
  val telemetry = RecordedErrors()

  suspend fun install(old: MigrationDbSource) {
    val provider = if (old.version < FIRST_VERSION_OF_2X) PwsDb1xDataProvider(old) else PwsDb2xDataProvider(old)
    installLegacyBooks("pws.old.db", provider, this, this, telemetry)
  }

  override suspend fun insertSongs(songs: List<SongEntity>) {
    check(isInTransaction) { "written outside of a transaction" }
    this.songs += songs
  }

  override suspend fun hasBook(id: BookId): Boolean = id in books

  override suspend fun insertBook(book: BookMigrationData) {
    check(isInTransaction) { "written outside of a transaction" }
    check(book.book.id != refusedBook) { "database or disk is full" }
    check(book.songNumbers.distinctBy { it.number }.size == book.songNumbers.size) { "UNIQUE constraint failed: book_id, number" }
    check(book.songNumbers.distinctBy { it.songId }.size == book.songNumbers.size) { "UNIQUE constraint failed: book_id, song_id" }
    books += book.book.id to book
  }

  override suspend fun <T> inRwTransaction(block: suspend RwTransactionScope.() -> T): T {
    transactions++
    val before = songs to books
    isInTransaction = true
    var isCommitted = false
    try {
      return block(object : RwTransactionScope {}).also { isCommitted = true }
    } finally {
      isInTransaction = false
      if (!isCommitted) {
        songs = before.first
        books = before.second
      }
    }
  }

  override suspend fun <T> inRoTransaction(block: suspend RoTransactionScope.() -> T): T = error("nothing is read in a transaction")

  override suspend fun <T> inRwTransactionKeepingWrites(block: suspend RwTransactionScope.() -> T): T = error("all books or none")
}

private class RecordedErrors : Telemetry {
  val errors = mutableListOf<Pair<String?, Map<String, String>>>()

  override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
    errors += message to attributes
  }

  override fun log(message: String) = Unit

  override fun event(name: String, params: Map<String, Any?>) = Unit

  override fun setUserProperty(key: String, value: String?) = Unit
}
