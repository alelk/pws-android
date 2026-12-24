package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Step 19.5 of plan 2026-12-23, P4 and DS9: a copy that leaves the phone is the database **and** what waits for its songs. The mine: the
 * new phone sends its half-empty copy to the cloud over the only whole one - or, the other way round, the copy brings back
 * what the user has removed.
 */
class ExportWithPendingTest :
  FunSpec({

    /** Book-1's part of [OLD_PHONE] after the user has changed the text and removed the favorite Book-1/3. */
    val changedHere = PART_OF_BOOK_1.copy(
      songs = listOf(edit(BOOK_1 no 2, "edited on the new phone")),
      favorites = listOf(BOOK_1 no 1),
    )
    val everything = OLD_PHONE.copy(
      songs = listOf(edit(BOOK_1 no 2, "edited on the new phone"), edit(BOOK_2 no 3, "my other edit")),
      favorites = listOf(BOOK_1 no 1, BOOK_2 no 1),
    )

    test("the database and the rest, each record once; the file is untouched") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.launchApp()
      phone.own = changedHere
      val before = phone.files()

      phone.export().records() shouldBe everything.records()
      phone.files() shouldBe before
    }

    test("nothing waits: the copy is the database") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.own = changedHere
      phone.export() shouldBe changedHere
    }

    test("no pass yet, or every pass is refused: the copy still has everything; where they disagree, the database is right") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.export().records() shouldBe OLD_PHONE.records()

      phone.onRestore = { error("refused") }
      phone.launchApp()
      phone.export().records() shouldBe OLD_PHONE.records()

      phone.own = Backup(songs = changedHere.songs)
      withClue("the same song in both: the text of the phone") {
        phone.export().songs shouldBe everything.songs
      }
    }

    test("a file of 3.8.1 that prepare has not seen: what the user has removed here does not get into the copy") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.own = changedHere
      phone.export().records() shouldBe everything.records()
      phone.original.exists() shouldBe false
    }

    test("a pass cut off after the commit: what the user has removed since does not get into the copy") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.onRestored = { throw Killed() }
      shouldThrow<Killed> { phone.app().apply() }
      withClue("the state under test") { phone.stagedRest.exists() shouldBe true }
      phone.own = changedHere

      phone.export().records() shouldBe everything.records()
    }

    test("a pending file that cannot be read: the copy is the database, the error is recorded, the file stays") {
      val breakings = mapOf<String, (Phone) -> Unit>(
        "not a backup" to { it.pending.writeText("just a text") },
        "the disk does not give it back" to {
          it.pending.delete()
          it.pending.mkdir()
        },
        "the books cannot be asked" to {
          it.original.delete()
          it.onInstalledBooks = { throw IOException("database is busy") }
        },
      )
      breakings.forEach { (what, breakIt) ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.accept(OLD_PHONE)
        breakIt(phone)
        phone.own = changedHere
        val before = phone.files()

        withClue(what) {
          assertSoftly {
            phone.export() shouldBe changedHere
            phone.errors shouldBe listOf("backup_export_without_pending")
            phone.files() shouldBe before
          }
        }
      }
    }

    test("the caller is told when something that waits is not in the copy, and only then") {
      suspend fun isIncomplete(phone: Phone): Boolean {
        var told = false
        phone.app().exportWithPending({ told = true }) { phone.own }
        return told
      }
      fun phone() = Phone(tempdir(), setOf(BOOK_1))

      val nothingWaits = phone()
      val settled = phone().apply {
        accept(OLD_PHONE)
        launchApp()
      }
      val notAppliedYet = phone().apply { accept(OLD_PHONE) }
      val badRecord = phone().apply { accept(OLD_PHONE).also { pending.writeText(OLD_PHONE.toTextWithBadRecord()) } }
      val unreadable = phone().apply { accept(OLD_PHONE).also { pending.writeText("just a text") } }
      val notSeenByPrepare = phone().apply { leaveFileOf381(OLD_PHONE) }
      val notSeenButNothingInstalledBelongs = Phone(tempdir()).apply { leaveFileOf381(REST_OF_BOOK_2) }

      assertSoftly {
        listOf(nothingWaits, settled, notAppliedYet, notSeenButNothingInstalledBelongs).map { isIncomplete(it) } shouldBe List(4) { false }
        listOf(badRecord, unreadable, notSeenByPrepare).map { isIncomplete(it) } shouldBe List(3) { true }
      }
    }

    // R23A-3, R23B-5 of plan 2026-12-23: nothing else says any more that there are records which no export has.
    test("a copy put aside as unreadable makes every export incomplete, told once; a version that reads it ends that") {
      suspend fun timesTold(phone: Phone): Int {
        var times = 0
        phone.app().exportWithPending({ times++ }) { phone.own }
        return times
      }
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.launchApp(phone.appThatCannotRead(VERSION))
      withClue("alone") { timesTold(phone) shouldBe 1 }

      phone.import(REST_OF_BOOK_2)
      withClue("next to the rest of an import") { timesTold(phone) shouldBe 1 }
      phone.pending.writeText("just a text")
      withClue("next to one more that cannot be read") { timesTold(phone) shouldBe 1 }

      phone.pending.delete()
      phone.launchApp(phone.app(VERSION + 1))
      withClue("read at last") { timesTold(phone) shouldBe 0 }
    }

    test("pair: a database that cannot be read is an error, not a copy with the rest alone") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      shouldThrow<IOException> { phone.app().exportWithPending { throw IOException("database is not open") } }
      phone.errors.shouldBeEmpty()
    }

    test("an export from inside a pass is an error at once, not a wait for itself that stops every later pass and backup") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.onExportOwn = { phone.export() }
      phone.app().prepare()
      phone.errors shouldBe listOf("pending_restore_failed")
      phone.pending.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    // Read without the lock, the database would be the one before the pass and the file the one after it.
    test("a pass during an export: no record is missing from both halves") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      lateinit var pass: Thread

      val copy = phone.app().exportWithPending {
        Backup().also {
          pass = thread { runBlocking { phone.app().apply() } }
          pass.join(WAIT_MS) // returns at once if nothing holds the pass back
        }
      }
      pass.join()

      copy.records() shouldBe OLD_PHONE.records()
      phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
    }
  })

private const val WAIT_MS = 300L
