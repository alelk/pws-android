package io.github.alelk.pws.android.compose

import io.github.alelk.pws.android.compose.platform.BackupFileActions
import io.github.alelk.pws.android.compose.platform.RecordingToaster
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.InputStream

/**
 * What the user is told after a manual import (step 19.5 of plan 2026-12-23). The mine of the step: half of the records are
 * skipped, and the message says "Import completed".
 */
class BackupImportMessageTest :
  FunSpec({

    class Import(private val outcome: () -> ImportedBackup) {
      val toasts = mutableListOf<Int>()
      val toaster = RecordingToaster(toasts)
      val errors = mutableListOf<String?>()
      val texts = mutableListOf<String>()
      private val telemetry = object : Telemetry by NoOpTelemetry {
        override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
          errors += message
        }
      }
      private val actions = BackupFileActions(
        cacheDir = File("unused"),
        streams = BackupFileActions.ContentStreams(openInput = { null }, openOutput = { null }),
        operations = BackupFileActions.Operations(
          exportText = { error("not an export") },
          importText = {
            texts += it
            outcome()
          },
        ),
        telemetry = telemetry,
        toaster = toaster,
      )

      suspend fun from(open: () -> InputStream?): Import = apply { actions.importFrom(open) }
      suspend fun fromText(): Import = from { "text of the file".byteInputStream() }
    }

    test("everything is applied: the short message, as before") {
      val import = Import { ImportedBackup(unread = 0, isWaiting = false) }.fromText()
      import.toasts shouldBe listOf(R.string.backup_import_done)
      import.texts shouldBe listOf("text of the file")
    }

    test("something waits for its books: the user is told") {
      Import { ImportedBackup(unread = 0, isWaiting = true) }.fromText().toasts shouldBe listOf(R.string.backup_import_done_waiting)
    }

    test("something could not be read: the user is told how much") {
      val import = Import { ImportedBackup(unread = 3, isWaiting = false) }.fromText()
      import.toasts shouldBe listOf(R.plurals.backup_import_done_unread)
      import.toaster.counts shouldBe listOf(3)
    }

    test("both: neither hides the other") {
      Import { ImportedBackup(unread = 3, isWaiting = true) }.fromText().toasts shouldBe
        listOf(R.plurals.backup_import_done_unread, R.string.backup_import_done_waiting)
    }

    test("a refused import, or a file that does not open: \"failed\" and an error") {
      listOf(
        Import { throw BackupRestoreRefused("tags", "refused") }.fromText(),
        Import { error("must not be asked") }.from { null },
      ).forEach {
        assertSoftly {
          it.toasts shouldBe listOf(R.string.backup_import_failed)
          it.errors shouldBe listOf("backup_import_failed")
        }
      }
    }

    test("a cancelled import is not a failure") {
      val import = Import { throw CancellationException("cancelled") }
      shouldThrow<CancellationException> { import.fromText() }
      import.toasts.shouldBeEmpty()
      import.errors.shouldBeEmpty()
    }
  })
