package io.github.alelk.pws.android.compose

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.IOException

/**
 * [writeDurably]: whoever looks at the file, and whenever, sees either the old content or the new one. Not covered:
 * `fd.sync()` - only a power cut could show that it is missing.
 */
class WriteDurablyTest :
  FunSpec({

    test("the new content replaces the old one, and nothing else stays in the folder") {
      val dir = tempdir()
      File(dir, "copy.yaml").writeText("old")
      writeDurably(File(dir, "copy.yaml"), "new".toByteArray())
      writeDurably(File(dir, "another.yaml"), "first".toByteArray())
      dir.listFiles().orEmpty().associate { it.name to it.readText() } shouldBe
        mapOf("copy.yaml" to "new", "another.yaml" to "first")
    }

    test("the file is replaced, not overwritten: whoever has it open still reads the whole old content") {
      val file = File(tempdir(), "copy.yaml").apply { writeText("old content") }
      file.inputStream().use { openedBefore ->
        writeDurably(file, "new".toByteArray())
        openedBefore.readBytes().decodeToString() shouldBe "old content"
      }
      file.readText() shouldBe "new"
    }

    test("a refused rename is an exception; the target is as it was, no temporary file stays") {
      val dir = tempdir()
      // A folder with something in it: a file cannot be renamed over it on any OS.
      val target = File(dir, "copy.yaml").apply { mkdir() }
      File(target, "inside").writeText("x")

      shouldThrow<IOException> { writeDurably(target, "new".toByteArray()) }.message shouldBe
        "copy.yaml.tmp cannot be renamed to copy.yaml"

      assertSoftly {
        File(target, "inside").exists() shouldBe true
        dir.list().orEmpty().toList() shouldContainExactly listOf("copy.yaml")
      }
    }
  })
