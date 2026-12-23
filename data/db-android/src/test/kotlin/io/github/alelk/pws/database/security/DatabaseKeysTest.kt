package io.github.alelk.pws.database.security

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Lock L6 (plan 2026-12-23, step 20): the outcome table of the passphrase, a row — a test, and the rule under it: **a new
 * passphrase was made - there was no database**.
 *
 * The mine: a passing error of Keystore is taken for "there is no key", a new passphrase is made, and the database of the
 * user never opens again. Or the other way round: a new user is shown an error.
 *
 * Tests marked `PENDING(20.2)` describe what step 20.2 builds. It changes [askForPassphrase] (and [FakeStorage], when
 * [KeyStorage] gets new methods), turns `xtest` into `test` and leaves the expectations alone.
 */
class DatabaseKeysTest :
  FunSpec({

    context("the format of released versions") {
      // Made by encrypt() of KeyManager at 881114d (3.8.2-rc.1), key 00 01 … 1f. A value like this is on every phone.
      val releasedKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
      val releasedValue = "y0WxQ71PT7JL2Tt18uzZJf08R7mWcS+pi9DbwdS6gy5PCXZ8y1y57zCHzPhYDjEtdNRqzzKi2qhN\n" +
        "CG3JieyiMkak4oWSHVyvQG/GHpnCvqfMQcJ84lh/jg2ur80=\n"
      val releasedPassphrase = "00112233445566778899aabbccddeeff".repeat(2)

      test("a stored value is decrypted") {
        AesGcmKey(releasedKey).decrypt(Base64.getMimeDecoder().decode(releasedValue)).decodeToString() shouldBe releasedPassphrase
      }

      test("a new value has the same layout: 12 bytes of IV, the ciphertext, 16 bytes of the tag") {
        val value = AesGcmKey(releasedKey).encrypt(releasedPassphrase.toByteArray())
        value.size shouldBe 12 + 64 + 16
        val released = Cipher.getInstance("AES/GCM/NoPadding")
        released.init(Cipher.DECRYPT_MODE, releasedKey, GCMParameterSpec(128, value.copyOf(12)))
        released.doFinal(value.copyOfRange(12, value.size)).decodeToString() shouldBe releasedPassphrase
      }

      test("a new passphrase is 64 lowercase hex characters, another one every time") {
        val made = List(3) { generatePassphrase() }
        made.forEach { it.matches(Regex("[0-9a-f]{64}")) shouldBe true }
        made.toSet().size shouldBe 3
      }
    }

    context("the outcome table") {
      test("a stored value that is decrypted is the passphrase, with a database and without, whatever is left of v1") {
        for (database in listOf(true, false)) {
          for (v1 in V1.entries) {
            val phone = Installation(database, Stored.Encrypted, v1)
            val before = phone.snapshot()
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Ready(STORED_PASSPHRASE)
              phone.snapshot() shouldBe before
            }
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] database, a stored value, and Keystore refuses for good or the value is damaged: lost") {
        val refused = Keystore.entries.filter { it.isFinal }.map { Installation(true, Stored.Encrypted, keystore = it) }
        val damaged = listOf(Stored.NotBase64, Stored.ShorterThanIv).map { Installation(true, it) }
        assertSoftly {
          (refused + damaged).forEach { withClue(it) { it.askForPassphrase() shouldBe Answer.Lost } }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] database, a stored value, and any other error of Keystore or no key at all: unavailable") {
        assertSoftly {
          PASSING_ERRORS.forEach {
            val phone = Installation(true, Stored.Encrypted, keystore = it)
            withClue(phone) { phone.askForPassphrase() shouldBe Answer.Unavailable }
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] an error that goes away by the third attempt is not noticed, one attempt later it is") {
        assertSoftly {
          PASSING_ERRORS.forEach { error ->
            fun answerAfter(failures: Int) = Installation(true, Stored.Encrypted, keystore = error, failures = failures).askForPassphrase()
            withClue(error) {
              answerAfter(failures = 1) shouldBe Answer.Ready(STORED_PASSPHRASE)
              answerAfter(failures = 2) shouldBe Answer.Ready(STORED_PASSPHRASE)
              answerAfter(failures = 3) shouldBe Answer.Unavailable
            }
          }
        }
      }

      test("database, nothing stored, v1 is readable: it is the passphrase, and from now on it is stored") {
        val phone = Installation(database = true, v1 = V1.Readable)
        phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
        phone.storage.v1 = V1.Throws
        phone.askAfterRestart() shouldBe Answer.Ready(V1_PASSPHRASE)
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] database, nothing stored, v1 is there and cannot be read: unavailable") {
        assertSoftly {
          listOf(V1.Throws, V1.Hidden).forEach { v1 ->
            val phone = Installation(database = true, v1 = v1)
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Unavailable
              phone.storage.onDisk.keys.shouldBeEmpty()
            }
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] database, nothing stored, no v1: lost") {
        val phone = Installation(database = true)
        phone.askForPassphrase() shouldBe Answer.Lost
        phone.storage.onDisk.keys.shouldBeEmpty()
      }

      test("no database, nothing stored, v1 is readable: it is the passphrase - the old database waits for it") {
        val phone = Installation(database = false, v1 = V1.Readable)
        phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
        phone.storage.v1 = V1.Throws
        phone.askAfterRestart() shouldBe Answer.Ready(V1_PASSPHRASE)
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] no database, the stored value is not decrypted, v1 is readable: it is the passphrase") {
        assertSoftly {
          NOT_DECRYPTED.map { (stored, keystore) -> Installation(false, stored, V1.Readable, keystore) }.forEach { phone ->
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
              phone.askAfterRestart() shouldBe Answer.Ready(V1_PASSPHRASE)
            }
          }
        }
      }

      test("no database, nothing stored, v1 is not there or cannot be read: a new passphrase") {
        listOf(V1.None, V1.Throws, V1.Hidden).forEach { v1 ->
          val phone = Installation(database = false, v1 = v1)
          withClue(phone) {
            phone.askForPassphrase() shouldBe Answer.Ready("new-passphrase-1")
            phone.askAfterRestart() shouldBe Answer.Ready("new-passphrase-1")
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] no database, the stored value is not decrypted, no readable v1: a new passphrase") {
        assertSoftly {
          for ((stored, keystore) in NOT_DECRYPTED) {
            for (v1 in listOf(V1.None, V1.Throws, V1.Hidden)) {
              val phone = Installation(false, stored, v1, keystore)
              withClue(phone) {
                phone.askForPassphrase() shouldBe Answer.Ready("new-passphrase-1")
                phone.askAfterRestart() shouldBe Answer.Ready("new-passphrase-1")
              }
            }
          }
        }
      }
    }

    context("in every combination of the table") {
      test("guard: the combinations are there, and the made passphrases are seen") {
        Installation.all().size shouldBeGreaterThanOrEqual 200
        Installation.all().count { it.askForPassphrase() is Answer.Ready } shouldBeGreaterThanOrEqual 30
        Installation.all().sumOf { phone ->
          phone.askForPassphrase()
          phone.generated.size
        } shouldBeGreaterThanOrEqual 20
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] THE RULE: a new passphrase was made - there was no database") {
        val phones = Installation.all().onEach { it.askForPassphrase() }
        phones.filter { phone -> phone.generated.any { (_, database) -> database } }.map { "$it" }.shouldBeEmpty()
        // the rule is not kept by making nothing at all
        phones.count { it.generated.isNotEmpty() } shouldBeGreaterThanOrEqual 20
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] the pair: without a database nothing keeps the app from starting") {
        val phones = Installation.all().filterNot { it.database }
        phones.size shouldBeGreaterThanOrEqual 100
        phones.map { it to it.askForPassphrase() }.filterNot { (_, answer) -> answer is Answer.Ready }.map { "$it" }.shouldBeEmpty()
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] with a database the answer is never an exception, and all three answers occur") {
        val answers = Installation.all().filter { it.database }.map { it to it.askForPassphrase() }
        answers.filter { (_, answer) -> answer is Answer.Threw }.map { "$it" }.shouldBeEmpty()
        answers.map { (_, answer) -> answer::class }.toSet() shouldBe setOf(Answer.Ready::class, Answer.Lost::class, Answer.Unavailable::class)
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] without a passphrase nothing is written and no key is made: a later attempt finds all as it was") {
        val changed = Installation.all().filter { phone ->
          val before = phone.snapshot()
          phone.askForPassphrase() !is Answer.Ready && phone.snapshot() != before
        }
        changed.map { "$it" }.shouldBeEmpty()
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] the first stored value and the key that has encrypted it are never overwritten") {
        Installation.all().onEach { it.askForPassphrase() }.filterNot { it.keepsFirstValueAndItsKey() }.map { "$it" }.shouldBeEmpty()
      }

      test("a passphrase that was given is given again after a restart") {
        val given = Installation.all().map { it to it.askForPassphrase() }.filter { (_, answer) -> answer is Answer.Ready }
        given.size shouldBeGreaterThanOrEqual 30
        given.filterNot { (phone, answer) -> phone.askAfterRestart() == answer }.map { "$it" }.shouldBeEmpty()
      }
    }

    context("a passphrase that could not be saved is not used") {
      val starts = listOf(V1.None, V1.Readable)

      // PENDING(20.2)
      xtest("[PENDING(20.2)] the disk is full: unavailable, also when asked again; with space it works and stays") {
        assertSoftly {
          starts.forEach { v1 ->
            val phone = Installation(database = false, v1 = v1).apply { storage.canWrite = false }
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Unavailable
              // SharedPreferences keeps in memory what has not reached the disk: it must not pass for a stored value
              phone.askForPassphrase() shouldBe Answer.Unavailable
              phone.storage.canWrite = true
              val answer = phone.askForPassphrase()
              answer.shouldBeInstanceOf<Answer.Ready>()
              phone.askAfterRestart() shouldBe answer
            }
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] Keystore cannot make a key: unavailable") {
        assertSoftly {
          starts.forEach { v1 ->
            val phone = Installation(database = false, v1 = v1).apply { vault.canCreate = false }
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Unavailable
              phone.storage.onDisk.keys.shouldBeEmpty()
            }
          }
        }
      }

      // PENDING(20.2)
      xtest("[PENDING(20.2)] a new key does not decrypt what it has just encrypted: unavailable") {
        assertSoftly {
          starts.forEach { v1 ->
            val phone = Installation(database = false, v1 = v1).apply { vault.newKeysAreBroken = true }
            withClue(phone) { phone.askForPassphrase() shouldBe Answer.Unavailable }
          }
        }
      }
    }

    test("two phones do not share a passphrase or a key") {
      val (one, other) = List(2) { Installation(database = false) }.onEach { it.askForPassphrase() }
      one.vault.keys.values.single() shouldNotBe other.vault.keys.values.single()
    }
  })

/** Errors of Keystore after which the key may well be there. */
private val PASSING_ERRORS = Keystore.entries.filterNot { it.isFinal || it == Keystore.Works }

/** Every way for a stored value not to be decrypted. */
private val NOT_DECRYPTED: List<Pair<Stored, Keystore>> =
  Keystore.entries.filter { it != Keystore.Works }.map { Stored.Encrypted to it } +
    listOf(Stored.NotBase64 to Keystore.Works, Stored.ShorterThanIv to Keystore.Works)

/** What the app gets to know when it asks for the passphrase. */
private sealed interface Answer {
  data class Ready(val passphrase: String) : Answer
  data object Lost : Answer
  data object Unavailable : Answer

  /** No answer: today this is a crash at every launch. */
  data class Threw(val error: String) : Answer
}

/** The seam of L6: step 20.2 changes this body, and nothing else, to its own outcomes. */
private fun Installation.askForPassphrase(): Answer = runCatching { keys().getOrCreatePassphrase().decodeToString() }
  .fold({ Answer.Ready(it) }, { Answer.Threw(it.javaClass.simpleName) })

/** The next launch: only what is on the disk is left. */
private fun Installation.askAfterRestart(): Answer {
  storage.restart()
  return askForPassphrase()
}
