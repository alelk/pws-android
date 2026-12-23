package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.github.alelk.pws.portable.model.BookPreference
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import java.io.IOException

/**
 * Lock L1 of plan 2026-12-23 (step 17): data from the old phone is applied **once per book**, nothing is deleted on an
 * error, and every error is recorded. The mine: "P2 is fixed, but after an update from 3.8.1 the old file is either
 * applied once more and rolls the user's edits back, or is thrown away unapplied".
 *
 * Pure JVM: a temporary folder instead of `filesDir`, a fake database ([Phone]). Except for the guards, every test was
 * proven red on the code before the fix (lines in the step file, 17.1); an expectation here is not to be adjusted to
 * the code. Kills, races and copies that replace each other: `PendingRestoreSafetyTest`.
 *
 * File names are literals on purpose: a renamed file is a lost file for the next version.
 */
class PendingRestoreTest :
  FunSpec({

    // ---- guards: true today, must stay true ----

    test("guard: an accepted copy lies in the file byte for byte") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("guard: no books installed - nothing is touched") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)

      phone.launchApp()

      phone.restored.shouldBeEmpty()
      phone.errors.shouldBeEmpty()
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("guard: every book is installed - one pass applies everything and the file is gone") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)

      phone.launchApp()
      phone.launchApp()

      phone.restored.map { it.records() } shouldContainExactly listOf(OLD_PHONE.records())
      phone.errors.shouldBeEmpty()
      phone.pending.exists() shouldBe false
    }

    test("guard: a cancelled restore is rethrown, is not an error, and leaves the file for the next pass") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = { throw CancellationException("cancelled") }

      shouldThrow<CancellationException> { phone.app().apply() }

      phone.errors.shouldBeEmpty()
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      phone.onRestore = {}
      phone.launchApp()
      phone.restored.size shouldBe 1
    }

    // ---- once per book ----

    test("one of two books: the first pass applies its part, the second does not restore at all") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.pending.backup()?.metadata shouldBe OLD_PHONE.metadata
        phone.errors.shouldBeEmpty()
      }
    }

    test("pair: the second book is installed - its part comes, file gone, original intact") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      val app = phone.launchApp()

      phone.installed += BOOK_2
      app.apply()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
        phone.pending.exists() shouldBe false
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("a book that got installed during the restore keeps its records in the file") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      // Its songs were not in the catalogue when the transaction looked for them.
      phone.onRestore = { phone.installed += BOOK_2 }

      val app = phone.launchApp()
      withClue("after the pass during which Book-2 got installed") {
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }

      app.apply()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
    }

    test("a missing book named only in a tag keeps the file") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(Backup(favorites = listOf(BOOK_1 no 1), tags = listOf(tag("Mine", BOOK_1 no 1, BOOK_2 no 7))))

      phone.launchApp()

      phone.pending.backup()?.records() shouldBe Backup(tags = listOf(tag("Mine", BOOK_2 no 7))).records()
    }

    test("a missing book named only in the book preferences keeps the file") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(Backup(favorites = listOf(BOOK_1 no 1), bookPreferences = listOf(BookPreference(BOOK_2, 4))))

      phone.launchApp()

      phone.pending.backup()?.records() shouldBe Backup(bookPreferences = listOf(BookPreference(BOOK_2, 4))).records()
    }

    // ---- nothing is lost on an error, and the error is seen ----

    test("a refused restore: the file is the same byte for byte, the error is recorded") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestore = { error("Backup restore failed (tags)") }

      phone.launchApp()
      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_refused")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }

      phone.onRestore = {}
      phone.launchApp()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    // Until 17.5 the rest was written after the restore, so both passes restored the part. Now a rest that cannot be
    // written means no restore: "repeats" is the pass, not the part.
    test("the rest could not be written: the file is as it was and the next pass repeats") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)

      phone.launchApp(phone.appWithFullDisk())
      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }

      phone.launchApp()
      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    // Two ways for an unreadable file to be there. The phone has a record of the file and both books: a version that
    // returned the file without its `original` would take it for "already applied by 3.8.1" and throw it away.
    listOf<Pair<String, (Phone) -> Unit>>(
      "accepted by this version" to { it.accept(OLD_PHONE) },
      "left by 3.8.1" to { it.leaveFileOf381(OLD_PHONE) },
    ).forEach { (origin, arrive) ->
      test("an unreadable file ($origin) is put aside, recorded, applied by the next version") {
        val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
        phone.own = Backup(favorites = listOf(BOOK_1 no 1))
        arrive(phone)

        repeat(2) { launch ->
          phone.launchApp(phone.appThatCannotRead(version = VERSION))
          withClue("version $VERSION, launch ${launch + 1}") {
            assertSoftly {
              phone.errors shouldBe listOf("pending_restore_unreadable")
              phone.unreadable(VERSION).bytes() shouldBe OLD_PHONE.toBytes().toList()
              phone.pending.exists() shouldBe false
            }
          }
        }
        phone.restored.shouldBeEmpty()

        phone.launchApp(phone.app(version = VERSION + 1))
        withClue("version ${VERSION + 1}") {
          assertSoftly {
            phone.restored.map { it.records() } shouldBe listOf(OLD_PHONE.records())
            phone.pending.exists() shouldBe false
            phone.unreadable(VERSION).exists() shouldBe false
            phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
          }
        }
      }
    }

    // ---- a file left by 3.4.0-3.8.1: no `original` next to it ----

    test("a file of 3.8.1 whose records are in the database becomes the rest, nothing is restored") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      // Applied by an earlier launch of 3.8.1; then the user went on editing the song and removed the rest.
      phone.own = Backup(songs = listOf(edit(BOOK_1 no 2, "edited on the new phone")), favorites = listOf(BOOK_1 no 1))

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() }.shouldBeEmpty()
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("one record of any kind is enough to see that 3.8.1 has applied its file") {
      val evidence = mapOf(
        "favorite" to Backup(favorites = PART_OF_BOOK_1.favorites),
        "view" to Backup(history = PART_OF_BOOK_1.history),
        "edited song" to Backup(songs = PART_OF_BOOK_1.songs),
        "tag name" to Backup(tags = listOf(tag("Mine"))),
      )
      assertSoftly {
        evidence.forEach { (kind, own) ->
          val phone = Phone(tempdir(), setOf(BOOK_1))
          phone.leaveFileOf381(OLD_PHONE)
          phone.own = own
          phone.launchApp()
          withClue("only a $kind is left on the phone") { phone.restored.size shouldBe 0 }
        }
      }
    }

    test("pair: a file of 3.8.1 none of whose records is in the database is applied, once") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = Backup(favorites = listOf(BOOK_1 no 4), tags = listOf(tag("Another", BOOK_1 no 4)))

      phone.launchApp()
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    // ---- a pass never throws ----

    test("the installed books cannot be read: the pass does not throw, the error is recorded") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onInstalledBooks = { throw IOException("database is not open") }

      shouldNotThrowAny { phone.launchApp() }

      phone.errors shouldBe listOf("pending_restore_failed")
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("the file cannot be read from the disk: not thrown, not deleted, not taken for a bad copy") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.accept(OLD_PHONE)
      // A folder in place of the file: it exists, and reading it is an IOException on every OS and for any user.
      phone.pending.delete()
      phone.pending.mkdir()

      shouldNotThrowAny { phone.launchApp() }

      assertSoftly {
        phone.pending.exists() shouldBe true
        phone.unreadable(VERSION).exists() shouldBe false
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.restored.shouldBeEmpty()
      }
    }

    test("prepare cannot compare a file of 3.8.1 with the database: no throw, no `original`") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.onExportOwn = { throw IOException("database is not open") }

      shouldNotThrowAny { phone.app().prepare() }

      assertSoftly {
        phone.errors shouldBe listOf("pending_restore_failed")
        phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
        // An `original` here would tell the next launch "nothing of this file has been applied".
        phone.original.bytes().shouldBeNull()
      }
    }

    test("a pass cancelled after the restore has committed: the file is already the rest") {
      runTest {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        val pass = launch { phone.app().apply() }
        phone.onRestored = { pass.cancel() }
        phone.onInstalledBooks = { yield() } // a real query suspends: the next one notices the cancellation

        pass.join()

        assertSoftly {
          pass.isCancelled shouldBe true
          phone.restored.size shouldBe 1
          phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
          phone.errors.shouldBeEmpty()
        }
      }
    }
  })
