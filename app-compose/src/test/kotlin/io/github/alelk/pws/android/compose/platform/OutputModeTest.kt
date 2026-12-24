package io.github.alelk.pws.android.compose.platform

import io.github.alelk.pws.android.compose.architecture.scanFiles
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty

/**
 * R23B-6 of plan 2026-12-23: the user picks an existing longer backup, and with the default mode of `openOutputStream` its end stays
 * behind the new text. A provider does not run on a plain JVM, so the mode is read from the source.
 */
class OutputModeTest :
  FunSpec({
    test("every document is opened for writing with \"wt\"") {
      val calls = scanFiles("app-compose/src").filterNot { "/src/test" in "/${it.relativePath}" }
        .flatMap { file -> file.code.lines().filter { "openOutputStream(" in it || "openFileDescriptor(" in it } }
      calls.shouldNotBeEmpty()
      calls.filterNot { "\"wt\"" in it }.shouldBeEmpty()
    }
  })
