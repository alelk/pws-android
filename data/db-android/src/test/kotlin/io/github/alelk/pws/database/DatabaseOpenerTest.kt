package io.github.alelk.pws.database

import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import androidx.room.RoomDatabase
import io.github.alelk.pws.database.security.DatabaseKey
import io.github.alelk.pws.database.security.DatabaseKeys
import io.github.alelk.pws.database.security.Installation
import io.github.alelk.pws.database.security.Keystore
import io.github.alelk.pws.database.security.STORED_PASSPHRASE
import io.github.alelk.pws.database.security.Stored
import io.github.alelk.pws.database.security.V1
import io.github.alelk.pws.database.security.V1_PASSPHRASE
import io.github.alelk.pws.database.security.withoutConstructor
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * Lock L7 (plan 2026-12-23, step 20): what a launch comes to when the database does not open, and "start afresh".
 *
 * The mine: a database that does not open is a crash at every launch; and the way out of it loses the database, or the copy
 * of the user's data, when it is cut off half-way.
 */
class DatabaseOpenerTest :
  FunSpec({

    context("opening") {
      test("a database is opened once and remembered") {
        val phone = Phone(tempdir())
        val first = phone.launch()
        first.shouldBeInstanceOf<Seen.Opened>()
        phone.launch().shouldBeInstanceOf<Seen.Opened>().database shouldBeSameInstanceAs first.database
        phone.made.size shouldBe 1
      }

      test("two calls at the same time open it once") {
        val phone = Phone(tempdir()).apply { openingTakesMs = 100 }
        val start = CountDownLatch(1)
        val seen = arrayOfNulls<Seen>(2)
        val callers = seen.indices.map { i ->
          thread {
            start.await()
            seen[i] = phone.launch()
          }
        }
        start.countDown()
        callers.forEach { it.join() }
        phone.made.size shouldBe 1
        seen.toList() shouldBe List(2) { Seen.Opened(phone.made.single()) }
      }

      test("a clean install: the directory is made, then the database") {
        val phone = Phone(tempdir(), stored = Stored.None, hasDatabase = false)
        phone.databases.deleteRecursively()
        phone.launch().shouldBeInstanceOf<Seen.Opened>()
        phone.main.exists() shouldBe true
      }

      test("the passphrase that has opened it is remembered with it, and only then") {
        val phone = Phone(tempdir())
        phone.opener.opened shouldBe null
        phone.launch()
        phone.opener.opened?.passphrase?.decodeToString() shouldBe STORED_PASSPHRASE
        phone.opener.opened?.database shouldBeSameInstanceAs phone.made.single()
      }

      test("an empty file is not a database, one byte is") {
        val phone = Phone(tempdir(), hasDatabase = false)
        val files = DatabaseFiles(phone.main)
        files.exists() shouldBe false
        phone.main.writeBytes(ByteArray(0))
        files.exists() shouldBe false
        phone.main.writeBytes(ByteArray(1))
        files.exists() shouldBe true
      }
    }

    context("a database that does not open") {
      test("is an answer with a reason, whether it fails when it is made or when it is first asked") {
        val reasons = listOf(
          withoutConstructor<SQLiteFullException>() to Reason.NoSpace,
          withoutConstructor<SQLiteNotADatabaseException>() to Reason.Unreadable,
          withoutConstructor<SQLiteDatabaseCorruptException>() to Reason.Unreadable,
          IllegalStateException("Room cannot verify the data integrity") to Reason.Unreadable,
        )
        assertSoftly {
          reasons.forEach { (error, reason) ->
            withClue(error.javaClass.simpleName) {
              Phone(tempdir()).apply { failsToAnswer = error }.launch() shouldBe Seen.Failed(reason)
              Phone(tempdir()).apply { failsToBeMade = error }.launch() shouldBe Seen.Failed(reason)
            }
          }
        }
      }

      test("without a passphrase it is not even tried, and the reason is that of the passphrase") {
        assertSoftly {
          mapOf(Keystore.HasAnotherKey to Reason.KeyLost, Keystore.KeyUnrecoverable to Reason.KeyUnavailable).forEach { (keystore, reason) ->
            val phone = Phone(tempdir(), keystore = keystore)
            val before = phone.files()
            withClue(keystore) {
              phone.launch() shouldBe Seen.Failed(reason)
              phone.made.shouldBeEmpty()
              phone.files() shouldBe before
            }
          }
        }
      }

      test("Keystore has no key of the stored passphrase, and the older one opens the database: it is open, nothing is written") {
        val phone = Phone(tempdir(), keystore = Keystore.HasNoKey, v1 = V1.Readable).apply { encryptWith(V1_PASSPHRASE) }
        val before = phone.files() to phone.installation.snapshot()
        repeat(2) {
          phone.launch().shouldBeInstanceOf<Seen.Opened>()
          phone.opener.opened?.passphrase?.decodeToString() shouldBe V1_PASSPHRASE
          phone.files() to phone.installation.snapshot() shouldBe before
          phone.restart()
        }
      }

      test("and the older one is not that of the database: the stored one may come back, so this is not a file that cannot be read") {
        val phone = Phone(tempdir(), keystore = Keystore.HasNoKey, v1 = V1.Readable, failures = 3)
        val before = phone.files() to phone.installation.snapshot()

        phone.launch() shouldBe Seen.Failed(Reason.KeyUnavailable)

        phone.made.map { it.passphrase to it.isClosed } shouldBe listOf(V1_PASSPHRASE to true)
        phone.files() to phone.installation.snapshot() shouldBe before
        phone.restart()
        phone.launch().shouldBeInstanceOf<Seen.Opened>().database.passphrase shouldBe STORED_PASSPHRASE
      }

      test("the pair: the stored passphrase is lost for good, and the older one opens nothing: the file cannot be read") {
        val phone = Phone(tempdir(), keystore = Keystore.HasAnotherKey, v1 = V1.Readable)
        phone.launch() shouldBe Seen.Failed(Reason.Unreadable)
      }

      test("the older passphrase opens the database, and the disk is full: no space") {
        val phone = Phone(tempdir(), keystore = Keystore.HasNoKey, v1 = V1.Readable).apply { encryptWith(V1_PASSPHRASE) }
        phone.failsToAnswer = withoutConstructor<SQLiteFullException>()
        phone.launch() shouldBe Seen.Failed(Reason.NoSpace)
      }

      test("a clean install with a full disk: no space, and no database with a passphrase nobody has kept") {
        val phone = Phone(tempdir(), stored = Stored.None, hasDatabase = false)
        phone.installation.storage.canWrite = false
        phone.launch() shouldBe Seen.Failed(Reason.NoSpace)
        phone.main.exists() shouldBe false
        phone.installation.storage.canWrite = true
        phone.launch().shouldBeInstanceOf<Seen.Opened>()
      }

      test("is closed and not remembered: trying again opens a new one without a restart") {
        val phone = Phone(tempdir()).apply { failsToAnswer = withoutConstructor<SQLiteFullException>() }
        phone.launch() shouldBe Seen.Failed(Reason.NoSpace)
        phone.made.map { it.isClosed } shouldBe listOf(true)
        phone.failsToAnswer = null
        phone.launch() shouldBe Seen.Opened(phone.made.last())
        phone.made.map { it.isClosed } shouldBe listOf(true, false)
      }

      test("a failure to close it does not hide the reason") {
        val phone = Phone(tempdir()).apply {
          failsToAnswer = withoutConstructor<SQLiteFullException>()
          failsToClose = IllegalStateException("already closed")
        }
        phone.launch() shouldBe Seen.Failed(Reason.NoSpace)
      }

      test("any other error is temporary, and so is a passphrase that throws instead of answering") {
        val errors = listOf(
          withoutConstructor<SQLiteDiskIOException>(),
          withoutConstructor<SQLiteCantOpenDatabaseException>(),
          withoutConstructor<SQLiteDatabaseLockedException>(),
          IllegalStateException("Connection pool is closed"),
          IOException("no answer"),
        )
        assertSoftly {
          errors.forEach { error ->
            withClue(error.toString()) { Phone(tempdir()).apply { failsToAnswer = error }.launch() shouldBe Seen.Failed(Reason.KeyUnavailable) }
          }
          val noKeys = opener(Phone(tempdir()), keys = { throw errors.last() }).open()
          noKeys.shouldBeInstanceOf<DatabaseOpening.Failed>().reason shouldBe DatabaseFailure.KeyUnavailable
        }
      }

      test("an error wrapped in another one is seen") {
        val wrapped = IllegalStateException("cannot open", IOException(withoutConstructor<SQLiteFullException>()))
        Phone(tempdir()).apply { failsToAnswer = wrapped }.launch() shouldBe Seen.Failed(Reason.NoSpace)
      }

      test("the refusals of Room are told by their words, and Room still says them") {
        val room = checkNotNull(RoomDatabase::class.java.getResource("/androidx/room/BaseRoomConnectionManager.class"))
          .readBytes().toString(Charsets.ISO_8859_1)
        assertSoftly {
          REFUSALS_OF_ROOM.forEach { words ->
            withClue(words) {
              room shouldContain words
              val refused = IllegalStateException("$words: expected 1, found 2")
              Phone(tempdir()).apply { failsToAnswer = refused }.launch() shouldBe Seen.Failed(Reason.Unreadable)
            }
          }
        }
      }

      test("the answer carries what has happened") {
        val error = withoutConstructor<SQLiteFullException>()
        val phone = Phone(tempdir()).apply { failsToAnswer = error }
        phone.opener.open().shouldBeInstanceOf<DatabaseOpening.Failed>().cause shouldBeSameInstanceAs error
      }

      test("an Error is not an answer: it gets out, and what has been made is closed") {
        val phone = Phone(tempdir()).apply { failsToAnswer = UnsatisfiedLinkError("no sqlcipher") }
        phone.launch() shouldBe Seen.Crashed("UnsatisfiedLinkError")
        phone.made.map { it.isClosed } shouldBe listOf(true)
        phone.opener.opened shouldBe null
      }

      test("its files stay as they were") {
        val phone = Phone(tempdir()).apply { failsToAnswer = withoutConstructor<SQLiteNotADatabaseException>() }
        val before = phone.files()
        phone.launch().shouldNotBeOpened()
        phone.files() shouldBe before
      }
    }

    context("start afresh") {
      /** The two reasons that offer it at once: the passphrase is lost; it is there and the file is damaged. */
      fun phones() = listOf(
        Phone(tempdir(), keystore = Keystore.HasAnotherKey),
        Phone(tempdir()).apply { damage() },
      )

      test("first the copy is handed over: the old database is in place, no new one is made yet") {
        phones().forEach { phone ->
          phone.launch()
          val (before, madeBefore) = phone.files() to phone.made.size
          val atHandOver = mutableListOf<Pair<Map<String, String>, Int>>()
          phone.startAfresh(saveCopy = { atHandOver += phone.files() to phone.made.size }).shouldBeInstanceOf<Seen.Opened>()
          atHandOver shouldContainExactly listOf(before to madeBefore)
        }
      }

      test("every file of the old database stays byte for byte; the new one has a new passphrase") {
        phones().forEach { phone ->
          phone.launch()
          val old = phone.files()
          old.size shouldBe OLD_FILES
          phone.startAfresh().shouldBeInstanceOf<Seen.Opened>().database.passphrase shouldNotBe STORED_PASSPHRASE
          phone.lostFrom(old).shouldBeEmpty()
          phone.main.readText() shouldNotBe old.getValue("pws.db")
          phone.restart()
          phone.launch().shouldBeInstanceOf<Seen.Opened>()
        }
      }

      test("the old stored passphrase and its key stay, the new key has another alias") {
        phones().forEach { phone ->
          phone.launch()
          phone.startAfresh()
          phone.installation.keepsFirstValueAndItsKey() shouldBe true
          (phone.installation.vault.keys.keys - DatabaseKeys.KEYSTORE_ALIAS).size shouldBe 1
        }
      }

      test("the copy could not be handed over: nothing has happened") {
        phones().forEach { phone ->
          phone.launch()
          val before = Triple(phone.files(), phone.installation.snapshot(), phone.made.size)
          runCatching { phone.startAfresh(saveCopy = { error("no space for the copy") }) }.getOrNull().shouldNotBeOpened()
          Triple(phone.files(), phone.installation.snapshot(), phone.made.size) shouldBe before
        }
      }

      test("cut off at any file: no file is lost, and none is left where SQLite would delete it") {
        for (failAt in 1..OLD_FILES) {
          phones().forEach { phone ->
            phone.launch()
            val old = phone.files()
            var renames = 0
            val cutOff = runCatching { phone.startAfresh(rename = { from, to -> ++renames < failAt && from.renameTo(to) }) }.getOrNull()
            withClue("cut off at file $failAt") {
              phone.lostFrom(old).shouldBeEmpty()
              cutOff.shouldNotBeOpened()
              renames shouldBe failAt
              // SQLite deletes a -wal it finds next to a database that is not there: `pws.db` goes last
              if (!phone.main.exists()) phone.databases.list().orEmpty().filter { it.startsWith("pws.db") }.shouldBeEmpty()

              phone.restart()
              phone.startAfresh().shouldBeInstanceOf<Seen.Opened>()
              phone.lostFrom(old).shouldBeEmpty()
            }
          }
        }
      }

      test("the new passphrase could not be saved: the files are kept, the next launch goes on") {
        phones().forEach { phone ->
          phone.launch()
          val old = phone.files()
          phone.installation.storage.canWrite = false
          val cutOff = runCatching { phone.startAfresh() }.getOrNull()
          phone.lostFrom(old).shouldBeEmpty()
          cutOff.shouldNotBeOpened()
          phone.installation.keepsFirstValueAndItsKey() shouldBe true

          phone.installation.storage.canWrite = true
          phone.restart()
          phone.launch().shouldBeInstanceOf<Seen.Opened>()
          phone.lostFrom(old).shouldBeEmpty()
        }
      }

      test("twice in a row: the second old database does not take the place of the first") {
        val phone = Phone(tempdir(), keystore = Keystore.HasAnotherKey)
        phone.launch()
        val first = phone.files()
        phone.startAfresh().shouldBeInstanceOf<Seen.Opened>()
        phone.damage()
        phone.restart()
        val second = phone.main.readText()
        phone.startAfresh().shouldBeInstanceOf<Seen.Opened>()
        phone.lostFrom(first + ("pws.db" to second)).shouldBeEmpty()
        phone.lostFrom(first).shouldBeEmpty()
      }

      test("cut off at any file, and then only a launch: the database gets its side files back before it is opened") {
        for (failAt in 1..OLD_FILES) {
          val phone = Phone(tempdir())
          val old = phone.files()
          runCatching { phone.startAfresh(rename = { from, to -> phone.moved() < failAt - 1 && from.renameTo(to) }) }
          withClue("cut off at file $failAt") {
            phone.moved() shouldBe failAt - 1
            phone.restart()
            // the passphrase is there again: this database is opened, so it must be whole
            phone.launch().shouldBeInstanceOf<Seen.Opened>().database.passphrase shouldBe STORED_PASSPHRASE
            phone.files() shouldBe old
          }
        }
      }

      test("the pair: cut off after the last file, the move is finished and nothing comes back next to the new database") {
        val phone = Phone(tempdir())
        val old = phone.files()
        phone.startAfresh(rename = { from, to -> !from.isDirectory && from.renameTo(to) }).shouldNotBeOpened()
        phone.main.exists() shouldBe false
        phone.restart()
        repeat(2) {
          phone.launch().shouldBeInstanceOf<Seen.Opened>()
          phone.restart()
        }
        phone.lostFrom(old).shouldBeEmpty()
        phone.databases.list().orEmpty().toSet() shouldBe setOf("pws.db", "unopened")
      }

      test("side files left in `moving` do not come next to a database that has its own") {
        val phone = Phone(tempdir())
        val moving = File(phone.databases, "unopened/moving").apply { mkdirs() }
        File(moving, "pws.db-wal").writeText("of another database")
        val before = phone.files()
        phone.launch().shouldBeInstanceOf<Seen.Opened>()
        phone.lostFrom(before - "unopened/moving/pws.db-wal").shouldBeEmpty()
        phone.lostFrom(mapOf("pws.db-wal" to "of another database")).shouldBeEmpty()
        moving.exists() shouldBe false
      }

      test("a cut off move that cannot be undone now: the database is not opened without its side files") {
        val phone = Phone(tempdir())
        runCatching { phone.startAfresh(rename = { from, to -> phone.moved() < 1 && from.renameTo(to) }) }
        phone.moved() shouldBe 1
        phone.restart()
        phone.databases.setWritable(false)
        phone.launch() shouldBe Seen.Failed(Reason.KeyUnavailable)
        phone.made.shouldBeEmpty()
        phone.databases.setWritable(true)
        phone.launch().shouldBeInstanceOf<Seen.Opened>()
      }

      test("an open database is never set aside") {
        val phone = Phone(tempdir())
        phone.launch().shouldBeInstanceOf<Seen.Opened>()
        val before = phone.files()
        shouldThrow<IllegalStateException> { phone.startAfresh() }
        phone.files() shouldBe before
      }
    }
  })

/** `pws.db` and its three side files. */
private const val OLD_FILES = 4

/** Why the database did not open, by the table of step 20.3; the names are those of [DatabaseFailure]. */
private enum class Reason { NoSpace, KeyUnavailable, KeyLost, Unreadable }

/** What a launch comes to. */
private sealed interface Seen {
  data class Opened(val database: FakeDatabase) : Seen
  data class Failed(val reason: Reason) : Seen

  /** The exception has got out: the app is gone. */
  data class Crashed(val error: String) : Seen
}

private fun Seen?.shouldNotBeOpened() = (this is Seen.Opened) shouldBe false

/** Like Room: made without touching the file, which is opened by the first question. */
private class FakeDatabase(private val phone: Phone, val passphrase: String) {
  var isClosed = false

  fun ask() {
    phone.failsToAnswer?.let { throw it }
    if (!phone.main.exists()) {
      // as SQLite does: side files without their database belong to nobody
      phone.databases.listFiles { file -> file.name.startsWith("pws.db-") }.orEmpty().forEach { it.delete() }
      phone.main.writeText("$passphrase\nempty")
    }
    if (phone.main.readText().lineSequence().first() != passphrase) throw withoutConstructor<SQLiteNotADatabaseException>()
  }

  fun close() {
    isClosed = true
    phone.failsToClose?.let { throw it }
  }
}

private fun opener(phone: Phone, keys: () -> DatabaseKey) = DatabaseOpener<FakeDatabase>(
  keys = keys,
  makeDatabase = { error("not without a passphrase") },
  ask = {},
  close = {},
  files = DatabaseFiles(phone.main),
)

/** A phone with (or without) a database of the user in the folder `databases`; its first line is the passphrase that opens it. */
private class Phone(
  dir: File,
  stored: Stored = Stored.Encrypted,
  keystore: Keystore = Keystore.Works,
  hasDatabase: Boolean = true,
  v1: V1 = V1.None,
  failures: Int = Int.MAX_VALUE,
) {
  val databases = File(dir, "databases").apply { mkdirs() }
  val main = File(databases, "pws.db")
  val installation = Installation(hasDatabase, stored, v1, keystore, failures, databaseExists = DatabaseFiles(main)::exists)
  val made = mutableListOf<FakeDatabase>()
  var openingTakesMs: Long = 0
  var failsToBeMade: Throwable? = null
  var failsToAnswer: Throwable? = null
  var failsToClose: Throwable? = null

  var opener = newOpener()
    private set

  init {
    if (hasDatabase) {
      main.writeText("$STORED_PASSPHRASE\nfavorites, history, edited songs")
      listOf("-wal", "-shm", "-journal").forEach { File(databases, "pws.db$it").writeText("the user's data in $it") }
    }
  }

  /** The next process: only what is on the disk is left. */
  fun restart() {
    installation.storage.restart()
    opener = newOpener()
  }

  /** Only [passphrase] opens the database. */
  fun encryptWith(passphrase: String) = main.writeText("$passphrase\n${main.readText().substringAfter('\n')}")

  /** No passphrase opens the file any more. */
  fun damage() = main.writeText("damaged\n${main.readText()}")

  /** Path under `databases` -> content. */
  fun files(): Map<String, String> = databases.walk().filter { it.isFile }.associate { it.relativeTo(databases).path to it.readText() }

  /** How many files are in the directory of a move that is not finished. */
  fun moved(): Int = File(databases, "unopened/moving").list().orEmpty().size

  /** What of [old] (name -> content) is nowhere under `databases` in a file of the same name. */
  fun lostFrom(old: Map<String, String>): List<String> {
    val now = files().map { (path, content) -> path.substringAfterLast('/') to content }.toSet()
    return old.filterNot { (name, content) -> name to content in now }.keys.toList()
  }

  private fun newOpener() = DatabaseOpener(
    keys = { installation.keys().passphrase() },
    makeDatabase = ::make,
    ask = FakeDatabase::ask,
    close = FakeDatabase::close,
    files = DatabaseFiles(main),
  )

  private fun make(passphrase: ByteArray): FakeDatabase {
    Thread.sleep(openingTakesMs)
    failsToBeMade?.let { throw it }
    return FakeDatabase(this, passphrase.decodeToString()).also { made += it }
  }
}

private fun Phone.launch(): Seen = runCatching { opener.open() }.fold(
  {
    when (it) {
      is DatabaseOpening.Ready -> Seen.Opened(it.database)
      is DatabaseOpening.Failed -> Seen.Failed(Reason.valueOf(it.reason.name))
    }
  },
  { Seen.Crashed(it.javaClass.simpleName) },
)

/**
 * The user starts afresh: [saveCopy] hands the copy of the user's data over to the pending restore, [rename] moves a file and says
 * whether it did. The order is the one of `DatabaseStartup` in the shell, whose own lock is `DatabaseStartupTest`.
 */
private fun Phone.startAfresh(saveCopy: () -> Unit = {}, rename: (File, File) -> Boolean = File::renameTo): Seen {
  saveCopy()
  opener.setAside(renewKey = { installation.keys().renew() }, rename)?.let { return Seen.Failed(Reason.valueOf(it.reason.name)) }
  return launch()
}
