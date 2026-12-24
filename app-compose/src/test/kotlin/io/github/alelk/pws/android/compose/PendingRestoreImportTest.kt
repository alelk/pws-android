package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.backup.RestorePolicy.KeepExisting
import io.github.alelk.pws.portable.backup.RestorePolicy.Overwrite
import io.github.alelk.pws.portable.backup.mergedWith
import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import java.io.IOException

/**
 * Step 19.5 of plan 2026-12-23: a manual import leaves the records of missing books to wait ([PendingRestore.import]), other data
 * comes the same way ([PendingRestore.add]). The mine: "the rest is recorded, and the next launch takes it for a file of 3.8.1
 * and throws it away" - or the other way round, a file of 3.8.1 passes for ours because something was added next to it.
 */
class PendingRestoreImportTest :
  FunSpec({

    /** Another phone's copy; "Mine" and the song Book-2/3 are in [OLD_PHONE], too. */
    val picked = Backup(
      metadata = METADATA,
      songs = listOf(edit(BOOK_2 no 3, "from the file")),
      favorites = listOf(BOOK_1 no 4, BOOK_2 no 5),
      tags = listOf(tag("Mine", BOOK_2 no 5)),
    )
    val pickedNow = Backup(favorites = listOf(BOOK_1 no 4))
    val pickedRest = picked.copy(favorites = listOf(BOOK_2 no 5))

    // ---- import ----

    test("one of two books: its part overwrites the phone now, the rest survives restarts and comes with its book, once") {
      val phone = Phone(tempdir(), setOf(BOOK_1))

      val imported = phone.import(OLD_PHONE)
      phone.own = PART_OF_BOOK_1 // the imported records must not pass for a trace of a file of 3.8.1
      repeat(2) { phone.launchApp() }

      assertSoftly {
        imported.isWaiting shouldBe true
        imported.unread shouldBe 0
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
      }

      phone.installed += BOOK_2
      repeat(2) { phone.launchApp() }
      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
        phone.policies shouldBe listOf(Overwrite, KeepExisting)
        phone.pending.exists() shouldBe false
        phone.errors.shouldBeEmpty()
      }
    }

    test("every book is installed: nothing waits, no file is left") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      phone.import(OLD_PHONE).isWaiting shouldBe false
      phone.restored.map { it.records() } shouldBe listOf(OLD_PHONE.records())
      phone.files().keys.shouldBeEmpty()
    }

    test("no book is installed: everything that needs one waits") {
      val phone = Phone(tempdir())
      phone.import(OLD_PHONE).isWaiting shouldBe true
      phone.installed += setOf(BOOK_1, BOOK_2)
      phone.launchApp()

      phone.restored.reduce { first, second -> first.mergedWith(second) }.records() shouldBe OLD_PHONE.records()
    }

    test("what was waiting already goes on waiting; where the two disagree, the picked file is right") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      phone.launchApp()

      phone.import(picked)

      phone.pending.backup()?.records() shouldBe pickedRest.mergedWith(REST_OF_BOOK_2).records()
      phone.pending.backup()?.songs?.single()?.lyric shouldBe "from the file"
      phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("a refused import records nothing: every file is as it was, whether something was waiting or not") {
      listOf<suspend (Phone) -> Unit>({}, { it.accept(OLD_PHONE) }).forEachIndexed { case, arrange ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        arrange(phone)
        val before = phone.files()
        phone.onRestore = { throw BackupRestoreRefused("tags", "Backup restore failed (tags)") }

        shouldThrow<BackupRestoreRefused> { phone.import(picked) }

        withClue("case $case") {
          assertSoftly {
            phone.files() shouldBe before
            phone.events.map { it["result"] } shouldBe listOf("refused")
          }
        }
      }
    }

    test("no space for the rest: nothing is imported, the error gets out") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.accept(OLD_PHONE)
      val before = phone.files()

      shouldThrow<IOException> { phone.import(picked, phone.appWithFullDisk()) }

      assertSoftly {
        phone.restored.shouldBeEmpty()
        phone.files() shouldBe before
        phone.events.map { it["result"] } shouldBe listOf("failed")
      }
    }

    test("a file that is not a backup, or none of whose records can be read: an error, nothing is touched") {
      val onlyBad = "favorites:\n- bookId: \"Book-1\"\n  number: 0\n"
      listOf("just a text", "", onlyBad).forEach { text ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        shouldThrow<Exception> { phone.app().import(text) }
        withClue(text) {
          assertSoftly {
            phone.files().keys.shouldBeEmpty()
            phone.restored.shouldBeEmpty()
            phone.events shouldBe listOf(mapOf("source" to "file", "result" to "unreadable"))
          }
        }
      }
    }

    test("records that cannot be read are counted, the others are imported") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.app().import(OLD_PHONE.toTextWithBadRecord()).unread shouldBe 1
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    test("a book that got installed during the import gets its records from the file") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.onRestore = { phone.installed += BOOK_2 }
      phone.import(OLD_PHONE)
      phone.app().apply()
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
    }

    test("the screen is rotated between the commit and the file: the rest is still recorded") {
      runTest {
        val phone = Phone(tempdir(), setOf(BOOK_1))
        val import = launch { phone.import(OLD_PHONE) }
        phone.onRestored = {
          import.cancel()
          yield()
        }
        import.join()
        phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
      }
    }

    test("killed anywhere in an import: what was waiting before is still there and comes once") {
      val points = killAtEveryWrite(
        phone = {
          Phone(tempdir(), setOf(BOOK_1)).apply {
            accept(OLD_PHONE)
            launchApp()
            restored.clear()
          }
        },
        act = { it.import(picked.toText()) },
      ) { phone, point ->
        phone.restored.clear()
        phone.installed += BOOK_2
        repeat(2) { phone.launchApp() }
        withClue("killed at $point") {
          phone.restored.single().records() shouldContainAll REST_OF_BOOK_2.copy(songs = null).records()
        }
      }
      points shouldBeGreaterThanOrEqual 2
    }

    // ---- a file of 3.8.1 that prepare() has not settled ----

    test("a file of 3.8.1 that was never applied: the import does not pass for its trace, the file is applied") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.leaveFileOf381(OLD_PHONE)
      phone.onRestored = { phone.own = PART_OF_BOOK_1 }

      phone.import(OLD_PHONE)
      phone.launchApp()

      assertSoftly {
        phone.restored.map { it.records() } shouldBe List(2) { PART_OF_BOOK_1.records() }
        phone.policies shouldBe listOf(Overwrite, KeepExisting)
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("a file of 3.8.1 that was applied: only its rest is joined with the data that came") {
      listOf<suspend (Phone) -> Unit>({ it.import(picked) }, { it.app().add(pickedRest, newWins = true) }).forEach { bring ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.leaveFileOf381(OLD_PHONE)
        phone.own = Backup(favorites = listOf(BOOK_1 no 1))

        bring(phone)

        phone.pending.backup()?.records() shouldBe pickedRest.mergedWith(REST_OF_BOOK_2).records()
        phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
      }
    }

    test("a file of 3.8.1 cannot be compared with the database: neither import nor add makes it ours, both fail") {
      listOf<suspend (Phone) -> Unit>({ it.import(picked) }, { it.app().add(picked, newWins = true) }).forEach { bring ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        phone.leaveFileOf381(OLD_PHONE)
        phone.own = Backup(favorites = listOf(BOOK_1 no 1))
        phone.onExportOwn = { throw IOException("database is not open") }

        shouldThrow<IOException> { bring(phone) }
        assertSoftly {
          phone.restored.shouldBeEmpty()
          phone.files() shouldBe mapOf(phone.pending.name to OLD_PHONE.toBytes().toList())
        }

        phone.onExportOwn = {}
        phone.launchApp()
        withClue("the next launch settles it as before") {
          phone.restored.shouldBeEmpty()
          phone.pending.backup()?.records() shouldBe REST_OF_BOOK_2.records()
        }
      }
    }

    // ---- add ----

    test("added data waits like a copy from the cloud: prepare throws nothing away, each book gets its part once") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.app().add(OLD_PHONE, newWins = false)
      phone.own = PART_OF_BOOK_1
      repeat(2) { phone.launchApp() }
      phone.installed += BOOK_2
      repeat(2) { phone.launchApp() }

      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records(), REST_OF_BOOK_2.records())
      phone.original.bytes() shouldBe OLD_PHONE.toBytes().toList()
    }

    test("add works without the database and never asks it: with nothing waiting, over our copy, over a file of 3.8.1") {
      val before = mapOf<String, (Phone) -> Unit>(
        "nothing" to {},
        "ours" to { it.accept(PART_OF_BOOK_1) },
        "3.8.1" to { it.leaveFileOf381(PART_OF_BOOK_1) },
      )
      before.forEach { (what, leave) ->
        val phone = Phone(tempdir(), setOf(BOOK_1))
        leave(phone)
        phone.onInstalledBooks = { throw IOException("the database is not open") }
        phone.onExportOwn = { throw IOException("the database is not open") }

        phone.appWithoutDatabase().add(REST_OF_BOOK_2, newWins = true)

        phone.onInstalledBooks = {}
        phone.onExportOwn = {}
        val expected = if (what == "nothing") REST_OF_BOOK_2 else PART_OF_BOOK_1.mergedWith(REST_OF_BOOK_2)
        withClue(what) {
          phone.pending.backup()?.records() shouldBe expected.records()
          phone.installed += BOOK_2
          repeat(2) { phone.launchApp() }
          phone.restored.map { it.records() } shouldBe listOf(expected.records())
        }
      }
    }

    test("newWins says whose text of a song stays; nothing of either is lost") {
      mapOf(true to "from the file", false to "my other edit").forEach { (newWins, lyric) ->
        val phone = Phone(tempdir())
        phone.accept(OLD_PHONE)
        phone.app().add(picked, newWins)
        val pending = phone.pending.backup()!!
        withClue("newWins=$newWins") {
          pending.songs?.single { it.number == BOOK_2 no 3 }?.lyric shouldBe lyric
          pending.records() shouldContainAll (OLD_PHONE.copy(songs = null).records() + picked.copy(songs = null).records())
        }
      }
    }

    test("killed anywhere in add on a clean phone: the data is whole and ours, or the caller still has it") {
      val points = killAtEveryWrite(phone = { Phone(tempdir(), setOf(BOOK_1)) }, act = { it.add(OLD_PHONE, newWins = true) }) { phone, point ->
        phone.own = PART_OF_BOOK_1
        val isIn = phone.pending.exists()
        phone.launchApp()
        withClue("killed at $point") { phone.restored.map { it.records() } shouldBe List(if (isIn) 1 else 0) { PART_OF_BOOK_1.records() } }
      }
      points shouldBeGreaterThanOrEqual 4
    }

    test("data that cannot be written: the error gets out, what was waiting is untouched") {
      val phone = Phone(tempdir())
      phone.accept(OLD_PHONE)
      val before = phone.files()
      shouldThrow<IOException> { phone.appWithFullDisk().add(picked, newWins = true) }
      phone.files() shouldBe before
    }

    test("what add has written is read back: a disk that gives another text back is an error") {
      val phone = Phone(tempdir())
      shouldThrow<IOException> { phone.appWhoseDiskLies().add(picked, newWins = true) }
    }

    test("nothing to add - no file") {
      val phone = Phone(tempdir())
      phone.app().add(Backup(metadata = METADATA, favorites = emptyList()), newWins = true)
      phone.files().keys.shouldBeEmpty()
    }

    // ---- records that cannot be read ----

    test("the last pass of a file with a bad record: the file is gone, its whole text is not, the loss is counted") {
      val phone = Phone(tempdir(), setOf(BOOK_1, BOOK_2))
      val text = OLD_PHONE.toTextWithBadRecord()
      phone.app().accept(text.toByteArray())

      repeat(2) { phone.launchApp() }

      assertSoftly {
        phone.restored.map { it.records() } shouldBe listOf(OLD_PHONE.records())
        phone.pending.exists() shouldBe false
        phone.original.bytes() shouldBe text.toByteArray().toList()
        phone.events.map { it["result"] to it["items_skipped"] } shouldBe listOf("skipped" to 1)
      }
    }

    test("a newer copy with a bad record was cut off before it became `original`: its whole text is kept, once") {
      val text = OLD_PHONE.toTextWithBadRecord().toByteArray()
      listOf(setOf(BOOK_1), setOf(BOOK_1, BOOK_2)).forEach { books ->
        val phone = Phone(tempdir(), books)
        phone.accept(picked)
        phone.pending.writeBytes(text)

        phone.onRestore = { error("refused") }
        repeat(3) { phone.launchApp() }
        phone.onRestore = {}
        repeat(2) { phone.launchApp() }

        withClue(books) {
          phone.restored.size shouldBe 1
          phone.files().values.count { it == text.toList() } shouldBe 1
        }
      }
    }

    test("data joins a file with a bad record: the whole text is kept and the loss is counted") {
      val phone = Phone(tempdir())
      val text = OLD_PHONE.toTextWithBadRecord().toByteArray()
      phone.accept(picked)
      phone.pending.writeBytes(text)

      phone.app().add(picked, newWins = true)

      phone.files().values shouldContain text.toList()
      phone.events.map { it["result"] to it["items_skipped"] } shouldBe listOf("skipped" to 1)
    }

    test("a file none of whose records can be read is an unreadable file, not one that waits forever in silence") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.app().accept("favorites:\n- bookId: \"Book-1\"\n  number: 0\n".toByteArray())
      repeat(2) { phone.launchApp() }
      phone.errors shouldBe listOf("pending_restore_unreadable")
      phone.unreadable(VERSION).exists() shouldBe true
    }

    test("a file of 3.8.1 with a bad record: 3.8.1 could not read it, so it is applied, whatever is on the phone") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.pending.writeText(OLD_PHONE.toTextWithBadRecord())
      phone.own = Backup(favorites = listOf(BOOK_1 no 1))
      repeat(2) { phone.launchApp() }
      phone.restored.map { it.records() } shouldBe listOf(PART_OF_BOOK_1.records())
    }

    test("a manual import of one book's records only does not touch the files") {
      val phone = Phone(tempdir(), setOf(BOOK_1))
      phone.import(pickedNow)
      phone.files().keys.shouldBeEmpty()
    }
  })
