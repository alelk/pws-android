package io.github.alelk.pws.android.compose

import io.github.alelk.pws.android.compose.platform.BackupFileActions
import io.github.alelk.pws.android.compose.platform.RecordingToaster
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import java.nio.file.Files

/**
 * Step 11.2 (DR6, DR27; no Robolectric): a cancelled shell operation is not a failure — no error toast, no
 * `recordError`; the cancellation is rethrown by the helper `catchingFailure` (backup export).
 * Pairs: a real failure is still reported (toast + telemetry).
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
  })
