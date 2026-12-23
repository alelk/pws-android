package io.github.alelk.pws.android.compose

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.IOException

/** [readWhole]: `BackupDataInput.readEntityData` may return less than it was asked for (P5 of plan 2026-12-23). */
class PwsBackupAgentTest :
  FunSpec({

    val copy = ByteArray(10) { it.toByte() }

    /** Gives [copy] in portions of [portion] bytes, up to [available] bytes in all. */
    fun source(portion: Int, available: Int = copy.size): (ByteArray, Int, Int) -> Int {
      var given = 0
      return { target, offset, size ->
        val count = minOf(portion, size, available - given)
        copy.copyInto(target, offset, given, given + count)
        given += count
        if (count == 0) -1 else count
      }
    }

    test("a copy that comes in portions is read whole") {
      listOf(1, 3, 10, 100).forEach { portion -> readWhole(copy.size, source(portion)).toList() shouldBe copy.toList() }
    }

    test("a copy that ends too early is an error, not a shorter copy") {
      shouldThrow<IOException> { readWhole(copy.size, source(portion = 3, available = 7)) }.message shouldBe
        "the copy ended after 7 of 10 bytes"
    }

    test("an empty copy is empty") {
      readWhole(0, source(portion = 3)).size shouldBe 0
    }
  })
