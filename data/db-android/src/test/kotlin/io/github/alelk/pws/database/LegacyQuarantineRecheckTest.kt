package io.github.alelk.pws.database

import android.database.sqlite.SQLiteFullException
import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.database.security.LegacyPassphrase
import io.github.alelk.pws.database.security.withoutConstructor
import io.github.alelk.pws.database.support.OldDatabase
import io.github.alelk.pws.database.support.OldSong
import io.github.alelk.pws.database.support.OldTag
import io.github.alelk.pws.database.support.PwsDb2xDataProvider
import io.github.alelk.pws.domain.telemetry.NoOpTelemetry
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
private val FAILED = LegacyMigrationOutcome.Result.FAILED_RETRY
private val WAITING = LegacyMigrationOutcome.Result.WAITING_FOR_KEY

private const val PRESENT = "present"
private const val OLDER = "older"
private const val NAME = "pws.3.2.3.db"
private val EVERY_KIND = listOf("edited songs", "favorites", "history", "tags")

private fun readable(passphrase: String) = LegacyPassphrase.Readable(passphrase.toByteArray())

/**
 * The databases that 3.3.0 – 3.8.1 gave up on unread (K1, plan 2026-12-23, DS20) come back from quarantine.
 *
 * The mine: one that had been read long ago comes back too, and with it everything the user has removed since.
 *
 * SQLCipher does not run here: a file "opens" when the passphrase is its first line.
 */
class LegacyQuarantineRecheckTest :
  FunSpec({
    fun phone(encryptedWith: String = OLDER) = PhoneWithQuarantine(tempdir()).apply { quarantined(NAME, encryptedWith) }

    test("it does not open with the present passphrase and opens with the older one: migrated once, and it stays where it is") {
      val phone = phone()
      val file = phone.file(NAME)
      val bytes = file.readText()

      val outcomes = phone.launch()

      assertSoftly {
        outcomes.map { Triple(it.sourceName, it.result, it.attempt) } shouldContainExactly listOf(Triple("legacy-migrated/$NAME", COMPLETE, 1))
        phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
        file.readText() shouldBe bytes
      }
      phone.tried.clear()
      phone.launch().shouldBeEmpty()
      phone.appVersion = "next"
      phone.launch().shouldBeEmpty()
      assertSoftly {
        phone.accepted.size shouldBe 1
        phone.tried.shouldBeEmpty()
      }
    }

    test("it opens with the present passphrase: nothing comes back, neither now nor when the passphrase is another one later") {
      val phone = phone(encryptedWith = PRESENT)
      phone.launch().shouldBeEmpty()

      phone.appVersion = "next"
      phone.present = "a new one"
      phone.older = readable(PRESENT)
      phone.tried.clear()
      phone.launch().shouldBeEmpty()

      assertSoftly {
        phone.accepted.shouldBeEmpty()
        phone.tried.shouldBeEmpty()
      }
    }

    test("it was read before it went to quarantine, with the older passphrase: it is not read again") {
      listOf("pws.3.2.3.db", "pws.3.3.0.db").forEach { name ->
        withClue(name) {
          val phone = PhoneWithQuarantine(tempdir())
          val file = File(phone.dir, name).apply { writeText("$OLDER\nrecords") }
          phone.migrateInPlace(file).map { it.result } shouldContainExactly listOf(COMPLETE)
          phone.file(name).exists() shouldBe true

          phone.launch().shouldBeEmpty()

          phone.accepted.size shouldBe 1
          phone.tried.shouldBeEmpty()
        }
      }
    }

    test("it went to quarantine without having been read: it is looked at") {
      val phone = PhoneWithQuarantine(tempdir())
      val file = File(phone.dir, NAME).apply { writeText("$OLDER\nrecords") }
      phone.prefs.edit().putInt("attempts-v2:$NAME", LEGACY_MAX_ATTEMPTS).commit()
      phone.migrateInPlace(file).map { it.result } shouldContainExactly listOf(LegacyMigrationOutcome.Result.FAILED_GAVE_UP)
      phone.accepted.shouldBeEmpty()

      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
      phone.accepted.size shouldBe 1
    }

    test("a database was set aside here: the passphrase is another one since, and no file is looked at") {
      val phone = phone()
      File(phone.dir, "unopened/20261224-100000").mkdirs()
      File(phone.dir, "unopened/20261224-100000/pws.db").writeText("set aside")

      phone.launch().shouldBeEmpty()

      assertSoftly {
        phone.tried.shouldBeEmpty()
        phone.accepted.shouldBeEmpty()
        phone.prefs.onDisk.keys.shouldBeEmpty()
      }
    }

    test("a copy of the file of the passphrase and a move that was undone are not a database set aside") {
      val phone = phone()
      File(phone.dir, "unopened/moving").mkdirs()
      File(phone.dir, "unopened/pws_db_security_v2.1.xml").writeText("<map />")
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
    }

    test("no other key, or neither of the two opens it: nothing comes, and it is looked at once per version") {
      val noOther = LegacyPassphrase.None
      listOf(noOther, readable(PRESENT), readable("of another phone")).forEach { older ->
        withClue(older) {
          val phone = phone(encryptedWith = OLDER).apply { this.older = older }
          phone.launch().shouldBeEmpty()
          phone.tried.clear()
          phone.launch().shouldBeEmpty()
          phone.tried.shouldBeEmpty()

          phone.appVersion = "next"
          phone.older = readable(OLDER)
          phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
        }
      }
    }

    test("the older passphrase is the present one: a file that did not open once is not taken for one of another key") {
      val phone = phone(encryptedWith = PRESENT).apply {
        older = readable(PRESENT)
        failsToOpen = 1
      }
      phone.launch().shouldBeEmpty()
      phone.accepted.shouldBeEmpty()
    }

    test("the older passphrase cannot be read now: no answer yet, the next launch looks again") {
      val phone = phone().apply { older = LegacyPassphrase.Unreadable(IOException("Keystore does not answer")) }

      List(2) { phone.launch().single() }.map { it.result to it.attempt } shouldContainExactly List(2) { WAITING to 0 }

      phone.older = readable(OLDER)
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
    }

    test("the records are not written down, the disk is full, or the run is cancelled: the next launch does it again") {
      val phone = phone()
      phone.onAccept = { throw IOException("no space left") }
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(FAILED to 0)
      phone.onAccept = { throw withoutConstructor<SQLiteFullException>() }
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(FAILED to 0)
      phone.onAccept = {}
      phone.afterHandOver = { throw withoutConstructor<SQLiteFullException>() }
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(FAILED to 0)
      phone.afterHandOver = { throw CancellationException("left") }
      shouldThrow<CancellationException> { phone.launch() }

      phone.afterHandOver = {}
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
      // the records that had got to the pending restore are not given again
      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND)
    }

    test("the process dies in the middle: not tried again by this version, so it starts; the next one tries") {
      val phone = phone()
      phone.onAccept = { throw OutOfMemoryError("too big") }
      shouldThrow<OutOfMemoryError> { phone.launch() }

      phone.launch().shouldBeEmpty()

      phone.appVersion = "next"
      phone.onAccept = {}
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)
    }

    test("a kind cannot be read: the others are given once, and a later version gives only the rest") {
      val phone = phone().apply { old = oldDatabase(damagedTable = "history") }
      phone.launch().map { it.result to it.attempt } shouldContainExactly listOf(FAILED to 1)
      phone.launch().shouldBeEmpty()

      phone.appVersion = "next"
      phone.old = oldDatabase()
      phone.launch().map { it.result } shouldContainExactly listOf(COMPLETE)

      phone.accepted.map { it.kinds() } shouldContainExactly listOf(EVERY_KIND - "history", listOf("history"))
    }

    test("only encrypted databases are looked at, a later copy of one before the first, and side files are not databases") {
      val phone = PhoneWithQuarantine(tempdir())
      listOf("pws.3.0.0.db", "pws.2.3.0.db", "pws.3.3.0.db", NAME, "$NAME.2", "$NAME.10").forEach { phone.quarantined(it, OLDER) }
      listOf("$NAME-wal", "$NAME.2-shm").forEach { phone.quarantined(it, OLDER) }

      phone.launch().map { it.sourceName.substringAfter('/') } shouldContainExactly listOf("$NAME.10", "$NAME.2", NAME, "pws.3.3.0.db")
    }

    test("the encrypted databases are the newest ones of the list: they are read before the ones in their places") {
      ENCRYPTED_DATABASE_PREV_NAMES shouldBe DATABASE_PREV_NAMES.take(ENCRYPTED_DATABASE_PREV_NAMES.size)
    }
  })

private fun oldDatabase(damagedTable: String? = null) = OldDatabase(
  version = 13,
  songs = listOf(OldSong(listOf("PV3300#1"), isEdited = true), OldSong(listOf("PV800#3"))),
  favorites = listOf("PV800#3"),
  history = listOf("PV3300#1" to "2025-02-25 18:03:02"),
  tags = listOf(OldTag("custom-00001", "Мои любимые", songs = listOf("PV800#3"))),
  damagedTable = damagedTable,
)

private fun Backup.kinds(): List<String> =
  EVERY_KIND.zip(listOf(songs, favorites, history, tags)).filterNot { (_, records) -> records.isNullOrEmpty() }.map { it.first }

/** The `databases/` directory of a phone. Preferences that were not committed do not live to the next [launch]. */
private class PhoneWithQuarantine(val dir: File) {
  private val quarantine = File(dir, LEGACY_QUARANTINE_DIR)
  val prefs = FakePreferences()
  var appVersion = "this"
  var present = PRESENT
  var older: LegacyPassphrase = readable(OLDER)
  var old = oldDatabase()

  /** So many openings fail whatever the passphrase is, e.g. an error of the disk. */
  var failsToOpen = 0

  /** The passphrases that files have been opened with. */
  val tried = mutableListOf<String>()

  /** What the pending restore has taken, in order. */
  val accepted = mutableListOf<Backup>()
  var onAccept: () -> Unit = {}
  var afterHandOver: () -> Unit = {}

  fun file(name: String) = File(quarantine, name)

  fun quarantined(name: String, encryptedWith: String) {
    quarantine.mkdirs()
    file(name).writeText("$encryptedWith\nrecords")
  }

  suspend fun launch(): List<LegacyMigrationOutcome> {
    prefs.restart()
    return recheckQuarantinedDatabases(
      databases = dir,
      prefs = prefs,
      appVersion = appVersion,
      passphrase = present.toByteArray(),
      legacyPassphrase = { older },
      opens = { file, passphrase ->
        tried += passphrase.decodeToString()
        failsToOpen-- <= 0 && file.readLines().first() == passphrase.decodeToString()
      },
      migrate = { _, _, handedOver -> migrate(handedOver) },
    )
  }

  /** The migration of a database that is still in its place, which the older passphrase opens. */
  suspend fun migrateInPlace(file: File): List<LegacyMigrationOutcome> {
    prefs.restart()
    return migrateLegacyFiles(listOf(file), prefs) { _, handedOver -> migrate(handedOver) }
  }

  private suspend fun migrate(handedOver: HandedOverKinds): MigrationReport {
    PwsDb2xDataProvider(old).handOverUserData(NAME, handedOver, NoOpTelemetry) { records ->
      onAccept()
      accepted += records
    }
    afterHandOver()
    return MigrationReport()
  }
}
