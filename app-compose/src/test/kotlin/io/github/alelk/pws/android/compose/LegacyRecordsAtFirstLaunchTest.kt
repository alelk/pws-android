package io.github.alelk.pws.android.compose

import io.github.alelk.pws.database.DatabaseOpening
import io.github.alelk.pws.database.LegacyMigrationOutcome
import io.github.alelk.pws.domain.core.ids.BookId
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.portable.backup.RestorePolicy
import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope

/**
 * The records of a database of an older version, from [PendingRestore.add] into the database (plan 2026-12-23, step 21.3): the real
 * [DatabaseStartup], [PendingRestore] and [AndroidAppStartupTasks]. The old database itself is `LegacyRecordsHandOverTest`
 * of `:data:db-android`.
 *
 * The mine: the old file is in quarantine, and its records are applied at the next launch, or at the next book install, or never - the
 * user updates the app and sees an empty list of favorites.
 */
class LegacyRecordsAtFirstLaunchTest :
  FunSpec({
    test("a book installed from the old database has its records before the first screen; those of a missing book come with it") {
      val phone = Phone(tempdir())
      val old = OldFile(phone, brings = BOOK_1, records = OF_OLD_DATABASE)

      phone.launchApp(old)

      phone.restored.flatMap { it.records() } shouldContainAll listOf("edit Book-1/2 my edit", "favorite Book-1/1", "tag Mine on Book-1/1", VIEW_OF_BOOK_1)
      phone.restored.size shouldBe 1

      phone.installed += BOOK_2
      phone.onBooksInstalled()
      assertSoftly {
        phone.restored.flatMap { it.records() }.toSet() shouldBe OF_OLD_DATABASE.records().toSet()
        phone.policies.toSet() shouldBe setOf(RestorePolicy.KeepExisting)
        phone.pending.exists() shouldBe false
        phone.errors.shouldBeEmpty()
      }
    }

    test("the next launch, without an old database, brings nothing back") {
      val phone = Phone(tempdir())
      val old = OldFile(phone, brings = BOOK_1, records = OF_OLD_DATABASE)
      phone.launchApp(old)
      phone.launchApp(old)
      phone.onBooksInstalled()
      phone.restored.size shouldBe 1
    }

    test("what waits already is newer: its word counts, and nothing of either is lost") {
      val newer = OLD_PHONE.copy(songs = listOf(edit(BOOK_1 no 2, "a newer edit")), favorites = listOf(BOOK_1 no 9))
      val waiting = mapOf<String, suspend (Phone) -> Unit>(
        "a file of 3.8.1" to { it.leaveFileOf381(newer) },
        "a copy from the cloud" to { it.accept(newer) },
        "the safety copy" to { it.appWithoutDatabase().add(newer, newWins = true) },
      )
      waiting.forEach { (name, leave) ->
        withClue(name) {
          val phone = Phone(tempdir())
          leave(phone)
          phone.launchApp(OldFile(phone, brings = BOOK_1, records = OF_OLD_DATABASE))
          val records = phone.restored.single().records()
          records.filter { it.startsWith("edit") } shouldContainExactly listOf("edit Book-1/2 a newer edit")
          records.filter { it.startsWith("favorite") } shouldContainExactly listOf("favorite Book-1/1", "favorite Book-1/3", "favorite Book-1/9")
          records shouldContainAll listOf(VIEW_OF_BOOK_1, "setting app-theme=dark")
        }
      }
    }

    test("the process dies at any write between the old database and the current one: the next launch has everything") {
      lateinit var old: OldFile
      val points = killAtEveryWrite(
        phone = { Phone(tempdir()).also { old = OldFile(it, brings = BOOK_1, records = OF_OLD_DATABASE) } },
        act = { app ->
          app.prepare()
          old.migrate(app)
          app.apply()
        },
        check = { phone, point ->
          withClue("killed at $point, the old file is ${if (old.isThere) "there" else "in quarantine"}") {
            phone.launchApp(old)
            phone.installed += BOOK_2
            phone.onBooksInstalled()
            phone.restored.flatMap { it.records() }.toSet() shouldBe OF_OLD_DATABASE.records().toSet()
            phone.pending.exists() shouldBe false
          }
        },
      )
      points shouldBeGreaterThanOrEqual 6
    }
  })

/** Every kind of record that an old database has, for two books. */
private val OF_OLD_DATABASE = OLD_PHONE.copy(bookPreferences = null, settings = null)
private const val VIEW_OF_BOOK_1 = "view Book-1/5 at 2026-01-02T11:00"

/** The file of an old database: gives its book to the phone and its records to the pending restore, then it is in quarantine. */
private class OldFile(private val phone: Phone, private val brings: BookId, private val records: Backup) {
  var isThere = true
    private set

  suspend fun migrate(app: PendingRestore): List<LegacyMigrationOutcome> {
    if (!isThere) return emptyList()
    phone.installed += brings
    app.add(records, newWins = false)
    isThere = false
    return listOf(LegacyMigrationOutcome("pws.3.0.0.db", LegacyMigrationOutcome.Result.PARTIAL_RETRY, report = null, attempt = 1, durationMs = 1))
  }
}

/** One start of the app up to the first screen. */
private suspend fun Phone.launchApp(old: OldFile) = coroutineScope {
  val pendingRestore = app()
  val startup = DatabaseStartup(
    scope = this,
    operations = DatabaseStartup.Operations(
      databaseExists = { true },
      safetyCopy = { null },
      restoreLater = { error("not expected") },
      open = { DatabaseOpening.Ready("database") },
      setAside = { error("not expected") },
      preparePendingRestore = pendingRestore::prepare,
      flavorTasks = {},
      migrateLegacyDatabases = { old.migrate(pendingRestore) },
      applyPendingRestore = pendingRestore::apply,
    ),
    migrationDone = CompletableDeferred(),
    failedLaunches = NoFailedLaunches,
    telemetry = NoOpTelemetry,
  )
  startup.start().join()
  startup.state.value shouldBe DatabaseState.Ready
}

/** What the app does when the number of installed books has changed, and after every first screen. */
private suspend fun Phone.onBooksInstalled() {
  val operations = AndroidAppStartupTasks.StartupOperations(seedBooksFromAssets = { false }, applyPendingRestore = app()::apply)
  AndroidAppStartupTasks(LegacyMigrationGate(CompletableDeferred(Unit)), operations).onBooksInstalled(installed.size)
}

private object NoFailedLaunches : FailedLaunches {
  override fun count(): Int = 0

  override fun add(): Int = error("not expected")

  override fun reset() = Unit
}
