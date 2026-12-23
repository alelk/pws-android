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
import io.kotest.matchers.collections.shouldBeSorted
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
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
          startupModule(CompletableDeferred()),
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

    // The application itself does not run on a plain JVM, so this one reads its source.
    test("the application prepares the pending copy first, then migrates the old database, then opens the gate") {
      val app = scanFiles("app-compose/src/main").single { it.relativePath.endsWith("/PwsComposeApplication.kt") }.code
      val order = listOf(
        "applicationScope.launch {",
        "get<PendingRestore>().prepare()",
        "flavorStartupTasks(GlobalContext.get())",
        "PwsDatabaseProvider.runLegacyMigration(",
        "} finally {",
        "legacyMigrationDone.complete(Unit)",
      )
      order.forEach { step -> withClue(step) { app.split(step).size - 1 shouldBe 1 } }
      order.map { app.indexOf(it) }.shouldBeSorted()
    }
  })
