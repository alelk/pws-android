package io.github.alelk.pws.database

import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.database.support.OldDatabase
import io.github.alelk.pws.database.support.OldSong
import io.github.alelk.pws.database.support.OldTag
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
import io.github.alelk.pws.domain.telemetry.Telemetry
import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

private val COMPLETE = LegacyMigrationOutcome.Result.COMPLETE
private val PARTIAL = LegacyMigrationOutcome.Result.PARTIAL_RETRY
private val FAILED = LegacyMigrationOutcome.Result.FAILED_RETRY
private val GAVE_UP = LegacyMigrationOutcome.Result.FAILED_GAVE_UP
private val EVERY_KIND = listOf("edited songs", "favorites", "history", "tags")

/**
 * The user's records of an old database on their way to the pending restore (plan 2026-12-23, step 21.3), launch by launch.
 *
 * The mine: the file is in quarantine, where nobody reads it, and the records are nowhere; or it stays in its place, and every launch
 * brings back what the user has removed.
 *
 * The books and the count of the records need Room: `MigrateLegacyDatabaseFileTest`. The pending restore itself is a list here; the
 * real one is `LegacyRecordsAtFirstLaunchTest` of the shell.
 */
class LegacyRecordsHandOverTest :
  FunSpec({
    fun phone(old: OldDatabase = oldDatabase()) = PhoneWithOldDatabase(tempdir(), old)

    test("the records are accepted while the file is in its place, then it goes to quarantine and is not read again") {
      val phone = phone()
      var wasInPlace = false
      phone.onAccept = { wasInPlace = phone.file.exists() }

      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)

      assertSoftly {
        wasInPlace shouldBe true
        phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
        phone.file.exists() shouldBe false
        phone.quarantined.readText() shouldBe "old database"
        phone.prefs.onDisk.keys.shouldBeEmpty()
      }
      phone.launch().shouldBeEmpty()
      phone.accepted.size shouldBe 1
    }

    test("the records cannot be written, e.g. the disk is full: the file stays however many launches it takes, no attempt is counted") {
      val phone = phone()
      phone.onAccept = { throw IOException("no space left") }

      val outcomes = List(LEGACY_MAX_ATTEMPTS + 2) { phone.launch().single() }

      assertSoftly {
        outcomes.map { it.result to it.attempt }.toSet() shouldBe setOf(FAILED to 0)
        phone.errors shouldBe List(LEGACY_MAX_ATTEMPTS + 2) { "legacy_records_not_accepted" to mapOf("source" to "pws.3.0.0.db") }
        phone.file.readText() shouldBe "old database"
        phone.quarantined.exists() shouldBe false
      }

      phone.onAccept = {}
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(COMPLETE to 1)
      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
    }

    test("the file cannot be moved to quarantine: its records are not given again, and it goes there when it can") {
      val phone = phone()
      phone.blockQuarantine()

      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
      List(3) { phone.launch() }.flatten().shouldBeEmpty()

      phone.accepted.size shouldBe 1
      phone.file.readText() shouldBe "old database"

      phone.unblockQuarantine()
      phone.launch().shouldBeEmpty()
      assertSoftly {
        phone.accepted.size shouldBe 1
        phone.file.exists() shouldBe false
        phone.quarantined.readText() shouldBe "old database"
        phone.prefs.onDisk.keys.shouldBeEmpty()
      }
    }

    test("a kind cannot be read: the others are given once, the file stays for the counted attempts, then goes to quarantine") {
      listOf("songs" to listOf("favorites", "history"), "tags" to EVERY_KIND - "tags", "history" to EVERY_KIND - "history").forEach { (table, readable) ->
        withClue(table) {
          val phone = phone(oldDatabase(damagedTable = table))

          val outcomes = List(LEGACY_MAX_ATTEMPTS) { phone.launch().single().also { if (it.result == FAILED) phone.file.exists() shouldBe true } }

          outcomes.map { it.result to it.attempt } shouldContainExactly listOf(FAILED to 1, FAILED to 2, FAILED to 3, FAILED to 4, GAVE_UP to 5)
          phone.accepted.map { it.kinds() } shouldContainExactly listOf(readable)
          phone.file.exists() shouldBe false
          phone.quarantined.exists() shouldBe true
          phone.prefs.onDisk.keys.shouldBeEmpty()
        }
      }
    }

    test("rows that cannot be parsed: the others are given, and it is reported how many of a kind were skipped") {
      val phone = phone(DATABASE_WITH_BAD_ROWS)

      val outcome = phone.launch().single()

      assertSoftly {
        outcome.result shouldBe PARTIAL
        outcome.report shouldBe MigrationReport(skipped = 4)
        phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
        phone.errors shouldContainExactly listOf(skippedRecords("edited_songs", 1), skippedRecords("tags", 2), skippedRecords("history", 1))
        phone.quarantined.readText() shouldBe "old database"
        phone.prefs.onDisk.keys.shouldBeEmpty()
      }
    }

    test("the launch that reads the last kind does not say that all is here when an earlier one has skipped a record") {
      val phone = phone(oldDatabase(damagedTable = "tags", history = listOf("PV800#3" to "25.02.2025 18:03")))
      phone.launch().map { it.result } shouldContainExactly listOf(FAILED)
      phone.old = oldDatabase()

      val outcome = phone.launch().single()

      outcome.result shouldBe PARTIAL
      outcome.report?.skipped shouldBe 1
      phone.errors shouldContainExactly listOf(skippedRecords("history", 1))
      phone.prefs.onDisk.keys.shouldBeEmpty()
    }

    test("the pair: every row is read - nothing is reported") {
      val phone = phone()
      phone.launch().map { it.result to it.report?.skipped } shouldContainExactly listOf(COMPLETE to 0)
      phone.errors.shouldBeEmpty()
    }

    test("a kind that can be read later comes alone: the user may have removed something of the others") {
      val phone = phone(oldDatabase(damagedTable = "history"))
      phone.launch().map { it.result } shouldContainExactly listOf(FAILED)
      phone.old = oldDatabase()
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(COMPLETE to 2)
      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND - "history", listOf("history"))
    }

    test("given up, and cannot be moved to quarantine: not tried any more") {
      val phone = phone(oldDatabase(damagedTable = "tags"))
      phone.blockQuarantine()
      repeat(LEGACY_MAX_ATTEMPTS) { phone.launch() }
      List(3) { phone.launch() }.flatten().shouldBeEmpty()
      phone.accepted.size shouldBe 1
      phone.file.exists() shouldBe true
    }

    test("nothing in the old database: nothing to accept, the file goes to quarantine") {
      val phone = phone(OldDatabase(13))
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
      phone.accepted.shouldBeEmpty()
      phone.quarantined.exists() shouldBe true
    }

    test("the process dies before the records are written, or right after: they are given again, before anything of them is applied") {
      listOf(0, 1).forEach { written ->
        withClue("written: $written") {
          val phone = phone()
          phone.dieAfterAccepting = written
          shouldThrow<Died> { phone.launch() }
          phone.file.readText() shouldBe "old database"

          phone.dieAfterAccepting = null
          phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
          phone.accepted.map { it.kinds() } shouldContainExactly List(written + 1) { EVERY_KIND }
          phone.quarantined.exists() shouldBe true
        }
      }
    }

    test("the process dies between the mark and the quarantine: the next launch only moves the file") {
      val phone = phone()
      phone.afterHandOver = { throw Died() }
      shouldThrow<Died> { phone.launch() }
      phone.file.exists() shouldBe true

      phone.afterHandOver = {}
      phone.launch().shouldBeEmpty()
      phone.accepted.size shouldBe 1
      phone.quarantined.readText() shouldBe "old database"
    }

    test("a failure after the records are accepted does not give them again") {
      val phone = phone()
      phone.afterHandOver = { error("the count") }
      phone.launch().map { it.result } shouldContainExactly listOf(FAILED)
      phone.launch().shouldBeEmpty()
      phone.accepted.size shouldBe 1
      phone.quarantined.exists() shouldBe true
    }

    test("a cancellation is not a refusal to accept") {
      val phone = phone()
      phone.onAccept = { throw CancellationException("left") }
      shouldThrow<CancellationException> { phone.launch() }
      phone.errors.shouldBeEmpty()
      phone.file.exists() shouldBe true
      phone.onAccept = {}
      phone.launch()
      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
    }

    test("every file is migrated, the newest database first: where two disagree, the first one is right") {
      // by age, not by number: 3.2.0-rc.1 … rc.7 made pws.3.3.0.db before 3.2.0 made pws.3.2.3.db
      DATABASE_PREV_NAMES.toList() shouldBe listOf(
        "pws.3.2.3.db",
        "pws.3.3.0.db",
        "pws.3.0.0.db",
        "pws.2.3.0.db",
        "pws.2.0.0.db",
        "pws.1.8.0.db",
        "pws.1.2.0.db",
        "pws.1.1.0.db",
        "pws.0.9.1.db",
      )

      val dir = tempdir()
      val files = listOf("pws.3.0.0.db", "pws.2.3.0.db", "pws.2.0.0.db").map { File(dir, it) }
      files.filterNot { it.name == "pws.2.3.0.db" }.forEach { it.writeText("old database") }
      val order = mutableListOf<String>()
      val outcomes = migrateLegacyFiles(files, FakePreferences()) { file, _ ->
        order += file.name
        if (file.name == "pws.3.0.0.db") error("damaged") else MigrationReport()
      }
      order shouldContainExactly listOf("pws.3.0.0.db", "pws.2.0.0.db")
      outcomes.map { it.result } shouldContainExactly listOf(FAILED, COMPLETE)
    }
  })

private class Died : Error("the process was killed")

private fun oldDatabase(damagedTable: String? = null, history: List<Pair<String, String>> = listOf("PV3300#1" to "2025-02-25 18:03:02")) = OldDatabase(
  version = 12,
  songs = listOf(OldSong(listOf("PV3300#1"), isEdited = true), OldSong(listOf("PV800#3"))),
  favorites = listOf("PV800#3"),
  history = history,
  tags = listOf(OldTag("custom-00001", "Мои любимые", songs = listOf("PV800#3"))),
  damagedTable = damagedTable,
)

/** Next to good records: an edit without a text, a view with another time format, a tag of two songs with a color that is none. */
private val DATABASE_WITH_BAD_ROWS = OldDatabase(
  version = 12,
  songs = listOf(OldSong(listOf("PV3300#1"), isEdited = true), OldSong(listOf("PV3300#2"), lyric = " ", isEdited = true), OldSong(listOf("PV800#3"))),
  favorites = listOf("PV800#3"),
  history = listOf("PV3300#1" to "2025-02-25 18:03:02", "PV800#3" to "25.02.2025 18:03"),
  tags = listOf(
    OldTag("custom-00001", "Мои любимые", songs = listOf("PV800#3")),
    OldTag("custom-00002", "Утренние", color = "зелёный", songs = listOf("PV3300#1", "PV3300#2")),
  ),
)

private fun skippedRecords(kind: String, count: Int) =
  "legacy_records_skipped" to mapOf("source" to "pws.3.0.0.db", "kind" to kind, "items_skipped" to "$count")

private fun Backup.kinds(): List<String> =
  EVERY_KIND.zip(listOf(songs, favorites, history, tags)).filterNot { (_, records) -> records.isNullOrEmpty() }.map { it.first }

/** A phone with [old] in `pws.3.0.0.db`. Preferences that were not committed do not live to the next [launch]. */
private class PhoneWithOldDatabase(private val dir: File, var old: OldDatabase) {
  val file = File(dir, "pws.3.0.0.db").apply { writeText("old database") }
  private val quarantine = File(dir, LEGACY_QUARANTINE_DIR)
  val quarantined = File(quarantine, file.name)
  val prefs = FakePreferences()
  val errors = mutableListOf<Pair<String?, Map<String, String>>>()

  /** What the pending restore has taken, in order. */
  val accepted = mutableListOf<Backup>()
  var onAccept: () -> Unit = {}

  /** How many times the records are written before the process dies in `accept`; null - it lives. */
  var dieAfterAccepting: Int? = null

  /** Between the mark and the quarantine. */
  var afterHandOver: () -> Unit = {}

  private val telemetry = object : Telemetry by NoOpTelemetry {
    override fun recordError(throwable: Throwable, message: String?, attributes: Map<String, String>) {
      errors += message to attributes
    }
  }

  fun blockQuarantine() = quarantine.writeText("a file where the directory must be")

  fun unblockQuarantine() = check(quarantine.delete())

  suspend fun launch(): List<LegacyMigrationOutcome> {
    prefs.restart()
    return migrateLegacyFiles(listOf(file), prefs) { dbFile, handedOver ->
      PwsDb2xDataProvider(old).handOverUserData(dbFile.name, handedOver, telemetry, ::accept)
      afterHandOver()
      MigrationReport(skipped = handedOver.skipped())
    }
  }

  private fun accept(records: Backup) {
    onAccept()
    if (dieAfterAccepting == 0) throw Died()
    accepted += records
    if (dieAfterAccepting != null) throw Died()
  }
}
