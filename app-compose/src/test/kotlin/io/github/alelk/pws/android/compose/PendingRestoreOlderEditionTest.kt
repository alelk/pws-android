package io.github.alelk.pws.android.compose

import io.github.alelk.pws.portable.model.Backup
import io.kotest.assertions.assertSoftly
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

/**
 * R23B-1 of plan 2026-12-23: the book is here, but in an edition older than the one of the old phone, without some of its songs. Their
 * records are not applied, so they wait (DS3) until an update of the book brings the numbers. Over a real database it is
 * `RestoreKeepsPhoneDataTest` in pws-core.
 */
class PendingRestoreOlderEditionTest :
  FunSpec({

    val newSongs = setOf(BOOK_1 no 2, BOOK_1 no 3, BOOK_1 no 5)

    /** Of Book-1 in [OLD_PHONE] - the records of [newSongs], of every kind. */
    val ofNewSongs = Backup(
      metadata = METADATA,
      songs = listOf(edit(BOOK_1 no 2, "my edit")),
      favorites = listOf(BOOK_1 no 3),
      tags = listOf(tag("Mine", BOOK_1 no 5)),
      history = listOf(VIEW_1),
    )
    val oldPhone = PART_OF_BOOK_1.copy(tags = listOf(tag("Mine", BOOK_1 no 1, BOOK_1 no 5), tag("Empty")))
    val ofOldSongs = Backup(
      metadata = METADATA,
      favorites = listOf(BOOK_1 no 1),
      tags = listOf(tag("Mine", BOOK_1 no 1), tag("Empty")),
      bookPreferences = oldPhone.bookPreferences,
      settings = oldPhone.settings,
    )

    fun phone() = Phone(tempdir(), setOf(BOOK_1)).apply { missing += newSongs }

    /** Nothing more comes at the next launches; the update brings the rest, once. */
    suspend fun Phone.updateBringsTheRest(before: List<Backup>) {
      repeat(2) { launchApp() }
      assertSoftly {
        restored.map { it.records() } shouldBe before.map { it.records() }
        pending.backup()?.records() shouldBe ofNewSongs.records()
      }
      missing.clear()
      repeat(2) { launchApp() }
      assertSoftly {
        restored.map { it.records() } shouldBe (before + ofNewSongs).map { it.records() }
        pending.exists() shouldBe false
        errors.shouldBeEmpty()
      }
    }

    test("a copy from the cloud: what has no number yet waits, whatever its kind, and comes once") {
      val phone = phone()
      phone.accept(oldPhone)
      phone.launchApp()
      phone.updateBringsTheRest(before = listOf(ofOldSongs))
    }

    test("a manual import does the same and says that something waits; pair: with every number here nothing does") {
      val phone = phone()
      phone.import(oldPhone).isWaiting shouldBe true
      phone.updateBringsTheRest(before = listOf(ofOldSongs))

      Phone(tempdir(), setOf(BOOK_1)).import(oldPhone).isWaiting shouldBe false
    }

    test("a file of 3.8.1: it has applied the songs that were here and skipped the others") {
      val phone = phone()
      phone.leaveFileOf381(oldPhone)
      phone.own = ofOldSongs
      phone.launchApp()
      phone.updateBringsTheRest(before = emptyList())
    }

    test("a copy that leaves the phone before the update has them") {
      val phone = phone()
      phone.accept(oldPhone)
      phone.launchApp()
      phone.own = ofOldSongs
      var isIncomplete = false
      phone.app().exportWithPending({ isIncomplete = true }) { phone.own }.records() shouldBe oldPhone.records()
      isIncomplete shouldBe false
    }
  })
