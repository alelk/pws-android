package io.github.alelk.pws.android.compose

import android.content.Context
import android.content.ContextWrapper
import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.github.alelk.pws.android.compose.di.startupModule
import io.github.alelk.pws.domain.book.repository.BookReadRepository
import io.github.alelk.pws.domain.booklibrary.repository.InstalledBookObserveRepository
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File

/**
 * How [PendingRestore] is connected to the app (plan 2026-12-23, step 17): built by the real `startupModule`, without
 * opening the database, with the app's telemetry, and run by the application in the right place.
 */
class PendingRestoreWiringTest :
  FunSpec({

    /** The app's graph around [startupModule]; [opened] - what was asked for behind the database. */
    class Graph(val dir: File) {
      val opened = mutableListOf<String>()
      val errors = mutableListOf<String?>()
      private val telemetry: Telemetry = object : Telemetry by NoOpTelemetry {
        override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
          errors += message
        }
      }
      private val context: Context = object : ContextWrapper(null) {
        override fun getFilesDir(): File = dir
      }

      private fun openDatabase(what: String): Nothing {
        opened += what
        error("the database cannot be opened")
      }

      val koin: Koin = koinApplication {
        modules(
          module {
            single<Context> { context }
            single<Telemetry> { telemetry }
            single<BookReadRepository> { openDatabase("books") }
            single<InstalledBookObserveRepository> { openDatabase("installed books") }
            single<BackupManager> { openDatabase("backup manager") }
          },
          startupModule(CoroutineScope(Dispatchers.Unconfined)),
        )
      }.koin
    }

    // An exception here would cancel the migration of the old database (step 17, hole 5 of stage 17.1).
    test("getting PendingRestore does not open the database, nor does a launch without a pending copy") {
      val graph = Graph(tempdir())
      val pendingRestore = graph.koin.get<PendingRestore>()
      pendingRestore.prepare()
      pendingRestore.apply()
      assertSoftly {
        graph.opened.shouldBeEmpty()
        graph.errors.shouldBeEmpty()
      }
    }

    test("pair: with a pending copy the database is asked, and its failure goes to the app's telemetry, not out") {
      val graph = Graph(tempdir())
      val pendingRestore = graph.koin.get<PendingRestore>()
      pendingRestore.accept(OLD_PHONE.toBytes())
      pendingRestore.apply()
      assertSoftly {
        graph.opened shouldBe listOf("books")
        graph.errors shouldBe listOf("pending_restore_failed")
      }
    }

    test("add asks nothing of a database that is not open") {
      val graph = Graph(tempdir())
      graph.koin.get<PendingRestore>().add(OLD_PHONE, newWins = true)
      assertSoftly {
        graph.opened.shouldBeEmpty()
        File(graph.dir, "pending_user_restore.yaml").backup()?.records() shouldBe OLD_PHONE.records()
      }
    }

    // The activity does not run on a plain JVM; what a leaving does is SafetyCopyTest.
    test("the safety copy is brought up to date when the user leaves the app, and nowhere else") {
      val callers = scanFiles("app-compose/src/main").filter { "get<SafetyCopy>().onLeave()" in it.code }
      callers.map { it.relativePath.substringAfterLast('/') } shouldBe listOf("MainActivity.kt")
      val onStop = callers.single().code.substringAfter("override fun onStop() {").substringBefore("\n  }")
      onStop shouldContain "super.onStop()"
      onStop shouldContain "get<SafetyCopy>().onLeave()"
    }

    // The order itself is DatabaseStartupTest; that the real operations stand at its steps can only be read from the source.
    test("the application runs DatabaseStartup, and each of its steps is the real one") {
      fun code(file: String) = scanFiles("app-compose/src/main").single { it.relativePath.endsWith("/$file") }.code
      assertSoftly {
        code("PwsComposeApplication.kt").let { app ->
          app.split("get<DatabaseStartup>().start()").size - 1 shouldBe 1
          app shouldNotContain "PwsDatabaseProvider"
        }
        val module = code("di/StartupModule.kt")
        listOf(
          "databaseExists = { PwsDatabaseProvider.databaseExists(androidContext()) }",
          "safetyCopy = { get<SafetyCopy>().restorable() }",
          "restoreLater = { copy -> get<PendingRestore>().add(copy, newWins = true) }",
          "isReady = { get<DatabaseStartup>().state.value == DatabaseState.Ready }",
          "export = { onIncomplete -> get<BackupManager>().exportBackup(\"safety-copy\", onIncomplete) }",
          "open = { PwsDatabaseProvider.open(androidContext()) }",
          "preparePendingRestore = { get<PendingRestore>().prepare() }",
          "flavorTasks = { flavorStartupTasks(getKoin()) }",
          "PwsDatabaseProvider.runLegacyMigration(androidContext(), get(), get()) { records -> get<PendingRestore>().add(records, newWins = false) }",
          "isDatabaseOpen = { PwsDatabaseProvider.isOpen }",
          "songNumbers = { get<SongNumberReadRepository>() }",
          "makeDurable = { get<CommitDurability>().ensure() }",
        ).forEach { step -> withClue(step) { module.split(step).size - 1 shouldBe 1 } }
        code("di/DatabaseModule.kt") shouldContain "CommitDurability { get<PwsDatabase>().makeCommitsDurable() }"
        // at the startup and after a book install
        module.split("applyPendingRestore = { get<PendingRestore>().apply() }").size - 1 shouldBe 2
      }
    }
  })
