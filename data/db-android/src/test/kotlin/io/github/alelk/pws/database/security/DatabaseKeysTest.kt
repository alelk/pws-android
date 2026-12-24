package io.github.alelk.pws.database.security

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempfile
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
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
 * See it red: in `DatabaseKeys.withNothingStored()` answer `LegacyPassphrase.None` with `save(generate()…)`.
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

      test("database, a stored value, and Keystore refuses for good or the value is damaged: lost") {
        val refused = Keystore.entries.filter { it.isFinal }.map { Installation(true, Stored.Encrypted, keystore = it) }
        val damaged = listOf(Stored.NotBase64, Stored.ShorterThanIv).map { Installation(true, it) }
        assertSoftly {
          (refused + damaged).forEach { withClue(it) { it.askForPassphrase() shouldBe Answer.Lost } }
        }
      }

      test("database, a stored value, and any other error of Keystore or no key at all: unavailable") {
        assertSoftly {
          PASSING_ERRORS.forEach {
            val phone = Installation(true, Stored.Encrypted, keystore = it)
            withClue(phone) { phone.askForPassphrase() shouldBe Answer.Unavailable }
          }
        }
      }

      test("an error that goes away by the third attempt is not noticed, one attempt later it is") {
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

      test("database, nothing stored, v1 is there and cannot be read: unavailable") {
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

      test("database, nothing stored, no v1: lost") {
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

      test("no database, the stored value is not decrypted, v1 is readable: it is the passphrase") {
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

      test("no database, the stored value is not decrypted, no readable v1: a new passphrase") {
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

      test("THE RULE: a new passphrase was made - there was no database") {
        val phones = Installation.all().onEach { it.askForPassphrase() }
        phones.filter { phone -> phone.generated.any { (_, database) -> database } }.map { "$it" }.shouldBeEmpty()
        // the rule is not kept by making nothing at all
        phones.count { it.generated.isNotEmpty() } shouldBeGreaterThanOrEqual 20
      }

      test("the pair: without a database nothing keeps the app from starting") {
        val phones = Installation.all().filterNot { it.database }
        phones.size shouldBeGreaterThanOrEqual 100
        phones.map { it to it.askForPassphrase() }.filterNot { (_, answer) -> answer is Answer.Ready }.map { "$it" }.shouldBeEmpty()
      }

      test("with a database the answer is never an exception, and all three answers occur") {
        val answers = Installation.all().filter { it.database }.map { it to it.askForPassphrase() }
        answers.filter { (_, answer) -> answer is Answer.Threw }.map { "$it" }.shouldBeEmpty()
        answers.map { (_, answer) -> answer::class }.toSet() shouldBe setOf(Answer.Ready::class, Answer.Lost::class, Answer.Unavailable::class)
      }

      test("without a passphrase nothing is written and no key is made: a later attempt finds all as it was") {
        val changed = Installation.all().filter { phone ->
          val before = phone.snapshot()
          phone.askForPassphrase() !is Answer.Ready && phone.snapshot() != before
        }
        changed.map { "$it" }.shouldBeEmpty()
      }

      test("the first stored value and the key that has encrypted it are never overwritten") {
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

      test("the disk is full: unavailable, also when asked again; with space it works and stays") {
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

      test("Keystore cannot make a key: unavailable") {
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

      test("a new key does not decrypt what it has just encrypted: unavailable") {
        assertSoftly {
          starts.forEach { v1 ->
            val phone = Installation(database = false, v1 = v1).apply { vault.newKeysAreBroken = true }
            withClue(phone) { phone.askForPassphrase() shouldBe Answer.Unavailable }
          }
        }
      }
    }

    context("a database, and v1 is the only one that can open it") {
      test("the stored value is lost for good, v1 is readable: v1 is given and nothing is written") {
        val finally = Keystore.entries.filter { it.isFinal }.map { Stored.Encrypted to it } +
          listOf(Stored.NotBase64 to Keystore.Works, Stored.ShorterThanIv to Keystore.Works)
        assertSoftly {
          finally.map { (stored, keystore) -> Installation(true, stored, V1.Readable, keystore) }.forEach { phone ->
            val before = phone.snapshot()
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
              phone.snapshot() shouldBe before
            }
          }
        }
      }

      test("the stored value is lost for good, v1 is there and cannot be read now: unavailable, and nothing is written") {
        assertSoftly {
          listOf(V1.Throws, V1.Hidden).forEach { v1 ->
            val phone = Installation(true, Stored.Encrypted, v1, Keystore.HasAnotherKey)
            val before = phone.snapshot()
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Unavailable
              phone.snapshot() shouldBe before
            }
          }
        }
      }

      test("Keystore has no key of the stored value, v1 is readable: v1 is given, nothing is written, and the stored value is back with its key") {
        val phone = Installation(true, Stored.Encrypted, V1.Readable, Keystore.HasNoKey, failures = 3)
        val before = phone.snapshot()
        phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
        phone.snapshot() shouldBe before
        phone.askAfterRestart() shouldBe Answer.Ready(STORED_PASSPHRASE)
      }

      test("Keystore has no key of the stored value, v1 is not there or cannot be read: unavailable, and nothing is written") {
        assertSoftly {
          listOf(V1.None, V1.Throws, V1.Hidden).forEach { v1 ->
            val phone = Installation(true, Stored.Encrypted, v1, Keystore.HasNoKey)
            val before = phone.snapshot()
            withClue(phone) {
              phone.askForPassphrase() shouldBe Answer.Unavailable
              phone.snapshot() shouldBe before
            }
          }
        }
      }

      test("the pair: Keystore did not answer whether the key is there - v1 does not take the place of the stored value") {
        val noAnswer = PASSING_ERRORS - Keystore.HasNoKey
        noAnswer.size shouldBe 3
        noAnswer.forEach { Installation(true, Stored.Encrypted, V1.Readable, it).askForPassphrase() shouldBe Answer.Unavailable }
      }

      test("nothing stored, and it cannot be saved: it is given all the same, and saved when it can be") {
        val obstacles = mapOf<String, Installation.(Boolean) -> Unit>(
          "the disk is full" to { storage.canWrite = !it },
          "no new key" to { vault.canCreate = !it },
          "a broken new key" to { vault.newKeysAreBroken = it },
        )
        assertSoftly {
          obstacles.forEach { (name, isInTheWay) ->
            val phone = Installation(database = true, v1 = V1.Readable)
            withClue(name) {
              phone.isInTheWay(true)
              repeat(2) { phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE) }
              phone.storage.onDisk.keys.shouldBeEmpty()

              phone.isInTheWay(false)
              phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
              phone.storage.v1 = V1.Throws
              phone.askAfterRestart() shouldBe Answer.Ready(V1_PASSPHRASE)
            }
          }
        }
      }
    }

    test("a new passphrase is read back as another one: unavailable") {
      Installation(database = false).apply { storage.cutsShort = true }.askForPassphrase() shouldBe Answer.Unavailable
    }

    context("the file of the passphrase was not read") {
      fun phone(database: Boolean, content: ByteArray = ByteArray(512)): Installation {
        val file = tempfile().apply { writeBytes(content) }
        return Installation(database, storageFile = file)
      }

      test("with a database: unavailable, not lost") {
        val phone = phone(database = true)
        phone.askForPassphrase() shouldBe Answer.Unavailable
        phone.storage.onDisk.keys.shouldBeEmpty()
        phone.vault.keys.keys.shouldBeEmpty()
      }

      test("with a database and v1 readable: v1 is given, the file that was not read is not written over") {
        val file = tempfile().apply { writeBytes(ByteArray(512)) }
        val phone = Installation(database = true, v1 = V1.Readable, storageFile = file)
        phone.askForPassphrase() shouldBe Answer.Ready(V1_PASSPHRASE)
        phone.storage.onDisk.keys.shouldBeEmpty()
        phone.vault.keys.keys.shouldBeEmpty()
      }

      test("the database has been set aside: its key is not replaced and the file is copied first, however many new passphrases come") {
        val first = "not read: \u0000"
        val news = listOf<Installation.() -> Answer>({ renew() }, { askForPassphrase() })
        news.forEach { makeNew ->
          val file = tempfile().apply { writeText(first) }
          val phone = Installation(database = false, storageFile = file)
          val key = SecretKeySpec(ByteArray(32), "AES").also { phone.vault.keys[DatabaseKeys.KEYSTORE_ALIAS] = it }

          phone.makeNew() shouldBe Answer.Ready("new-passphrase-1")
          file.writeText("written by the first new one")
          phone.renew() shouldBe Answer.Ready("new-passphrase-2")

          phone.vault.keys[DatabaseKeys.KEYSTORE_ALIAS] shouldBe key
          copiesOf(file).listFiles().orEmpty().map { it.readText() } shouldContain first
        }
      }

      test("the pair: without a database the app starts") {
        phone(database = false).askForPassphrase() shouldBe Answer.Ready("new-passphrase-1")
      }

      test("the pair: a file that was read and holds nothing is no obstacle to the answer: lost") {
        val empty = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map />\n"
        phone(database = true, content = empty.toByteArray()).askForPassphrase() shouldBe Answer.Lost
        phone(database = true, content = ByteArray(0)).askForPassphrase() shouldBe Answer.Lost
      }
    }

    context("a new passphrase in place of a stored one") {
      test("the old one stays with its key, the new one has a key of its own, however many times") {
        val phone = Installation(database = false, stored = Stored.Encrypted)
        val before = phone.storage.onDisk.toMap()
        (1..3).forEach { phone.renew() shouldBe Answer.Ready("new-passphrase-$it") }

        phone.askAfterRestart() shouldBe Answer.Ready("new-passphrase-3")
        phone.vault.keys.keys shouldBe setOf("pws_db_master_key", "pws_db_master_key.2", "pws_db_master_key.3", "pws_db_master_key.4")
        val onDisk = phone.storage.onDisk
        onDisk.keys shouldBe setOf("", ".old.1", ".old.2", ".old.3").flatMap { listOf("db_passphrase$it", "db_passphrase_alias$it") }.toSet()
        onDisk["db_passphrase.old.1"] shouldBe before.getValue("db_passphrase")
        // each one is decrypted by the key it is stored with
        listOf(".old.1" to STORED_PASSPHRASE, ".old.2" to "new-passphrase-1", ".old.3" to "new-passphrase-2").forEach { (name, passphrase) ->
          val key = AesGcmKey(phone.vault.keys.getValue(onDisk.getValue("db_passphrase_alias$name") as String))
          key.decrypt(Base64.getDecoder().decode(onDisk.getValue("db_passphrase$name") as String)).decodeToString() shouldBe passphrase
        }
      }

      test("with a database in place it is refused, and nothing is changed") {
        val phone = Installation(database = true, stored = Stored.Encrypted, keystore = Keystore.HasAnotherKey)
        val before = phone.snapshot()
        phone.renew() shouldBe Answer.Threw("IllegalStateException")
        phone.generated.shouldBeEmpty()
        phone.snapshot() shouldBe before
      }

      test("it could not be saved: the old one is still the stored one, now and after a restart") {
        val phone = Installation(database = false, stored = Stored.Encrypted).apply { storage.canWrite = false }
        val before = phone.storage.onDisk.toMap()
        phone.renew() shouldBe Answer.Unavailable
        phone.askForPassphrase() shouldBe Answer.Ready(STORED_PASSPHRASE)
        phone.askAfterRestart() shouldBe Answer.Ready(STORED_PASSPHRASE)
        phone.storage.onDisk shouldBe before

        phone.storage.canWrite = true
        phone.renew()
        phone.keepsFirstValueAndItsKey() shouldBe true
      }
    }

    test("a full disk is told from every other reason") {
      fun cause(phone: Installation) = phone.keys().passphrase().shouldBeInstanceOf<DatabaseKey.Unavailable>().cause
      cause(Installation(database = false).apply { storage.canWrite = false }).shouldBeInstanceOf<PassphraseNotSavedException>()
      val others = PASSING_ERRORS.map { Installation(true, Stored.Encrypted, keystore = it) } +
        Installation(true, v1 = V1.Throws) + Installation(false).apply { vault.canCreate = false }
      others.forEach { withClue(it) { (cause(it) is PassphraseNotSavedException) shouldBe false } }
    }

    test("the vault is given time between the attempts, and only then") {
      Installation(true, Stored.Encrypted).apply { askForPassphrase() }.pauses shouldBe 0
      Installation(true, Stored.Encrypted, keystore = Keystore.FailsToUse, failures = 1).apply { askForPassphrase() }.pauses shouldBe 1
      Installation(true, Stored.Encrypted, keystore = Keystore.FailsToUse).apply { askForPassphrase() }.pauses shouldBe 2
      Installation(true, Stored.Encrypted, keystore = Keystore.HasAnotherKey).apply { askForPassphrase() }.pauses shouldBe 0
    }

    test("the library that reads v1 is not called when there is no v1, or the stored passphrase is decrypted") {
      Installation.all().onEach { it.askForPassphrase() }.filter { it.storage.v1 == V1.None && it.storage.legacyReads > 0 }.shouldBeEmpty()
      Installation(true, Stored.Encrypted, V1.Readable).apply { askForPassphrase() }.storage.legacyReads shouldBe 0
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

  /** No answer: a crash at every launch. */
  data class Threw(val error: String) : Answer
}

private fun Installation.askForPassphrase(): Answer = answer { passphrase() }

private fun Installation.renew(): Answer = answer { renew() }

private fun Installation.answer(ask: DatabaseKeys.() -> DatabaseKey): Answer = runCatching { keys().ask() }.fold(
  {
    when (it) {
      is DatabaseKey.Ready -> Answer.Ready(it.passphrase.decodeToString())
      is DatabaseKey.Lost -> Answer.Lost
      is DatabaseKey.Unavailable -> Answer.Unavailable
    }
  },
  { Answer.Threw(it.javaClass.simpleName) },
)

/** The next launch: only what is on the disk is left. */
private fun Installation.askAfterRestart(): Answer {
  storage.restart()
  return askForPassphrase()
}
