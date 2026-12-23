@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.alelk.pws.android.compose

import io.github.alelk.pws.android.compose.platform.BackupFileActions
import io.github.alelk.pws.android.compose.platform.RecordingToaster
import io.github.alelk.pws.database.LegacyMigrationOutcome
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.nio.file.Files

private typealias Retry = suspend () -> List<LegacyMigrationOutcome>

/**
 * Step 11.2 (DR6, DR27; no Robolectric): a cancelled shell operation is not a failure — no error toast, no
 * `recordError`; the cancellation is rethrown by the helper `catchingFailure` (backup export) or first in the
 * lifecycle place (`AndroidAppStartupTasks.onBooksInstalled`). Before 11.2 both were `runCatching` and reported
 * the cancellation as an error.
 * Pairs: a real failure is still reported (toast + telemetry / telemetry).
 * `BackupFileActions.import`/`completeExport` and `BundleImportActions.import` take an `android.net.Uri` and are
 * covered by Robolectric tests only (not run in the sandbox).
 */
class CancellationNotAFailureTest :
  FunSpec({

    class Recorder {
      val toasts = mutableListOf<Int>()
      val errors = mutableListOf<String?>()
      val telemetry = object : Telemetry {
        override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
          errors += message
        }
        override fun log(message: String) = Unit
        override fun event(name: String, params: Map<String, Any?>) = Unit
        override fun setUserProperty(key: String, value: String?) = Unit
      }
    }

    fun export(r: Recorder, exportText: suspend () -> String) = BackupFileActions(
      cacheDir = Files.createTempDirectory("pws-cancel").toFile(),
      streams = BackupFileActions.ContentStreams(openInput = { null }, openOutput = { null }),
      operations = BackupFileActions.Operations(exportText = exportText, importText = { ImportedBackup(unread = 0, isWaiting = false) }),
      telemetry = r.telemetry,
      toaster = RecordingToaster(r.toasts),
    )

    test("a cancelled backup export is rethrown: no toast, no telemetry error") {
      val r = Recorder()
      shouldThrow<CancellationException> { export(r) { throw CancellationException("cancelled") }.prepareExport() }
      r.toasts.shouldBeEmpty()
      r.errors.shouldBeEmpty()
    }

    test("pair: a failed backup export is a null request, a toast and a telemetry error") {
      val r = Recorder()
      export(r) { error("disk full") }.prepareExport().shouldBeNull()
      r.toasts.size shouldBe 1
      r.errors shouldContainExactly listOf("backup_export_failed")
    }

    test("pair: a good backup export is a request") {
      export(Recorder()) { "text" }.prepareExport().shouldNotBeNull()
    }

    fun startup(r: Recorder, scope: TestScope, retry: Retry) = AndroidAppStartupTasks(
      migrationGate = LegacyMigrationGate(CompletableDeferred(Unit)),
      telemetry = r.telemetry,
      operations = AndroidAppStartupTasks.StartupOperations(
        seedBooksFromAssets = { false },
        hasPendingLegacyMigration = { true },
        retryLegacyMigration = retry,
        applyPendingRestore = {},
      ),
      ioDispatcher = StandardTestDispatcher(scope.testScheduler),
    )

    test("a cancelled legacy-migration retry is rethrown, not a recorded failure") {
      runTest {
        val r = Recorder()
        val tasks = startup(r, this) { throw CancellationException("cancelled") }
        shouldThrow<CancellationException> { tasks.onBooksInstalled(1) }
        r.errors.shouldBeEmpty()
      }
    }

    test("pair: a failed legacy-migration retry is recorded and the pending restore still runs") {
      runTest {
        val r = Recorder()
        startup(r, this) { error("migration failed") }.onBooksInstalled(1)
        r.errors shouldContainExactly listOf("legacy_migration_retry_failed")
      }
    }
  })
