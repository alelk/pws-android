package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.github.alelk.pws.portable.model.Song
import io.github.alelk.pws.portable.model.SongNumber
import io.github.alelk.pws.portable.model.Tag
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDateTime
import java.io.File
import java.io.IOException

/**
 * Lock L1 of plan 2026-12-23 (step 17): data from the old phone is applied **once per book**, nothing is deleted on an
 * error, and every error is recorded. The mine: "P2 is fixed, but after an update from 3.8.1 the old file is either
 * applied once more and rolls the user's edits back, or is thrown away unapplied".
 *
 * Pure JVM: a temporary folder instead of `filesDir`, a fake database ([Phone]). `xtest … PENDING(17.2)` are the
 * demanding locks: each was proven red on the code of 17.1 (lines in the step file). 17.2 turns `xtest` into `test`
 * and must not touch an expectation.
 *
 * File names are literals on purpose: a renamed file is a lost file for the next version.
 */
class PendingRestoreTest :
  FunSpec({

    // ---- guards: true today, must stay true ----

    test("guard: an accepted copy lies in the file byte for byte") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("guard: no books installed - nothing is touched") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)

      phone.launchApp()

      phone.restored.shouldBeEmpty()
      phone.errors.shouldBeEmpty()
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("guard: every book is installed - one pass applies everything and the file is gone") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)

      phone.launchApp()
      phone.launchApp()

      phone.restored.map { it.records() } shouldContainExactly listOf(OLD_PHONE.records())
      phone.errors.shouldBeEmpty()
      phone.pending.exists() shouldBe false
    }

    test("guard: a cancelled restore is rethrown, is not an error, and leaves the file for the next pass") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = { throw CancellationException("cancelled") }

      shouldThrow<CancellationException> { phone.app().apply() }

      phone.errors.shouldBeEmpty()
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      phone.onRestore = {}
      phone.launchApp()
      phone.restored.size shouldBe 1
    }

    // ---- once per book ----

    // PENDING(17.2)
    xtest("one of two books: the first pass applies its part, the second does not restore at all [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.pending.backup()?.metadata shouldBe OLD_PHONE.metadata
        phone.errors.shouldBeEmpty()
      }
    }

    // PENDING(17.2)
    xtest("pair: the second book is installed - its part comes, file gone, original intact [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      val app = phone.launchApp()

      phone.installed += BOOK_2
      app.apply()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
        phone.pending.exists() shouldBe false
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    // PENDING(17.2)
    xtest("a book that got installed during the restore keeps its records in the file [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      // Its songs were not in the catalogue when the transaction looked for them.
      phone.onRestore = { phone.installed += BOOK_2 }

      val app = phone.launchApp()
      withClue("after the pass during which Book-2 got installed") {
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }

      app.apply()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
    }

    // PENDING(17.2)
    xtest("a missing book named only in a tag keeps the file [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(Backup(favorites = listOf(BOOK_1 no 1), tags = listOf(tag("Mine", BOOK_1 no 1, BOOK_2 no 7))))

      phone.launchApp()

      phone.pending.backup()?.records() shouldBe Backup(tags = listOf(tag("Mine", BOOK_2 no 7))).records()
    }

    // PENDING(17.2)
    xtest("a missing book named only in the book preferences keeps the file [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(Backup(favorites = listOf(BOOK_1 no 1), bookPreferences = listOf(BookPreference(BOOK_2, 4))))

      phone.launchApp()

      phone.pending.backup()?.records() shouldBe Backup(bookPreferences = listOf(BookPreference(BOOK_2, 4))).records()
    }

    // ---- nothing is lost on an error, and the error is seen ----

    // PENDING(17.2)
    xtest("a refused restore: the file is the same byte for byte, the error is recorded [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = { error("Backup restore failed (tags)") }

      phone.launchApp()
      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_refused")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }

      phone.onRestore = {}
      phone.launchApp()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    // PENDING(17.2)
    xtest("the rest could not be written: the file is as it was and the next pass repeats [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      phone.launchApp(phone.appWithFullDisk())
      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }

      phone.launchApp()
      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    // Two ways for an unreadable file to be there. The phone has a record of the file and both books: a version that
    // returned the file without its `original` would take it for "already applied by 3.8.1" and throw it away.
    listOf<Pair<String, (Phone) -> Unit>>(
      "accepted by this version" to { it.accept(OLD_PHONE) },
      "left by 3.8.1" to { it.leaveFileOf381(OLD_PHONE) },
    ).forEach { (origin, arrive) ->
      // PENDING(17.2)
      xtest("an unreadable file ($origin) is put aside, recorded, applied by the next version [PENDING(17.2)]") {
        val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
        phone.own = Backup(favorites = listOf(BOOK_1 no 1))
        arrive(phone)

        repeat(2) { launch ->
          phone.launchApp(phone.appThatCannotRead(version = VERSION))
          withClue("version $VERSION, launch ${launch + 1}") {
            assertSoftly {
              phone.errors shouldBe listOf("pending_restore_unreadable")
              phone.unreadable(VERSION).bytes() shouldBe OLD_PHONE.toBytes().toList()
              phone.pending.exists() shouldBe false
            }
          }
        }
        phone.restored.shouldBeEmpty()

        phone.launchApp(phone.app(version = VERSION + 1))
        withClue("version ${VERSION + 1}") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf(OLD_PHONE.records())
            phone.pending.exists() shouldBe false
            phone.unreadable(VERSION).exists() shouldBe false
            phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
          }
        }
      }
    }

    // ---- a file left by 3.4.0-3.8.1: no `original` next to it ----

    // PENDING(17.2)
    xtest("a file of 3.8.1 whose records are in the database becomes the rest, nothing is restored [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      // Applied by an earlier launch of 3.8.1; then the user went on editing the song and removed the rest.
      phone.own = Backup(songs = listOf(edit(BOOK_1 no 2, "edited on the new phone")), favorites = listOf(BOOK_1 no 1))

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    // PENDING(17.2)
    xtest("one record of any kind is enough to see that 3.8.1 has applied its file [PENDING(17.2)]") {
      val evidence = mapOf(
        "favorite" to Backup(favorites = PART_OF_BOOK_1.favorites),
        "view" to Backup(history = PART_OF_BOOK_1.history),
        "edited song" to Backup(songs = PART_OF_BOOK_1.songs),
        "tag name" to Backup(tags = listOf(tag("Mine"))),
      )
      assertSoftly {
        evidence.forEach { (kind, own) ->
          val phone = Phone(tempdir(), setOf(BOOK_1))
          phone.leaveFileOf381(OLD_PHONE)
          phone.own = own
          phone.launchApp()
          withClue("only a $kind is left on the phone") { phone.restored.size shouldBe 0 }
        }
      }
    }

    // PENDING(17.2)
    xtest("pair: a file of 3.8.1 none of whose records is in the database is applied, once [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = Backup(favorites = listOf(BOOK_1 no 4), tags = listOf(tag("Another", BOOK_1 no 4)))

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    // ---- a pass never throws ----

    // PENDING(17.2)
    xtest("the installed books cannot be read: the pass does not throw, the error is recorded [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onInstalledBooks = { throw IOException("database is not open") }

      shouldNotThrowAny { phone.launchApp() }

      phone.errors shouldBe listOf("pending_restore_failed")
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    // PENDING(17.2)
    xtest("the file cannot be read from the disk: not thrown, not deleted, not taken for a bad copy [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)
      // A folder in place of the file: it exists, and reading it is an IOException on every OS and for any user.
      phone.pending.delete()
      phone.pending.mkdir()

      shouldNotThrowAny { phone.launchApp() }

      assertSoftly {
        phone.pending.exists() shouldBe true
        phone.unreadable(VERSION).exists() shouldBe false
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.restored.shouldBeEmpty()
      }
    }

    // PENDING(17.2)
    xtest("prepare cannot compare a file of 3.8.1 with the database: no throw, no `original` [PENDING(17.2)]") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.onExportOwn = { throw IOException("database is not open") }

      shouldNotThrowAny { phone.app().prepare() }

      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
        // An `original` here would tell the next launch "nothing of this file has been applied".
        phone.original.bytes().shouldBeNull()
      }
    }

    // PENDING(17.2)
    xtest("a pass cancelled after the restore has committed: the file is already the rest [PENDING(17.2)]") {
      runTest {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        val pass = launch { phone.app().apply() }
        phone.onRestored = { pass.cancel() }
        phone.onInstalledBooks = { yield() } // a real query suspends: the next one notices the cancellation

        pass.join()

        assertSoftly {
          pass.isCancelled shouldBe true
          phone.restored.size shouldBe 1
          phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
          phone.errors.shouldBeEmpty()
        }
      }
    }
  })

private const val VERSION = 51

private val BOOK_1 = BookId.parse("Book-1")
private val BOOK_2 = BookId.parse("Book-2")

private infix fun BookId.no(number: Int) = SongNumber(this, number)

private fun tag(name: String, vararg songs: SongNumber) = Tag(name, Color(1, 2, 3), songs.toSet())

private fun edit(number: SongNumber, lyric: String) = Song(
  number = number,
  version = Version(1, 0),
  locale = Locale.RU,
  name = "Mine",
  lyric = lyric,
)

private val METADATA = Backup.Metadata(createdAt = LocalDateTime(2026, 1, 1, 0, 0), source = "old phone")
private val VIEW_1 = Backup.HistoryEntry(BOOK_1 no 5, LocalDateTime(2026, 1, 2, 11, 0))
private val VIEW_2 = Backup.HistoryEntry(BOOK_2 no 7, LocalDateTime(2026, 1, 2, 10, 0))

/** Every kind of record, for two books; a tag with songs of both; a tag without songs. */
private val OLD_PHONE = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_1 no 2, "my edit"), edit(BOOK_2 no 3, "my other edit")),
  favorites = listOf(BOOK_1 no 1, BOOK_2 no 1, BOOK_1 no 3),
  tags = listOf(tag("Mine", BOOK_1 no 1, BOOK_2 no 7), tag("Second only", BOOK_2 no 1), tag("Empty")),
  bookPreferences = listOf(BookPreference(BOOK_1, 9), BookPreference(BOOK_2, 4)),
  history = listOf(VIEW_2, VIEW_1),
  settings = mapOf("app-theme" to "dark"),
)

/** The table "what to apply now / the rest" of the step file for Book-1 installed and Book-2 missing. */
private val PART_OF_BOOK_1 = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_1 no 2, "my edit")),
  favorites = listOf(BOOK_1 no 1, BOOK_1 no 3),
  tags = listOf(tag("Mine", BOOK_1 no 1), tag("Empty")),
  bookPreferences = listOf(BookPreference(BOOK_1, 9)),
  history = listOf(VIEW_1),
  settings = mapOf("app-theme" to "dark"),
)

private val REST_OF_BOOK_2 = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_2 no 3, "my other edit")),
  favorites = listOf(BOOK_2 no 1),
  tags = listOf(tag("Mine", BOOK_2 no 7), tag("Second only", BOOK_2 no 1)),
  bookPreferences = listOf(BookPreference(BOOK_2, 4)),
  history = listOf(VIEW_2),
)

/** The user's records of a backup, one line each: `null` and an empty list are the same, the order does not matter. */
private fun Backup.records(): List<String> = buildList {
  songs.orEmpty().forEach { add("edit ${it.number.text()} ${it.lyric}") }
  favorites.orEmpty().forEach { add("favorite ${it.text()}") }
  tags.orEmpty().forEach { tag ->
    add("tag ${tag.name} ${tag.color}")
    tag.songs.forEach { add("tag ${tag.name} on ${it.text()}") }
  }
  bookPreferences.orEmpty().forEach { add("priority ${it.bookId}=${it.preference}") }
  history.orEmpty().forEach { add("view ${it.songNumber.text()} at ${it.accessTimestamp}") }
  settings.orEmpty().forEach { (key, value) -> add("setting $key=$value") }
}.sorted()

private fun SongNumber.text() = "$bookId/$number"

private fun Backup.toBytes(): ByteArray = BackupService().writeAsString(this).toByteArray(Charsets.UTF_8)

/** Null when there is no such file: "absent" and "different" are both a failed comparison, not a crash of the test. */
private fun File.bytes(): List<Byte>? = if (isFile) readBytes().toList() else null

private fun File.backup(): Backup? = if (isFile) BackupService().readFromString(readText(Charsets.UTF_8)) else null

/** The new phone: its folder, its database (what is installed, what the user has, what was restored), its telemetry. */
private class Phone(private val dir: File, books: Set<BookId> = emptySet()) {
  val pending = File(dir, "pending_user_restore.yaml")
  val original = File(dir, "pending_user_restore.original.yaml")
  fun unreadable(version: Int) = File(dir, "pending_user_restore.unreadable-$version.yaml")

  val installed = books.toMutableSet()
  var own = Backup()

  /** What was committed to the database, in order. */
  val restored = mutableListOf<Backup>()

  /** Labels of the recorded errors. */
  val errors = mutableListOf<String?>()

  var onInstalledBooks: suspend () -> Unit = {}
  var onExportOwn: suspend () -> Unit = {}

  /** Runs inside the transaction: an exception here rolls it back. */
  var onRestore: suspend (Backup) -> Unit = {}

  /** Runs right after the commit. */
  var onRestored: () -> Unit = {}

  private val installedBooks: suspend () -> Set<BookId> = {
    onInstalledBooks()
    installed.toSet()
  }
  private val exportOwn: suspend () -> Backup = {
    onExportOwn()
    own
  }
  private val restore: suspend (Backup) -> Unit = {
    onRestore(it)
    restored += it
    onRestored()
  }
  private val telemetry = object : Telemetry {
    override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
      errors += message
    }
    override fun log(message: String) = Unit
    override fun event(name: String, params: Map<String, Any?>) = Unit
    override fun setUserProperty(key: String, value: String?) = Unit
  }

  /** The app process of [version], with the production reader and writer. */
  fun app(version: Int = VERSION) = PendingRestore(dir, version, installedBooks, exportOwn, restore, telemetry)

  fun appWithFullDisk(): PendingRestore {
    val write: (File, ByteArray) -> Unit = { _, _ -> throw IOException("no space left") }
    return PendingRestore(dir, VERSION, installedBooks, exportOwn, restore, telemetry, write = write)
  }

  fun appThatCannotRead(version: Int): PendingRestore {
    val read: (String) -> Backup = { throw IllegalArgumentException("unknown property") }
    return PendingRestore(dir, version, installedBooks, exportOwn, restore, telemetry, read = read)
  }

  /** A copy comes from the cloud to this version of the app. */
  fun accept(backup: Backup) = app().accept(backup.toBytes())

  /** What 3.4.0-3.8.1 leaves behind: the whole copy under the released name and nothing next to it. */
  fun leaveFileOf381(backup: Backup) = pending.writeBytes(backup.toBytes())

  /** One start of the app: the order is the one of the application - [PendingRestore.prepare] before anything else. */
  suspend fun launchApp(app: PendingRestore = app()): PendingRestore {
    app.prepare()
    app.apply()
    return app
  }
}
