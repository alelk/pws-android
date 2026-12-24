package io.github.alelk.pws.database

import io.github.alelk.pws.database.security.FakePreferences
import io.github.alelk.pws.database.security.Installation
import io.github.alelk.pws.database.security.STORED_PASSPHRASE
import io.github.alelk.pws.database.security.Stored
import io.github.alelk.pws.database.security.V1
import io.github.alelk.pws.database.security.V1_PASSPHRASE
import io.github.alelk.pws.database.security.passphraseOrThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.io.File
import java.io.IOException

private val COMPLETE = LegacyMigrationOutcome.Result.COMPLETE
private val WAITING = LegacyMigrationOutcome.Result.WAITING_FOR_KEY
private val FAILED = LegacyMigrationOutcome.Result.FAILED_RETRY
private val GAVE_UP = LegacyMigrationOutcome.Result.FAILED_GAVE_UP

/**
 * `pws.3.2.3.db` is encrypted with the passphrase of older versions (K1, plan 2026-12-23, step 20.2). While that one cannot
 * be read, the file waits: the five attempts are for a file that does not migrate, not for Keystore that does not answer.
 *
 * SQLCipher does not run here: a file "opens" when the passphrase is its first line.
 */
class LegacyFileWaitsForKeyTest :
  FunSpec({
    /** The phone after the first launch of the new version, at which v1 could not be read: the new database has a passphrase of its own. */
    class Phone(v1: V1, encryptedWith: String = V1_PASSPHRASE) {
      val installation = Installation(database = true, stored = Stored.Encrypted, v1 = v1)
      val file = File(tempdir(), "pws.3.2.3.db").apply { writeText("$encryptedWith\nfavorites") }
      val attempts = FakePreferences()
      val tried = mutableListOf<String>()

      suspend fun launch(): LegacyMigrationOutcome = migrateLegacyFile(file, attempts) {
        val keys = installation.keys()
        openWithEitherPassphrase(keys.passphrase().passphraseOrThrow(), keys::legacyPassphrase) { passphrase ->
          tried += passphrase.decodeToString()
          if (file.readLines().first() != passphrase.decodeToString()) throw IOException("file is not a database")
        }
        MigrationReport(favorites = MigrationCount(1, 1))
      }
    }

    test("v1 cannot be read: the file waits however many launches it takes, no attempt is counted; then its data comes") {
      listOf(V1.Throws, V1.Hidden).forEach { v1 ->
        val phone = Phone(v1)
        val outcomes = List(LEGACY_MAX_ATTEMPTS + 2) { phone.launch() }
        outcomes.map { it.result }.toSet() shouldBe setOf(WAITING)
        outcomes.map { it.attempt }.toSet() shouldBe setOf(0)
        outcomes.forEach { it.cause shouldNotBe null }
        phone.attempts.getInt("attempts-v2:pws.3.2.3.db", 0) shouldBe 0
        phone.file.exists() shouldBe true

        phone.installation.storage.v1 = V1.Readable
        val outcome = phone.launch()
        outcome.result shouldBe COMPLETE
        outcome.attempt shouldBe 1
        phone.file.exists() shouldBe false
        File(phone.file.parentFile, "$LEGACY_QUARANTINE_DIR/pws.3.2.3.db").readLines().last() shouldBe "favorites"
      }
    }

    test("that the file waits is an error to report once per version of the app, however long it waits") {
      val phone = Phone(V1.Throws)
      suspend fun launch(appVersion: String): Boolean {
        phone.attempts.restart()
        return listOf(phone.launch()).reportingWaitOncePerVersion(phone.attempts, appVersion).single().isNewWait
      }

      listOf("3.8.2", "3.8.2", "3.8.2", "3.9.0", "3.9.0").map { launch(it) } shouldContainExactly listOf(true, false, false, true, false)
    }

    test("attempts that were counted before are neither lost nor used up by waiting") {
      val phone = Phone(V1.Throws)
      phone.attempts.edit().putInt("attempts-v2:pws.3.2.3.db", LEGACY_MAX_ATTEMPTS - 1).commit()
      repeat(2) { phone.launch().result shouldBe WAITING }
      phone.attempts.getInt("attempts-v2:pws.3.2.3.db", 0) shouldBe LEGACY_MAX_ATTEMPTS - 1
    }

    test("the present passphrase is tried first, and v1 only when it does not fit") {
      Phone(V1.Readable).apply { launch().result shouldBe COMPLETE }.tried shouldContainExactly listOf(STORED_PASSPHRASE, V1_PASSPHRASE)
      val same = Phone(V1.Throws, encryptedWith = STORED_PASSPHRASE)
      same.launch().result shouldBe COMPLETE
      same.tried shouldContainExactly listOf(STORED_PASSPHRASE)
      same.installation.storage.legacyReads shouldBe 0
    }

    test("the pair: no v1, or it is read and does not fit either - the attempts are counted as before") {
      listOf(V1.None, V1.Readable).forEach { v1 ->
        val phone = Phone(v1, encryptedWith = "another phone")
        List(LEGACY_MAX_ATTEMPTS) { phone.launch() }.map { it.result to it.attempt } shouldContainExactly
          listOf(FAILED to 1, FAILED to 2, FAILED to 3, FAILED to 4, GAVE_UP to 5)
        phone.attempts.all.keys.shouldBeEmpty()
      }
    }
  })
