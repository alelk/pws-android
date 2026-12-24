package io.github.alelk.pws.database

import android.database.sqlite.SQLiteFullException
import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.database.security.withoutConstructor
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

private val COMPLETE = LegacyMigrationOutcome.Result.COMPLETE
private val FAILED = LegacyMigrationOutcome.Result.FAILED_RETRY
private val GAVE_UP = LegacyMigrationOutcome.Result.FAILED_GAVE_UP

/**
 * Which runs over an old database are counted, and what goes to quarantine (plan 2026-12-23, step 21.4).
 *
 * The mine: the attempts are used up by what says nothing about the file, or a database in quarantine gives way to another one of the
 * same name.
 */
class LegacyAttemptsAndQuarantineTest :
  FunSpec({
    class Phone(private val dir: File) {
      val file = File(dir, "pws.3.0.0.db").apply { writeText("old database") }
      val quarantine = File(dir, LEGACY_QUARANTINE_DIR)
      val prefs = FakePreferences()
      var runs = 0

      suspend fun launch(migrate: () -> Unit = {}): List<LegacyMigrationOutcome> {
        prefs.restart()
        return migrateLegacyFiles(listOf(file), prefs) { _, _ ->
          runs++
          migrate()
          MigrationReport()
        }
      }

      fun attempts() = prefs.apply { restart() }.getInt("attempts-v2:pws.3.0.0.db", 0)
    }

    test("a full disk is not an attempt, whatever it is wrapped in: the file stays however many launches it takes") {
      val full = withoutConstructor<SQLiteFullException>()
      listOf(full, IllegalStateException("the books", RuntimeException(full))).forEach { error ->
        val phone = Phone(tempdir())

        val outcomes = List(LEGACY_MAX_ATTEMPTS + 2) { phone.launch { throw error }.single() }

        assertSoftly {
          outcomes.map { it.result to it.attempt }.toSet() shouldBe setOf(FAILED to 0)
          phone.attempts() shouldBe 0
          phone.file.exists() shouldBe true
        }
        phone.launch().single().let { it.result to it.attempt } shouldBe (COMPLETE to 1)
      }
    }

    test("a cancelled run does not use up an attempt") {
      val phone = Phone(tempdir())
      repeat(LEGACY_MAX_ATTEMPTS + 1) { shouldThrow<CancellationException> { phone.launch { throw CancellationException("left") } } }
      phone.attempts() shouldBe 0
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
    }

    test("a file that takes the process down at every run goes to quarantine without one more run") {
      val phone = Phone(tempdir())
      repeat(LEGACY_MAX_ATTEMPTS) { shouldThrow<OutOfMemoryError> { phone.launch { throw OutOfMemoryError("too big") } } }
      phone.file.exists() shouldBe true

      val outcome = phone.launch { throw OutOfMemoryError("too big") }.single()

      assertSoftly {
        outcome.result shouldBe GAVE_UP
        outcome.attempt shouldBe LEGACY_MAX_ATTEMPTS
        phone.runs shouldBe LEGACY_MAX_ATTEMPTS
        phone.file.exists() shouldBe false
        File(phone.quarantine, "pws.3.0.0.db").readText() shouldBe "old database"
        phone.prefs.onDisk.keys.shouldBeEmpty()
      }
      phone.launch().shouldBeEmpty()
    }

    test("what 3.8.1 has counted is not an attempt of this version: it counted the runs that had left records without a song, too") {
      val phone = Phone(tempdir())
      phone.prefs.edit().putInt("attempts:pws.3.0.0.db", LEGACY_MAX_ATTEMPTS - 1).commit()

      repeat(LEGACY_MAX_ATTEMPTS - 1) { shouldThrow<OutOfMemoryError> { phone.launch { throw OutOfMemoryError("killed") } } }

      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(COMPLETE to LEGACY_MAX_ATTEMPTS)
      phone.runs shouldBe LEGACY_MAX_ATTEMPTS
    }

    test("a database in quarantine is never replaced: the next one of the same name goes next to it, with its own side files") {
      val dir = tempdir()
      val file = File(dir, "pws.3.0.0.db")
      val quarantine = File(dir, LEGACY_QUARANTINE_DIR)
      listOf("first", "second", "third").forEach { text ->
        file.writeText(text)
        File("${file.path}-wal").writeText("$text wal")
        quarantineLegacyDatabase(file)
      }

      quarantine.list().orEmpty().sorted().associateWith { File(quarantine, it).readText() } shouldBe mapOf(
        "pws.3.0.0.db" to "first",
        "pws.3.0.0.db-wal" to "first wal",
        "pws.3.0.0.db.2" to "second",
        "pws.3.0.0.db.2-wal" to "second wal",
        "pws.3.0.0.db.3" to "third",
        "pws.3.0.0.db.3-wal" to "third wal",
      )
    }

    test("a name whose side file is left in quarantine is taken: the -wal of another database is not read as part of this one") {
      listOf("-wal", "-shm", "-journal").forEach { suffix ->
        withClue(suffix) {
          val dir = tempdir()
          val file = File(dir, "pws.3.0.0.db").apply { writeText("new") }
          val quarantine = File(dir, LEGACY_QUARANTINE_DIR).apply { mkdirs() }
          File(quarantine, "pws.3.0.0.db$suffix").writeText("left")

          quarantineLegacyDatabase(file)

          File(quarantine, "pws.3.0.0.db").exists() shouldBe false
          File(quarantine, "pws.3.0.0.db.2").readText() shouldBe "new"
          File(quarantine, "pws.3.0.0.db$suffix").readText() shouldBe "left"
        }
      }
    }
  })
