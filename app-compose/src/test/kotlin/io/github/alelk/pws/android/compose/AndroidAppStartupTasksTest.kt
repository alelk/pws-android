@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Plan 2026-09-30, step 05 (mine): nothing that installs books or restores user data — seeding, the
 * pending restore — may start before the startup legacy migration has finished (README §6 p. 2, plan 2026-09-29 C2).
 *
 * Red check: drop `migrationGate.afterMigration` / `migrationGate.await()` in [AndroidAppStartupTasks]
 * and run `./gradlew :app-compose:testRuDebugUnitTest --tests '*AndroidAppStartupTasksTest*'`, then revert.
 */
class AndroidAppStartupTasksTest :
  FunSpec({

    class Fixture(scope: TestScope, migrationDone: Boolean = false) {
      val migration = CompletableDeferred<Unit>().apply { if (migrationDone) complete(Unit) }
      val order = mutableListOf<String>()
      var seedResult = false

      val tasks = AndroidAppStartupTasks(
        migrationGate = LegacyMigrationGate(migration),
        operations = AndroidAppStartupTasks.StartupOperations(
          seedBooksFromAssets = {
            order += "seed"
            seedResult
          },
          applyPendingRestore = { order += "restore" },
        ),
        ioDispatcher = StandardTestDispatcher(scope.testScheduler),
      )

      fun finishMigration() {
        order += "migration"
        migration.complete(Unit)
      }
    }

    test("seeding built-in books starts strictly after the legacy migration") {
      runTest {
        val f = Fixture(this).apply { seedResult = true }
        val preloaded = async { f.tasks.seedPreloadedBooks() }
        runCurrent()
        f.order.shouldBeEmpty()

        f.finishMigration()
        preloaded.await() shouldBe true
        f.order shouldContainExactly listOf("migration", "seed")
      }
    }

    test("a book install applies the pending restore strictly after the startup migration") {
      runTest {
        val f = Fixture(this)
        val job = launch { f.tasks.onBooksInstalled(1) }
        runCurrent()
        f.order.shouldBeEmpty()

        f.finishMigration()
        job.join()
        f.order shouldContainExactly listOf("migration", "restore")
      }
    }

    test("no installed books: the restore does not run") {
      runTest {
        val f = Fixture(this, migrationDone = true)
        f.tasks.onBooksInstalled(0)
        f.order.shouldBeEmpty()
      }
    }
  })
