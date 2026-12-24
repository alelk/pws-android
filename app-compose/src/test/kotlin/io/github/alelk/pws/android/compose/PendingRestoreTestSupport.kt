package io.github.alelk.pws.android.compose

import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.domain.telemetry.TelemetryAttr
import io.github.alelk.pws.portable.BackupReading
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.RestorePolicy
import io.github.alelk.pws.portable.backup.RestoreReport
import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.github.alelk.pws.portable.model.Song
import io.github.alelk.pws.portable.model.SongNumber
import io.github.alelk.pws.portable.model.Tag
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.datetime.LocalDateTime
import java.io.File
import java.io.IOException

internal const val VERSION = 51

/** The song numbers of each book. */
private val NUMBERS = 1..9

internal val BOOK_1 = BookId.parse("Book-1")
internal val BOOK_2 = BookId.parse("Book-2")

internal infix fun BookId.no(number: Int) = SongNumber(this, number)

internal fun tag(name: String, vararg songs: SongNumber) = Tag(name, Color(1, 2, 3), songs.toSet())

internal fun edit(number: SongNumber, lyric: String) = Song(
  number = number,
  version = Version(1, 0),
  locale = Locale.RU,
  name = "Mine",
  lyric = lyric,
)

internal val METADATA = Backup.Metadata(createdAt = LocalDateTime(2026, 1, 1, 0, 0), source = "old phone")
internal val VIEW_1 = Backup.HistoryEntry(BOOK_1 no 5, LocalDateTime(2026, 1, 2, 11, 0))
internal val VIEW_2 = Backup.HistoryEntry(BOOK_2 no 7, LocalDateTime(2026, 1, 2, 10, 0))

/** Every kind of record, for two books; a tag with songs of both; a tag without songs. */
internal val OLD_PHONE = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_1 no 2, "my edit"), edit(BOOK_2 no 3, "my other edit")),
  favorites = listOf(BOOK_1 no 1, BOOK_2 no 1, BOOK_1 no 3),
  tags = listOf(tag("Mine", BOOK_1 no 1, BOOK_2 no 7), tag("Second only", BOOK_2 no 1), tag("Empty")),
  bookPreferences = listOf(BookPreference(BOOK_1, 9), BookPreference(BOOK_2, 4)),
  history = listOf(VIEW_2, VIEW_1),
  settings = mapOf("app-theme" to "dark"),
)

/** The table "what to apply now / the rest" of the step file for Book-1 installed and Book-2 missing. */
internal val PART_OF_BOOK_1 = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_1 no 2, "my edit")),
  favorites = listOf(BOOK_1 no 1, BOOK_1 no 3),
  tags = listOf(tag("Mine", BOOK_1 no 1), tag("Empty")),
  bookPreferences = listOf(BookPreference(BOOK_1, 9)),
  history = listOf(VIEW_1),
  settings = mapOf("app-theme" to "dark"),
)

internal val REST_OF_BOOK_2 = Backup(
  metadata = METADATA,
  songs = listOf(edit(BOOK_2 no 3, "my other edit")),
  favorites = listOf(BOOK_2 no 1),
  tags = listOf(tag("Mine", BOOK_2 no 7), tag("Second only", BOOK_2 no 1)),
  bookPreferences = listOf(BookPreference(BOOK_2, 4)),
  history = listOf(VIEW_2),
)

/** The user's records of a backup, one line each: `null` and an empty list are the same, the order does not matter. */
internal fun Backup.records(): List<String> = buildList {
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

internal fun SongNumber.text() = "$bookId/$number"

internal fun Backup.toText(): String = BackupService().writeAsString(this)

internal fun Backup.toBytes(): ByteArray = toText().toByteArray(Charsets.UTF_8)

/** [toText] with one more favorite, which no version can read. */
internal fun Backup.toTextWithBadRecord(): String {
  val text = toText()
  return text.replace("\nfavorites:\n", "\nfavorites:\n- bookId: \"Book-1\"\n  number: 0\n").also { it shouldNotBe text }
}

/** The report of a restore that has found everything in the catalogue. */
internal fun foundWhole(copy: Backup) = RestoreReport(
  songs = copy.songs.orEmpty().size,
  favorites = copy.favorites.orEmpty().size,
  tags = copy.tags.orEmpty().size,
  bookPreferences = copy.bookPreferences.orEmpty().size,
  history = copy.history.orEmpty().size,
  themeRestored = copy.settings.orEmpty().isNotEmpty(),
)

/** Null when there is no such file: "absent" and "different" are both a failed comparison, not a crash of the test. */
internal fun File.bytes(): List<Byte>? = if (isFile) readBytes().toList() else null

internal fun File.backup(): Backup? = if (isFile) BackupService().readFromString(readText(Charsets.UTF_8)) else null

/** The new phone: its folder, its database (what is installed, what the user has, what was restored), its telemetry. */
internal class Phone(private val dir: File, books: Set<BookId> = emptySet()) {
  val pending = File(dir, "pending_user_restore.yaml")
  val original = File(dir, "pending_user_restore.original.yaml")

  /** The rest, written before the restore; means nothing to the next launch. */
  val stagedRest = File(dir, "pending_user_restore.rest-next.yaml")
  fun unreadable(version: Int, copy: Int? = null) = File(dir, "pending_user_restore.unreadable-$version${copy?.let { "-$it" }.orEmpty()}.yaml")

  val installed = books.toMutableSet()
  var own = Backup()

  /** What was committed to the database, in order. */
  val restored = mutableListOf<Backup>()

  /** Whose word counted in each of [restored]. */
  val policies = mutableListOf<RestorePolicy>()

  /** The parameters of every `backup_restore` event, as they came. */
  val events = mutableListOf<Map<String, Any?>>()

  /** Labels of the recorded errors. */
  val errors = mutableListOf<String?>()

  /** `stage` of the recorded errors, in the same order. */
  val stages = mutableListOf<String?>()

  var onInstalledBooks: suspend () -> Unit = {}
  var onExportOwn: suspend () -> Unit = {}

  /** Runs inside the transaction: an exception here rolls it back. */
  var onRestore: suspend (Backup) -> Unit = {}

  /** What the restore has found in the catalogue; by default - everything. */
  var report: (Backup) -> RestoreReport = ::foundWhole

  /** Runs right after the commit. */
  var onRestored: suspend () -> Unit = {}

  /** The songs that the installed editions do not have. */
  val missing = mutableSetOf<SongNumber>()

  /** Runs when the app asks for what is committed to be forced to the disk. */
  var onMakeDurable: suspend () -> Unit = {}

  private fun database(isOpen: Boolean = true) = PendingRestore.Database(
    installedBooks = {
      onInstalledBooks()
      installed.toSet()
    },
    numbersOf = { book ->
      check(book in installed) { "asked for the numbers of $book, which is not installed" }
      NUMBERS.toSet() - missing.filter { it.bookId == book }.map { it.number }.toSet()
    },
    exportOwn = {
      onExportOwn()
      own
    },
    restore = { copy, policy ->
      onRestore(copy)
      restored += copy
      policies += policy
      onRestored()
      report(copy)
    },
    makeDurable = { onMakeDurable() },
    isOpen = { isOpen },
  )
  private val telemetry = object : Telemetry {
    override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
      errors += message
      stages += attributes[TelemetryAttr.STAGE]
    }
    override fun log(message: String) = Unit
    override fun event(name: String, params: Map<String, Any?>) {
      name shouldBe "backup_restore"
      events += params
    }
    override fun setUserProperty(key: String, value: String?) = Unit
  }

  /** The app process of [version], with the production reader and writer. */
  fun app(version: Int = VERSION) = PendingRestore(dir, version, database(), telemetry)

  /** The app before the database is opened, or whose database does not open. */
  fun appWithoutDatabase() = PendingRestore(dir, VERSION, database(isOpen = false), telemetry)

  fun appWithFullDisk(): PendingRestore {
    val write: (File, ByteArray) -> Unit = { _, _ -> throw IOException("no space left") }
    return PendingRestore(dir, VERSION, database(), telemetry, write = write)
  }

  /** What is written loses its end, and nobody says so. */
  fun appWhoseDiskLies(): PendingRestore {
    val write: (File, ByteArray) -> Unit = { file, bytes -> writeDurably(file, bytes.copyOf(bytes.size / 2)) }
    return PendingRestore(dir, VERSION, database(), telemetry, write = write)
  }

  fun appThatCannotRead(version: Int, error: Throwable = IllegalArgumentException("bad property")): PendingRestore {
    val read: (String) -> BackupReading = { throw error }
    return PendingRestore(dir, version, database(), telemetry, read = read)
  }

  /**
   * The app whose process is killed at [point]: 0 - before its first write, 1 - after it, 2 - before the second one...
   * [Killed] is an `Error`, so nothing in the app runs after it, just like after a real kill.
   */
  fun appKilledAt(point: Int): PendingRestore {
    var passed = 0
    val survive = { if (passed++ == point) throw Killed() }
    val write: (File, ByteArray) -> Unit = { file, bytes ->
      survive()
      writeDurably(file, bytes)
      survive()
    }
    return PendingRestore(dir, VERSION, database(), telemetry, write = write)
  }

  /** Is there a file with exactly this copy, under whatever name? */
  fun keeps(copy: Backup): Boolean = files().values.any { it == copy.toBytes().toList() }

  fun files(): Map<String, List<Byte>?> = dir.listFiles().orEmpty().associate { it.name to it.bytes() }

  /** A copy comes from the cloud to this version of the app. */
  fun accept(backup: Backup) = app().accept(backup.toBytes())

  /** The user picks a file with [copy]. */
  suspend fun import(copy: Backup, app: PendingRestore = app()): ImportedBackup = app.import(copy.toText())

  /** The copy that goes to the cloud or to a file. */
  suspend fun export(app: PendingRestore = app()): Backup = app.exportWithPending { own }

  /** What 3.4.0-3.8.1 leaves behind: the whole copy under the released name and nothing next to it. */
  fun leaveFileOf381(backup: Backup) = pending.writeBytes(backup.toBytes())

  /** One start of the app: the order is the one of the application - [PendingRestore.prepare] before anything else. */
  suspend fun launchApp(app: PendingRestore = app()): PendingRestore {
    app.prepare()
    app.apply()
    return app
  }
}

internal class Killed : Error("the process was killed")

internal typealias Act = suspend (PendingRestore) -> Unit
internal typealias Check = suspend (Phone, Int) -> Unit

/**
 * Kills the app at every point of [act] in turn, each time on a new [phone], and hands the phone to [check]. Ends when
 * [act] gets through alive; returns the number of points, for a floor.
 */
internal suspend fun killAtEveryWrite(phone: suspend () -> Phone, act: Act, check: Check): Int {
  var point = 0
  while (true) {
    val killed = phone()
    val survived = try {
      act(killed.appKilledAt(point))
      true
    } catch (_: Killed) {
      false
    }
    if (survived) return point
    check(killed, point)
    point++
  }
}
