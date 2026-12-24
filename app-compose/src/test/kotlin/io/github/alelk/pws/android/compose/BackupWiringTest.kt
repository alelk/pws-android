@file:OptIn(ExperimentalTime::class, ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import android.content.Context
import android.content.ContextWrapper
import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.github.alelk.pws.android.compose.di.CommitDurability
import io.github.alelk.pws.android.compose.di.databaseModule
import io.github.alelk.pws.android.compose.di.startupModule
import io.github.alelk.pws.database.DatabaseOpening
import io.github.alelk.pws.domain.book.command.CreateBookCommand
import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.model.BookInstallSource
import io.github.alelk.pws.domain.booklibrary.model.InstalledBook
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.core.Color
import io.github.alelk.pws.domain.core.Locale
import io.github.alelk.pws.domain.core.NonEmptyString
import io.github.alelk.pws.domain.core.Version
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.core.ids.SongId
import io.github.alelk.pws.domain.core.ids.SongNumberId
import io.github.alelk.pws.domain.core.ids.TagId
import io.github.alelk.pws.domain.core.transaction.NoopTransactionRunner
import io.github.alelk.pws.domain.fakes.InMemoryCatalog
import io.github.alelk.pws.domain.fakes.InMemoryFavoriteRepository
import io.github.alelk.pws.domain.fakes.InMemoryHistoryRepository
import io.github.alelk.pws.domain.fakes.InMemoryInstalledBookRepository
import io.github.alelk.pws.domain.fakes.InMemorySongTagRepository
import io.github.alelk.pws.domain.fakes.InMemoryTagRepository
import io.github.alelk.pws.domain.fakes.TestClock
import io.github.alelk.pws.domain.favorite.model.FavoriteSubject
import io.github.alelk.pws.domain.song.command.CreateSongCommand
import io.github.alelk.pws.domain.song.lyric.Lyric
import io.github.alelk.pws.domain.song.lyric.Verse
import io.github.alelk.pws.domain.songnumber.model.SongNumberLink
import io.github.alelk.pws.domain.songnumber.repository.SongNumberReadRepository
import io.github.alelk.pws.domain.tag.command.CreateTagCommand
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.BackupService
import io.github.alelk.pws.portable.backup.BackupSettingsPort
import io.github.alelk.pws.portable.backup.ExportBackupUseCase
import io.github.alelk.pws.portable.backup.RestoreBackupUseCase
import io.github.alelk.pws.portable.model.SongNumber
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * [BackupManager] and [PendingRestore] as the app's Koin modules put them together (step 19.5 of plan 2026-12-23), with the real use
 * cases over the in-memory repositories of pws-core. The two call each other: [PendingRestore] compares a file of 3.8.1 with the
 * **database**, and the copies that leave the phone are the database with the file. Mixed up, every file finds its own records
 * and is thrown away as applied.
 */
class BackupWiringTest :
  FunSpec({

    val phones = mutableListOf<InstalledApp>()
    afterTest { phones.onEach { it.close() }.clear() }
    fun installedApp() = InstalledApp(tempdir()).also { phones += it }

    test("a file of 3.8.1 that was never applied does not find itself in the export: it is applied, once") {
      val phone = installedApp()
      phone.install(BOOK_1)
      phone.pendingFile.writeBytes(OLD_PHONE.toBytes())

      phone.launch()

      assertSoftly {
        val own = phone.manager.exportDatabase("t")
        own.records() shouldContainAll PART_OF_BOOK_1.records()
        phone.pendingFile.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    test("a built-in tag of the phone with the name of the user's tag is not a trace of a file of 3.8.1") {
      val phone = installedApp()
      phone.install(BOOK_1)
      phone.tagFromTheBook("Mine", BOOK_1 no 4)
      phone.pendingFile.writeBytes(OLD_PHONE.toBytes())

      withClue("the state under test") { phone.manager.exportDatabase("t").tags?.map { it.name to it.predefined } shouldBe listOf("Mine" to true) }
      phone.launch()

      phone.manager.exportDatabase("t").favorites shouldBe PART_OF_BOOK_1.favorites
    }

    test("the exported copy is the database and the rest; a favorite removed here is not in it") {
      val phone = installedApp()
      phone.install(BOOK_1)
      phone.pending.accept(OLD_PHONE.toBytes())
      phone.launch()
      phone.manager.exportBackup("t").records() shouldBe OLD_PHONE.records()

      phone.unfavorite(BOOK_1 no 3)

      phone.manager.exportBackup("t").records().let {
        it shouldNotContain "favorite Book-1/3"
        it shouldContainAll REST_OF_BOOK_2.records()
      }
    }

    // R23A-2, R23B-3: one of them must not swallow the other in the copy.
    test("a built-in tag of the phone and a waiting tag of the user with the same name are both in the exported copy") {
      val phone = installedApp()
      phone.install(BOOK_1)
      phone.tagFromTheBook("Mine", BOOK_1 no 4)
      phone.pending.accept(REST_OF_BOOK_2.toBytes())
      phone.launch()

      val copy = BackupService().run { readFromString(writeAsString(phone.manager.exportBackup("t"))) }

      copy.tags.orEmpty().filter { it.name == "Mine" }.map { it.predefined to it.songs } shouldBe
        listOf(true to setOf(BOOK_1 no 4), false to setOf(BOOK_2 no 7))
    }

    // R23B-1: the numbers are the ones of the catalogue; R23A-12: the commit is on the disk before the file gives its records up.
    test("the installed book has not got a song yet: its favorite waits and comes with it; each pass forces its commit to the disk") {
      val phone = installedApp()
      phone.install(BOOK_1, songs = 1..2)
      phone.pending.accept(PART_OF_BOOK_1.toBytes())
      phone.launch()
      assertSoftly {
        phone.pendingFile.backup()?.favorites shouldBe listOf(BOOK_1 no 3)
        phone.manager.exportDatabase("t").favorites shouldBe listOf(BOOK_1 no 1)
        phone.durable shouldBe 1
      }

      phone.addSongs(BOOK_1, 3..SONGS_IN_BOOK)
      phone.launch()
      assertSoftly {
        phone.manager.exportDatabase("t").favorites?.toSet() shouldBe setOf(BOOK_1 no 1, BOOK_1 no 3)
        phone.pendingFile.exists() shouldBe false
        phone.durable shouldBe 2
      }
    }

    test("clean phone, a file is imported, then the book is installed: the favorites are there") {
      val phone = installedApp()
      phone.launch()
      phone.pending.import(OLD_PHONE.toText()).isWaiting shouldBe true
      phone.launch() // restarted in between

      phone.install(BOOK_2)
      phone.pending.apply()

      phone.manager.exportDatabase("t").favorites shouldBe REST_OF_BOOK_2.favorites
    }

    test("a manual import overwrites the user's text, a pending copy does not") {
      val phone = installedApp()
      phone.install(BOOK_1)
      suspend fun text() = phone.manager.exportDatabase("t").songs?.single()?.lyric
      phone.pending.import(PART_OF_BOOK_1.toText())
      phone.pending.accept(PART_OF_BOOK_1.copy(songs = listOf(edit(BOOK_1 no 2, "from the old phone"))).toBytes())
      phone.pending.apply()
      text() shouldBe "my edit"

      phone.pending.import(PART_OF_BOOK_1.copy(songs = listOf(edit(BOOK_1 no 2, "from the file"))).toText())
      text() shouldBe "from the file"
    }

    test("the file of the database is deleted: the data comes back from the safety copy through the pending restore") {
      val dir = tempdir()
      val before = InstalledApp(dir).also { phones += it }
      before.install(BOOK_1)
      before.install(BOOK_2)
      before.pending.import(OLD_PHONE.toText())
      val had = before.manager.exportDatabase("t").records()
      withClue("the state under test: all of the data is in the database") {
        had shouldContainAll OLD_PHONE.records().filterNot { it.startsWith("priority") }
        before.pendingFile.exists() shouldBe false
      }
      runTest {
        val leaving = before.safetyCopy(this)
        leaving.first.onLeave()
        runCurrent()
        leaving.second.cancel()
      }

      // The database is gone, the folder of the app is not.
      before.close() // or databaseModule hands the old graph's instances over to the new one
      val after = InstalledApp(dir).also { phones += it }
      after.manager.exportDatabase("t").favorites shouldBe emptyList()
      runTest {
        val copy = after.safetyCopy(this)
        val startup = after.startup(this, databaseExists = false, copy.first)
        startup.first.start()
        runCurrent()
        startup.first.state.value shouldBe DatabaseState.Ready
        copy.second.cancel()
      }
      after.install(BOOK_1)
      after.install(BOOK_2)
      after.pending.apply()

      after.manager.exportDatabase("t").records() shouldBe had
    }

    test("before the database is ready a leaving writes nothing: the app's own graph") {
      val dir = tempdir()
      val phone = InstalledApp(dir).also { phones += it }
      phone.koinSafetyCopy.onLeave()
      dir.listFiles().orEmpty().map { it.name } shouldBe emptyList()
    }

    test("only PendingRestore asks for the database alone: every copy that leaves the phone has the rest in it") {
      val callers = scanFiles("app-compose/src/main").filter { "exportDatabase(" in it.code }.map { it.relativePath.substringAfterLast('/') }
      callers.sorted() shouldBe listOf("BackupManager.kt", "PendingRestore.kt")
    }
  })

private const val SONGS_IN_BOOK = 7

/** The app's own graph over a database of fakes: [databaseModule] and [startupModule], with the repositories replaced. */
private class InstalledApp(private val dir: File) {
  private val catalog = InMemoryCatalog()
  private val installed = InMemoryInstalledBookRepository()
  private val tags = InMemoryTagRepository<TagId>()
  private val songTags = InMemorySongTagRepository(tags, catalog.numbers, catalog.captions)
  private val favorites = InMemoryFavoriteRepository(catalog.captions)
  private val history = InMemoryHistoryRepository(catalog.captions)
  private val tx = NoopTransactionRunner()
  private val settings = object : BackupSettingsPort {
    val stored = mutableMapOf<String, String>()
    override suspend fun read(): Map<String, String> = stored.toMap()
    override suspend fun apply(settings: Map<String, String>) = stored.putAll(settings)
  }
  private val context: Context = object : ContextWrapper(null) {
    override fun getFilesDir(): File = dir
  }

  private val koin: Koin = koinApplication {
    modules(
      databaseModule,
      startupModule(CoroutineScope(Dispatchers.Unconfined)),
      module {
        single<Context> { context }
        single<Telemetry> { NoOpTelemetry }
        single<BookReadRepository> { catalog.books }
        single<InstalledBookObserveRepository> { installed }
        single<SongNumberReadRepository> { catalog.numbers }
        single { CommitDurability { durable++ } }
        single { ExportBackupUseCase(favorites, catalog.songs, tags, songTags, catalog.statistics, history, settings, tx, TestClock()) }
        single {
          RestoreBackupUseCase(
            catalog.numbers, catalog.songs, catalog.songs, favorites, tags, tags, songTags, songTags, catalog.statistics, history, settings, tx,
          )
        }
      },
    )
  }.koin

  /** How many times the commits have been forced to the disk. */
  var durable = 0
    private set

  val pendingFile = File(dir, "pending_user_restore.yaml")

  /** [SafetyCopy] as `startupModule` makes it: it asks the module's [DatabaseStartup], which has not been started here. */
  val koinSafetyCopy: SafetyCopy get() = koin.get()

  /** The same over a database that is ready, on the test's clock; the job ends it. */
  fun safetyCopy(test: TestScope): Pair<SafetyCopy, Job> {
    val job = SupervisorJob()
    val copy = SafetyCopy(
      dir = dir,
      versionCode = VERSION,
      scope = CoroutineScope(job + StandardTestDispatcher(test.testScheduler)),
      isReady = { true },
      export = { onIncomplete -> manager.exportBackup("safety-copy", onIncomplete) },
      telemetry = NoOpTelemetry,
    )
    return copy to job
  }

  /** The real startup; only the opening of the database is not there to run. */
  fun startup(test: TestScope, databaseExists: Boolean, copy: SafetyCopy): Pair<DatabaseStartup, Job> {
    val job = SupervisorJob()
    val startup = DatabaseStartup(
      scope = CoroutineScope(job + StandardTestDispatcher(test.testScheduler)),
      operations = DatabaseStartup.Operations(
        databaseExists = { databaseExists },
        safetyCopy = { copy.restorable() },
        restoreLater = { pending.add(it, newWins = true) },
        open = { DatabaseOpening.Ready("database") },
        setAside = { error("nobody has asked for it") },
        preparePendingRestore = { pending.prepare() },
        flavorTasks = {},
        migrateLegacyDatabases = { emptyList() },
        applyPendingRestore = {},
      ),
      migrationDone = CompletableDeferred(),
      failedLaunches = object : FailedLaunches {
        override fun count() = 0
        override fun add() = 1
        override fun reset() = Unit
      },
      telemetry = NoOpTelemetry,
    )
    return startup to job
  }
  val manager: BackupManager get() = koin.get()
  val pending: PendingRestore get() = koin.get()

  /** [databaseModule] is one object for every graph and would hand its instances over to the next test. */
  fun close() = koin.close()

  suspend fun launch() {
    pending.prepare()
    pending.apply()
  }

  suspend fun install(book: BookId, songs: IntRange = 1..SONGS_IN_BOOK) {
    val name = NonEmptyString(book.toString())
    catalog.books.create(CreateBookCommand(book, locales = listOf(Locale.RU), name = name, displayShortName = name, displayName = name))
    addSongs(book, songs)
    installed.upsert(InstalledBook(book, BookInstallSource.DOWNLOADED, Instant.fromEpochMilliseconds(0), Version(1, 0)))
  }

  suspend fun addSongs(book: BookId, songs: IntRange) = songs.forEach { number ->
    val id = songId(book, number)
    catalog.songs.create(CreateSongCommand(id, Locale.RU, NonEmptyString("Song $number"), Lyric(Verse(setOf(1), "text"))))
    catalog.numbers.create(book, SongNumberLink(id, number))
  }

  suspend fun tagFromTheBook(name: String, song: SongNumber) {
    val id = TagId.Predefined("built-in")
    tags.create(CreateTagCommand(id, name, Color(9, 9, 9)))
    songTags.create(songId(song.bookId, song.number), id)
  }

  suspend fun unfavorite(song: SongNumber) {
    favorites.remove(FavoriteSubject.BookedSong(SongNumberId(song.bookId, songId(song.bookId, song.number))))
  }

  private fun songId(book: BookId, number: Int) = SongId((if (book == BOOK_1) 0L else 100L) + number)
}
